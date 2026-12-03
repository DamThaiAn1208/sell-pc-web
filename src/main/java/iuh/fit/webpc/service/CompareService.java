package iuh.fit.webpc.service;

import iuh.fit.webpc.entity.CategoryAttribute;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.repository.ProductRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CompareService {
    private static final int MAX_PRODUCTS = 4;
    private static final int MAX_IDS_LENGTH = 256;
    private static final Pattern PRODUCT_ID = Pattern.compile("[0-9]+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern SIMPLE_MEASUREMENT = Pattern.compile(
            "([0-9]+(?:[.,][0-9]+)?) *(tb|gb|mb|mb/s|gb/s|mt/s|ghz|mhz|hz|mm|w|ms|rpm)");
    private static final Comparator<CategoryAttribute> SPEC_ORDER = Comparator
            .comparingInt(CategoryAttribute::getSortOrder).thenComparing(CategoryAttribute::getCode);

    private final ProductRepository products;

    public CompareService(ProductRepository products) {
        this.products = products;
    }

    /** badges: theo từng sản phẩm, các điểm mà sản phẩm đó hơn ở dòng này. */
    public record SpecRow(String code, String label, List<String> values, boolean different, List<List<String>> badges) {
    }

    public record Comparison(List<Product> products, List<SpecRow> rows, Long categoryId, int unavailableCount,
                             Set<Long> cheapestIds) {
        public static Comparison empty() {
            return new Comparison(List.of(), List.of(), null, 0, Set.of());
        }
    }

    @Transactional(readOnly = true)
    public Comparison compare(String rawIds) {
        Set<Long> ids = parseIds(rawIds);
        if (ids.isEmpty())
            return Comparison.empty();

        Map<Long, Product> visibleProducts = products.findAllById(ids).stream()
                .filter(product -> product.isActive() && CatalogService.visible(product.getCategory()))
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        List<Product> selected = ids.stream().map(visibleProducts::get).filter(product -> product != null).toList();
        Long categoryId = selected.isEmpty() ? null : selected.get(0).getCategory().getId();
        if (selected.stream().anyMatch(product -> !product.getCategory().getId().equals(categoryId))) {
            throw new BusinessException("Chỉ có thể so sánh sản phẩm cùng danh mục.");
        }

        List<SpecRow> rows = selected.size() < 2 ? List.of() : specRows(selected);
        return new Comparison(selected, rows, categoryId, ids.size() - selected.size(), cheapest(selected));
    }

    private static Set<Long> parseIds(String rawIds) {
        if (rawIds == null)
            return Set.of();
        if (rawIds.length() > MAX_IDS_LENGTH) {
            throw new BusinessException("Danh sách mã sản phẩm quá dài.");
        }
        if (rawIds.isBlank())
            return Set.of();
        Set<Long> ids = new LinkedHashSet<>();
        for (String token : rawIds.split(",", -1)) {
            String value = token.strip();
            try {
                if (!PRODUCT_ID.matcher(value).matches())
                    throw new NumberFormatException();
                long id = Long.parseLong(value);
                if (id <= 0)
                    throw new NumberFormatException();
                ids.add(id);
            } catch (NumberFormatException e) {
                throw new BusinessException("Mã sản phẩm trong liên kết so sánh không hợp lệ.");
            }
        }
        if (ids.size() > MAX_PRODUCTS) {
            throw new BusinessException("Chỉ có thể so sánh tối đa 4 sản phẩm.");
        }
        return ids;
    }

    private static List<SpecRow> specRows(List<Product> selected) {
        Map<String, CategoryAttribute> definitions = new HashMap<>();
        List<Map<String, String>> valuesByProduct = new ArrayList<>(selected.size());
        for (Product product : selected) {
            Map<String, String> values = new HashMap<>();
            product.getSpecs().forEach(entry -> {
                String value = entry.getValue();
                if (value == null || value.isBlank())
                    return;
                CategoryAttribute definition = entry.getKey();
                definitions.putIfAbsent(definition.getCode(), definition);
                values.put(definition.getCode(), value);
            });
            valuesByProduct.add(values);
        }

        return definitions.values().stream().sorted(SPEC_ORDER).map(definition -> {
            List<String> values = valuesByProduct.stream().map(specs -> specs.get(definition.getCode())).toList();
            boolean different = values.stream().filter(value -> value != null)
                    .map(CompareService::comparisonValue).distinct().limit(2).count() == 2;
            return new SpecRow(definition.getCode(), definition.getLabel(), values, different,
                    SpecRanking.badges(definition.getCode(), values));
        }).toList();
    }

    /** Sản phẩm rẻ nhất; rỗng khi mọi giá bằng nhau. */
    private static Set<Long> cheapest(List<Product> selected) {
        BigDecimal low = selected.stream().map(Product::getPrice).min(Comparator.naturalOrder()).orElse(null);
        Set<Long> ids = selected.stream().filter(product -> product.getPrice().compareTo(low) == 0)
                .map(Product::getId).collect(Collectors.toSet());
        return ids.size() == selected.size() ? Set.of() : ids;
    }

    private static String comparisonValue(String value) {
        String normalized = WHITESPACE.matcher(value).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
        var measurement = SIMPLE_MEASUREMENT.matcher(normalized);
        // Treat 1 TB and 1TB as equal while keeping numeric punctuation, units and qualifications intact.
        return measurement.matches() ? measurement.group(1) + " " + measurement.group(2) : normalized;
    }
}
