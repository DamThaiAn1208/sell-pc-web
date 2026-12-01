package iuh.fit.webpc;

import static org.assertj.core.api.Assertions.assertThat;

import iuh.fit.webpc.config.CategoryAttributeInitializer;
import iuh.fit.webpc.config.DemoDataInitializer;
import iuh.fit.webpc.entity.CategoryAttribute;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.repository.ProductRepository;
import iuh.fit.webpc.service.CatalogService;
import jakarta.persistence.EntityManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:pcspace_seed;MODE=MariaDB;DB_CLOSE_DELAY=-1",
        "app.seed-demo=true", "app.demo.admin-password=Admin@123456", "app.demo.customer-password=Customer@123456"})
@ActiveProfiles("test")
@DirtiesContext
class DemoDataSeedTests {
    @Autowired DemoDataInitializer seeder;
    @Autowired CategoryAttributeInitializer attributes;
    @Autowired EntityManager em;
    @Autowired ProductRepository products;
    @Autowired ApplicationArguments args;
    @Autowired CatalogService catalog;
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;

    @Test
    void homePageRendersCompletelyWithShelvesAndBrands() throws Exception {
        String html = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(html).contains("shelf-grid", "brand-showcase", "site-footer").contains("</html>");
    }

    @Test
    void seedCreatesRealCatalogOnceAndEveryImageExists() throws Exception {
        // The initializer already ran at startup on the empty database; running it again must change nothing.
        long before = products.count();
        seeder.run(args);
        seeder.run(args);
        assertThat(products.count()).isEqualTo(before).isEqualTo(7);

        List<Product> all = products.findAll();
        assertThat(all).allSatisfy(p -> {
            assertThat(p.getImageUrl()).startsWith("/images/products/");
            assertThat(Files.isRegularFile(Path.of("src/main/resources/static" + p.getImageUrl()))).as(p.getCode()).isTrue();
            assertThat(p.getDescription()).contains("giá tham khảo");
        });
        assertThat(all.stream().map(Product::getImageUrl).distinct().count()).isEqualTo(all.size());
    }

