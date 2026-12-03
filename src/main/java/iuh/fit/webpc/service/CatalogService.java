package iuh.fit.webpc.service;

import iuh.fit.webpc.entity.CategoryAttribute;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.MapJoin;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.*;
import iuh.fit.webpc.repository.*;
import iuh.fit.webpc.service.VectorSearchService.ScoredProduct;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CatalogService {
    private static final int FEATURED_LIMIT = 5;
    private static final int PAGE_SIZE = 24;
    private static final String PSU_CATEGORY = "Nguồn máy tính";
    private static final Pattern RATED_WATTS = Pattern.compile("(\\d{1,3}(?:\\.\\d{3}){1,2}|\\d{1,9})\\h*[Ww]");
    private static final BigDecimal EMPTY_SLIDER_MAX = BigDecimal.valueOf(1_000_000);
    private static final BigDecimal SLIDER_THRESHOLD = BigDecimal.valueOf(10_000_000);
    private final ProductRepository products;
    private final CategoryRepository categories;
    private final ObjectProvider<VectorSearchService> vectorSearch;

    public record SemanticSearchResult(
            Page<Product> page,
            Map<Long, Integer> matchScores,
            boolean semanticActive,
            String activeModel,
            long indexedVectors,
            List<String> brandOptions,
            List<String> wattageOptions,
            List<String> efficiencyOptions,
            BigDecimal priceSliderMax) {}

    public interface PriceOption {
        BigDecimal getPrice();
    }

    private record PsuFacets(Map<Long, Product> matches, List<String> brands, List<String> wattages,
                             List<String> efficiencies) {}

    private record PsuSelection(String watts, String efficiency) {
        boolean matchesWatts(String value) {
            return matchesOption(wattageKey(value), watts);
        }

        boolean matchesEfficiency(String value) {
            return matchesOption(value, efficiency);
        }
    }

    public record SearchSuggestion(String label, String url, String type) {
    }

    private static final List<String> POPULAR_SEMANTIC_QUERIES = List.of(
            "máy chơi game mượt",
            "laptop mỏng nhẹ học tập văn phòng",
            "ổ cứng tốc độ cao làm đồ họa",
            "màn hình chơi game tần số quét cao",
            "card màn hình dựng phim 3D",
            "bộ nhớ đa nhiệm mở nhiều tab",
            "bàn phím cơ không dây",
            "chip tiết kiệm điện mát mẻ"
    );

    public CatalogService(ProductRepository products, CategoryRepository categories,
                          ObjectProvider<VectorSearchService> vectorSearch) {
        this.products = products;
        this.categories = categories;
        this.vectorSearch = vectorSearch;
    }

    private static final List<String> SHORTCUT_NAMES = List.of("CPU","VGA","Mainboard","RAM","SSD","Case","Nguồn máy tính","Bàn phím");
    /** Up to eight categories for the header, home tiles and footer; the full tree stays in the header menu. */
    public List<Category> shortcuts(List<Category> categories) {
        return categories.stream().filter(c -> c.getParent() != null)
                .sorted(Comparator.comparingInt((Category c) -> SHORTCUT_NAMES.contains(c.getName())?SHORTCUT_NAMES.indexOf(c.getName()):SHORTCUT_NAMES.size()))
                .limit(SHORTCUT_NAMES.size()).toList();
    }

    /** Visible categories that have active products, directly or through a descendant. */
    public List<Category> categories() {
        List<Category> active = categories.findByActiveTrueOrderBySortOrderAscNameAsc().stream().filter(CatalogService::visible).toList();
        Set<Long> stocked = new HashSet<>(products.findActiveCategoryIds());
        Set<Long> withProducts = new HashSet<>();
        for (Category c : active) {
            if (!stocked.contains(c.getId()))
                continue;
            for (Category a = c;a != null && withProducts.add(a.getId());a = a.getParent())
                ;
        }
        List<Category> tree = new ArrayList<>();
        appendChildren(null, active.stream().filter(c -> withProducts.contains(c.getId())).toList(), tree);
        return tree;
    }

    private void appendChildren(Long parentId, List<Category> all, List<Category> tree) {
        for (Category c : all) {
            Long parent = c.getParent() == null?null:c.getParent().getId();
            if (Objects.equals(parent, parentId)) {
                tree.add(c);
                appendChildren(c.getId(), all, tree);
            }
        }
    }

    static boolean visible(Category c) {
        Set<Long> seen = new HashSet<>();
        while (c != null) {
            if (!c.isActive() || !seen.add(c.getId()))
                return false;
            c = c.getParent();
        }
        return true;
    }

    /** One in-stock product per category for variety, topped up with the newest products. */
    public List<Product> featured() {
        Map<Long, Product> picks = new LinkedHashMap<>();
        for (Category c : categories()) {
            if (picks.size() == FEATURED_LIMIT)
                break;
            products.findFirstByCategoryIdAndActiveTrueAndStockGreaterThanOrderByIdDesc(c.getId(), 0).ifPresent(p -> picks.put(p.getId(), p));
        }
        if (picks.size() < FEATURED_LIMIT)
            for (Product p : search(null, null, null, null, null, null, null, null,"newest", 0)) {
            if (picks.size() == FEATURED_LIMIT)
                break;
            picks.putIfAbsent(p.getId(), p);
        }
        return List.copyOf(picks.values());
    }

    public List<String> brands() {
        return distinctOptions(products.findActiveBrands().stream());
    }

    private static List<String> distinctOptions(Stream<String> options) {
        Set<String> unique = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        options.filter(Objects::nonNull).map(String::trim).filter(value -> !value.isBlank()).sorted().forEach(unique::add);
        return List.copyOf(unique);
    }

    /** Active products per category, each counted in its category and in every parent. */
    public Map<Long, Long> categoryCounts() {
        Map<Long, Long> counts = new HashMap<>();
        for (Product p : products.findAll((root, query, cb) -> cb.isTrue(root.get("active"))))
            for (Category c : breadcrumbTrail(p.getCategory()))
                counts.merge(c.getId(), 1L, Long::sum);
        return counts;
    }

    /** One home row: the default products plus what each brand tab shows in their place. */
    public record Shelf(Category category, List<String> brands, List<Product> products, Map<String, List<Product>> byBrand) {
    }

    public record HomeSections(List<Shelf> shelves, List<String> brands) {
    }

    private static final List<String> SHELF_NAMES = List.of("Laptop","VGA","Màn hình","Bàn phím","CPU","Mainboard","RAM","SSD");

    /** Home page rows (first four preferred categories that have products) and the biggest brands. */
    public HomeSections homeSections() {
        List<Product> active = products.findAll((root, query, cb) -> cb.isTrue(root.get("active"))).stream().filter(p -> visible(p.getCategory())).toList();
        List<Category> all = categories();
        List<Shelf> shelves = SHELF_NAMES.stream().flatMap(name -> all.stream().filter(c -> c.getName().equals(name)).limit(1)).map(c -> {
            List<Product> own = active.stream().filter(p -> breadcrumbTrail(p.getCategory()).stream().anyMatch(a -> a.getId().equals(c.getId()))).toList();
            List<String> brands = topBrands(own, 5);
            Map<String, List<Product>> byBrand = new LinkedHashMap<>();
            for (String brand : brands)
                byBrand.put(brand, shelfPicks(own.stream().filter(p -> brand.equalsIgnoreCase(p.getBrand())).toList()));
            return new Shelf(c, brands, shelfPicks(own), byBrand);
        }).filter(s -> !s.products().isEmpty()).limit(4).toList();
        return new HomeSections(shelves, topBrands(active, 12));
    }

    /** Five products for a row: in stock first, then newest. */
    private static List<Product> shelfPicks(List<Product> list) {
        return list.stream().sorted(Comparator.comparing((Product p) -> p.getStock() <= 0).thenComparing(Product::getId, Comparator.reverseOrder())).limit(5).toList();
    }

    private static List<String> topBrands(List<Product> list, int limit) {
        return list.stream().map(Product::getBrand).filter(b -> b != null && !b.isBlank())
                .collect(java.util.stream.Collectors.groupingBy(b -> b, () -> new TreeMap<String, Long>(String.CASE_INSENSITIVE_ORDER), java.util.stream.Collectors.counting())) // "ASUS" and "Asus" are one brand; the DB filter ignores case too
                .entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(limit).map(Map.Entry::getKey).toList();
    }

    public record PriceRange(String label, String shortLabel, Long min, Long max) {
    }

    public record MenuColumn(Category category, List<String> brands, List<PriceRange> prices) {
    }

    public record MenuGroup(Category root, List<MenuColumn> columns) {
    }

    public static final List<PriceRange> PRICE_RANGES = List.of(
            new PriceRange("Dưới 3 triệu", "<3 tr", null, 2_999_999L),
            new PriceRange("Từ 3 đến 6 triệu", "3–6 tr", 3_000_000L, 5_999_999L),
            new PriceRange("Từ 6 đến 10 triệu", "6–10 tr", 6_000_000L, 9_999_999L),
            new PriceRange("Từ 10 triệu", "10 tr+", 10_000_000L, null));

    /**
     * Header menu: every visible root with its direct children, including empty ones.
     * Brand and price links come from active products, so none of them leads to an empty result.
     */
    // shortcut: loads all active products on each page view; cache or aggregate in SQL when the catalog grows large.
    public List<MenuGroup> menu() {
        List<Category> all = categories.findByActiveTrueOrderBySortOrderAscNameAsc().stream().filter(CatalogService::visible).toList();
        List<Product> active = products.findAll((root, query, cb) -> cb.isTrue(root.get("active")));
        return all.stream().filter(c -> c.getParent() == null).map(root -> {
            List<Category> children = all.stream().filter(c -> c.getParent() != null && c.getParent().getId().equals(root.getId())).toList();
            return new MenuGroup(root, (children.isEmpty()?List.of(root):children).stream().map(c -> column(c, active)).toList());
        }).toList();
    }

    private MenuColumn column(Category category, List<Product> active) {
        List<Product> own = active.stream().filter(p -> breadcrumbTrail(p.getCategory()).stream().anyMatch(c -> c.getId().equals(category.getId()))).toList();
        Set<String> uniqueBrands = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        own.stream().map(Product::getBrand).filter(b -> b != null && !b.isBlank()).forEach(uniqueBrands::add);
        List<String> brands = List.copyOf(uniqueBrands);
        List<PriceRange> prices = PRICE_RANGES.stream().filter(r -> own.stream().anyMatch(p -> 
                (r.min() == null || p.getPrice().longValue() >= r.min()) && (r.max() == null || p.getPrice().longValue() <= r.max()))).toList();
        return new MenuColumn(category, brands, prices);
    }

    public Product product(Long id) {
        Product p = products.findById(id).orElseThrow(NotFoundException::new);
        if (!p.isActive() || !visible(p.getCategory()))
            throw new NotFoundException();
        return p;
    }

    /** Returns the category hierarchy trail from root down to this category. */
    public List<Category> breadcrumbTrail(Category category) {
        LinkedList<Category> trail = new LinkedList<>();
        Category curr = category;
        Set<Long> visited = new HashSet<>();
        while (curr != null && visited.add(curr.getId())) {
            trail.addFirst(curr);
            curr = curr.getParent();
        }
        return trail;
    }

    public Category category(Long id) {
        if (id == null)
            return null;
        return categories.findById(id).filter(CatalogService::visible).orElse(null);
    }

    /** Recommends related products using semantic vector similarity when available. */
    public List<Product> related(Product product) {
        VectorSearchService vs = vectorSearch.getIfAvailable();
        if (vs != null) {
            Set<Long> visibleCatIds = visibleCategoryIds(null);
            List<Product> activeCandidates = products.findAll((root, query, cb) -> cb.and(
                    cb.isTrue(root.get("active")),
                    root.get("category").get("id").in(visibleCatIds)
            ));
            List<ScoredProduct> similar = vs.findSimilarProducts(product, activeCandidates, 5);
            if (!similar.isEmpty()) {
                return similar.stream().map(ScoredProduct::product).toList();
            }
        }
        return search(null, product.getCategory().getId(), null, null, null, null, null, null,"newest", 0).stream().filter(p -> !p.getId().equals(product.getId())).limit(5).toList();
    }

    public Page<Product> search(String q, Long categoryId, String brand, BigDecimal minPrice, BigDecimal maxPrice, String cpu, String ram, String gpu, String sort, int page) {
        return searchSemantic(q, categoryId, brand, minPrice, maxPrice, cpu, ram, gpu, sort, page).page();
    }

    public SemanticSearchResult searchSemantic(String q, Long categoryId, String brand, BigDecimal minPrice, BigDecimal maxPrice, String cpu, String ram, String gpu, String sort, int page) {
        return searchSemantic(q, categoryId, brand, minPrice, maxPrice, cpu, ram, gpu, sort, page, false);
    }

    public SemanticSearchResult searchSemantic(String q, Long categoryId, String brand, BigDecimal minPrice, BigDecimal maxPrice, String cpu, String ram, String gpu, String sort, int page, boolean fastMode) {
        return search(q, categoryId, brand, minPrice, maxPrice, cpu, ram, gpu, null, null, sort, page, fastMode, false);
    }

    public SemanticSearchResult browse(String q, Long categoryId, String brand, BigDecimal minPrice, BigDecimal maxPrice,
                                       String cpu, String ram, String gpu, String sort, int page) {
        return browse(q, categoryId, brand, minPrice, maxPrice, cpu, ram, gpu, null, null, sort, page);
    }

    public SemanticSearchResult browse(String q, Long categoryId, String brand, BigDecimal minPrice, BigDecimal maxPrice,
                                       String cpu, String ram, String gpu, String wattage, String efficiency,
                                       String sort, int page) {
        return search(q, categoryId, brand, minPrice, maxPrice, cpu, ram, gpu, wattage, efficiency, sort, page, false, true);
    }

    public static String priceRangeError(BigDecimal minPrice, BigDecimal maxPrice) {
        if ((minPrice != null && minPrice.signum() < 0) || (maxPrice != null && maxPrice.signum() < 0)) {
            return "Giá lọc không được âm.";
        }
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            return "Giá từ không được lớn hơn giá đến.";
        }
        return null;
    }

    public static boolean isPowerSupplyCategory(Category category) {
        return category != null && PSU_CATEGORY.equalsIgnoreCase(option(category.getName()));
    }

    private SemanticSearchResult search(String q, Long categoryId, String brand, BigDecimal minPrice, BigDecimal maxPrice,
                                        String cpu, String ram, String gpu, String wattage, String efficiency, String sort, int page,
                                        boolean fastMode, boolean includeBrandOptions) {
        // Giá trong câu tìm áp dụng cho cả trang danh mục và tìm ngữ nghĩa; bộ lọc tự chọn được ưu tiên.
        QueryPrice written = q == null ? null : QueryPrice.parse(q);
        if (written != null && written.found()) {
            boolean chosen = minPrice != null || maxPrice != null;
            return filteredSearch(written.remainingQuery(), categoryId, brand,
                    chosen ? minPrice : written.min(), chosen ? maxPrice : written.max(),
                    cpu, ram, gpu, wattage, efficiency, sort, page, fastMode, includeBrandOptions);
        }
        return filteredSearch(q, categoryId, brand, minPrice, maxPrice, cpu, ram, gpu,
                wattage, efficiency, sort, page, fastMode, includeBrandOptions);
    }

    private SemanticSearchResult filteredSearch(String q, Long categoryId, String brand, BigDecimal minPrice, BigDecimal maxPrice,
                                                String cpu, String ram, String gpu, String wattage, String efficiency, String sort, int page,
                                                boolean fastMode, boolean includeBrandOptions) {
        String priceError = priceRangeError(minPrice, maxPrice);
        if (priceError != null)
            throw new BusinessException(priceError);
        Set<Long> ids = visibleCategoryIds(categoryId);
        int safePage = Math.max(0, page);
        VectorSearchService vs = vectorSearch.getIfAvailable();
        String modelName = vs != null ? vs.activeModelName() : VectorSearchService.LOCAL_MODEL;
        long indexedCount = vs != null ? vs.stats().indexedCount() : 0L;

        if (ids.isEmpty()) {
            BigDecimal sliderMax = includeBrandOptions ? sliderMax(null, minPrice, maxPrice) : null;
            return new SemanticSearchResult(Page.empty(PageRequest.of(safePage, PAGE_SIZE)), Map.of(), false, modelName,
                    indexedCount, List.of(), List.of(), List.of(), sliderMax);
        }

        Category selectedCategory = includeBrandOptions && ids.size() == 1 && ids.contains(categoryId)
                ? category(categoryId) : null;
        PsuSelection psuSelection = isPowerSupplyCategory(selectedCategory)
                ? new PsuSelection(wattageKey(option(wattage)), option(efficiency)) : null;
        String selectedBrand = brand == null ? "" : brand.trim();
        Specification<Product> brandFilter = (root, query, cb) -> selectedBrand.isEmpty() ? cb.conjunction()
                : cb.equal(cb.lower(cb.trim(root.get("brand"))), selectedBrand.toLowerCase(Locale.ROOT));
        Specification<Product> scopeFilter = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.isTrue(root.get("active")));
            p.add(root.get("category").get("id").in(ids));
            if (cpu != null && !cpu.isBlank())
                p.add(hardware(root, query, cb,"cpu","CPU", like(cpu)));
            if (ram != null && !ram.isBlank())
                p.add(hardware(root, query, cb,"ram","RAM", like(ram)));
            if (gpu != null && !gpu.isBlank())
                p.add(hardware(root, query, cb,"gpu","VGA", like(gpu)));
            return cb.and(p.toArray(Predicate[]::new));
        };
        Specification<Product> priceFilter = (root, query, cb) -> {
            List<Predicate> bounds = new ArrayList<>();
            if (minPrice != null)
                bounds.add(cb.greaterThanOrEqualTo(root.get("price"), minPrice));
            if (maxPrice != null)
                bounds.add(cb.lessThanOrEqualTo(root.get("price"), maxPrice));
            return cb.and(bounds.toArray(Predicate[]::new));
        };

        boolean hasQuery = q != null && !q.isBlank();
        if (hasQuery && vs != null) {
            Specification<Product> candidatesFilter = includeBrandOptions
                    ? scopeFilter : scopeFilter.and(priceFilter).and(brandFilter);
            List<Product> candidates = products.findAll(candidatesFilter);
            List<ScoredProduct> scopeHits = vs.search(q, candidates, fastMode);
            List<ScoredProduct> scored = new ArrayList<>(scopeHits);
            BigDecimal sliderMaximum = null;
            if (includeBrandOptions) {
                BigDecimal scopeMaximum = highestPrice(scopeHits.stream().map(ScoredProduct::product),
                        selectedBrand, psuSelection);
                sliderMaximum = sliderMax(scopeMaximum, minPrice, maxPrice);
                scored.removeIf(hit -> !inPriceRange(hit.product(), minPrice, maxPrice));
                if (scored.isEmpty() && !scopeHits.isEmpty()) {
                    // Focused search can choose a different match tier when prices exclude every unpriced hit.
                    scored.addAll(vs.search(q, candidates.stream().filter(p -> inPriceRange(p, minPrice, maxPrice)).toList(),
                            fastMode));
                }
            }
            PsuFacets psu = psuSelection != null
                    ? psuFacets(scored.stream().map(ScoredProduct::product).toList(), selectedBrand, psuSelection)
                    : null;
            List<String> options = List.of();
            if (psu != null) {
                options = psu.brands();
                scored.removeIf(hit -> !psu.matches().containsKey(hit.product().getId()));
            } else if (includeBrandOptions) {
                // Keep other matching brands available when a brand is selected.
                options = distinctOptions(scored.stream().map(hit -> hit.product().getBrand()));
                scored.removeIf(hit -> !matchesOption(hit.product().getBrand(), selectedBrand));
            }
            applySecondarySort(scored, sort);

            Map<Long, Integer> scoreMap = new LinkedHashMap<>();
            for (ScoredProduct sp : scored) {
                scoreMap.put(sp.product().getId(), sp.matchPercent());
            }
            Page<Product> resultPage = pageOf(scored.stream().map(ScoredProduct::product).toList(), safePage);
            return new SemanticSearchResult(resultPage, scoreMap, true, vs.activeModelName(), vs.stats().indexedCount(),
                    options, psu == null ? List.of() : psu.wattages(), psu == null ? List.of() : psu.efficiencies(),
                    sliderMaximum);
        }

        Sort ordering = switch (sort == null?"":sort) {
            case "priceAsc","price_asc" -> Sort.by("price").ascending();
            case "priceDesc","price_desc" -> Sort.by("price").descending();
            case "name" -> Sort.by("name").ascending();
            default -> Sort.by("id").descending();
        }
        ;
        Specification<Product> lexicalScope = hasQuery ? scopeFilter.and((root, query, cb) -> {
            String pattern = like(q);
            return cb.or(cb.like(cb.lower(root.get("name")), pattern,'\\'), cb.like(cb.lower(root.get("code")), pattern,'\\'), cb.like(cb.lower(root.get("configSummary")), pattern,'\\'));
        }) : scopeFilter;
        if (psuSelection != null) {
            List<Product> candidates = products.findAll(lexicalScope, ordering);
            BigDecimal scopeMaximum = highestPrice(candidates.stream(), selectedBrand, psuSelection);
            List<Product> priceMatches = candidates.stream().filter(p -> inPriceRange(p, minPrice, maxPrice)).toList();
            PsuFacets psu = psuFacets(priceMatches, selectedBrand, psuSelection);
            Page<Product> resultPage = pageOf(List.copyOf(psu.matches().values()), safePage);
            return new SemanticSearchResult(resultPage, Map.of(), false, modelName, indexedCount,
                    psu.brands(), psu.wattages(), psu.efficiencies(), sliderMax(scopeMaximum, minPrice, maxPrice));
        }

        Specification<Product> unbrandedFilter = lexicalScope.and(priceFilter);
        List<String> options = includeBrandOptions ? distinctOptions(products.findBy(unbrandedFilter,
                query -> query.as(ProductRepository.BrandOption.class).all()).stream().map(ProductRepository.BrandOption::getBrand))
                : List.of();
        Specification<Product> filter = unbrandedFilter.and(brandFilter);
        Page<Product> resultPage = products.findAll(filter, PageRequest.of(safePage, PAGE_SIZE, ordering));
        if (resultPage.getTotalPages() > 0 && safePage >= resultPage.getTotalPages()) {
            int lastPage = resultPage.getTotalPages() - 1;
            resultPage = products.findAll(filter, PageRequest.of(lastPage, PAGE_SIZE, ordering));
        }
        BigDecimal sliderMaximum = null;
        if (includeBrandOptions) {
            BigDecimal scopeMaximum = products.findBy(lexicalScope.and(brandFilter),
                    query -> query.as(PriceOption.class).sortBy(Sort.by(Sort.Direction.DESC, "price")).first())
                    .map(PriceOption::getPrice).orElse(null);
            sliderMaximum = sliderMax(scopeMaximum, minPrice, maxPrice);
        }
        return new SemanticSearchResult(resultPage, Map.of(), false, modelName, indexedCount,
                options, List.of(), List.of(), sliderMaximum);
    }

    private static BigDecimal highestPrice(Stream<Product> candidates, String brand, PsuSelection psuSelection) {
        return candidates.filter(p -> matchesOption(p.getBrand(), brand))
                .filter(p -> psuSelection == null || (psuSelection.matchesWatts(psuSpec(p, "wattage"))
 && psuSelection.matchesEfficiency(psuSpec(p, "efficiency"))))
                .map(Product::getPrice).max(BigDecimal::compareTo).orElse(null);
    }

    private static boolean inPriceRange(Product product, BigDecimal minPrice, BigDecimal maxPrice) {
        return (minPrice == null || product.getPrice().compareTo(minPrice) >= 0)
 && (maxPrice == null || product.getPrice().compareTo(maxPrice) <= 0);
    }

    private static BigDecimal sliderMax(BigDecimal scopeMaximum, BigDecimal minPrice, BigDecimal maxPrice) {
        BigDecimal ceiling = scopeMaximum == null ? EMPTY_SLIDER_MAX : scopeMaximum;
        if (minPrice != null)
            ceiling = ceiling.max(minPrice);
        if (maxPrice != null)
            ceiling = ceiling.max(maxPrice);
        int scale = ceiling.compareTo(SLIDER_THRESHOLD) < 0 ? -5 : -6;
        return ceiling.max(BigDecimal.ONE).setScale(scale, RoundingMode.CEILING).setScale(0);
    }

    private static Page<Product> pageOf(List<Product> rankedProducts, int page) {
        int lastPage = Math.max(0, (rankedProducts.size() - 1) / PAGE_SIZE);
        int clampedPage = Math.min(page, lastPage);
        int start = clampedPage * PAGE_SIZE;
        int end = Math.min(rankedProducts.size(), start + PAGE_SIZE);
        return new PageImpl<>(rankedProducts.subList(start, end), PageRequest.of(clampedPage, PAGE_SIZE),
                rankedProducts.size());
    }

    private static PsuFacets psuFacets(List<Product> candidates, String brand, PsuSelection selection) {
        List<String> brands = new ArrayList<>();
        List<String> wattages = new ArrayList<>();
        List<String> efficiencies = new ArrayList<>();
        Map<Long, Product> matches = new LinkedHashMap<>();

        for (Product product : candidates) {
            String productWatts = psuSpec(product, "wattage");
            String productEfficiency = psuSpec(product, "efficiency");
            boolean brandMatches = matchesOption(product.getBrand(), brand);
            boolean wattsMatch = selection.matchesWatts(productWatts);
            boolean efficiencyMatches = selection.matchesEfficiency(productEfficiency);
            // Each facet ignores its own selection so the customer can switch values directly.
            if (wattsMatch && efficiencyMatches)
                brands.add(product.getBrand());
            if (brandMatches && efficiencyMatches)
                wattages.add(productWatts);
            if (brandMatches && wattsMatch)
                efficiencies.add(productEfficiency);
            if (brandMatches && wattsMatch && efficiencyMatches)
                matches.put(product.getId(), product);
        }
        return new PsuFacets(matches, distinctOptions(brands.stream()), wattageOptions(wattages),
                distinctOptions(efficiencies.stream()));
    }

    private static String psuSpec(Product product, String code) {
        return product.getAttributes().entrySet().stream()
                .filter(entry -> code.equals(entry.getKey().getCode())
 && product.getCategory().getId().equals(entry.getKey().getCategory().getId()))
                .map(entry -> option(entry.getValue()))
                .findFirst().orElse("");
    }

    private static List<String> wattageOptions(List<String> values) {
        Map<String, String> options = new LinkedHashMap<>();
        values.stream().filter(value -> !value.isEmpty())
                .sorted(Comparator.comparingInt(CatalogService::ratedWatts)
                        .thenComparing(String.CASE_INSENSITIVE_ORDER).thenComparing(Comparator.naturalOrder()))
                .forEach(value -> options.putIfAbsent(wattageKey(value).toLowerCase(Locale.ROOT), value));
        return List.copyOf(options.values());
    }

    private static String wattageKey(String value) {
        int watts = ratedWatts(value);
        return watts == Integer.MAX_VALUE ? value : watts + " W";
    }

    private static int ratedWatts(String value) {
        var match = RATED_WATTS.matcher(value);
        return match.matches() ? Integer.parseInt(match.group(1).replace(".", "")) : Integer.MAX_VALUE;
    }

    private static boolean matchesOption(String value, String selected) {
        return selected.isEmpty() || option(value).equalsIgnoreCase(selected);
    }

    private static String option(String value) {
        return value == null ? "" : value.trim();
    }

    /** Returns up to 5 category, category+brand, or popular semantic search suggestions. */
    public List<SearchSuggestion> suggestQueries(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return POPULAR_SEMANTIC_QUERIES.stream()
                    .limit(5)
                    .map(q -> new SearchSuggestion(q, "/products?q=" + urlEncode(q), "query"))
                    .toList();
        }
        String qFolded = VectorSearchService.foldDiacritics(rawQuery.trim().toLowerCase(Locale.ROOT));
        List<String> tokens = Arrays.stream(qFolded.split("\\s+")).filter(s -> !s.isBlank()).toList();
        if (tokens.isEmpty())
            return List.of();

        Map<String, SearchSuggestion> result = new LinkedHashMap<>();

        // 1. Visible category suggestions (up to 2)
        int catCount = 0;
        for (Category c : categories()) {
            if (catCount >= 2)
                break;
            String cFolded = VectorSearchService.foldDiacritics(c.getName().toLowerCase(Locale.ROOT));
            if (matchesAllTokens(cFolded, qFolded, tokens)) {
                addSuggestion(result, new SearchSuggestion(c.getName(), "/products?categoryId=" + c.getId(), "category"));
                catCount++;
            }
        }

        // 2. Category + brand combinations from active products (up to 2)
        List<Product> active = products.findAll((root, query, cb) -> cb.isTrue(root.get("active")));
        Set<String> seenCatBrand = new HashSet<>();
        int brandCount = 0;
        for (Product p : active) {
            if (brandCount >= 2)
                break;
            if (p.getCategory() == null || !visible(p.getCategory()) || p.getBrand() == null || p.getBrand().isBlank())
                continue;
            String label = p.getCategory().getName() + " " + p.getBrand().trim();
            String key = label.toLowerCase(Locale.ROOT);
            if (!seenCatBrand.add(key))
                continue;
            String folded = VectorSearchService.foldDiacritics(key);
            if (matchesAllTokens(folded, qFolded, tokens)) {
                String url = "/products?categoryId=" + p.getCategory().getId() + "&brand=" + urlEncode(p.getBrand().trim());
                addSuggestion(result, new SearchSuggestion(label, url, "category"));
                brandCount++;
            }
        }

        // 3. Popular natural-language semantic queries
        for (String pq : POPULAR_SEMANTIC_QUERIES) {
            if (result.size() >= 5)
                break;
            String folded = VectorSearchService.foldDiacritics(pq.toLowerCase(Locale.ROOT));
            if (matchesAllTokens(folded, qFolded, tokens)) {
                addSuggestion(result, new SearchSuggestion(pq, "/products?q=" + urlEncode(pq), "query"));
            }
        }

        return result.values().stream().limit(5).toList();
    }

    private static boolean matchesAllTokens(String candidateFolded, String qFolded, List<String> tokens) {
        if (candidateFolded.contains(qFolded))
            return true;
        for (String tok : tokens) {
            if (!candidateFolded.contains(tok))
                return false;
        }
        return true;
    }

    private static void addSuggestion(Map<String, SearchSuggestion> map, SearchSuggestion suggestion) {
        map.putIfAbsent(suggestion.label().toLowerCase(Locale.ROOT), suggestion);
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * Lọc theo phần cứng: máy bộ so với thông số cùng mã (cpu, ram, gpu);
     * linh kiện lẻ thuộc đúng loại thì so với tên hoặc bất kỳ thông số nào của nó.
     */
    private Predicate hardware(Root<Product> root, CriteriaQuery<?> query, CriteriaBuilder cb,
                               String code, String categoryName, String pattern) {
        Subquery<Long> byCode = query.subquery(Long.class);
        Root<Product> first = byCode.from(Product.class);
        MapJoin<Product, CategoryAttribute, String> spec = first.joinMap("attributes");
        byCode.select(first.get("id")).where(cb.equal(first.get("id"), root.get("id")),
                cb.equal(spec.key().get("code"), code), cb.like(cb.lower(spec.value()), pattern, '\\'));

        Subquery<Long> anyValue = query.subquery(Long.class);
        Root<Product> second = anyValue.from(Product.class);
        MapJoin<Product, CategoryAttribute, String> other = second.joinMap("attributes");
        anyValue.select(second.get("id")).where(cb.equal(second.get("id"), root.get("id")),
                cb.like(cb.lower(other.value()), pattern, '\\'));

        Predicate component = cb.and(cb.equal(root.get("category").get("name"), categoryName),
                cb.or(cb.like(cb.lower(root.get("name")), pattern, '\\'), cb.exists(anyValue)));
        return cb.or(cb.exists(byCode), component);
    }

    private Set<Long> visibleCategoryIds(Long categoryId) {
        List<Category> visible = categories();
        Set<Long> ids = new HashSet<>();
        for (Category c : visible) {
            if (categoryId == null) {
                ids.add(c.getId());
                continue;
            }
            Category ancestor = c;
            while (ancestor != null) {
                if (ancestor.getId().equals(categoryId)) {
                    ids.add(c.getId());
                    break;
                }
                ancestor = ancestor.getParent();
            }
        }
        return ids;
    }

    private void applySecondarySort(List<ScoredProduct> scored, String sort) {
        if (sort == null)
            return;
        switch (sort) {
            case "newest" -> scored.sort(Comparator.comparing((ScoredProduct sp) -> sp.product().getId()).reversed());
            case "priceAsc", "price_asc" -> scored.sort(Comparator.comparing(sp -> sp.product().getPrice()));
            case "priceDesc", "price_desc" -> scored.sort(Comparator.comparing((ScoredProduct sp) -> sp.product().getPrice()).reversed());
            case "name" -> scored.sort(Comparator.comparing(sp -> sp.product().getName(), String.CASE_INSENSITIVE_ORDER));
            default -> {
                /* keep semantic similarity descending order */
            }
        }
    }

    private String like(String text) {
        return "%"+text.trim().toLowerCase(Locale.ROOT).replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
    }
}
