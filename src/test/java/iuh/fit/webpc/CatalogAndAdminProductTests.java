package iuh.fit.webpc;

import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.CategoryAttribute;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.repository.CategoryRepository;
import iuh.fit.webpc.repository.ProductEmbeddingRepository;
import iuh.fit.webpc.repository.ProductRepository;
import iuh.fit.webpc.service.AdminService;
import iuh.fit.webpc.service.CatalogService;
import jakarta.persistence.EntityManager;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:catalog-admin-product-test;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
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
@DirtiesContext
class CatalogAndAdminProductTests {
    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void uploadProperties(DynamicPropertyRegistry registry) {
        registry.add("app.upload-dir", () -> tempUploadDir.toAbsolutePath().toString());
    }

    @Autowired MockMvc mvc;
    @Autowired CatalogService catalog;
    @Autowired AdminService admin;
    @Autowired ProductRepository products;
    @Autowired CategoryRepository categories;
    @Autowired ProductEmbeddingRepository embeddings;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager txManager;

    @Test
    @Transactional
    void catalogBrandOptionsFollowTheCategoryAndSearchBeforeTheBrandSelection() throws Exception {
        Category ssd = categories.findAll().stream().filter(c -> "SSD".equals(c.getName())).findFirst().orElseThrow();
        saveExtraProduct("TEST-FACET-OMEGA", "Linh kiện zankovex Omega", ssd, "Omega", new BigDecimal("1100000"), true);
        saveExtraProduct("TEST-FACET-ZETA", "Linh kiện zankovex Zeta", ssd, "Zeta", new BigDecimal("1200000"), true);
        saveExtraProduct("TEST-FACET-STOPPED", "Linh kiện zankovex ngừng bán", ssd, "Stopped", new BigDecimal("1300000"), false);
        saveExtraProduct("TEST-FACET-EXPENSIVE", "Linh kiện zankovex giá cao", ssd, "Expensive", new BigDecimal("2200000"), true);

        mvc.perform(get("/products").param("categoryId", ssd.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("brands", List.of("Expensive", "Omega", "Samsung", "Zeta")));

        var parentResult = mvc.perform(get("/products").param("categoryId", ssd.getParent().getId().toString()))
                .andExpect(status().isOk()).andReturn();
        @SuppressWarnings("unchecked")
        List<String> parentBrands = (List<String>) parentResult.getModelAndView().getModel().get("brands");
        assertThat(parentBrands).contains("Corsair", "Samsung", "Omega", "Zeta").doesNotContain("AMD", "Stopped");

        var selected = mvc.perform(get("/products").param("q", "zankovex").param("maxPrice", "2000000")
                        .param("brand", "omega"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("brands", List.of("Omega", "Zeta")))
                .andReturn();
        @SuppressWarnings("unchecked")
        Page<Product> matches = (Page<Product>) selected.getModelAndView().getModel().get("page");
        assertThat(matches.getContent()).extracting(Product::getCode).containsExactly("TEST-FACET-OMEGA");

        mvc.perform(get("/products").param("q", "zankovex").param("maxPrice", "2000000")
                        .param("brand", "Unrelated"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("brands", List.of("Omega", "Zeta")));

        mvc.perform(get("/products").param("categoryId", "999999999"))
                .andExpect(status().isOk()).andExpect(model().attribute("brands", List.of()));
    }

    @Test
    void catalogPreviewKeepsValidFiltersWhenThePriceRangeIsReversed() throws Exception {
        Category ssd = categories.findAll().stream().filter(c -> "SSD".equals(c.getName())).findFirst().orElseThrow();
        String category = ssd.getId().toString();
        var result = mvc.perform(get("/products").param("categoryId", category).param("brand", "Samsung")
                        .param("q", "Samsung 990").param("minPrice", "6000000").param("maxPrice", "3000000")
                        .param("filterPreview", "true"))
                .andExpect(status().isOk())
                .andExpect(view().name("products/catalog :: filterPanel"))
                .andExpect(model().attribute("brands", List.of("Samsung")))
                .andExpect(model().attribute("clearSearchUrl", "/products?categoryId=" + category + "&brand=Samsung"))
                .andExpect(model().attribute("clearFiltersUrl", "/products?q=Samsung+990&categoryId=" + category))
                .andReturn();
        assertThat((Page<?>) result.getModelAndView().getModel().get("page")).hasSize(2);
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("data-filter-panel", "Giá từ không được lớn hơn giá đến.")
                .doesNotContain("site-header");
    }

    @Test
    @Transactional
    void catalogSliderUsesTheUnpricedScopeAndIncludesAnOutOfRangeSelection() throws Exception {
        Category ssd = categories.findAll().stream().filter(c -> "SSD".equals(c.getName())).findFirst().orElseThrow();
        saveExtraProduct("TEST-SLIDER-LOW", "SliderProbe X170 Basic", ssd, "Ranggex", BigDecimal.valueOf(1_400_000), true);
        saveExtraProduct("TEST-SLIDER-HIGH", "SliderProbe X170 Plus", ssd, "Ranggex", BigDecimal.valueOf(5_260_000), true);
        saveExtraProduct("TEST-SLIDER-OTHER", "SliderProbe X190", ssd, "Ranggex", BigDecimal.valueOf(8_380_000), true);
        saveExtraProduct("TEST-SLIDER-BRAND", "SliderProbe X170 Elite", ssd, "Other", BigDecimal.valueOf(15_000_000), true);
        saveExtraProduct("TEST-SLIDER-HIDDEN", "SliderProbe X170 Hidden", ssd, "Ranggex", BigDecimal.valueOf(70_000_000), false);
        String categoryId = ssd.getId().toString();

        mvc.perform(get("/products").param("categoryId", categoryId).param("brand", "ranggex")
                        .param("maxPrice", "2000000"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("priceSliderMin", BigDecimal.ZERO))
                .andExpect(model().attribute("priceSliderMax", BigDecimal.valueOf(8_400_000)));

        var matching = mvc.perform(get("/products").param("categoryId", categoryId).param("brand", "ranggex")
                        .param("q", "SliderProbe X170").param("maxPrice", "2000000"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("priceSliderMax", BigDecimal.valueOf(5_300_000)))
                .andReturn();
        assertThat((Page<?>) matching.getModelAndView().getModel().get("page")).hasSize(1);

        mvc.perform(get("/products").param("categoryId", categoryId).param("brand", "ranggex")
                        .param("q", "SliderProbe X170").param("minPrice", "11300000"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("priceSliderMax", BigDecimal.valueOf(12_000_000)));
    }

    @Test
    @Transactional
    void powerSupplyFacetsUseVisibleProductsAndKeepAlternativesToEachSelection() {
        Category psu = categories.findAll().stream().filter(CatalogService::isPowerSupplyCategory)
                .findFirst().orElseThrow();
        List<CategoryAttribute> specs = admin.attributesByCategory().get(psu.getId());
        CategoryAttribute watts = specs.stream().filter(a -> "wattage".equals(a.getCode())).findFirst().orElseThrow();
        CategoryAttribute certificate = specs.stream().filter(a -> "efficiency".equals(a.getCode())).findFirst().orElseThrow();
        BigDecimal fixturePrice = BigDecimal.valueOf(987);
        saveExtraProduct("TEST-PSU-ALPHA-GOLD", "Nguồn zestora Alpha High", psu, "Alpha", fixturePrice, true)
                .getAttributes().putAll(Map.of(watts, "1.000 W", certificate, "80 PLUS Gold"));
        saveExtraProduct("TEST-PSU-ALPHA-LOW", "Nguồn zestora Alpha Low", psu, "Alpha", fixturePrice, true)
                .getAttributes().putAll(Map.of(watts, "850 W", certificate, "80 PLUS Gold"));
        saveExtraProduct("TEST-PSU-ALPHA-BRONZE", "Nguồn zestora Alpha Bronze", psu, "Alpha", fixturePrice, true)
                .getAttributes().putAll(Map.of(watts, "1000W", certificate, "80 PLUS Bronze"));
        saveExtraProduct("TEST-PSU-BETA-GOLD", "Nguồn zestora Beta High", psu, "Beta", fixturePrice, true)
                .getAttributes().putAll(Map.of(watts, "1000W", certificate, "80 PLUS Gold"));
        saveExtraProduct("TEST-PSU-HIDDEN", "Nguồn zestora ngừng bán", psu, "Alpha", fixturePrice, false)
                .getAttributes().putAll(Map.of(watts, "950 W", certificate, "80 PLUS Gold"));
        em.flush();

        for (String query : new String[] {null, "zestora"}) {
            var selected = catalog.browse(query, psu.getId(), "alpha", fixturePrice, fixturePrice,
                    null, null, null, "1000 W", "80 plus gold", "newest", 0);
            assertThat(selected.page().getContent()).extracting(Product::getCode)
                    .containsExactly("TEST-PSU-ALPHA-GOLD");
            assertThat(selected.brandOptions()).containsExactly("Alpha", "Beta");
            assertThat(selected.wattageOptions()).containsExactly("850 W", "1.000 W");
            assertThat(selected.efficiencyOptions()).containsExactly("80 PLUS Bronze", "80 PLUS Gold");
        }

        var parent = catalog.browse(null, psu.getParent().getId(), null, fixturePrice, fixturePrice,
                null, null, null, "1000 W", "80 PLUS Bronze", "newest", 0);
        assertThat(parent.page().getTotalElements()).isEqualTo(4L);
        assertThat(parent.wattageOptions()).isEmpty();
        assertThat(parent.efficiencyOptions()).isEmpty();
    }

    @Test
    void storefrontSearchFilterSortPaginationAndDetailWorkEndToEnd() throws Exception {
        // 1. Home page renders featured products
        String homeHtml = mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(homeHtml).contains("Lựa chọn cho góc máy của bạn", "AMD Ryzen");

        // 2. Parent category filter includes child categories; leaf category filter scopes to leaf
        Category parentCore = categories.findAll().stream()
                .filter(c -> c.getParent() == null && c.getName().equals("Main, CPU, VGA"))
                .findFirst().orElseThrow();
        Category leafCpu = categories.findAll().stream()
                .filter(c -> c.getName().equals("CPU"))
                .findFirst().orElseThrow();

        Page<Product> coreProducts = catalog.search(null, parentCore.getId(), null, null, null, null, null, null, "newest", 0);
        Page<Product> cpuProducts = catalog.search(null, leafCpu.getId(), null, null, null, null, null, null, "newest", 0);
        assertThat(coreProducts.getTotalElements()).isGreaterThan(cpuProducts.getTotalElements());
        assertThat(cpuProducts.getContent()).allSatisfy(p -> assertThat(p.getCategory().getId()).isEqualTo(leafCpu.getId()));

        // 3. Case-insensitive brand deduplication & filtering ("ASUS" vs "Asus")
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(status -> {
            saveExtraProduct("TEST-ASUS-UPPER", "VGA ASUS Test", leafCpu, "ASUS", new BigDecimal("6000000.00"), true);
            saveExtraProduct("TEST-ASUS-MIXED", "VGA Asus Test", leafCpu, "Asus", new BigDecimal("7000000.00"), true);
            saveExtraProduct("TEST-INACTIVE-01", "Sản phẩm ngừng kinh doanh", leafCpu, "AMD", new BigDecimal("1000000.00"), false);
        });

        assertThat(catalog.brands().stream().filter(b -> b.equalsIgnoreCase("asus")).count()).isEqualTo(1);
        MvcResult brandResult = mvc.perform(get("/products").param("brand", "asus"))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        Page<Product> brandPage = (Page<Product>) brandResult.getModelAndView().getModel().get("page");
        assertThat(brandPage.getContent()).extracting(Product::getCode)
                .containsExactlyInAnyOrder("TEST-ASUS-UPPER", "TEST-ASUS-MIXED");

        // 4. Price range filter & invalid price guards
        Page<Product> priceFiltered = catalog.search(null, null, null, new BigDecimal("3000000"), new BigDecimal("6000000"), null, null, null, "priceAsc", 0);
        assertThat(priceFiltered.getContent()).isNotEmpty()
                .allSatisfy(p -> assertThat(p.getPrice()).isBetween(new BigDecimal("3000000"), new BigDecimal("6000000")));

        mvc.perform(get("/products").param("minPrice", "-100"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("priceError", "Giá lọc không được âm."))
                .andExpect(model().attributeDoesNotExist("error"));
        mvc.perform(get("/products").param("minPrice", "10000000").param("maxPrice", "5000000"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("priceError", "Giá từ không được lớn hơn giá đến."))
                .andExpect(model().attributeDoesNotExist("error"));

        // 5. Sorting (priceAsc, priceDesc, name)
        List<Product> asc = catalog.search(null, null, null, null, null, null, null, null, "priceAsc", 0).getContent();
        assertThat(asc).isSortedAccordingTo(Comparator.comparing(Product::getPrice));
        List<Product> desc = catalog.search(null, null, null, null, null, null, null, null, "priceDesc", 0).getContent();
        assertThat(desc).isSortedAccordingTo(Comparator.comparing(Product::getPrice).reversed());
        List<Product> byName = catalog.search(null, null, null, null, null, null, null, null, "name", 0).getContent();
        assertThat(byName).isSortedAccordingTo(Comparator.comparing(Product::getName, String.CASE_INSENSITIVE_ORDER));

        // 6. Out-of-range page clamping (both standard and semantic paths)
        MvcResult clampedMvc = mvc.perform(get("/products").param("page", "99"))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        Page<Product> clampedPage = (Page<Product>) clampedMvc.getModelAndView().getModel().get("page");
        assertThat(clampedPage.getNumber()).isEqualTo(clampedPage.getTotalPages() - 1);
        assertThat(clampedPage.getContent()).isNotEmpty();

        var clampedSemantic = catalog.searchSemantic("chip amd", null, null, null, null, null, null, null, "semantic", 99);
        assertThat(clampedSemantic.page().getNumber()).isEqualTo(clampedSemantic.page().getTotalPages() - 1);
        assertThat(clampedSemantic.page().getContent()).isNotEmpty();

        // 7. Product detail (active -> 200 with breadcrumbs/related; inactive or missing -> 404)
        Product r5 = products.findByCode("CPU-AMD-R5-7600X").orElseThrow();
        String detailHtml = mvc.perform(get("/products/" + r5.getId()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("product", "categoryTrail", "relatedProducts"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(detailHtml).contains(r5.getName(), "Trang chủ", "CPU", "AMD");

        Product inactive = products.findByCode("TEST-INACTIVE-01").orElseThrow();
        mvc.perform(get("/products/" + inactive.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/products/999999")).andExpect(status().isNotFound());
    }

    @Test
    void adminCanCreateEditUploadImageAndDeleteProductWithRoundPrices() throws Exception {
        MockHttpSession adminSession = loginAsAdmin();
        Category ssdCat = categories.findAll().stream()
                .filter(c -> c.getName().equals("SSD"))
                .findFirst().orElseThrow();
        CategoryAttribute capacityAttr = admin.attributesByCategory().get(ssdCat.getId()).stream()
                .filter(a -> a.getCode().equals("capacity"))
                .findFirst().orElseThrow();

        // 1. Create product with round price (5490000) & valid PNG upload
        byte[] pngBytes = createImageBytes("png", Color.BLUE);
        MockMultipartFile pngUpload = new MockMultipartFile("imageUpload", "ssd.png", "image/png", pngBytes);

        mvc.perform(multipart("/admin/products/save").file(pngUpload).with(csrf()).session(adminSession)
                        .param("code", "ADMIN-SSD-ROUND")
                        .param("name", "SSD Test Giá Chẵn 2TB")
                        .param("categoryId", ssdCat.getId().toString())
                        .param("brand", "Samsung")
                        .param("configSummary", "SSD · 2TB · NVMe")
                        .param("price", "5490000")
                        .param("description", "SSD kiểm thử lưu giá chẵn và upload ảnh")
                        .param("active", "true")
                        .param("lowStockThreshold", "5")
                        .param("attributes[" + capacityAttr.getId() + "]", "2TB"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products"));

        Product created = products.findByCode("ADMIN-SSD-ROUND").orElseThrow();
        assertThat(created.getPrice()).isEqualByComparingTo("5490000.00");
        assertThat(created.getImageUrl()).startsWith("/uploads/").endsWith(".png");
        String uploadedFilename = created.getImageUrl().substring("/uploads/".length());
        assertThat(Files.isRegularFile(tempUploadDir.resolve(uploadedFilename))).isTrue();
        assertThat(embeddings.findById(created.getId())).isPresent();

        // 2. Edit product with round price (5000000), updated spec, and JPEG upload
        String oldHash = embeddings.findById(created.getId()).orElseThrow().getContentHash();
        byte[] jpgBytes = createImageBytes("jpg", Color.GREEN);
        MockMultipartFile jpgUpload = new MockMultipartFile("imageUpload", "ssd.jpg", "image/jpeg", jpgBytes);

        mvc.perform(multipart("/admin/products/save").file(jpgUpload).with(csrf()).session(adminSession)
                        .param("id", created.getId().toString())
                        .param("code", "ADMIN-SSD-ROUND")
                        .param("name", "SSD Test Giá Chẵn 4TB Đã Sửa")
                        .param("categoryId", ssdCat.getId().toString())
                        .param("brand", "Samsung")
                        .param("configSummary", "SSD · 4TB · NVMe PCIe 5.0")
                        .param("price", "5000000")
                        .param("description", "Mô tả mới sau khi cập nhật")
                        .param("active", "true")
                        .param("lowStockThreshold", "10")
                        .param("imageUrl", created.getImageUrl())
                        .param("attributes[" + capacityAttr.getId() + "]", "4TB"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/products"));

        Product updated = products.findById(created.getId()).orElseThrow();
        assertThat(updated.getName()).isEqualTo("SSD Test Giá Chẵn 4TB Đã Sửa");
        assertThat(updated.getPrice()).isEqualByComparingTo("5000000.00");
        assertThat(updated.getImageUrl()).startsWith("/uploads/").isNotEqualTo(created.getImageUrl());
        assertThat(updated.getSpecs().stream().filter(e -> e.getKey().getCode().equals("capacity"))
                .map(e -> e.getValue()).findFirst()).contains("4TB");
        assertThat(embeddings.findById(updated.getId()).orElseThrow().getContentHash()).isNotEqualTo(oldHash);

        // 3. Reject corrupt PNG bytes & unsupported MIME type without overwriting image
        String validImageBeforeReject = updated.getImageUrl();
        MockMultipartFile fakePng = new MockMultipartFile("imageUpload", "fake.png", "image/png", "not-an-image".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/admin/products/save").file(fakePng).with(csrf()).session(adminSession)
                        .param("id", updated.getId().toString())
                        .param("code", "ADMIN-SSD-ROUND")
                        .param("name", updated.getName())
                        .param("categoryId", ssdCat.getId().toString())
                        .param("price", "1234500")
                        .param("active", "true")
                        .param("lowStockThreshold", "5")
                        .param("imageUrl", validImageBeforeReject))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("error"));
        assertThat(products.findById(updated.getId()).orElseThrow().getImageUrl()).isEqualTo(validImageBeforeReject);

        MockMultipartFile pdfFile = new MockMultipartFile("imageUpload", "doc.pdf", "application/pdf", "%PDF-1.4".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/admin/products/save").file(pdfFile).with(csrf()).session(adminSession)
                        .param("id", updated.getId().toString())
                        .param("code", "ADMIN-SSD-ROUND")
                        .param("name", updated.getName())
                        .param("categoryId", ssdCat.getId().toString())
                        .param("price", "1234500")
                        .param("active", "true")
                        .param("lowStockThreshold", "5")
                        .param("imageUrl", validImageBeforeReject))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("error"));

        // 3b. Several gallery pictures arrive in one multipart request; a ticked one is dropped, the cover stays
        MockMultipartFile first = new MockMultipartFile("galleryUploads", "a.png", "image/png", createImageBytes("png", Color.RED));
        MockMultipartFile second = new MockMultipartFile("galleryUploads", "b.jpg", "image/jpeg", createImageBytes("jpg", Color.ORANGE));
        mvc.perform(multipart("/admin/products/save").file(first).file(second).with(csrf()).session(adminSession)
                        .param("id", updated.getId().toString())
                        .param("code", "ADMIN-SSD-ROUND")
                        .param("name", updated.getName())
                        .param("categoryId", ssdCat.getId().toString())
                        .param("price", "5000000")
                        .param("active", "true")
                        .param("lowStockThreshold", "5"))
                .andExpect(status().is3xxRedirection());
        TransactionTemplate readTx = new TransactionTemplate(txManager);
        List<String> gallery = readTx.execute(status -> List.copyOf(products.findById(updated.getId()).orElseThrow().getImages()));
        assertThat(gallery).hasSize(2).allSatisfy(url -> {
            assertThat(url).startsWith("/uploads/");
            assertThat(Files.isRegularFile(tempUploadDir.resolve(url.substring("/uploads/".length())))).isTrue();
        });
        mvc.perform(multipart("/admin/products/save").with(csrf()).session(adminSession)
                        .param("id", updated.getId().toString())
                        .param("code", "ADMIN-SSD-ROUND")
                        .param("name", updated.getName())
                        .param("categoryId", ssdCat.getId().toString())
                        .param("price", "5000000")
                        .param("active", "true")
                        .param("lowStockThreshold", "5")
                        .param("removeImages", gallery.get(0)))
                .andExpect(status().is3xxRedirection());
        List<String> remaining = readTx.execute(status -> List.copyOf(products.findById(updated.getId()).orElseThrow().getImages()));
        assertThat(remaining).containsExactly(gallery.get(1));
        assertThat(products.findById(updated.getId()).orElseThrow().getImageUrl()).isEqualTo(validImageBeforeReject);

        // 4. Delete unused product succeeds & deletes embedding; product with history cannot be deleted
        mvc.perform(post("/admin/products/" + updated.getId() + "/delete").with(csrf()).session(adminSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("success"));
        assertThat(products.findById(updated.getId())).isEmpty();
        assertThat(embeddings.findById(updated.getId())).isEmpty();

        Product usedProduct = products.findByCode("CPU-AMD-R5-7600X").orElseThrow();
        mvc.perform(post("/admin/products/" + usedProduct.getId() + "/delete").with(csrf()).session(adminSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("error"));
        assertThat(products.findById(usedProduct.getId())).isPresent();
    }

    private MockHttpSession loginAsAdmin() throws Exception {
        MvcResult result = mvc.perform(post("/login").with(csrf())
                        .param("username", "admin")
                        .param("password", "Admin@123456"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private Product saveExtraProduct(String code, String name, Category cat, String brand, BigDecimal price, boolean active) {
        Product p = new Product();
        p.setCode(code);
        p.setName(name);
        p.setCategory(cat);
        p.setBrand(brand);
        p.setConfigSummary(cat.getName() + " · " + brand);
        p.setDescription(name);
        p.setPrice(price);
        p.setPurchasePrice(price.multiply(new BigDecimal("0.80")));
        p.setStock(5);
        p.setLowStockThreshold(2);
        p.setActive(active);
        p.setImageUrl("/images/product-pc.svg");
        return products.saveAndFlush(p);
    }

    private static byte[] createImageBytes(String format, Color color) throws Exception {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 16, 16);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }
}

