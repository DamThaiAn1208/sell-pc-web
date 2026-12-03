package iuh.fit.webpc.controller;

import iuh.fit.webpc.dto.AccountForms.CheckoutForm;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.*;
import iuh.fit.webpc.service.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;

import java.math.BigDecimal;
import java.util.*;

import org.springframework.data.domain.Page;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class StorefrontController {
    private final CatalogService catalog;
    private final CartService carts;
    private final AccountService accounts;
    private final OrderService orders;
    private final iuh.fit.webpc.config.MoneyFormatter money;
    private final ProductShoppingLinks shoppingLinks;
    private final BannerService banners;

    public StorefrontController(CatalogService catalog, CartService carts, AccountService accounts, OrderService orders,
                                iuh.fit.webpc.config.MoneyFormatter money, ProductShoppingLinks shoppingLinks, BannerService banners) {
        this.banners = banners;
        this.money = money;
        this.catalog = catalog;
        this.carts = carts;
        this.accounts = accounts;
        this.orders = orders;
        this.shoppingLinks = shoppingLinks;
    }

    @GetMapping("/")
    public String home(Model model) {
        model.addAttribute("products", catalog.featured());
        model.addAttribute("home", catalog.homeSections());
        model.addAttribute("banners", banners.visible());
        model.addAttribute("activeNav", "home");
        return "home";
    }

    @GetMapping("/products")
    public String products(@RequestParam(required = false) String q, @RequestParam(required = false) Long categoryId,
                           @RequestParam(required = false) String brand, @RequestParam(required = false) BigDecimal minPrice,
                           @RequestParam(required = false) BigDecimal maxPrice, @RequestParam(required = false) String cpu,
                           @RequestParam(required = false) String ram, @RequestParam(required = false) String gpu,
                           @RequestParam(required = false) String wattage, @RequestParam(required = false) String efficiency,
                           @RequestParam(required = false) String sort, @RequestParam(defaultValue = "0") int page,
                           @RequestParam(defaultValue = "false") boolean filterPreview, Model model) {
        brand = trimmedOrNull(brand);
        boolean hasQuery = q != null && !q.isBlank();
        String defaultSort = hasQuery ? "semantic" : "newest";
        String effectiveSort = switch (sort == null ? "" : sort) {
            case "price_asc", "priceAsc" -> "priceAsc";
            case "price_desc", "priceDesc" -> "priceDesc";
            case "name", "newest" -> sort;
            default -> defaultSort;
        };
        Category selectedCategory = catalog.category(categoryId);
        boolean powerSupply = CatalogService.isPowerSupplyCategory(selectedCategory);
        wattage = powerSupply ? trimmedOrNull(wattage) : null;
        efficiency = powerSupply ? trimmedOrNull(efficiency) : null;

        model.addAttribute("priceFrom", minPrice);
        model.addAttribute("priceTo", maxPrice);
        String priceError = CatalogService.priceRangeError(minPrice, maxPrice);
        model.addAttribute("priceError", priceError);
        if (priceError != null) {
            minPrice = null;
            maxPrice = null;
        }
        var result = catalog.browse(q, categoryId, brand, minPrice, maxPrice, cpu, ram, gpu, wattage, efficiency, effectiveSort, page);
        model.addAttribute("page", result.page());
        model.addAttribute("priceSliderMin", BigDecimal.ZERO);
        model.addAttribute("priceSliderMax", result.priceSliderMax());
        model.addAttribute("wattageOptions", result.wattageOptions());
        model.addAttribute("efficiencyOptions", result.efficiencyOptions());
        model.addAttribute("q", q);
        model.addAttribute("categoryId", categoryId);
        model.addAttribute("brand", brand);
        model.addAttribute("minPrice", minPrice);
        model.addAttribute("maxPrice", maxPrice);
        model.addAttribute("cpu", cpu);
        model.addAttribute("ram", ram);
        model.addAttribute("gpu", gpu);
        model.addAttribute("wattage", wattage);
        model.addAttribute("efficiency", efficiency);
        model.addAttribute("sort", effectiveSort);
        model.addAttribute("priceRanges", CatalogService.PRICE_RANGES);
        model.addAttribute("selectedCategory", selectedCategory);
        List<Category> trail = selectedCategory == null ? List.of() : catalog.breadcrumbTrail(selectedCategory);
        model.addAttribute("categoryTrail", trail);
        var filter = new CatalogQuery(queryParams(q, categoryId, brand, minPrice, maxPrice, cpu, ram, gpu,
                wattage, efficiency, defaultSort.equals(effectiveSort) ? null : effectiveSort));
        filterPanel(model, trail, result.brandOptions(), filter);
        model.addAttribute("brandLogos", BrandFilterLogos.urlsFor(result.brandOptions()));
        model.addAttribute("activeNav", "products");
        return filterPreview ? "products/catalog :: filterPanel" : "products/catalog";
    }

    private static String trimmedOrNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static Map<String, String> queryParams(String q, Long categoryId, String brand, BigDecimal minPrice, BigDecimal maxPrice,
                                                   String cpu, String ram, String gpu, String wattage, String efficiency, String sort) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("q", q);
        params.put("categoryId", categoryId == null ? null : categoryId.toString());
        params.put("brand", brand);
        params.put("minPrice", minPrice == null ? null : minPrice.toPlainString());
        params.put("maxPrice", maxPrice == null ? null : maxPrice.toPlainString());
        params.put("cpu", cpu);
        params.put("ram", ram);
        params.put("gpu", gpu);
        params.put("wattage", wattage);
        params.put("efficiency", efficiency);
        params.put("sort", sort);
        return params;
    }

    public record AppliedFilter(String label, String url) {
    }

    /**
     * Sidebar data for the current catalog selection.
     */
    private void filterPanel(Model model, List<Category> trail, List<String> brands, CatalogQuery filter) {
        Map<String, String> p = filter.params();
        model.addAttribute("filter", filter);
        model.addAttribute("brands", brands);
        model.addAttribute("showMoreBrands", brands.stream().skip(10).anyMatch(b -> b.equalsIgnoreCase(p.get("brand"))));
        List<AppliedFilter> applied = new ArrayList<>();
        if (p.containsKey("brand"))
            applied.add(new AppliedFilter(p.get("brand"), filter.url("brand", null)));
        if (p.containsKey("minPrice") || p.containsKey("maxPrice"))
            applied.add(new AppliedFilter(priceLabel(p.get("minPrice"), p.get("maxPrice")), filter.url("minPrice", null, "maxPrice", null)));
        for (String key : List.of("cpu", "ram", "gpu"))
            if (p.containsKey(key))
                applied.add(new AppliedFilter((key.equals("gpu") ? "VGA" : key.toUpperCase(Locale.ROOT)) + ": " + p.get(key), filter.url(key, null)));
        if (p.containsKey("wattage"))
            applied.add(new AppliedFilter(p.get("wattage"), filter.url("wattage", null)));
        if (p.containsKey("efficiency"))
            applied.add(new AppliedFilter(p.get("efficiency"), filter.url("efficiency", null)));
        model.addAttribute("applied", applied);
        model.addAttribute("categoryCounts", applied.isEmpty() && !p.containsKey("q") ? catalog.categoryCounts() : Map.of());
        model.addAttribute("clearSearchUrl", filter.url("q", null,
                "sort", "semantic".equals(p.get("sort")) ? null : p.get("sort")));
        model.addAttribute("clearFiltersUrl", filter.withoutFilters());
        model.addAttribute("hardwareFields", trail.stream().anyMatch(c -> c.getName().equals("Laptop") || c.getName().equals("PC Gaming")) || p.containsKey("cpu") || p.containsKey("ram") || p.containsKey("gpu"));
        model.addAttribute("trailIds", trail.stream().map(Category::getId).toList());
    }

    private String priceLabel(String min, String max) {
        BigDecimal from = min == null ? null : new BigDecimal(min), to = max == null ? null : new BigDecimal(max);
        for (var r : CatalogService.PRICE_RANGES)
            if (samePrice(from, r.min()) && samePrice(to, r.max()))
                return r.label();
        if (from == null)
            return "Đến " + money.format(to);
        return to == null ? "Từ " + money.format(from) : money.format(from) + " – " + money.format(to);
    }

    private static boolean samePrice(BigDecimal value, Long preset) {
        return value == null ? preset == null : preset != null && value.compareTo(BigDecimal.valueOf(preset)) == 0;
    }

    @GetMapping("/api/vector-search")
    @ResponseBody
    public Map<String, Object> vectorSearchApi(
            @RequestParam String q,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(defaultValue = "false") boolean fast) {
        var suggestions = catalog.suggestQueries(q);
        if (q.isBlank()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("query", "");
            empty.put("totalMatches", 0L);
            empty.put("suggestions", suggestions);
            empty.put("results", List.of());
            return empty;
        }
        var result = catalog.searchSemantic(q, categoryId, null, null, null, null, null, null, "semantic", 0, fast);
        List<Map<String, Object>> hits = result.page().getContent().stream().map(p -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.getId());
            item.put("code", p.getCode());
            item.put("name", p.getName());
            item.put("categoryId", p.getCategory() != null ? p.getCategory().getId() : null);
            item.put("category", p.getCategory() != null ? p.getCategory().getName() : "");
            item.put("brand", p.getBrand() != null ? p.getBrand() : "");
            item.put("configSummary", p.getConfigSummary() != null ? p.getConfigSummary() : "");
            item.put("price", p.getPrice());
            item.put("imageUrl", p.getImageUrl());
            item.put("matchPercent", result.matchScores().getOrDefault(p.getId(), 0));
            return item;
        }).toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", q);
        body.put("model", result.activeModel());
        body.put("indexedVectors", result.indexedVectors());
        body.put("totalMatches", result.page().getTotalElements());
        body.put("suggestions", suggestions);
        body.put("results", hits);
        return body;
    }

    @GetMapping("/products/{id}")
    public String product(@PathVariable Long id, Model model) {
        Product p = catalog.product(id);
        model.addAttribute("product", p);
        model.addAttribute("manufacturerUrl", shoppingLinks.manufacturerUrl(p));
        model.addAttribute("componentDestinations", shoppingLinks.components(p));
        String about = p.getDescription() == null || p.getDescription().isBlank() ? p.getName() : p.getDescription();
        model.addAttribute("pageDescription", about.length() > 160 ? about.substring(0, 157) + "..." : about);
        model.addAttribute("ogImage", p.getImageUrl());
        model.addAttribute("categoryTrail", catalog.breadcrumbTrail(p.getCategory()));
        model.addAttribute("relatedProducts", catalog.related(p));
        return "products/detail";
    }

    @GetMapping("/chinh-sach")
    public String policy() {
        return "policy";
    }

    @GetMapping("/cart")
    public String cart(Authentication auth, HttpSession session, Model model) {
        var cart = carts.view(auth, session);
        model.addAttribute("cart", cart);
        model.addAttribute("suggestions", cart.lines().isEmpty() ? catalog.featured() : List.of());
        notice(session, model);
        return "cart";
    }

    @PostMapping("/cart/add")
    public String add(@RequestParam Long productId, @RequestParam(defaultValue = "1") int quantity, @RequestParam(defaultValue = "false") boolean buyNow, Authentication auth, HttpSession session, RedirectAttributes redirect) {
        try {
            carts.add(auth, session, productId, quantity);
            if (buyNow)
                return "redirect:/checkout";
            redirect.addFlashAttribute("success", "Đã thêm sản phẩm vào giỏ hàng.");
        } catch (BusinessException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/products/" + productId;
    }

    @PostMapping("/cart/update")
    public String update(@RequestParam Long productId, @RequestParam int quantity, Authentication auth, HttpSession session, RedirectAttributes redirect) {
        try {
            carts.update(auth, session, productId, quantity);
            redirect.addFlashAttribute("success", "Đã cập nhật giỏ hàng.");
        } catch (BusinessException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/cart";
    }

    @PostMapping("/cart/remove")
    public String remove(@RequestParam Long productId, Authentication auth, HttpSession session, RedirectAttributes redirect) {
        carts.remove(auth, session, productId);
        redirect.addFlashAttribute("success", "Đã xóa sản phẩm khỏi giỏ hàng.");
        return "redirect:/cart";
    }

    @GetMapping("/checkout")
    public String checkout(Authentication auth, HttpSession session, Model model) {
        UserAccount account = accounts.require(auth);
        var cart = carts.view(auth, session);
        model.addAttribute("cart", cart);
        notice(session, model);
        if (cart.lines().isEmpty()) {
            session.removeAttribute("checkoutKey");
            return "checkout";
        }

        CheckoutForm form = new CheckoutForm();
        form.setRecipient(account.getFullName());
        form.setPhone(account.getPhone());
        form.setAddress(account.getAddress());
        form.setRequestKey(UUID.randomUUID().toString());
        session.setAttribute("checkoutKey", form.getRequestKey());
        model.addAttribute("checkoutForm", form);
        return "checkout";
    }

    @PostMapping("/checkout")
    public String place(@Valid @ModelAttribute("checkoutForm") CheckoutForm form, BindingResult result, Authentication auth, HttpSession session, Model model, RedirectAttributes redirect) {
        if (!result.hasErrors())
            try {
            UserAccount customer = accounts.require(auth);
            if (!Objects.equals(session.getAttribute("checkoutKey"), form.getRequestKey())) {
                // A successful repeated submission is safe; service rechecks ownership.
                var previous = orders.listForCustomer(customer).stream().filter(o -> o.getRequestKey().equals(form.getRequestKey())).findFirst();
                if (previous.isPresent())
                    return "redirect:/orders/" + previous.get().getId();
                throw new BusinessException("Phiên đặt hàng đã thay đổi. Vui lòng tải lại trang đặt hàng.");
            }
            CustomerOrder order = orders.place(customer, form);
            session.removeAttribute("checkoutKey");
            redirect.addFlashAttribute("success", "Đặt hàng thành công! Mã đơn: " + order.getCode());
            return "redirect:/orders/" + order.getId();
        } catch (BusinessException e) {
            model.addAttribute("error", e.getMessage());
        }
        else
            model.addAttribute("error", "Vui lòng kiểm tra thông tin nhận hàng.");
        AuthController.fieldErrors(result, model);
        model.addAttribute("cart", carts.view(auth, session));
        return "checkout";
    }

    @GetMapping("/orders")
    public String orders(@RequestParam(required = false) OrderStatus status, Authentication auth, Model model) {
        List<CustomerOrder> list = orders.listForCustomer(accounts.require(auth));
        if (status != null)
            list = list.stream().filter(o -> o.getStatus() == status).toList();
        model.addAttribute("orders", list);
        model.addAttribute("status", status);
        model.addAttribute("statuses", OrderStatus.values());
        return "orders/list";
    }

    @GetMapping("/orders/{id}")
    public String order(@PathVariable Long id, Authentication auth, Model model) {
        model.addAttribute("order", orders.findForCustomer(id, accounts.require(auth)));
        return "orders/detail";
    }

    @PostMapping("/orders/{id}/cancel")
    public String cancel(@PathVariable Long id, @RequestParam(defaultValue = "") String reason, Authentication auth, RedirectAttributes redirect) {
        try {
            orders.cancelByCustomer(id, accounts.require(auth), reason);
            redirect.addFlashAttribute("success", "Đã hủy đơn và hoàn lại tồn kho.");
        } catch (BusinessException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    private void notice(HttpSession session, Model model) {
        Object notice = session.getAttribute("cartMergeNotice");
        if (notice != null) {
            model.addAttribute("success", notice);
            session.removeAttribute("cartMergeNotice");
        }
    }
}
