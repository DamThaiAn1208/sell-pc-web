package iuh.fit.webpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.CategoryAttribute;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.service.CompareService.Comparison;
import iuh.fit.webpc.service.CompareService.SpecRow;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:pcspace_compare;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ProductCompareTests {
    @Autowired EntityManager em;
    @Autowired MockMvc mvc;

    @Test
    void keepsShareUrlOrderAndShowsKnownDifferencesOnly() throws Exception {
        Category ssd = category("SSD", null);
        CategoryAttribute capacity = field(ssd, "capacity", "Dung lượng", 1);
        CategoryAttribute read = field(ssd, "read_speed", "Tốc độ đọc", 2);
        CategoryAttribute write = field(ssd, "write_speed", "Tốc độ ghi", 3);
        Product a = product(ssd, "A", true, 2);
        Product b = product(ssd, "B", true, 0);
        a.getAttributes().putAll(Map.of(capacity, "1 TB", read, "5.000 MB/s"));
        b.getAttributes().putAll(Map.of(capacity, "1TB", read, "7.450 MB/s", write, "6.900 MB/s"));

        Comparison comparison = compare(b.getId() + "," + a.getId() + "," + b.getId());

        assertThat(comparison.products()).extracting(Product::getId).containsExactly(b.getId(), a.getId());
        assertThat(comparison.products()).extracting(Product::getStock).containsExactly(0, 2);
        assertThat(comparison.rows()).extracting(SpecRow::label).containsExactly("Dung lượng", "Tốc độ đọc", "Tốc độ ghi");
        Map<String, SpecRow> rows = comparison.rows().stream().collect(Collectors.toMap(SpecRow::label, row -> row));
        assertThat(rows.get("Dung lượng").different()).isFalse();
        assertThat(rows.get("Tốc độ đọc").different()).isTrue();
        assertThat(rows.get("Tốc độ ghi").different()).isFalse();
        assertThat(rows.get("Tốc độ ghi").values()).containsExactly("6.900 MB/s", null);
        assertThat(rows.get("Dung lượng").badges()).containsExactly(List.of(), List.of());
        assertThat(rows.get("Tốc độ đọc").badges()).containsExactly(List.of("Đọc nhanh hơn"), List.of());
        assertThat(rows.get("Tốc độ ghi").badges()).containsExactly(List.of(), List.of());
        assertThat(comparison.cheapestIds()).isEmpty();
    }

    @Test
    void marksTheBetterMeasurementsOnly() throws Exception {
        Category laptop = category("Laptop", null);
        CategoryAttribute cpu = field(laptop, "cpu", "CPU", 1);
        CategoryAttribute ram = field(laptop, "ram", "RAM", 2);
        CategoryAttribute gpu = field(laptop, "gpu", "Card đồ họa", 3);
        CategoryAttribute latency = field(laptop, "latency", "Độ trễ", 4);
        CategoryAttribute warranty = field(laptop, "warranty", "Bảo hành", 5);
        Product a = product(laptop, "L1", true, 2);
        Product b = product(laptop, "L2", true, 2);
        b.setPrice(new BigDecimal("1400000"));
        a.getAttributes().putAll(Map.of(
                cpu, "Intel Core 5 205H ( 2.2 GHz - 4.8 GHz / 12MB / 8 nhân, 12 luồng )",
                ram, "1 x 16GB DDR5 5600MHz ( Hỗ trợ tối đa 64GB )",
                gpu, "NVIDIA GeForce RTX™ 3050 6GB GDDR6 Intel® Graphics",
                latency, "CL36", warranty, "Giới hạn trọn đời"));
        b.getAttributes().putAll(Map.of(
                cpu, "Intel Core Ultra 7 ( 2.0 GHz - 5.2 GHz / 12MB / 12 nhân, 14 luồng )",
                ram, "2 x 8GB DDR5 4800MHz ( Hỗ trợ tối đa 32GB )",
                gpu, "Intel® Graphics", latency, "CL30", warranty, "5 năm"));

        Comparison comparison = compare(a.getId() + "," + b.getId());
        Map<String, SpecRow> rows = comparison.rows().stream().collect(Collectors.toMap(SpecRow::code, row -> row));

        assertThat(rows.get("cpu").badges()).containsExactly(List.of(),
                List.of("Nhiều nhân hơn", "Nhiều luồng hơn", "Xung tối đa cao hơn"));
        assertThat(rows.get("ram").badges()).containsExactly(List.of("Nhanh hơn", "Nâng cấp được nhiều hơn"), List.of());
        assertThat(rows.get("gpu").badges()).containsExactly(List.of("Card đồ họa rời"), List.of());
        assertThat(rows.get("latency").badges()).containsExactly(List.of(), List.of("Độ trễ thấp hơn"));
        assertThat(rows.get("warranty").badges()).containsExactly(List.of(), List.of());
        assertThat(comparison.cheapestIds()).containsExactly(b.getId());
    }

    @Test
    void dropsUnavailableEntriesAndKeepsAValidSingleSelection() throws Exception {
        Category parent = category("Ổ lưu trữ", null);
        Category ssd = category("SSD", parent);
        Product visible = product(ssd, "VISIBLE", true, 2);
        Product inactive = product(ssd, "INACTIVE", false, 2);
        Category hiddenGroup = category("Danh mục ẩn", null);
        hiddenGroup.setActive(false);
        Product hidden = product(category("SSD ẩn", hiddenGroup), "HIDDEN", true, 2);

        Comparison comparison = compare(inactive.getId() + "," + hidden.getId() + "," + visible.getId() + ",999999999");
        assertThat(comparison.products()).extracting(Product::getId).containsExactly(visible.getId());
        assertThat(comparison.categoryId()).isEqualTo(ssd.getId());
        assertThat(comparison.unavailableCount()).isEqualTo(3);
        assertThat(compare("").products()).isEmpty();
    }

    @Test
    void rejectsMixedCategoriesAndInvalidSelections() throws Exception {
        Product ssd = product(category("SSD", null), "SSD", true, 2);
        Product cpu = product(category("CPU", null), "CPU", true, 2);

        for (String ids : List.of(ssd.getId() + "," + cpu.getId(), "1,2,3,4,5", "1,-2", "1,",
                "1,word", "9223372036854775808", "1,".repeat(200))) {
            mvc.perform(get("/products/compare").param("ids", ids))
                    .andExpect(status().isBadRequest()).andExpect(view().name("products/compare"));
        }
    }

    private Comparison compare(String ids) throws Exception {
        var result = mvc.perform(get("/products/compare").param("ids", ids))
                .andExpect(status().isOk()).andExpect(view().name("products/compare")).andReturn();
        return (Comparison) result.getModelAndView().getModel().get("comparison");
    }

    private Category category(String name, Category parent) {
        Category category = new Category();
        category.setName(name);
        category.setParent(parent);
        em.persist(category);
        return category;
    }

    private CategoryAttribute field(Category category, String code, String label, int order) {
        CategoryAttribute attribute = new CategoryAttribute();
        attribute.setCategory(category);
        attribute.setCode(code);
        attribute.setLabel(label);
        attribute.setSortOrder(order);
        em.persist(attribute);
        return attribute;
    }

    private Product product(Category category, String code, boolean active, int stock) {
        Product product = new Product();
        product.setCategory(category);
        product.setCode("COMPARE-" + code);
        product.setName("Sản phẩm " + code);
        product.setPrice(new BigDecimal("1500000"));
        product.setImageUrl("/images/product-pc.svg");
        product.setActive(active);
        product.setStock(stock);
        em.persist(product);
        return product;
    }
}
