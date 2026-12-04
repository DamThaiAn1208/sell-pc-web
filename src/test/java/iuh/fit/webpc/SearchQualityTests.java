package iuh.fit.webpc;

import iuh.fit.webpc.config.MoneyFormatter;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.repository.ProductRepository;
import iuh.fit.webpc.service.CatalogService;
import iuh.fit.webpc.service.ChatModelClient;
import iuh.fit.webpc.service.ShopChatService;
import iuh.fit.webpc.service.VectorSearchService;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;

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
    @Autowired ShopChatService chat;
    @Autowired MoneyFormatter money;
    @MockitoBean ChatModelClient model;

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

    /** Trò chuyện lần lượt với mô hình giả, trả về phần danh sách sản phẩm gửi đi ở câu cuối. */
    private String listSentFor(String... talk) {
        AtomicReference<String> prompt = new AtomicReference<>();
        doAnswer(call -> {
            List<ChatModelClient.Message> messages = call.getArgument(0);
            prompt.set(messages.get(0).content());
            return "<traloi>Mình chưa tìm thấy.</traloi>";
        }).when(model).complete(anyList());
        List<ShopChatService.Entry> history = new ArrayList<>();
        for (String question : talk) {
            history = chat.answer(question, history);
        }
        return prompt.get().substring(prompt.get().indexOf("\nDANH SÁCH SẢN PHẨM\n"));
    }

    private List<Product> listed(String list) {
        return Pattern.compile("(?m)^\\[SP(\\d+)]").matcher(list).results()
                .map(found -> products.findById(Long.parseLong(found.group(1))).orElseThrow())
                .toList();
    }

    private void suggests(SoftAssertions softly, boolean outsidePrice, String category, long min, long max, String... talk) {
        String name = String.join(" → ", talk);
        String list = listSentFor(talk);
        softly.assertThat(list.contains("Không có món đúng tầm giá")).as(name + " ghi chú").isEqualTo(outsidePrice);
        softly.assertThat(listed(list)).as(name + " có sản phẩm").isNotEmpty()
                .allSatisfy(p -> {
                    if (category != null) assertThat(p.getCategory().getName()).isEqualTo(category);
                    assertThat(p.getPrice()).isBetween(BigDecimal.valueOf(min), BigDecimal.valueOf(max));
                });
    }

    @Test
    void chatSuggestsProductsForFollowUpBudgets() {
        SoftAssertions softly = new SoftAssertions();
        suggests(softly, false, "PC Gaming", 37_500_000, 57_500_000,
                "hello", "khoảng 100 triệu", "vậy còn bộ pc khoảng 50 tr");
        // Câu chỉ nêu giá vẫn hiểu là đang hỏi PC.
        suggests(softly, false, "PC Gaming", 16_500_000, 25_300_000, "tư vấn pc gaming", "khoảng 22 triệu");
        suggests(softly, false, "PC Gaming", 16_500_000, 25_300_000, "tư vấn pc gaming", "thế còn tầm 22 triệu thì sao");
        softly.assertAll();
    }

    @Test
    void chatOffersTheNearestProductsWhenNothingFitsTheBudget() {
        SoftAssertions softly = new SoftAssertions();
        suggests(softly, true, null, 0, 115_000_000, "hello", "khoảng 100 triệu");
        suggests(softly, true, "PC Gaming", 0, 115_000_000, "tư vấn pc gaming", "khoảng 100 triệu");
        suggests(softly, true, "PC Gaming", 0, Long.MAX_VALUE, "pc gaming dưới 5 triệu");
        suggests(softly, true, "VGA", 0, Long.MAX_VALUE, "card đồ họa trên 900 triệu");
        // Món gần ngân sách nhất đứng đầu.
        BigDecimal dearestPc = products.findAll().stream().filter(p -> p.getCategory().getName().equals("PC Gaming"))
                .map(Product::getPrice).max(BigDecimal::compareTo).orElseThrow();
        softly.assertThat(listed(listSentFor("tư vấn pc gaming", "khoảng 100 triệu")).get(0).getPrice())
                .isEqualByComparingTo(dearestPc);
        BigDecimal cheapestPc = products.findAll().stream().filter(p -> p.getCategory().getName().equals("PC Gaming"))
                .map(Product::getPrice).min(BigDecimal::compareTo).orElseThrow();
        softly.assertThat(listed(listSentFor("pc gaming dưới 5 triệu")).get(0).getPrice())
                .isEqualByComparingTo(cheapestPc);
        softly.assertAll();
    }

    @Test
    void chatAnswersWithTheCardTheCustomerNames() {
        SoftAssertions softly = new SoftAssertions();
        for (String question : List.of("ủa rtx 3060 khoảng bao nhiêu v", "rtx 3060 giá bao nhiêu", "card 3060 sao shop")) {
            // Hỏi tiếp ngay sau khi chat vừa giới thiệu một PC.
            List<Product> sent = listed(listSentFor(question, "tôi cần mua pc khoảng 50 triệu", question));
            softly.assertThat(sent).as(question).allSatisfy(p -> assertThat(p.getName()).contains("3060"));
            softly.assertThat(sent).as(question + " có card rời").filteredOn(p -> p.getCategory().getName().equals("VGA"))
                    .hasSizeGreaterThanOrEqualTo(5);
            softly.assertThat(sent.get(0).getCategory().getName()).as(question + " card đứng đầu").isEqualTo("VGA");
        }
        String missing = listSentFor("card 4060 giá bao nhiêu");
        softly.assertThat(missing).contains("không có sản phẩm mã 4060");
        softly.assertThat(listed(missing)).isNotEmpty().allSatisfy(p -> assertThat(p.getName()).doesNotContain("4060"));
        // Hỏi món đi kèm card thì không bị ép về đúng card đó.
        softly.assertThat(listed(listSentFor("nguồn cho rtx 3060"))).isNotEmpty()
                .allSatisfy(p -> assertThat(p.getCategory().getName()).isEqualTo("Nguồn máy tính"));
        softly.assertAll();
    }

    /** Số hiệu không riêng gì card màn hình: CPU có hay không đều được xử lý như nhau. */
    @Test
    void chatMatchesModelNumbersOfOtherPartsToo() {
        SoftAssertions softly = new SoftAssertions();
        String carried = listSentFor("cpu i5 14400f giá bao nhiêu");
        softly.assertThat(listed(carried)).isNotEmpty().allSatisfy(p -> assertThat(p.getName()).contains("14400"));
        String missing = listSentFor("cpu i5 13400f giá bao nhiêu");
        softly.assertThat(missing).contains("không có sản phẩm mã 13400");
        softly.assertThat(listed(missing)).isNotEmpty()
                .allSatisfy(p -> assertThat(p.getCategory().getName()).isEqualTo("CPU"));
        softly.assertAll();
    }

    /** Dung lượng, tần số, công suất đi kèm đơn vị không phải số hiệu đời hàng. */
    @Test
    void chatDoesNotTreatSpecsWithUnitsAsModelNumbers() {
        SoftAssertions softly = new SoftAssertions();
        for (String question : List.of("ssd 512gb", "màn hình 144hz", "nguồn 750w", "ram 3200mhz")) {
            softly.assertThat(listSentFor(question)).as(question).doesNotContain("không có sản phẩm mã");
        }
        softly.assertAll();
    }

    @Test
    void chatShowsShopCardsWhenModelTalksAboutOtherShops() {
        doAnswer(call -> "RTX 3060 khoảng 4-6 triệu, bạn xem trên Shopee nhé.").when(model).complete(anyList());
        List<Product> cards3060 = products.findAll().stream()
                .filter(p -> p.getCategory().getName().equals("VGA") && p.getName().contains("3060")).toList();

        ShopChatService.Entry reply = chat.answer("ủa rtx 3060 khoảng bao nhiêu v", List.of()).get(1);

        BigDecimal low = cards3060.stream().map(Product::getPrice).min(BigDecimal::compareTo).orElseThrow();
        assertThat(reply.text()).startsWith("Shop đang bán các mẫu VGA").contains(money.format(low))
                .doesNotContain("Shopee");
        assertThat(reply.products()).hasSize(4).allSatisfy(card -> assertThat(card.name()).contains("3060"));
        assertThat(chat.answer("card 4060 giá bao nhiêu", List.of()).get(1).text())
                .startsWith("Shop chưa có sản phẩm mã 4060. Bạn tham khảo các mẫu VGA");
    }

    /** Câu hỏi không phải hỏi hàng thì câu trả lời không thẻ của mô hình vẫn được giữ nguyên. */
    @Test
    void chatKeepsUntaggedAnswersToQuestionsThatAreNotAboutProducts() {
        String answer = "Dạ, mình trả lời bạn ngay.";
        doAnswer(call -> answer).when(model).complete(anyList());
        SoftAssertions softly = new SoftAssertions();
        for (String question : List.of("hello", "xin chào shop", "bảo hành bao lâu", "đổi trả thế nào",
                "giao hàng mất mấy ngày", "thanh toán chuyển khoản được không", "shop ở đâu vậy",
                "cảm ơn nhé", "đơn hàng của mình đâu", "có hỗ trợ trả góp không")) {
            softly.assertThat(chat.answer(question, List.of()).get(1).text()).as(question).isEqualTo(answer);
        }
        softly.assertAll();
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
