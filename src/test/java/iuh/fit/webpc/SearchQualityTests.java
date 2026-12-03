package iuh.fit.webpc;

import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.repository.ProductRepository;
import iuh.fit.webpc.service.CatalogService;
import iuh.fit.webpc.service.VectorSearchService;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import javax.sql.DataSource;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bộ câu tìm mẫu trên danh mục thật của cửa hàng ({@code database/seed-products.sql}).
 * Gặp một câu tìm sai thì thêm vào đây trước rồi mới sửa, để lỗi cũ không quay lại.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:search-quality;MODE=MariaDB;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.seed-demo=false",
        "app.mail-mode=console",
        "app.ai.gemini.api-key=",
        "app.ai.chat.api-key="
})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SearchQualityTests {
    @Autowired CatalogService catalog;
    @Autowired VectorSearchService vectors;
    @Autowired ProductRepository products;
    @Autowired DataSource dataSource;

    /** Chạy phần danh mục của script MariaDB trên H2, bỏ phần phiếu nhập kho. */
    @BeforeAll
    void loadCatalog() throws IOException, SQLException {
        List<String> wanted = List.of("CREATE TEMPORARY TABLE", "INSERT INTO s_product", "INSERT INTO s_spec",
                "INSERT INTO s_def", "INSERT INTO categories", "INSERT INTO category_attributes",
                "INSERT INTO products", "INSERT INTO product_attributes");
        StringBuilder script = new StringBuilder();
        for (String line : Files.readAllLines(Path.of("database/seed-products.sql"))) {
            if (!line.startsWith("--")) script.append(line).append('\n');
        }
        String sql = script.toString()
                .replace(" DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci", "")
                .replace("b'1'", "TRUE");
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            for (String part : sql.split(";[ \t]*\n")) {
                String query = part.strip();
                if (wanted.stream().anyMatch(query::startsWith)) {
                    statement.execute(query);
                } else if (query.startsWith("INSERT INTO s_new")) {
                    statement.execute("INSERT INTO s_new SELECT code FROM s_product");
                }
            }
        }
        assertThat(products.count()).isGreaterThan(400);
        vectors.ensureIndexed(products.findAll());
    }

    private List<Product> search(String query) {
        return catalog.searchSemantic(query, null, null, null, null, null, null, null, "semantic", 0)
                .page().getContent();
    }

    /** Năm kết quả đầu phải thuộc đúng loại. */
    private void topAre(SoftAssertions softly, String query, String... categories) {
        List<Product> top = search(query).stream().limit(5).toList();
        softly.assertThat(top).as(query + " có kết quả").isNotEmpty();
        softly.assertThat(top).as(query)
                .allSatisfy(p -> assertThat(p.getCategory().getName()).isIn((Object[]) categories));
    }

    private void priced(SoftAssertions softly, String query, String category, long min, long max) {
        List<Product> found = search(query);
        softly.assertThat(found).as(query + " có kết quả").isNotEmpty();
        softly.assertThat(found).as(query + " đúng loại").extracting(p -> p.getCategory().getName()).containsOnly(category);
        softly.assertThat(found).as(query + " đúng giá").allSatisfy(p -> assertThat(p.getPrice())
                .isBetween(BigDecimal.valueOf(min), BigDecimal.valueOf(max)));
    }

    @Test
    void namesTheKindOfProduct() {
        SoftAssertions softly = new SoftAssertions();
        topAre(softly, "ssd", "SSD");
        topAre(softly, "card đồ họa", "VGA");
        topAre(softly, "main b760", "Mainboard");
        topAre(softly, "rtx5060", "VGA", "PC Gaming", "Laptop");
        topAre(softly, "ram pc", "RAM");
        topAre(softly, "ram 32gb ddr5", "RAM");
        topAre(softly, "ryzen", "CPU");
        topAre(softly, "màn hình 27 inch 2k", "Màn hình");
        topAre(softly, "bàn phím gõ êm", "Bàn phím");
        topAre(softly, "chuột không dây giá rẻ", "Chuột");
        softly.assertAll();
    }

    @Test
    void understandsEverydayWording() {
        SoftAssertions softly = new SoftAssertions();
        topAre(softly, "máy chơi game mượt", "PC Gaming");
        topAre(softly, "pc chơi game", "PC Gaming");
        topAre(softly, "máy tính cho sinh viên", "Laptop", "PC Gaming");
        topAre(softly, "laptop cho sinh viên", "Laptop");
        topAre(softly, "chuột cho laptop", "Chuột");
        topAre(softly, "main nào hợp với ryzen 7", "Mainboard");
        topAre(softly, "tản nhiệt cho cpu", "Tản nhiệt");
        topAre(softly, "nguồn cho rtx 5060", "Nguồn máy tính");
        softly.assertAll();
    }

    @Test
    void readsThePriceInTheQuery() {
        SoftAssertions softly = new SoftAssertions();
        priced(softly, "ssd dưới 5 triệu", "SSD", 0, 5_000_000);
        priced(softly, "card màn hình chơi game dưới 15 triệu", "VGA", 0, 15_000_000);
        priced(softly, "cpu amd tầm 5 triệu", "CPU", 3_750_000, 5_750_000);
        priced(softly, "ssd từ 2 đến 4 triệu", "SSD", 2_000_000, 4_000_000);
        priced(softly, "pc chơi game 25 triệu", "PC Gaming", 18_750_000, 28_750_000);
        priced(softly, "chuột gaming dưới 500k", "Chuột", 0, 500_000);
        softly.assertAll();
    }

    @Test
    void doesNotInventMatchesForThingsTheShopDoesNotSell() {
        SoftAssertions softly = new SoftAssertions();
        for (String query : List.of("máy in", "điện thoại iphone", "xin chào")) {
            softly.assertThat(search(query)).as(query).isEmpty();
        }
        // "gaming" vẫn khớp hàng có thật, nhưng không được coi là trùng khớp gần tuyệt đối.
        var chairs = catalog.searchSemantic("ghế gaming", null, null, null, null, null, null, null, "semantic", 0);
        softly.assertThat(chairs.matchScores().values()).as("ghế gaming").allMatch(percent -> percent < 90);
        softly.assertAll();
    }

    @Test
    void stillMatchesWhileTheCustomerIsTyping() {
        SoftAssertions softly = new SoftAssertions();
        topAre(softly, "rade", "VGA");
        topAre(softly, "b76", "Mainboard");
        softly.assertAll();
    }
}
