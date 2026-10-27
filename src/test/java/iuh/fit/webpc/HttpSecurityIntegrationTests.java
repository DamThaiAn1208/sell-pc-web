package iuh.fit.webpc;

import iuh.fit.webpc.dto.AccountForms.CheckoutForm;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.repository.*;
import iuh.fit.webpc.security.AppPrincipal;
import iuh.fit.webpc.service.CartService;
import iuh.fit.webpc.service.OrderService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.View;
import org.springframework.web.servlet.ViewResolver;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Tests the real HTTP/security pipeline, independently of template markup. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:http-security-safety;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "spring.jpa.open-in-view=true",
        "app.seed-demo=false",
        "app.mail-mode=console"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(HttpSecurityIntegrationTests.NoTemplateRendering.class)
class HttpSecurityIntegrationTests {
    private static final String OLD_PASSWORD = "IntegrationOld123!";
    private static final String NEW_PASSWORD = "IntegrationNew456!";
    @Autowired MockMvc mvc;
    @Autowired UserAccountRepository accounts;
    @Autowired ProductRepository products;
    @Autowired CategoryRepository categories;
    @Autowired CartItemRepository cartItems;
    @Autowired CustomerOrderRepository orderRepository;
    @Autowired PasswordResetTokenRepository resetTokens;
    @Autowired PasswordEncoder passwords;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired DataSource dataSource;
    @Autowired Clock clock;
    @Autowired OrderService orders;
    @Autowired CartService carts;

    private TransactionTemplate tx;
    private UserAccount buyer;
    private UserAccount other;
    private UserAccount admin;
    private Product product;

