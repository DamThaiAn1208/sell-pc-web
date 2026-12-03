package iuh.fit.webpc;

import iuh.fit.webpc.config.CategoryAttributeDefaults;
import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.CategoryAttribute;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.repository.CategoryRepository;
import iuh.fit.webpc.repository.ProductEmbeddingRepository;
import iuh.fit.webpc.repository.ProductRepository;
import iuh.fit.webpc.service.CatalogService;
import iuh.fit.webpc.service.VectorSearchService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:vector-search-test;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.seed-demo=true",
        "app.demo.admin-password=Admin@123456",
        "app.demo.customer-password=Customer@123456",
        "app.mail-mode=console",
        "app.ai.gemini.api-key="
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class VectorSearchIntegrationTests {
    @Autowired CatalogService catalog;
    @Autowired VectorSearchService vectorSearch;
    @Autowired ProductRepository products;
    @Autowired CategoryRepository categories;
    @Autowired ProductEmbeddingRepository embeddings;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager txManager;
    @Autowired MockMvc mvc;

    @Test
    void demoProductsAreIndexedInVectorDatabaseAndSupportNaturalLanguageSemanticSearch() {
        List<Product> all = products.findAll();
        vectorSearch.ensureIndexed(all);
        assertThat(embeddings.count()).isEqualTo(all.size());

        // 1. Natural language query for fast storage / graphics work (no exact title words "Samsung" or "NVMe")
        var storageSearch = catalog.searchSemantic(
                "ổ cứng tốc độ cao làm đồ họa", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(storageSearch.semanticActive()).isTrue();
        assertThat(storageSearch.page().getContent()).isNotEmpty();
        assertThat(storageSearch.page().getContent().get(0).getCode()).startsWith("SSD-SAM-990");
        assertThat(storageSearch.matchScores()).containsKey(storageSearch.page().getContent().get(0).getId());

        // 2. Natural language query for smooth gaming
        var gamingSearch = catalog.searchSemantic(
                "máy chơi game mượt fps cao", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(gamingSearch.page().getContent()).isNotEmpty();
        List<String> topGamingCodes = gamingSearch.page().getContent().stream().limit(2).map(Product::getCode).toList();
        assertThat(topGamingCodes).anyMatch(code -> code.equals("CPU-AMD-R7-7800X3D") || code.equals("VGA-AMD-RX7600XT"));

        // 3. Natural language query for multitasking memory
        var ramSearch = catalog.searchSemantic(
                "bộ nhớ đa nhiệm mở nhiều tab", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(ramSearch.page().getContent()).isNotEmpty();
        assertThat(ramSearch.page().getContent().get(0).getCode()).isEqualTo("RAM-COR-VENG-D5-32G-5600");

        // 4. Natural language query for power-efficient cool chip
        var efficientCpuSearch = catalog.searchSemantic(
                "chip tiết kiệm điện mát mẻ", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(efficientCpuSearch.page().getContent()).isNotEmpty();
        assertThat(efficientCpuSearch.page().getContent().get(0).getCode()).isEqualTo("CPU-AMD-R7-9700X");

        // 5. Unaccented Vietnamese query works seamlessly
        var unaccentedSearch = catalog.searchSemantic(
                "o cung luu tru toc do cao", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(unaccentedSearch.page().getContent()).isNotEmpty();
        assertThat(unaccentedSearch.page().getContent().get(0).getCode()).startsWith("SSD-SAM-990");
    }

    @Test
    void generalizedVectorSearchAndSuggestEndpointCoverAllCatalogCategories() throws Exception {
        seedMultiCategoryProducts();
        vectorSearch.reindexAll();

        // Laptop query ranks Laptop #1
        var laptopRes = catalog.searchSemantic(
                "laptop mỏng nhẹ cho sinh viên học tập văn phòng", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(laptopRes.page().getContent()).isNotEmpty();
        assertThat(laptopRes.page().getContent().get(0).getCode()).isEqualTo("TEST-LAP-01");

        // Monitor 240Hz query ranks Monitor #1
        var monitorRes = catalog.searchSemantic(
                "màn hình chơi game mượt tần số quét cao", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(monitorRes.page().getContent()).isNotEmpty();
        assertThat(monitorRes.page().getContent().get(0).getCode()).isEqualTo("TEST-MON-01");

        // Disambiguation: "card màn hình" must rank VGA #1, never Monitor above VGA
        var vgaRes = catalog.searchSemantic(
                "card màn hình chiến game", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(vgaRes.page().getContent()).isNotEmpty();
        assertThat(vgaRes.page().getContent().get(0).getCode()).isEqualTo("VGA-AMD-RX7600XT");

        // Disambiguation: "chuột không dây" must rank Mouse #1, never Mousepad above Mouse
        var mouseRes = catalog.searchSemantic(
                "chuột không dây chơi game", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(mouseRes.page().getContent()).isNotEmpty();
        assertThat(mouseRes.page().getContent().get(0).getCode()).isEqualTo("TEST-MOU-01");

        // Keyboard query
        var kbRes = catalog.searchSemantic(
                "bàn phím cơ gõ êm không dây", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(kbRes.page().getContent()).isNotEmpty();
        assertThat(kbRes.page().getContent().get(0).getCode()).isEqualTo("TEST-KB-01");

        // Webcam query
        var camRes = catalog.searchSemantic(
                "webcam gọi video học online họp trực tuyến", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(camRes.page().getContent()).isNotEmpty();
        assertThat(camRes.page().getContent().get(0).getCode()).isEqualTo("TEST-CAM-01");

        // PSU query
        var psuRes = catalog.searchSemantic(
                "nguồn công suất lớn 850w", null, null, null, null, null, null, null, "semantic", 0);
        assertThat(psuRes.page().getContent()).isNotEmpty();
        assertThat(psuRes.page().getContent().get(0).getCode()).isEqualTo("TEST-PSU-01");

        // Live autocomplete API: prefix search
        mvc.perform(get("/api/vector-search").param("q", "lap").param("fast", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestions").isArray())
                .andExpect(jsonPath("$.suggestions").isNotEmpty())
                .andExpect(jsonPath("$.results").isArray())
                .andExpect(jsonPath("$.results").isNotEmpty())
                .andExpect(jsonPath("$.results[0].imageUrl").isNotEmpty())
                .andExpect(jsonPath("$.results[0].price").isNumber())
                .andExpect(jsonPath("$.results[0].category").isNotEmpty());

        // Live autocomplete API: blank query returns popular suggestions
        mvc.perform(get("/api/vector-search").param("q", "").param("fast", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestions").isArray())
                .andExpect(jsonPath("$.suggestions").isNotEmpty())
                .andExpect(jsonPath("$.results").isEmpty());

        // Missing required param q returns 400
        mvc.perform(get("/api/vector-search"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @Transactional
    void modelQueriesKeepOnlyWholeNameMatchesInCatalogAndAutocomplete() throws Exception {
        Category monitor = findOrCreateCat("Màn hình", null, 11);
        createProduct("SEARCH-MON-9900", "Màn hình Samsung 9900 24 inch", monitor, "Samsung",
                "Màn hình Samsung", new BigDecimal("3090000"), Map.of());
        Category cooler = findOrCreateCat("Tản nhiệt", null, 19);
        createProduct("SEARCH-COOL-990", "Tản nhiệt Segotep A990", cooler, "Segotep",
                "Tản nhiệt 990 · Dùng cho Samsung", new BigDecimal("309000"), Map.of());
        Category ssd = products.findByCode("SSD-SAM-990PRO-1TB").orElseThrow().getCategory();
        createProduct("SEARCH-SSD-MPN", "SSD hãng A tham chiếu", ssd, "Hãng A",
                "Ổ cứng SSD", new BigDecimal("1040000"), Map.of("model_number", "XZ9-4200E"));

        var catalogResult = mvc.perform(get("/products").param("q", "Samsung 990"))
                .andExpect(status().isOk()).andReturn();
        var model = catalogResult.getModelAndView().getModel();
        assertThat(model.get("brands")).isEqualTo(List.of("Samsung"));
        assertThat(((Page<?>) model.get("page")).getContent().stream().map(Product.class::cast))
                .extracting(Product::getCode).containsExactlyInAnyOrder("SSD-SAM-990EVO-1TB", "SSD-SAM-990PRO-1TB");

        mvc.perform(get("/api/vector-search").param("q", "Samsung   990").param("fast", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(2))
                .andExpect(jsonPath("$.results[0].brand").value("Samsung"))
                .andExpect(jsonPath("$.results[1].brand").value("Samsung"));
        mvc.perform(get("/api/vector-search").param("q", "xz9-4200e").param("fast", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(1))
                .andExpect(jsonPath("$.results[0].code").value("SEARCH-SSD-MPN"));
        assertThat(catalog.searchSemantic("ssd-sam-990pro-1tb", null, null, null, null, null, null, null,
                "semantic", 0).page().getContent()).extracting(Product::getCode).containsExactly("SSD-SAM-990PRO-1TB");
    }

    @Test
    @Transactional
    void modelNumbersAndSingleWordsNeedEvidenceBeyondVectorSimilarity() throws Exception {
        Category gpu = products.findByCode("VGA-AMD-RX7600XT").orElseThrow().getCategory();
        createProduct("SEARCH-GPU-COMPACT", "Card đồ họa GeForce RTX3050Ti", gpu, "Hãng A",
                "GPU", new BigDecimal("4000000"), Map.of());
        createProduct("SEARCH-GPU-BASE", "Card đồ họa GeForce RTX 3050 Edition 9999", gpu, "Hãng B",
                "GPU", new BigDecimal("3500000"), Map.of());

        for (String query : List.of("RTX 9999", "ZOTAC RTX 9999 NOEXIST", "rtx3050super", "qzzpcspacenonexistent",
                "xqxqxqvzxzxq")) {
            mvc.perform(get("/products").param("q", query)).andExpect(status().isOk())
                    .andExpect(result -> assertThat(((Page<?>) result.getModelAndView().getModel().get("page")).getTotalElements())
                            .as("catalog results for %s", query).isZero());
            mvc.perform(get("/api/vector-search").param("q", query).param("fast", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalMatches").value(0));
        }

        for (String query : List.of("RTX 3050 Ti", "rtx3050ti")) {
            mvc.perform(get("/api/vector-search").param("q", query).param("fast", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalMatches").value(1))
                    .andExpect(jsonPath("$.results[0].code").value("SEARCH-GPU-COMPACT"));
        }

        mvc.perform(get("/api/vector-search").param("q", "ryzne").param("fast", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.results").isNotEmpty())
                .andExpect(jsonPath("$.results[0].name").value(org.hamcrest.Matchers.containsString("Ryzen")));
        assertThat(catalog.searchSemantic("7800X3D hay 9700X", null, null, null, null, null, null, null,
                "semantic", 0).page().getContent()).extracting(Product::getCode)
                .containsExactlyInAnyOrder("CPU-AMD-R7-7800X3D", "CPU-AMD-R7-9700X");
    }

    private void seedMultiCategoryProducts() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(status -> {
            if (products.findByCode("TEST-LAP-01").isPresent())
                return;

            Category laptopCat = findOrCreateCat("Laptop", null, 10);
            Category monitorCat = findOrCreateCat("Màn hình", null, 11);
            Category gearRoot = findOrCreateCat("Gaming Gear", null, 12);
            Category psuParent = categories.findAll().stream()
                    .filter(c -> c.getParent() == null && c.getName().contains("Nguồn"))
                    .findFirst().orElse(null);
            Category psuCat = findOrCreateCat("Nguồn máy tính", psuParent, 13);
            Category kbCat = findOrCreateCat("Bàn phím", gearRoot, 14);
            Category mouseCat = findOrCreateCat("Chuột", gearRoot, 15);
            Category padCat = findOrCreateCat("Lót chuột", gearRoot, 16);
            Category camCat = findOrCreateCat("Webcam", gearRoot, 17);

            for (Category c : List.of(laptopCat, monitorCat, psuCat, kbCat, mouseCat, padCat, camCat)) {
                CategoryAttributeDefaults.ensure(em, c);
            }
            em.flush();

            createProduct("TEST-LAP-01", "Laptop Asus Vivobook 14 X1404VA (Core 7 150U / 16GB / 512GB)", laptopCat, "Asus",
                    "Laptop · Core 7 150U · 16GB · 512GB · Win 11", new BigDecimal("22990000"),
                    Map.of("cpu", "Core 7 150U", "ram", "16GB", "storage", "512GB", "os", "Win 11 Home"));

            createProduct("TEST-MON-01", "Màn hình ASUS TUF Gaming VG259QM5A 24.5 inch 240Hz", monitorCat, "ASUS",
                    "Màn hình · 24.5 inch · Full HD · Fast IPS · 240Hz · 0.3 ms", new BigDecimal("3090000"),
                    Map.of("size", "24.5 inch", "resolution", "Full HD", "panel", "Fast IPS", "refresh_rate", "240Hz", "response_time", "0.3 ms"));

            createProduct("TEST-PSU-01", "Nguồn Corsair RM850e 850W Cybenetics Gold Full Modular", psuCat, "Corsair",
                    "Nguồn máy tính · 850W · Cybenetics Gold · Full Modular", new BigDecimal("2499000"),
                    Map.of("wattage", "850W", "efficiency", "Cybenetics Gold", "modular", "Full Modular"));

            createProduct("TEST-KB-01", "Bàn phím cơ không dây Keychron K2 Pro RGB", kbCat, "Keychron",
                    "Bàn phím · Không dây Bluetooth · Switch cơ êm", new BigDecimal("2190000"),
                    Map.of("connection", "Không dây", "switch", "Red Switch"));

            createProduct("TEST-MOU-01", "Chuột Gaming không dây ASUS ROG Strix Impact III Wireless", mouseCat, "Asus",
                    "Chuột · Không dây · Gaming", new BigDecimal("799000"),
                    Map.of("connection", "Không dây", "dpi", "36000 DPI"));

            createProduct("TEST-PAD-01", "Lót chuột gaming Sony Inzone Mat-D", padCat, "Sony",
                    "Lót chuột · Vải polyester", new BigDecimal("990000"),
                    Map.of("material", "Vải polyester"));

            createProduct("TEST-CAM-01", "Webcam Logitech C505e HD", camCat, "Logitech",
                    "Webcam · HD 720p · 30fps", new BigDecimal("690000"),
                    Map.of("resolution", "HD 720p", "frame_rate", "30fps"));

            em.flush();
        });
    }

    private Category findOrCreateCat(String name, Category parent, int sortOrder) {
        return categories.findAll().stream()
                .filter(c -> c.getName().equalsIgnoreCase(name))
                .findFirst()
                .orElseGet(() -> {
                    Category c = new Category();
                    c.setName(name);
                    c.setParent(parent);
                    c.setSortOrder(sortOrder);
                    c.setActive(true);
                    return categories.saveAndFlush(c);
                });
    }

    private void createProduct(String code, String name, Category cat, String brand,
                               String summary, BigDecimal price, Map<String, String> specs) {
        Product p = new Product();
        p.setCode(code);
        p.setName(name);
        p.setCategory(cat);
        p.setBrand(brand);
        p.setConfigSummary(summary);
        p.setDescription(name + ".");
        p.setPrice(price);
        p.setPurchasePrice(price.multiply(new BigDecimal("0.85")));
        p.setStock(10);
        p.setLowStockThreshold(3);
        p.setActive(true);
        p.setImageUrl("/images/product-pc.svg");

        List<CategoryAttribute> catAttrs = em.createQuery(
                        "select a from CategoryAttribute a where a.category = :c", CategoryAttribute.class)
                .setParameter("c", cat)
                .getResultList();
        for (CategoryAttribute attr : catAttrs) {
            String val = specs.get(attr.getCode());
            if (val != null) {
                p.getAttributes().put(attr, val);
            }
        }
        em.persist(p);
    }
}
