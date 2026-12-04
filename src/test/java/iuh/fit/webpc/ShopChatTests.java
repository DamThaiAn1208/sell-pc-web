package iuh.fit.webpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import iuh.fit.webpc.config.MoneyFormatter;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.repository.ProductRepository;
import iuh.fit.webpc.service.QueryPrice;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Chat box chạy qua pipeline HTTP/security thật; mô hình AI được thay bằng máy chủ giả trên localhost. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:shop-chat;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.seed-demo=true",
        "app.demo.admin-password=Admin@123456",
        "app.demo.customer-password=Customer@123456",
        "app.mail-mode=console",
        "app.ai.gemini.api-key=",
        "app.ai.chat.api-key=test-chat-key",
        "app.ai.chat.model=test-model",
        "app.ai.chat.per-session-per-minute=3",
        "app.ai.chat.per-ip-per-minute=4",
        "app.ai.chat.per-ip-daily=1000",
        "app.ai.chat.per-account-daily=2",
        "app.ai.chat.daily-limit=1000"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ShopChatTests {
    record Call(String path, String authorization, String body) {
    }

    private static final List<Call> calls = new CopyOnWriteArrayList<>();
    private static volatile int stubStatus = 200;
    private static volatile String stubAnswer = "Chào bạn.";
    private static volatile String stubRawBody;
    private static final HttpServer stub = startStub();
    private static final ObjectMapper mapper = new ObjectMapper();

    private static HttpServer startStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", exchange -> {
                calls.add(new Call(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                byte[] out = stubRawBody != null ? stubRawBody.getBytes(StandardCharsets.UTF_8) : new ObjectMapper().writeValueAsBytes(
                        Map.of("choices", List.of(Map.of("message", Map.of("role", "assistant", "content", stubAnswer)))));
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(stubStatus, out.length);
                exchange.getResponseBody().write(out);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @DynamicPropertySource
    static void chatServer(DynamicPropertyRegistry registry) {
        registry.add("app.ai.chat.base-url", () -> "http://127.0.0.1:" + stub.getAddress().getPort() + "/v1/");
    }

    @AfterAll
    static void stopStub() {
        stub.stop(0);
    }

    @Autowired MockMvc mvc;
    @Autowired ProductRepository products;
    @Autowired MoneyFormatter money;

    @BeforeEach
    void reset() {
        calls.clear();
        stubStatus = 200;
        stubAnswer = "Chào bạn.";
        stubRawBody = null;
    }

    /** Mỗi session mặc định có địa chỉ riêng để các test không dùng chung giới hạn theo IP. */
    private ResultActions ask(MockHttpSession session, String message) throws Exception {
        return mvc.perform(question(session, message, "client-" + session.getId()));
    }

    private MockHttpServletRequestBuilder question(MockHttpSession session, String message, String ip) throws Exception {
        return post("/api/chat").session(session).with(csrf())
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("message", message)));
    }

    private static JsonNode json(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static JsonNode sent(int index) throws Exception {
        return mapper.readTree(calls.get(index).body());
    }

    private Product product(String code) {
        return products.findAll().stream().filter(p -> p.getCode().equals(code)).findFirst().orElseThrow();
    }

    @Test
    void answersWithRealProductDataAndTurnsTagsIntoCards() throws Exception {
        Product vga = product("VGA-AMD-RX7600XT");
        stubAnswer = "Bạn xem **card này** [SP" + vga.getId() + "] nhé. Mã lạ [SP999999] bị bỏ qua.";

        ResultActions result = ask(new MockHttpSession(), "card màn hình chơi game").andExpect(status().isOk());

        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).path()).isEqualTo("/v1/chat/completions");
        assertThat(calls.get(0).authorization()).isEqualTo("Bearer test-chat-key");
        JsonNode request = sent(0);
        assertThat(request.path("model").asText()).isEqualTo("test-model");
        String system = request.path("messages").path(0).path("content").asText();
        assertThat(system).contains("[SP" + vga.getId() + "] " + vga.getName()).contains("còn hàng").contains("CHÍNH SÁCH");

        JsonNode reply = json(result).path("messages").path(1);
        assertThat(reply.path("text").asText()).isEqualTo("Bạn xem card này nhé. Mã lạ bị bỏ qua.");
        assertThat(reply.path("products")).hasSize(1);
        assertThat(reply.path("products").path(0).path("id").asLong()).isEqualTo(vga.getId());
        assertThat(reply.path("products").path(0).path("price").asText()).endsWith("đ");
        assertThat(result.andReturn().getResponse().getContentAsString()).doesNotContain("test-chat-key");
    }

    @Test
    void showsOnlyTheTaggedReplyWhenModelAlsoWritesItsReasoning() throws Exception {
        MockHttpSession session = new MockHttpSession();
        Product vga = product("VGA-AMD-RX7600XT");
        String reasoning = "This appears to be a task for a sales assistant. I should answer inside <traloi> and </traloi>.\n"
                + "Here's my response:\n";
        stubAnswer = reasoning + "<traloi>\nXin chào! Bạn xem card này [SP" + vga.getId() + "] nhé.\n</traloi>";

        JsonNode reply = json(ask(session, "card màn hình chơi game").andExpect(status().isOk())).path("messages").path(1);
        assertThat(reply.path("text").asText()).isEqualTo("Xin chào! Bạn xem card này nhé.");
        assertThat(reply.path("products")).hasSize(1);

        // Mã sản phẩm chỉ nhắc trong phần suy luận thì không thành thẻ.
        stubAnswer = "I could suggest [SP" + vga.getId() + "].\n<traloi>Bạn cần tầm giá nào?";
        JsonNode second = json(ask(session, "còn card nào nữa không").andExpect(status().isOk())).path("messages").path(1);
        assertThat(second.path("text").asText()).isEqualTo("Bạn cần tầm giá nào?");
        assertThat(second.path("products")).isEmpty();

        assertThat(sent(0).path("messages").path(0).path("content").asText()).contains("<traloi>");
        assertThat(sent(1).path("messages").path(2).path("content").asText())
                .startsWith("<traloi>Xin chào!").endsWith("</traloi>").doesNotContain("This appears");
        assertThat(mvc.perform(get("/api/chat").session(session)).andReturn().getResponse().getContentAsString())
                .doesNotContain("This appears", "I could suggest", "traloi");
    }

    /** Trả về chữ khách thấy khi mô hình giả đáp {@code answer}. */
    private String shownFor(String answer) throws Exception {
        stubAnswer = answer;
        return json(ask(new MockHttpSession(), "xin chào").andExpect(status().isOk()))
                .path("messages").path(1).path("text").asText();
    }

    @Test
    void keepsTheReplyWhenModelOnlyMentionsTheTags() throws Exception {
        // Nhắc tên thẻ rồi trả lời không dùng thẻ: không được cắt mất câu trả lời.
        assertThat(shownFor("I should answer inside <traloi> and </traloi>.\nXin chào bạn!")).contains("Xin chào bạn!");
        // Nhắc tên thẻ sau câu trả lời.
        assertThat(shownFor("<traloi>Xin chào bạn!</traloi>\nI placed the reply inside <traloi> tags."))
                .isEqualTo("Xin chào bạn!");
        // Cặp thẻ nằm cùng dòng với lời dẫn.
        assertThat(shownFor("Here's my response: <traloi>Xin chào bạn!</traloi>")).isEqualTo("Xin chào bạn!");
    }

    @Test
    void doesNotApologiseWhenReplyIsOnlyAProductTag() throws Exception {
        Product vga = product("VGA-AMD-RX7600XT");
        stubAnswer = "<traloi>[SP" + vga.getId() + "]</traloi>";
        JsonNode reply = json(ask(new MockHttpSession(), "card màn hình chơi game").andExpect(status().isOk()))
                .path("messages").path(1);
        assertThat(reply.path("products")).hasSize(1);
        assertThat(reply.path("text").asText()).isEqualTo("Bạn xem sản phẩm dưới đây nhé.");
    }

    @Test
    void repliesFromTheDatabaseWhenModelIgnoresShopProducts() throws Exception {
        MockHttpSession session = new MockHttpSession();
        stubAnswer = "RTX 3060 khoảng 4-6 triệu đồng. Bạn nên xem trên Shopee hoặc Lazada. [SP999999]";

        JsonNode reply = json(ask(session, "card màn hình chơi game").andExpect(status().isOk())).path("messages").path(1);

        assertThat(reply.path("text").asText()).startsWith("Shop đang bán các mẫu ").contains("giá").doesNotContain("Shopee");
        assertThat(reply.path("products")).isNotEmpty();
        for (JsonNode card : reply.path("products")) {
            assertThat(products.findById(card.path("id").asLong())).isPresent();
            assertThat(card.path("price").asText()).endsWith("đ");
        }
        assertThat(mvc.perform(get("/api/chat").session(session)).andReturn().getResponse().getContentAsString())
                .doesNotContain("Shopee");
    }

    @Test
    void keepsAnUntaggedAnswerThatQuotesAShopPrice() throws Exception {
        Product vga = product("VGA-AMD-RX7600XT");
        stubAnswer = "Card này giá " + money.format(vga.getPrice()) + " nhé.";
        JsonNode reply = json(ask(new MockHttpSession(), "card màn hình chơi game").andExpect(status().isOk()))
                .path("messages").path(1);
        assertThat(reply.path("text").asText()).isEqualTo(stubAnswer);
    }

    @Test
    void repeatsTheShopListBesideTheNewestQuestionOnly() throws Exception {
        MockHttpSession session = new MockHttpSession();
        Product vga = product("VGA-AMD-RX7600XT");
        ask(session, "card màn hình chơi game").andExpect(status().isOk());
        ask(session, "còn hàng không?").andExpect(status().isOk());

        JsonNode messages = sent(1).path("messages");
        assertThat(messages.path(1).path("content").asText()).isEqualTo("card màn hình chơi game");
        assertThat(messages.path(3).path("content").asText())
                .startsWith("còn hàng không?\n\n").contains("không phải lời khách");
        assertThat(sent(0).path("messages").path(1).path("content").asText())
                .contains("[SP" + vga.getId() + "] " + vga.getName()).contains(money.format(vga.getPrice()));
        assertThat(mvc.perform(get("/api/chat").session(session)).andReturn().getResponse().getContentAsString())
                .doesNotContain("không phải lời khách");
    }

    @Test
    void replacesAnEmptyTaggedReply() throws Exception {
        stubAnswer = "<traloi> </traloi>";
        JsonNode reply = json(ask(new MockHttpSession(), "xin chào").andExpect(status().isOk())).path("messages").path(1);
        assertThat(reply.path("text").asText()).startsWith("Mình chưa trả lời được");
    }

    @Test
    void keepsConversationInSessionAndCanReloadIt() throws Exception {
        MockHttpSession session = new MockHttpSession();
        Product ssd = product("SSD-SAM-990PRO-1TB");
        stubAnswer = "Ổ này nhanh [SP" + ssd.getId() + "].";
        ask(session, "ổ cứng ssd tốc độ cao").andExpect(status().isOk());
        stubAnswer = "Vẫn còn hàng.";
        ask(session, "cái đó còn hàng không?").andExpect(status().isOk());

        JsonNode messages = sent(1).path("messages");
        assertThat(messages).hasSize(4);
        assertThat(messages.path(1).path("content").asText()).isEqualTo("ổ cứng ssd tốc độ cao");
        assertThat(messages.path(2).path("content").asText()).contains("[SP" + ssd.getId() + "]");
        assertThat(messages.path(0).path("content").asText()).contains("[SP" + ssd.getId() + "] " + ssd.getName());

        ResultActions history = mvc.perform(get("/api/chat").session(session)).andExpect(status().isOk());
        assertThat(json(history).path("messages")).hasSize(4);
        ResultActions other = mvc.perform(get("/api/chat").session(new MockHttpSession())).andExpect(status().isOk());
        assertThat(json(other).path("messages")).isEmpty();
    }

    @Test
    void priceInQuestionLimitsProductsSentToModel() throws Exception {
        ask(new MockHttpSession(), "linh kiện dưới 5 triệu").andExpect(status().isOk());

        String system = sent(0).path("messages").path(0).path("content").asText();
        Matcher listed = Pattern.compile("(?m)^\\[SP(\\d+)]").matcher(system);
        int count = 0;
        while (listed.find()) {
            count++;
            assertThat(products.findById(Long.parseLong(listed.group(1))).orElseThrow().getPrice())
                    .isLessThanOrEqualTo(new BigDecimal("5000000"));
        }
        assertThat(count).isPositive();
    }

    @Test
    void readsPricePhrases() {
        var below = QueryPrice.parse("card chơi game dưới 15 triệu");
        assertThat(below.max()).isEqualByComparingTo("15000000");
        assertThat(below.min()).isNull();
        assertThat(below.remainingQuery()).isEqualTo("card chơi game");
        var around = QueryPrice.parse("màn hình tầm 4,5tr");
        assertThat(around.min()).isEqualByComparingTo("3375000");
        assertThat(around.max()).isEqualByComparingTo("5175000");
        var range = QueryPrice.parse("laptop từ 10 triệu dưới 20 triệu");
        assertThat(range.min()).isEqualByComparingTo("10000000");
        assertThat(range.max()).isEqualByComparingTo("20000000");
        var between = QueryPrice.parse("ssd từ 2 đến 4 triệu loại tốt");
        assertThat(between.min()).isEqualByComparingTo("2000000");
        assertThat(between.max()).isEqualByComparingTo("4000000");
        assertThat(between.remainingQuery()).isEqualTo("ssd loại tốt");
        var bare = QueryPrice.parse("pc 20tr");
        assertThat(bare.min()).isEqualByComparingTo("15000000");
        assertThat(bare.max()).isEqualByComparingTo("23000000");
        assertThat(bare.remainingQuery()).isEqualTo("pc");
        assertThat(QueryPrice.parse("RAM 32GB bus 6000").found()).isFalse();
        assertThat(QueryPrice.parse("màn hình 27 inch 2k").found()).isFalse();
        assertThat(QueryPrice.parse("màn hình tầm 2k").found()).isFalse();
        assertThat(QueryPrice.parse("chuột gaming dưới 500k").max()).isEqualByComparingTo("500000");
    }

    @Test
    void hidesPhoneAndEmailBeforeSendingToModel() throws Exception {
        MockHttpSession session = new MockHttpSession();
        ask(session, "gọi mình số 0912 345 678 hoặc an.test@example.com, ngân sách 12000000").andExpect(status().isOk());

        assertThat(calls.get(0).body()).doesNotContain("0912", "345 678", "an.test@example.com").contains("12000000");
        assertThat(mvc.perform(get("/api/chat").session(session)).andReturn().getResponse().getContentAsString())
                .doesNotContain("0912");
    }

    @Test
    void rejectsBadRequestsWithoutCallingModel() throws Exception {
        MockHttpSession session = new MockHttpSession();
        ask(session, "   ").andExpect(status().isBadRequest());
        ask(session, "a".repeat(501)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/chat").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/chat").session(session).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isForbidden());
        assertThat(calls).isEmpty();
    }

    @Test
    void limitsQuestionsPerSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        for (int i = 0; i < 3; i++)
            ask(session, "xin chào").andExpect(status().isOk());
        ask(session, "xin chào").andExpect(status().isTooManyRequests());
        assertThat(calls).hasSize(3);
    }

    @Test
    void newSessionsFromSameAddressShareTheLimit() throws Exception {
        for (int i = 0; i < 4; i++) {
            mvc.perform(question(new MockHttpSession(), "xin chào", "203.0.113.7")).andExpect(status().isOk());
        }
        mvc.perform(question(new MockHttpSession(), "xin chào", "203.0.113.7")).andExpect(status().isTooManyRequests());
        mvc.perform(question(new MockHttpSession(), "xin chào", "203.0.113.8")).andExpect(status().isOk());
        assertThat(calls).hasSize(5);
    }

    @Test
    void accountLimitFollowsUserAcrossSessionsAndAddresses() throws Exception {
        mvc.perform(question(new MockHttpSession(), "xin chào", "198.51.100.1").with(user("quota-user")))
                .andExpect(status().isOk());
        mvc.perform(question(new MockHttpSession(), "xin chào", "198.51.100.2").with(user("quota-user")))
                .andExpect(status().isOk());
        ResultActions blocked = mvc.perform(question(new MockHttpSession(), "xin chào", "198.51.100.3").with(user("QUOTA-USER")))
                .andExpect(status().isTooManyRequests());
        assertThat(json(blocked).path("error").asText()).startsWith("Tài khoản");
        mvc.perform(question(new MockHttpSession(), "xin chào", "198.51.100.3")).andExpect(status().isOk());
        assertThat(calls).hasSize(3);
    }

    @Test
    void modelFailureGivesFriendlyErrorAndKeepsHistoryClean() throws Exception {
        MockHttpSession session = new MockHttpSession();
        stubStatus = 500;
        ResultActions failed = ask(session, "xin chào").andExpect(status().isBadGateway());
        assertThat(json(failed).path("error").asText()).contains("thử lại");
        assertThat(json(mvc.perform(get("/api/chat").session(session))).path("messages")).isEmpty();
    }

    @Test
    void joinsStreamedAnswerAndRejectsCutOffStream() throws Exception {
        String first = "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"Xin \"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"chào bạn.\"}}]}\n\n";
        stubRawBody = first + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n";
        ResultActions ok = ask(new MockHttpSession(), "xin chào").andExpect(status().isOk());
        assertThat(json(ok).path("messages").path(1).path("text").asText()).isEqualTo("Xin chào bạn.");
        assertThat(sent(0).path("stream").asBoolean(true)).isFalse();

        stubRawBody = first;
        ask(new MockHttpSession(), "xin chào").andExpect(status().isBadGateway());
    }

    @Test
    void storefrontLoadsChatScriptWhenConfigured() throws Exception {
        String html = mvc.perform(get("/")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("/js/chat.js").contains("name=\"chat-csrf\"").doesNotContain("test-chat-key");
    }
}