    @BeforeEach
    void fixture() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getURL()).startsWith("jdbc:h2:mem:http-security-safety");
        }
        tx = new TransactionTemplate(transactionManager);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String passwordHash = passwords.encode(OLD_PASSWORD);
        tx.executeWithoutResult(status -> {
            buyer = account("webbuyer_" + suffix, Role.CUSTOMER, passwordHash);
            other = account("webother_" + suffix, Role.CUSTOMER, passwordHash);
            admin = account("webadmin_" + suffix, Role.ADMIN, passwordHash);
            Category category = new Category();
            category.name = "HTTP " + suffix;
            categories.saveAndFlush(category);
            product = new Product();
            product.code = "HTTP-" + suffix;
            product.name = "PC HTTP " + suffix;
            product.category = category;
            product.price = new BigDecimal("1299000.00");
            product.purchasePrice = new BigDecimal("900000.00");
            product.stock = 10;
            product.active = true;
            product.configSummary = "Cấu hình HTTP";
            products.saveAndFlush(product);
        });
    }

    @Test
    void csrfIsRequiredForGuestCartMutationAndLogin() throws Exception {
        MockHttpSession guest = new MockHttpSession();
        mvc.perform(post("/cart/add").session(guest).param("productId", product.id.toString()).param("quantity", "2"))
                .andExpect(status().isForbidden());
        assertThat(carts.view(null, guest).lines()).isEmpty();

        mvc.perform(post("/login").session(guest).param("username", buyer.username).param("password", OLD_PASSWORD))
                .andExpect(status().isForbidden());
        assertThat(guest.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNull();

        mvc.perform(post("/cart/add").with(csrf()).session(guest)
                        .param("productId", product.id.toString()).param("quantity", "2"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/products/" + product.id));
        assertThat(carts.view(null, guest).count()).isEqualTo(2);
    }

    @Test
    void formLoginMigratesGuestCartExactlyOnceAndStoresRealAppPrincipal() throws Exception {
        MockHttpSession guest = new MockHttpSession();
        String oldSessionId = guest.getId();
        mvc.perform(post("/cart/add").with(csrf()).session(guest)
                        .param("productId", product.id.toString()).param("quantity", "2"))
                .andExpect(status().is3xxRedirection());

        MockHttpSession authenticated = login(buyer, guest, OLD_PASSWORD);

        assertThat(authenticated.getId()).isNotEqualTo(oldSessionId);
        SecurityContext context = (SecurityContext) authenticated.getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertThat(context).isNotNull();
        assertThat(context.getAuthentication().getPrincipal()).isInstanceOf(AppPrincipal.class);
        assertThat(context.getAuthentication().getName()).isEqualTo(buyer.username);
        assertThat(cartItems.findByAccountIdAndProductId(buyer.id, product.id).orElseThrow().quantity).isEqualTo(2);
        assertThat(carts.view(null, authenticated).lines()).isEmpty();
        carts.mergeGuest(buyer, authenticated);
        assertThat(cartItems.findByAccountIdAndProductId(buyer.id, product.id).orElseThrow().quantity).isEqualTo(2);
    }

    @Test
    void loginReturnsToSavedCheckoutAndGuestCannotReachProtectedAccount() throws Exception {
        MockHttpSession guest = new MockHttpSession();
        mvc.perform(get("/checkout").session(guest)).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
        MvcResult login = mvc.perform(post("/login").with(csrf()).session(guest)
                        .param("username", buyer.username).param("password", OLD_PASSWORD))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(login.getResponse().getRedirectedUrl()).contains("/checkout");
        mvc.perform(get("/account/profile")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
    }

    @Test
    void customerCannotAccessAdminAndCannotForgeProfileOwnerOrRole() throws Exception {
        MockHttpSession session = login(buyer, new MockHttpSession(), OLD_PASSWORD);
        mvc.perform(get("/admin").session(session)).andExpect(status().isForbidden());
        String otherName = other.fullName;
        mvc.perform(post("/account/profile").with(csrf()).session(session)
                        .param("fullName", "Tên đã đổi qua HTTP").param("email", buyer.email)
                        .param("phone", "0912345678").param("address", "Địa chỉ hợp lệ tại TP. Hồ Chí Minh")
                        .param("id", other.id.toString()).param("role", "ADMIN").param("enabled", "false"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/account/profile"));
        UserAccount updated = accounts.findById(buyer.id).orElseThrow();
        assertThat(updated.fullName).isEqualTo("Tên đã đổi qua HTTP");
        assertThat(updated.role).isEqualTo(Role.CUSTOMER);
        assertThat(updated.enabled).isTrue();
        assertThat(accounts.findById(other.id).orElseThrow().fullName).isEqualTo(otherName);
    }

    @Test
    void lockedAccountInvalidatesExistingSessionBeforePostCanMutateData() throws Exception {
        MockHttpSession session = login(buyer, new MockHttpSession(), OLD_PASSWORD);
        tx.executeWithoutResult(status -> accounts.findById(buyer.id).orElseThrow().enabled = false);

        mvc.perform(post("/cart/add").with(csrf()).session(session)
                        .param("productId", product.id.toString()).param("quantity", "1"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?expired"));
        assertThat(session.isInvalid()).isTrue();
        assertThat(cartItems.findByAccountId(buyer.id)).isEmpty();
        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(10);

        mvc.perform(post("/login").with(csrf()).param("username", buyer.username).param("password", OLD_PASSWORD))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void roleChangeInvalidatesAnAlreadyAuthenticatedAdminSession() throws Exception {
        MockHttpSession session = login(admin, new MockHttpSession(), OLD_PASSWORD);
        tx.executeWithoutResult(status -> accounts.findById(admin.id).orElseThrow().role = Role.CUSTOMER);

        mvc.perform(get("/admin").session(session))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?expired"));
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void cancellationPostChecksOwnershipEvenWhenAttackerHasValidCsrfToken() throws Exception {
        CustomerOrder order = createOrderFor(buyer);
        MockHttpSession attackersSession = login(other, new MockHttpSession(), OLD_PASSWORD);

        mvc.perform(post("/orders/" + order.id + "/cancel").with(csrf()).session(attackersSession)
                        .param("reason", "Đã sửa URL sang đơn người khác"))
                .andExpect(status().isForbidden());
        assertThat(orderRepository.findById(order.id).orElseThrow().status).isEqualTo(OrderStatus.PENDING);
        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(9);
    }

    @Test
    void checkoutKeyIsSessionBoundConsumedOnSuccessAndSafeOnRetry() throws Exception {
        MockHttpSession session = login(buyer, new MockHttpSession(), OLD_PASSWORD);
        mvc.perform(post("/cart/add").with(csrf()).session(session)
                        .param("productId", product.id.toString()).param("quantity", "2"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/checkout").session(session)).andExpect(status().isOk());
        String key = (String) session.getAttribute("checkoutKey");
        assertThat(key).isNotBlank();

        String forgedKey = UUID.randomUUID().toString();
        mvc.perform(checkoutPost(session, forgedKey)).andExpect(status().isOk())
                .andExpect(model().attributeExists("error"));
        assertThat(orderRepository.findByAccountIdOrderByCreatedAtDesc(buyer.id)).isEmpty();

        MvcResult placed = mvc.perform(checkoutPost(session, key))
                .andExpect(status().is3xxRedirection()).andReturn();
        String target = placed.getResponse().getRedirectedUrl();
        assertThat(target).startsWith("/orders/");
        assertThat(session.getAttribute("checkoutKey")).isNull();
        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(8);
        assertThat(cartItems.findByAccountId(buyer.id)).isEmpty();

        mvc.perform(checkoutPost(session, key)).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(target));
        assertThat(orderRepository.findByAccountIdOrderByCreatedAtDesc(buyer.id)).hasSize(1);
        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(8);
    }

    @Test
    void passwordResetConsumesAllTokensAndRevokesSessionsUsingOldPassword() throws Exception {
        MockHttpSession oldSession = login(buyer, new MockHttpSession(), OLD_PASSWORD);
        String raw = randomToken();
        String sibling = randomToken();
        saveToken(buyer, raw, LocalDateTime.now(clock).plusMinutes(30));
        saveToken(buyer, sibling, LocalDateTime.now(clock).plusMinutes(30));

        mvc.perform(post("/reset-password").with(csrf())
                        .param("token", raw).param("password", NEW_PASSWORD).param("confirmPassword", NEW_PASSWORD))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?reset"));

        assertThat(passwords.matches(NEW_PASSWORD, accounts.findById(buyer.id).orElseThrow().passwordHash)).isTrue();
        assertThat(resetTokens.findByTokenHash(hash(raw)).orElseThrow().usedAt).isNotNull();
        assertThat(resetTokens.findByTokenHash(hash(sibling)).orElseThrow().usedAt).isNotNull();
        mvc.perform(get("/account/profile").session(oldSession))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?expired"));
        assertThat(oldSession.isInvalid()).isTrue();

        mvc.perform(post("/reset-password").with(csrf())
                        .param("token", raw).param("password", "UnexpectedAgain123!").param("confirmPassword", "UnexpectedAgain123!"))
                .andExpect(status().isOk()).andExpect(model().attribute("invalidToken", true))
                .andExpect(model().attributeExists("error"));
        assertThat(passwords.matches(NEW_PASSWORD, accounts.findById(buyer.id).orElseThrow().passwordHash)).isTrue();
        mvc.perform(post("/login").with(csrf()).param("username", buyer.username).param("password", OLD_PASSWORD))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?error"));
        login(buyer, new MockHttpSession(), NEW_PASSWORD);
    }

    @Test
    void expiredResetTokenCannotChangePassword() throws Exception {
        String raw = randomToken();
        saveToken(buyer, raw, LocalDateTime.now(clock).minusDays(1));
        String originalHash = accounts.findById(buyer.id).orElseThrow().passwordHash;

        mvc.perform(post("/reset-password").with(csrf())
                        .param("token", raw).param("password", NEW_PASSWORD).param("confirmPassword", NEW_PASSWORD))
                .andExpect(status().isOk()).andExpect(model().attribute("invalidToken", true))
                .andExpect(model().attributeExists("error"));

        assertThat(accounts.findById(buyer.id).orElseThrow().passwordHash).isEqualTo(originalHash);
        assertThat(resetTokens.findByTokenHash(hash(raw)).orElseThrow().usedAt).isNull();
    }

    @Test
    void changingPasswordRequiresCurrentPasswordThenInvalidatesSession() throws Exception {
        MockHttpSession session = login(buyer, new MockHttpSession(), OLD_PASSWORD);
        String originalHash = accounts.findById(buyer.id).orElseThrow().passwordHash;
        mvc.perform(post("/account/password").with(csrf()).session(session)
                        .param("currentPassword", "IncorrectPassword123!").param("newPassword", NEW_PASSWORD)
                        .param("confirmPassword", NEW_PASSWORD))
                .andExpect(status().isOk()).andExpect(model().attributeExists("error"));
        assertThat(accounts.findById(buyer.id).orElseThrow().passwordHash).isEqualTo(originalHash);

        mvc.perform(post("/account/password").with(csrf()).session(session)
                        .param("currentPassword", OLD_PASSWORD).param("newPassword", NEW_PASSWORD)
                        .param("confirmPassword", NEW_PASSWORD))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?changed"));
        assertThat(session.isInvalid()).isTrue();
        assertThat(passwords.matches(NEW_PASSWORD, accounts.findById(buyer.id).orElseThrow().passwordHash)).isTrue();
    }

    @Test
    void logoutWithoutCsrfCannotInvalidateSessionButPostWithCsrfCan() throws Exception {
        MockHttpSession session = login(buyer, new MockHttpSession(), OLD_PASSWORD);
        mvc.perform(post("/logout").session(session)).andExpect(status().isForbidden());
        assertThat(session.isInvalid()).isFalse();
        assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNotNull();
        mvc.perform(post("/logout").with(csrf()).session(session)).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?logout"));
        assertThat(session.isInvalid()).isTrue();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder checkoutPost(MockHttpSession session, String key) {
        return post("/checkout").with(csrf()).session(session)
                .param("recipient", buyer.fullName).param("phone", "0912345678")
                .param("address", "20 Nguyễn Kiệm, Gò Vấp, TP. Hồ Chí Minh")
                .param("paymentMethod", "COD").param("requestKey", key).param("total", "1");
    }

    private MockHttpSession login(UserAccount account, MockHttpSession session, String password) throws Exception {
        MvcResult result = mvc.perform(post("/login").with(csrf()).session(session)
                        .param("username", account.username).param("password", password))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).doesNotContain("error");
        MockHttpSession authenticated = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(authenticated.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNotNull();
        return authenticated;
    }

    private CustomerOrder createOrderFor(UserAccount account) {
        tx.executeWithoutResult(status -> {
            CartItem item = new CartItem();
            item.account = account;
            item.product = product;
            item.quantity = 1;
            cartItems.saveAndFlush(item);
        });
        CheckoutForm form = new CheckoutForm();
        form.recipient = account.fullName;
        form.phone = "0912345678";
        form.address = "Địa chỉ đơn hàng để kiểm thử HTTP";
        form.requestKey = UUID.randomUUID().toString();
        form.paymentMethod = PaymentMethod.COD;
        return orders.place(account, form);
    }

    private UserAccount account(String username, Role role, String passwordHash) {
        UserAccount account = new UserAccount();
        account.username = username;
        account.email = username + "@http.integration.example";
        account.passwordHash = passwordHash;
        account.fullName = "Khách HTTP " + username;
        account.phone = "0912345678";
        account.address = "Địa chỉ khách hàng dùng kiểm thử HTTP";
        account.role = role;
        account.enabled = true;
        return accounts.saveAndFlush(account);
    }

    private String randomToken() { return UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", ""); }

    private void saveToken(UserAccount account, String raw, LocalDateTime expiresAt) {
        tx.executeWithoutResult(status -> {
            PasswordResetToken token = new PasswordResetToken();
            token.account = account;
            token.tokenHash = hash(raw);
            token.expiresAt = expiresAt;
            resetTokens.saveAndFlush(token);
        });
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class NoTemplateRendering {
        @Bean ViewResolver securityTestViewResolver() { return new SecurityTestViewResolver(); }
    }

    /** Keep all controller/security code real, bypass only in-progress HTML rendering. */
    static class SecurityTestViewResolver implements ViewResolver, Ordered {
        @Override public int getOrder() { return Ordered.HIGHEST_PRECEDENCE; }
        @Override public View resolveViewName(String viewName, Locale locale) {
            if (viewName.startsWith("redirect:") || viewName.startsWith("forward:")) return null;
            return new View() {
                @Override public String getContentType() { return "text/html"; }
                @Override public void render(Map<String, ?> model, HttpServletRequest request, HttpServletResponse response) {
                    response.setContentType("text/html;charset=UTF-8");
                }
            };
        }
    }
}

