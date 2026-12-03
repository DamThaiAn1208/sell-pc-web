package iuh.fit.webpc;

import static org.assertj.core.api.Assertions.assertThat;

import iuh.fit.webpc.dto.AdminForms.ProductForm;
import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.CategoryAttribute;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.repository.ProductRepository;
import iuh.fit.webpc.service.AdminService;
import iuh.fit.webpc.service.CatalogService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:product-attributes;MODE=MariaDB;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.seed-demo=true",
        "app.demo.admin-password=Admin@123456",
        "app.demo.customer-password=Customer@123456"
})
@ActiveProfiles("test")
class ProductAttributeTests {
    @Autowired AdminService admin;
    @Autowired CatalogService catalog;
    @Autowired ProductRepository products;

    private Product product(String code) {
        return products.findByCode(code).orElseThrow();
    }

    private String spec(Product product, String code) {
        return product.getSpecs().stream().filter(e -> e.getKey().getCode().equals(code))
                .map(e -> e.getValue()).findFirst().orElse(null);
    }

    @Test
    void specIconsFollowTheSpecMeaning() {
        assertThat(attribute("socket", "CPU").getIcon()).isEqualTo("chip");
        assertThat(attribute("capacity", "RAM").getIcon()).isEqualTo("memory");
        assertThat(attribute("capacity", "SSD").getIcon()).isEqualTo("ssd");
        assertThat(attribute("capacity", "HDD").getIcon()).isEqualTo("disk");
        assertThat(attribute("capacity", "Thẻ nhớ / USB").getIcon()).isEqualTo("memory-card");
        assertThat(attribute("refresh_rate", "Màn hình").getIcon()).isEqualTo("gauge");
        assertThat(attribute("size", "Lót chuột").getIcon()).isEqualTo("ruler");
        assertThat(attribute("resolution", "Webcam").getIcon()).isEqualTo("camera");
        assertThat(attribute("included_fans", "Case").getIcon()).isEqualTo("fan");
        assertThat(attribute("fan_size", "Nguồn máy tính").getIcon()).isEqualTo("fan");
        assertThat(attribute("model_number", "Case").getIcon()).isEqualTo("barcode");
        assertThat(attribute("form_factor", "Case").getIcon()).isEqualTo("board");
        assertThat(attribute("recommended_psu", "VGA").getIcon()).isEqualTo("psu");
        assertThat(attribute("outputs", "VGA").getIcon()).isEqualTo("port");
        assertThat(attribute("something_new", "SSD").getIcon()).isEqualTo("tag");
    }

    @Test
    void connectionAndCoolingIconsFollowTheActualValue() {
        CategoryAttribute connection = attribute("connection", "Bàn phím");
        assertThat(connection.iconFor("Bàn phím có dây")).isEqualTo("cable");
        assertThat(connection.iconFor("Bàn phím không dây")).isEqualTo("plug");
        assertThat(connection.iconFor("Bluetooth 5.3")).isEqualTo("bluetooth");
        assertThat(attribute("type", "Tản nhiệt").iconFor("Tản nhiệt nước AIO")).isEqualTo("radiator");
        assertThat(attribute("type", "Tản nhiệt").iconFor("Tản nhiệt khí")).isEqualTo("fan");
        assertThat(attribute("type", "Thẻ nhớ / USB").iconFor("microSDXC")).isEqualTo("memory-card");
        assertThat(attribute("type", "Thẻ nhớ / USB").iconFor("USB-C")).isEqualTo("port");
    }

    private CategoryAttribute attribute(String code, String categoryName) {
        var category = new Category();
        category.setName(categoryName);
        var attribute = new CategoryAttribute();
        attribute.setCode(code);
        attribute.setCategory(category);
        return attribute;
    }

    @Test
    void demoPartsGetTheSpecsOfTheirOwnCategory() {
        assertThat(spec(product("RAM-COR-VENG-D5-32G-5600"), "bus")).isEqualTo("5600 MT/s");
        assertThat(spec(product("RAM-COR-VENG-D5-32G-5600"), "socket")).isNull();
        assertThat(spec(product("CPU-AMD-R5-7600X"), "cores")).isEqualTo("6");
    }

    @Test
    void hardwareFiltersStillFindParts() {
        assertThat(catalog.search(null, null, null, null, null, "7600X", null, null, "newest", 0))
                .extracting(Product::getCode).containsExactly("CPU-AMD-R5-7600X");
        assertThat(catalog.search(null, null, null, null, null, null, "5600", null, "newest", 0))
                .extracting(Product::getCode).containsExactly("RAM-COR-VENG-D5-32G-5600");
        assertThat(catalog.search(null, null, null, null, null, null, null, "rx 7600", "newest", 0))
                .extracting(Product::getCode).containsExactly("VGA-AMD-RX7600XT");
    }

    @Test
    @Transactional
    void savingAProductKeepsOnlySpecsOfTheChosenCategory() {
        Product original = product("SSD-SAM-990PRO-1TB");
        String originalCapacity = spec(original, "capacity");
        int originalSpecCount = original.getSpecs().size();
        ProductForm form = ProductForm.from(original);
        Long speed = admin.attributesByCategory().get(form.getCategoryId()).stream()
                .filter(a -> a.getCode().equals("read_speed")).findFirst().orElseThrow().getId();
        form.getAttributes().put(speed, "7450 MB/s");
        Long socket = product("CPU-AMD-R5-7600X").getSpecs().stream().map(e -> e.getKey())
                .filter(a -> a.getCode().equals("socket")).findFirst().orElseThrow().getId();
        form.getAttributes().put(socket, "không thuộc loại SSD");
        admin.saveProduct(form, null, null, null);

        Product saved = product("SSD-SAM-990PRO-1TB");
        assertThat(spec(saved, "read_speed")).isEqualTo("7450 MB/s");
        assertThat(spec(saved, "capacity")).isEqualTo(originalCapacity);
        assertThat(spec(saved, "socket")).isNull();
        assertThat(saved.getSpecs()).hasSize(originalSpecCount);
    }
}
