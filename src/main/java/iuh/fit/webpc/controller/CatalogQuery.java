package iuh.fit.webpc.controller;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/** The catalog filters currently applied; builds the links that add or remove one of them. */
public record CatalogQuery(Map<String, String> params) {
    public CatalogQuery(Map<String, String> params) {
        Map<String, String> kept = new LinkedHashMap<>();
        params.forEach((key, value) -> { if (value != null && !value.isBlank()) kept.put(key, value); });
        this.params = kept;
    }

    /** Pairs of name and new value; a null or blank value removes that filter. Paging always restarts. */
    public String url(Object... changes) {
        Map<String, String> next = new LinkedHashMap<>(params);
        for (int i = 0; i + 1 < changes.length; i += 2) {
            String key = (String) changes[i], value = changes[i + 1] == null ? "" : changes[i + 1].toString();
            if (value.isBlank())
                next.remove(key);
            else
                next.put(key, value);
        }
        if (next.isEmpty())
            return "/products";
        return "/products?" + next.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    /** Another category: brand and hardware filters belong to the old one, search, price and sort stay. */
    public String category(Long id) {
        return url("categoryId", id, "brand", null, "cpu", null, "ram", null, "gpu", null,
                "wattage", null, "efficiency", null);
    }

    public String withoutFilters() {
        return url("brand", null, "cpu", null, "ram", null, "gpu", null, "minPrice", null, "maxPrice", null,
                "wattage", null, "efficiency", null);
    }
}