    @Test
    void everyProductImageIsARealRasterFile() throws Exception {
        for (Product product : products.findAll()) {
            byte[] bytes = Files.readAllBytes(Path.of("src/main/resources/static" + product.getImageUrl()));
            boolean jpeg = (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8;
            boolean webp = new String(bytes, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1).equals("RIFF")
                    && new String(bytes, 8, 4, java.nio.charset.StandardCharsets.ISO_8859_1).equals("WEBP");
            assertThat(jpeg || webp).as(product.getCode()).isTrue();
        }
    }

    @Test
    @Transactional
    void catalogBackfillCorrectsOldValuesAndPreservesEditedFields() throws Exception {
        Product cpu = products.findByCode("CPU-AMD-R5-7600X").orElseThrow();
        CategoryAttribute cache = specField(cpu, "cache");
        CategoryAttribute baseClock = specField(cpu, "base_clock");
        CategoryAttribute boostClock = specField(cpu, "boost_clock");
        assertThat(cpu.getAttributes().get(cache)).isEqualTo("L2 6 MB / L3 32 MB");
        assertThat(cpu.getAttributes().get(baseClock)).isEqualTo("4.7 GHz");

        cpu.getAttributes().put(cache, "L3 32MB");
        cpu.getAttributes().put(baseClock, "Giá trị do quản trị viên cập nhật");
        cpu.getAttributes().remove(boostClock);
        attributes.run(args);
        attributes.run(args);
        em.flush();
        em.clear();

        Product backfilled = products.findByCode(cpu.getCode()).orElseThrow();
        assertThat(backfilled.getAttributes().get(specField(backfilled, "cache"))).isEqualTo("L2 6 MB / L3 32 MB");
        assertThat(backfilled.getAttributes().get(specField(backfilled, "base_clock"))).isEqualTo("Giá trị do quản trị viên cập nhật");
        assertThat(backfilled.getAttributes().get(specField(backfilled, "boost_clock"))).isEqualTo("Tối đa 5.3 GHz");

        Product ssd = products.findByCode("SSD-SAM-990PRO-1TB").orElseThrow();
        assertThat(ssd.getExtraImages()).hasSize(1).allSatisfy(image ->
                assertThat(Files.isRegularFile(Path.of("src/main/resources/static" + image))).isTrue());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/products/{id}", ssd.getId()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("id=\"thong-so\"")));
    }

    private CategoryAttribute specField(Product product, String code) {
        return product.getAttributes().keySet().stream().filter(field -> field.getCode().equals(code)).findFirst().orElseThrow();
    }

    @Test
    void everyHomeBannerImageExists() throws Exception {
        var images = java.util.regex.Pattern.compile("'(/images/banners/[^']+)'")
                .matcher(Files.readString(Path.of("src/main/resources/db/migration/V6__home_banners.sql"))
                        + Files.readString(Path.of("src/main/resources/db/migration/V7__home_promo_banners.sql"))).results().map(m -> m.group(1)).toList();
        assertThat(images).hasSize(7).allSatisfy(i -> assertThat(Files.isRegularFile(Path.of("src/main/resources/static" + i))).as(i).isTrue());
    }

    @Test
    void shortcutsKeepThePreferredOrderAndStopAtEight() {
        assertThat(catalog.shortcuts(catalog.categories())).extracting(c -> c.getName()).containsExactly("CPU", "VGA", "RAM", "SSD");
        var parent = new iuh.fit.webpc.entity.Category();
        var many = java.util.stream.IntStream.range(0, 12).mapToObj(i -> {
            var c = new iuh.fit.webpc.entity.Category();
            c.setName(i == 11 ? "CPU" : "Loại " + i);
            c.setParent(parent);
            return c;
        }).toList();
        assertThat(catalog.shortcuts(many)).hasSize(8).first().extracting(c -> c.getName()).isEqualTo("CPU");
    }

    @Test
    void homeSectionsFollowThePreferredCategoriesAndOnlyUseRealBrands() {
        var home = catalog.homeSections();
        assertThat(home.shelves()).extracting(s -> s.category().getName()).containsExactly("VGA", "CPU", "RAM", "SSD");
        for (var shelf : home.shelves()) {
            assertThat(shelf.products()).hasSizeBetween(1, 5);
            assertThat(shelf.byBrand().keySet()).containsExactlyElementsOf(shelf.brands());
            shelf.byBrand().forEach((brand, picks) -> assertThat(picks).hasSizeBetween(1, 5)
                    .allSatisfy(p -> assertThat(p.getBrand()).isEqualToIgnoringCase(brand)));
            for (String brand : shelf.brands())
                assertThat(catalog.search(null, shelf.category().getId(), brand, null, null, null, null, null, "newest", 0)).isNotEmpty();
        }
        assertThat(home.brands()).containsExactly("AMD", "Samsung", "Corsair");
    }

    @Test
    void featuredShowsOneInStockProductPerCategory() {
        List<Product> featured = catalog.featured();
        assertThat(featured).hasSize(5).allSatisfy(p -> assertThat(p.getStock()).isPositive());
        // The demo seed stocks four categories, so the fifth pick is the newest-product top-up.
        assertThat(featured.stream().map(p -> p.getCategory().getId()).distinct().count()).isEqualTo(4);
    }

    @Test
    void categoriesAreListedWithParentBeforeChildren() {
        assertThat(catalog.categories()).extracting(c -> c.getName())
                .containsExactly("Main, CPU, VGA", "CPU", "VGA", "Ổ cứng, RAM, Thẻ nhớ", "RAM", "SSD");
    }

    @Test
    void menuListsEveryComponentGroupAndOnlyLinksToExistingProducts() {
        var menu = catalog.menu();
        assertThat(menu).extracting(g -> g.root().getName())
                .containsExactly("Main, CPU, VGA", "Case, Nguồn, Tản nhiệt", "Ổ cứng, RAM, Thẻ nhớ");
        for (var column : menu.stream().flatMap(g -> g.columns().stream()).toList()) {
            Long id = column.category().getId();
            for (String brand : column.brands())
                assertThat(catalog.search(null, id, brand, null, null, null, null, null, "newest", 0)).isNotEmpty();
            for (var range : column.prices())
                assertThat(catalog.search(null, id, null, range.min() == null ? null : java.math.BigDecimal.valueOf(range.min()),
                        range.max() == null ? null : java.math.BigDecimal.valueOf(range.max()), null, null, null, "newest", 0)).isNotEmpty();
        }
    }

    @Test
    void searchInUnknownCategoryReturnsEmptyPage() {
        assertThat(catalog.search(null, 999999L, null, null, null, null, null, null, "newest", 0)).isEmpty();
    }
}
