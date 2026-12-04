package iuh.fit.webpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import iuh.fit.webpc.config.CategoryAttributeDefaults;
import iuh.fit.webpc.dto.AdminForms.ProductForm;
import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.CategoryAttribute;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.repository.ProductRepository;
import iuh.fit.webpc.service.AdminService;
import iuh.fit.webpc.service.ProductShoppingLinks;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:pcspace_links;MODE=MariaDB;DB_CLOSE_DELAY=-1",
        "app.seed-demo=true", "app.demo.admin-password=Admin@123456", "app.demo.customer-password=Customer@123456"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ProductShoppingLinksTests {
    @Autowired EntityManager em;
    @Autowired AdminService admin;
    @Autowired ProductRepository products;
    @Autowired ProductShoppingLinks links;
    @Autowired MockMvc mvc;

    @Test
    void showsOfficialLinkForAStandaloneProduct() throws Exception {
        Product cpu = product("CPU-AMD-R5-7600X");
        String url = links.manufacturerUrl(cpu);
        assertThat(url).startsWith("https://www.amd.com/").contains("7600x");
        assertThat(detail(cpu)).contains("Trang chính thức của hãng", "href=\"" + url + "\"", "rel=\"noopener noreferrer\"");
    }

    @Test
    void resolvesDefaultLinksAndFallsBackWhenExactPartIsUnavailable() throws Exception {
        Product build = build("PS-PC-01", "AMD Ryzen 5 5500");
        assertThat(links.components(build).get("cpu").manufacturerUrl()).contains("amd-ryzen-5-5500");
        assertThat(links.components(build)).doesNotContainKey("ram");

        Product cpu = new Product();
        cpu.setCategory(product("CPU-AMD-R5-7600X").getCategory());
        cpu.setCode("PS-CPU-15");
        cpu.setName("AMD Ryzen 5 5500");
        cpu.setStock(1);
        em.persist(cpu);
        em.flush();
        assertThat(links.components(build).get("cpu").productId()).isEqualTo(cpu.getId());
        String html = detail(build);
        assertThat(html).contains("href=\"/products/" + cpu.getId() + "\"").doesNotContain("data-manufacturer-link");

        cpu.setStock(0);
        assertThat(links.components(build).get("cpu").manufacturerUrl()).contains("amd-ryzen-5-5500");
        cpu.setStock(1);
        cpu.setActive(false);
        assertThat(links.components(build).get("cpu").productId()).isNull();

        build.getAttributes().replaceAll((attribute, value) -> 
                attribute.getCode().equals("cpu") ? "AMD Ryzen 5 5500GT" : value);
        assertThat(links.components(build)).doesNotContainKey("cpu");
    }

    @Test
    void savesAnExplicitComponentAndUsesItsFallback() {
        Product cpu = product("CPU-AMD-R5-7600X");
        Product build = build("TEST-NEW-BUILD", "AMD Ryzen 5 7600X");
        ProductForm form = ProductForm.from(build);
        form.getComponentProductCodes().put("cpu", cpu.getCode());
        admin.saveProduct(form, null, null, null);
        em.clear();

        build = product(build.getCode());
        assertThat(links.components(build).get("cpu").productId()).isEqualTo(cpu.getId());
        Product linkedCpu = product(cpu.getCode());
        linkedCpu.setStock(0);
        assertThat(links.components(build).get("cpu").manufacturerUrl()).contains("7600x");

        ProductForm changed = ProductForm.from(build);
        Long cpuAttribute = build.getSpecs().stream().filter(spec -> spec.getKey().getCode().equals("cpu"))
                .findFirst().orElseThrow().getKey().getId();
        changed.getAttributes().put(cpuAttribute, "AMD Ryzen 5 9600X");
        admin.saveProduct(changed, null, null, null);
        assertThat(links.components(build)).doesNotContainKey("cpu");
    }

    @Test
    void autoFillsSpecWhenPickingComponentWithBlankAttribute() {
        Category category = new Category();
        category.setName("PC Tự Điền");
        em.persist(category);
        CategoryAttributeDefaults.ensure(em, category);
        em.flush();

        Product cpu = product("CPU-AMD-R5-7600X");
        ProductForm form = new ProductForm();
        form.setName("PC Bộ Tự Điền Linh Kiện");
        form.setCategoryId(category.getId());
        form.setPrice(BigDecimal.valueOf(15_000_000));
        form.getComponentProductCodes().put("cpu", cpu.getCode());

        Product saved = admin.saveProduct(form, null, null, null);
        em.clear();

        Product reloaded = product(saved.getCode());
        ProductForm editForm = ProductForm.from(reloaded);
        assertThat(editForm.getComponentProductCodes().get("cpu")).isEqualTo(cpu.getCode());
        assertThat(reloaded.getSpecs())
                .anyMatch(spec -> "cpu".equals(spec.getKey().getCode()) && cpu.getName().equals(spec.getValue()));
    }

    @Test
    void rejectsAnInvalidManufacturerAddress() {
        ProductForm form = ProductForm.from(product("CPU-AMD-R5-7600X"));
        form.setManufacturerUrl("javascript:alert(1)");
        assertThatThrownBy(() -> admin.saveProduct(form, null, null, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("HTTPS");
    }

    @Test
    void rendersTheAdminControls() throws Exception {
        Product build = build("TEST-EDIT-BUILD", "AMD Ryzen 5 7600X");
        var session = (MockHttpSession) mvc.perform(formLogin().user("admin").password("Admin@123456"))
                .andExpect(authenticated()).andReturn().getRequest().getSession(false);
        String form = mvc.perform(get("/admin/products/{id}/edit", build.getId()).session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(form).contains("name=\"componentProductCodes[cpu]\"",
                "name=\"componentManufacturerUrls[cpu]\"", "name=\"manufacturerUrl\"");
        // Cửa sổ chọn linh kiện có sẵn danh sách sản phẩm đúng loại (CPU đang bán) để chọn thay vì gõ mã
        assertThat(form).contains("data-component-picker", "data-pick-component", "data-component=\"cpu\"",
                "data-code=\"CPU-AMD-R5-7600X\"");
    }

    private Product build(String code, String cpu) {
        Category category = new Category();
        category.setName("PC Kiểm thử");
        em.persist(category);
        CategoryAttributeDefaults.ensure(em, category);
        Product product = new Product();
        product.setCode(code);
        product.setName("PC kiểm thử liên kết");
        product.setCategory(category);
        product.setPrice(BigDecimal.valueOf(10_000_000));
        for (CategoryAttribute attribute : em.createQuery("select a from CategoryAttribute a where a.category = :category",
                CategoryAttribute.class).setParameter("category", category).getResultList()) {
            if (attribute.getCode().equals("cpu"))
                product.getAttributes().put(attribute, cpu);
            if (attribute.getCode().equals("ram"))
                product.getAttributes().put(attribute, "2 x 8GB");
        }
        em.persist(product);
        return product;
    }

    private Product product(String code) {
        return products.findByCode(code).orElseThrow();
    }

    private String detail(Product product) throws Exception {
        return mvc.perform(get("/products/{id}", product.getId())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
