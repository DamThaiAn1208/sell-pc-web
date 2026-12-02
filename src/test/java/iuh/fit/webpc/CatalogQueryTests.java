package iuh.fit.webpc;

import static org.assertj.core.api.Assertions.assertThat;

import iuh.fit.webpc.controller.CatalogQuery;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CatalogQueryTests {
    private CatalogQuery query() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("q", "bàn phím");
        params.put("categoryId", "5");
        params.put("brand", "A&B");
        params.put("minPrice", "1000000");
        params.put("cpu", " ");
        return new CatalogQuery(params);
    }

    @Test
    void removingAFilterKeepsTheOthersEncoded() {
        assertThat(query().url("minPrice", null)).isEqualTo("/products?q=b%C3%A0n+ph%C3%ADm&categoryId=5&brand=A%26B");
    }

    @Test
    void changingCategoryDropsTheOldBrandButKeepsSearchAndPrice() {
        assertThat(query().category(7L)).isEqualTo("/products?q=b%C3%A0n+ph%C3%ADm&categoryId=7&minPrice=1000000");
    }

    @Test
    void removingEverythingLeadsToThePlainCatalog() {
        assertThat(new CatalogQuery(Map.of("brand", "ASUS")).url("brand", null)).isEqualTo("/products");
    }

    @Test
    void resettingFiltersKeepsSearchCategoryAndSort() {
        var params = new LinkedHashMap<>(query().params());
        params.put("sort", "priceAsc");
        params.put("wattage", "750 W");
        params.put("efficiency", "80 PLUS Gold");
        var filters = new CatalogQuery(params);
        assertThat(filters.withoutFilters()).isEqualTo("/products?q=b%C3%A0n+ph%C3%ADm&categoryId=5&sort=priceAsc");
        assertThat(filters.category(7L)).doesNotContain("wattage", "efficiency");
    }
}
