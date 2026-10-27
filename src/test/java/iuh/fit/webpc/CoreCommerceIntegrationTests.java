package iuh.fit.webpc;

import iuh.fit.webpc.dto.AccountForms.CheckoutForm;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.repository.*;
import iuh.fit.webpc.service.CartService;
import iuh.fit.webpc.service.OrderService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.*;

/**
 * Integration tests use only an explicit in-memory H2 database.
 * Each test creates its own uniquely named data and never deletes local MariaDB data.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:commerce-safety;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.seed-demo=false",
        "app.mail-mode=console"
})
@ActiveProfiles("test")
class CoreCommerceIntegrationTests {
    @Autowired OrderService orders;
    @Autowired CartService cart;
    @Autowired UserAccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired CartItemRepository cartItems;
    @Autowired CustomerOrderRepository orderRepository;
    @Autowired StockMovementRepository movements;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired DataSource dataSource;

    private TransactionTemplate tx;
    private UserAccount customer;
    private UserAccount otherCustomer;
    private UserAccount admin;
    private Category category;
    private Product product;

    @BeforeEach
    void createIsolatedFixture() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getURL()).startsWith("jdbc:h2:mem:commerce-safety");
        }
        tx = new TransactionTemplate(transactionManager);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        tx.executeWithoutResult(status -> {
            customer = account("buyer_" + suffix, Role.CUSTOMER);
            otherCustomer = account("other_" + suffix, Role.CUSTOMER);
            admin = account("admin_" + suffix, Role.ADMIN);
            category = new Category();
            category.name = "Danh mục " + suffix;
            categories.saveAndFlush(category);
            product = product("TEST-" + suffix, "PC kiểm thử " + suffix, 10, "1250000.00");
        });
    }

    @Test
    void checkoutUsesCurrentServerPriceAndPreservesPurchaseSnapshot() {
        cart.add(auth(customer), new MockHttpSession(), product.id, 2);
        tx.executeWithoutResult(status -> {
            Product current = products.findById(product.id).orElseThrow();
            current.price = new BigDecimal("1490000.00");
            current.name = "Tên tại thời điểm mua";
            current.configSummary = "Ryzen 5 · 16GB";
        });

        CustomerOrder placed = orders.place(customer, checkout(PaymentMethod.COD));

        assertThat(placed.total).isEqualByComparingTo("2980000.00");
        assertThat(placed.status).isEqualTo(OrderStatus.PENDING);
        assertThat(placed.paymentStatus).isEqualTo(PaymentStatus.UNPAID);
        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(8);
        assertThat(cartItems.findByAccountId(customer.id)).isEmpty();
        tx.executeWithoutResult(status -> {
            Product changed = products.findById(product.id).orElseThrow();
            changed.price = new BigDecimal("1990000.00");
            changed.name = "Tên được sửa sau khi mua";
        });
        tx.executeWithoutResult(status -> {
            CustomerOrder persisted = orderRepository.findById(placed.id).orElseThrow();
            assertThat(persisted.items).hasSize(1);
            assertThat(persisted.items.get(0).productName).isEqualTo("Tên tại thời điểm mua");
            assertThat(persisted.items.get(0).configSummary).isEqualTo("Ryzen 5 · 16GB");
            assertThat(persisted.items.get(0).unitPrice).isEqualByComparingTo("1490000.00");
            assertThat(persisted.items.get(0).lineTotal).isEqualByComparingTo(persisted.total);
        });
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.id))
                .singleElement().satisfies(movement -> {
                    assertThat(movement.delta).isEqualTo(-2);
                    assertThat(movement.balance).isEqualTo(8);
                    assertThat(movement.reference).isEqualTo(placed.code);
                });
    }

    @Test
    void changedStockRollsBackTheEntireOrderAndKeepsBothCartLines() {
        Product second = tx.execute(status -> product("SECOND-" + UUID.randomUUID(), "CPU cuối cùng", 1, "250000.00"));
        MockHttpSession session = new MockHttpSession();
        cart.add(auth(customer), session, product.id, 2);
        cart.add(auth(customer), session, second.id, 1);
        tx.executeWithoutResult(status -> products.findById(second.id).orElseThrow().stock = 0);

        assertThatThrownBy(() -> orders.place(customer, checkout(PaymentMethod.COD)))
                .isInstanceOf(BusinessException.class);

        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(10);
        assertThat(products.findById(second.id).orElseThrow().stock).isZero();
        assertThat(orderRepository.findByAccountIdOrderByCreatedAtDesc(customer.id)).isEmpty();
        assertThat(cartItems.findByAccountId(customer.id)).hasSize(2);
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.id)).isEmpty();
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(second.id)).isEmpty();
    }

    @Test
    void repeatingTheSameCheckoutRequestCreatesOneOrderAndOneStockDeduction() {
        cart.add(auth(customer), new MockHttpSession(), product.id, 3);
        CheckoutForm form = checkout(PaymentMethod.COD);

        CustomerOrder first = orders.place(customer, form);
        CustomerOrder repeated = orders.place(customer, form);

        assertThat(repeated.id).isEqualTo(first.id);
        assertThat(orderRepository.findByAccountIdOrderByCreatedAtDesc(customer.id)).hasSize(1);
        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(7);
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.id)).hasSize(1);
    }

    @Test
    void anotherCustomerCannotReadCancelOrReuseTheOwnersCheckoutKey() {
        cart.add(auth(customer), new MockHttpSession(), product.id, 1);
        CheckoutForm form = checkout(PaymentMethod.COD);
        CustomerOrder placed = orders.place(customer, form);

        assertThatThrownBy(() -> orders.findForCustomer(placed.id, otherCustomer))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> orders.cancelByCustomer(placed.id, otherCustomer, "Không phải đơn của tôi"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> orders.place(otherCustomer, form))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(9);
        assertThat(orderRepository.findById(placed.id).orElseThrow().status).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void cancellingPendingOrderTwiceRestoresStockExactlyOnce() {
        cart.add(auth(customer), new MockHttpSession(), product.id, 2);
        CustomerOrder placed = orders.place(customer, checkout(PaymentMethod.COD));

        orders.cancelByCustomer(placed.id, customer, "Đặt nhầm sản phẩm");
        orders.cancelByCustomer(placed.id, customer, "Gửi lại cùng thao tác");

        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(10);
        tx.executeWithoutResult(status -> {
            CustomerOrder persisted = orderRepository.findById(placed.id).orElseThrow();
            assertThat(persisted.status).isEqualTo(OrderStatus.CANCELLED);
            assertThat(persisted.stockRestored).isTrue();
            assertThat(persisted.history.stream().filter(e -> e.status == OrderStatus.CANCELLED)).hasSize(1);
        });
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.id))
                .extracting(m -> m.delta).containsExactlyInAnyOrder(-2, 2);
        assertThatThrownBy(() -> orders.adminTransition(placed.id, "APPROVE", false, "", admin))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void bankTransferMustBeReconciledAndOrderMustFollowItsStateMachine() {
        cart.add(auth(customer), new MockHttpSession(), product.id, 1);
        CustomerOrder placed = orders.place(customer, checkout(PaymentMethod.BANK_TRANSFER));

        assertThatThrownBy(() -> orders.adminTransition(placed.id, "APPROVE", false, "", admin))
                .isInstanceOf(BusinessException.class);
        assertThat(orderRepository.findById(placed.id).orElseThrow().status).isEqualTo(OrderStatus.PENDING);
        assertThat(orderRepository.findById(placed.id).orElseThrow().paymentStatus).isEqualTo(PaymentStatus.UNPAID);
        assertThatThrownBy(() -> orders.adminTransition(placed.id, "SHIP", false, "", admin))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> orders.adminTransition(placed.id, "APPROVE", true, "", customer))
                .isInstanceOf(AccessDeniedException.class);

        orders.adminTransition(placed.id, "APPROVE", true, "", admin);
        assertThat(orderRepository.findById(placed.id).orElseThrow().paymentStatus).isEqualTo(PaymentStatus.PAID);
        assertThatThrownBy(() -> orders.cancelByCustomer(placed.id, customer, "Hủy sau duyệt"))
                .isInstanceOf(BusinessException.class);
        orders.adminTransition(placed.id, "SHIP", false, "", admin);
        assertThatThrownBy(() -> orders.adminTransition(placed.id, "CANCEL", false, "Hủy khi đang giao", admin))
                .isInstanceOf(BusinessException.class);
        orders.adminTransition(placed.id, "COMPLETE", false, "", admin);

        CustomerOrder completed = orderRepository.findById(placed.id).orElseThrow();
        assertThat(completed.status).isEqualTo(OrderStatus.COMPLETED);
        assertThat(completed.paymentStatus).isEqualTo(PaymentStatus.PAID);
        assertThat(completed.completedAt).isNotNull();
        assertThatThrownBy(() -> orders.adminTransition(placed.id, "COMPLETE", false, "", admin))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void cancellingPaidBankOrderRecordsManualRefundAndDoesNotRestoreTwice() {
        cart.add(auth(customer), new MockHttpSession(), product.id, 1);
        CustomerOrder placed = orders.place(customer, checkout(PaymentMethod.BANK_TRANSFER));
        orders.adminTransition(placed.id, "APPROVE", true, "", admin);

        assertThatThrownBy(() -> orders.adminTransition(placed.id, "CANCEL", false, " ", admin))
                .isInstanceOf(BusinessException.class);
        orders.adminTransition(placed.id, "CANCEL", false, "Khách yêu cầu hủy", admin);
        orders.adminTransition(placed.id, "CANCEL", false, "Gửi lại", admin);

        assertThat(orderRepository.findById(placed.id).orElseThrow().paymentStatus).isEqualTo(PaymentStatus.REFUND_PENDING);
        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(10);
        assertThatThrownBy(() -> orders.adminTransition(placed.id, "REFUND", false, "", admin))
                .isInstanceOf(BusinessException.class);
        orders.adminTransition(placed.id, "REFUND", false, "Đã hoàn thủ công, chứng từ TEST-001", admin);
        assertThat(orderRepository.findById(placed.id).orElseThrow().paymentStatus).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(10);
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.id)).hasSize(2);
    }

    @Test
    void databaseCartFirstAddAndGuestMergeDoNotInventAnExtraUnit() {
        MockHttpSession session = new MockHttpSession();
        cart.add(auth(customer), session, product.id, 1);
        assertThat(cartItems.findByAccountIdAndProductId(customer.id, product.id).orElseThrow().quantity).isEqualTo(1);

        Product guestOnly = tx.execute(status -> product("GUEST-" + UUID.randomUUID(), "Sản phẩm chỉ trong giỏ khách", 10, "50000.00"));
        cart.add(null, session, guestOnly.id, 2);
        cart.mergeGuest(customer, session);
        assertThat(cartItems.findByAccountIdAndProductId(customer.id, guestOnly.id).orElseThrow().quantity).isEqualTo(2);
        assertThat(cart.view(null, session).count()).isZero();
    }

    @Test
    void guestMergeClampsCombinedQuantityToCurrentStockAndClearsSession() {
        MockHttpSession guestSession = new MockHttpSession();
        cart.add(auth(customer), new MockHttpSession(), product.id, 3);
        cart.add(null, guestSession, product.id, 4);
        tx.executeWithoutResult(status -> products.findById(product.id).orElseThrow().stock = 5);

        List<String> alerts = cart.mergeGuest(customer, guestSession);

        assertThat(alerts).isNotEmpty();
        assertThat(cartItems.findByAccountIdAndProductId(customer.id, product.id).orElseThrow().quantity).isEqualTo(5);
        assertThat(cart.view(null, guestSession).lines()).isEmpty();
    }

    @Test
    void accountLockedAfterLoginCannotPlaceAnOrder() {
        cart.add(auth(customer), new MockHttpSession(), product.id, 1);
        tx.executeWithoutResult(status -> accounts.findById(customer.id).orElseThrow().enabled = false);

        assertThatThrownBy(() -> orders.place(customer, checkout(PaymentMethod.COD)))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(products.findById(product.id).orElseThrow().stock).isEqualTo(10);
        assertThat(cartItems.findByAccountId(customer.id)).hasSize(1);
        assertThat(orderRepository.findByAccountIdOrderByCreatedAtDesc(customer.id)).isEmpty();
    }

    @Test
    void simultaneousCustomersCannotPurchaseTheSameLastUnit() throws Exception {
        tx.executeWithoutResult(status -> products.findById(product.id).orElseThrow().stock = 1);
        cart.add(auth(customer), new MockHttpSession(), product.id, 1);
        cart.add(auth(otherCustomer), new MockHttpSession(), product.id, 1);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Outcome> first = executor.submit(() -> concurrentCheckout(customer, start));
            Future<Outcome> second = executor.submit(() -> concurrentCheckout(otherCustomer, start));
            start.countDown();
            List<Outcome> outcomes = List.of(first.get(25, TimeUnit.SECONDS), second.get(25, TimeUnit.SECONDS));
            assertThat(outcomes.stream().filter(Outcome::success)).hasSize(1);
            assertThat(outcomes.stream().filter(o -> !o.success())).hasSize(1);
            assertThat(products.findById(product.id).orElseThrow().stock).isZero();
            long numberOfOrders = orderRepository.findByAccountIdOrderByCreatedAtDesc(customer.id).size()
                    + orderRepository.findByAccountIdOrderByCreatedAtDesc(otherCustomer.id).size();
            assertThat(numberOfOrders).isEqualTo(1);
            assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.id))
                    .singleElement().satisfies(m -> assertThat(m.delta).isEqualTo(-1));
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private Outcome concurrentCheckout(UserAccount buyer, CountDownLatch start) throws InterruptedException {
        if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Concurrent test did not start.");
        try {
            CustomerOrder placed = orders.place(buyer, checkout(PaymentMethod.COD));
            return new Outcome(placed.id != null, null);
        } catch (RuntimeException failure) {
            return new Outcome(false, failure);
        }
    }

    private record Outcome(boolean success, RuntimeException failure) { }

    private UserAccount account(String username, Role role) {
        UserAccount account = new UserAccount();
        account.username = username;
        account.email = username + "@integration.example";
        account.passwordHash = "integration-fixture-not-used-for-authentication";
        account.fullName = "Khách kiểm thử " + username;
        account.phone = "0912345678";
        account.address = "20 Nguyễn Kiệm, Gò Vấp, TP. Hồ Chí Minh";
        account.role = role;
        account.enabled = true;
        account.createdAt = LocalDateTime.now();
        return accounts.saveAndFlush(account);
    }

    private Product product(String code, String name, int stock, String price) {
        Product product = new Product();
        product.code = code;
        product.name = name;
        product.category = category;
        product.brand = "PCSPACE";
        product.configSummary = "Cấu hình kiểm thử";
        product.price = new BigDecimal(price);
        product.purchasePrice = new BigDecimal(price).multiply(new BigDecimal("0.8"));
        product.stock = stock;
        product.lowStockThreshold = 2;
        product.active = true;
        product.imageUrl = "/images/product-pc.svg";
        return products.saveAndFlush(product);
    }

    private Authentication auth(UserAccount account) {
        return new UsernamePasswordAuthenticationToken(account.username, "unused",
                List.of(new SimpleGrantedAuthority("ROLE_" + account.role.name())));
    }

    private CheckoutForm checkout(PaymentMethod method) {
        CheckoutForm form = new CheckoutForm();
        form.recipient = customer.fullName;
        form.phone = "0912345678";
        form.address = "20 Nguyễn Kiệm, Gò Vấp, TP. Hồ Chí Minh";
        form.note = "Giao trong giờ hành chính";
        form.paymentMethod = method;
        form.requestKey = UUID.randomUUID().toString();
        return form;
    }
}

