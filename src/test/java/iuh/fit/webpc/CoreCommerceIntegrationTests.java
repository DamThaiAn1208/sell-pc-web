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
            category.setName("Danh mục " + suffix);
            categories.saveAndFlush(category);
            product = product("TEST-" + suffix, "PC kiểm thử " + suffix, 10, "1250000.00");
        });
    }

    @Test
    void checkoutUsesCurrentServerPriceAndPreservesPurchaseSnapshot() {
        cart.add(auth(customer), new MockHttpSession(), product.getId(), 2);
        tx.executeWithoutResult(status -> {
            Product current = products.findById(product.getId()).orElseThrow();
            current.setPrice(new BigDecimal("1490000.00"));
            current.setName("Tên tại thời điểm mua");
            current.setConfigSummary("Ryzen 5 · 16GB");
        });

        CustomerOrder placed = orders.place(customer, checkout(PaymentMethod.COD));

        assertThat(placed.getTotal()).isEqualByComparingTo("2980000.00");
        assertThat(placed.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(placed.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(products.findById(product.getId()).orElseThrow().getStock()).isEqualTo(8);
        assertThat(cartItems.findByAccountId(customer.getId())).isEmpty();
        tx.executeWithoutResult(status -> {
            Product changed = products.findById(product.getId()).orElseThrow();
            changed.setPrice(new BigDecimal("1990000.00"));
            changed.setName("Tên được sửa sau khi mua");
        });
        tx.executeWithoutResult(status -> {
            CustomerOrder persisted = orderRepository.findById(placed.getId()).orElseThrow();
            assertThat(persisted.getItems()).hasSize(1);
            assertThat(persisted.getItems().get(0).getProductName()).isEqualTo("Tên tại thời điểm mua");
            assertThat(persisted.getItems().get(0).getConfigSummary()).isEqualTo("Ryzen 5 · 16GB");
            assertThat(persisted.getItems().get(0).getUnitPrice()).isEqualByComparingTo("1490000.00");
            assertThat(persisted.getItems().get(0).getLineTotal()).isEqualByComparingTo(persisted.getTotal());
        });
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.getId()))
                .singleElement().satisfies(movement -> {
                    assertThat(movement.getDelta()).isEqualTo(-2);
                    assertThat(movement.getBalance()).isEqualTo(8);
                    assertThat(movement.getReference()).isEqualTo(placed.getCode());
                });
    }

    @Test
    void changedStockRollsBackTheEntireOrderAndKeepsBothCartLines() {
        Product second = tx.execute(status -> product("SECOND-" + UUID.randomUUID(), "CPU cuối cùng", 1, "250000.00"));
        MockHttpSession session = new MockHttpSession();
        cart.add(auth(customer), session, product.getId(), 2);
        cart.add(auth(customer), session, second.getId(), 1);
        tx.executeWithoutResult(status -> products.findById(second.getId()).orElseThrow().setStock(0));

        assertThatThrownBy(() -> orders.place(customer, checkout(PaymentMethod.COD)))
                .isInstanceOf(BusinessException.class);

        assertThat(products.findById(product.getId()).orElseThrow().getStock()).isEqualTo(10);
        assertThat(products.findById(second.getId()).orElseThrow().getStock()).isZero();
        assertThat(orderRepository.findByAccountIdOrderByCreatedAtDesc(customer.getId())).isEmpty();
        assertThat(cartItems.findByAccountId(customer.getId())).hasSize(2);
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.getId())).isEmpty();
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(second.getId())).isEmpty();
    }

    @Test
    void repeatingTheSameCheckoutRequestCreatesOneOrderAndOneStockDeduction() {
        cart.add(auth(customer), new MockHttpSession(), product.getId(), 3);
        CheckoutForm form = checkout(PaymentMethod.COD);

        CustomerOrder first = orders.place(customer, form);
        CustomerOrder repeated = orders.place(customer, form);

        assertThat(repeated.getId()).isEqualTo(first.getId());
        assertThat(orderRepository.findByAccountIdOrderByCreatedAtDesc(customer.getId())).hasSize(1);
        assertThat(products.findById(product.getId()).orElseThrow().getStock()).isEqualTo(7);
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.getId())).hasSize(1);
    }

    @Test
    void anotherCustomerCannotReadCancelOrReuseTheOwnersCheckoutKey() {
        cart.add(auth(customer), new MockHttpSession(), product.getId(), 1);
        CheckoutForm form = checkout(PaymentMethod.COD);
        CustomerOrder placed = orders.place(customer, form);

        assertThatThrownBy(() -> orders.findForCustomer(placed.getId(), otherCustomer))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> orders.cancelByCustomer(placed.getId(), otherCustomer, "Không phải đơn của tôi"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> orders.place(otherCustomer, form))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(products.findById(product.getId()).orElseThrow().getStock()).isEqualTo(9);
        assertThat(orderRepository.findById(placed.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void cancellingPendingOrderTwiceRestoresStockExactlyOnce() {
        cart.add(auth(customer), new MockHttpSession(), product.getId(), 2);
        CustomerOrder placed = orders.place(customer, checkout(PaymentMethod.COD));

        orders.cancelByCustomer(placed.getId(), customer, "Đặt nhầm sản phẩm");
        orders.cancelByCustomer(placed.getId(), customer, "Gửi lại cùng thao tác");

        assertThat(products.findById(product.getId()).orElseThrow().getStock()).isEqualTo(10);
        tx.executeWithoutResult(status -> {
            CustomerOrder persisted = orderRepository.findById(placed.getId()).orElseThrow();
            assertThat(persisted.getStatus()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(persisted.isStockRestored()).isTrue();
            assertThat(persisted.getHistory().stream().filter(e -> e.getStatus() == OrderStatus.CANCELLED)).hasSize(1);
        });
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.getId()))
                .extracting(m -> m.getDelta()).containsExactlyInAnyOrder(-2, 2);
        assertThatThrownBy(() -> orders.adminTransition(placed.getId(), "APPROVE", false, "", admin))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void sellingPcBuildDeductsLinkedComponentsAndCancellingRestoresThem() {
        PcFixture pc = tx.execute(status -> pcBuild(5, 3, 10));
        cart.add(auth(customer), new MockHttpSession(), pc.build().getId(), 2);

        CustomerOrder placed = orders.place(customer, checkout(PaymentMethod.COD));

        // Bộ PC trừ 2, mỗi linh kiện đã liên kết cũng trừ 2
        assertThat(products.findById(pc.build().getId()).orElseThrow().getStock()).isEqualTo(3);
        assertThat(products.findById(pc.cpu().getId()).orElseThrow().getStock()).isEqualTo(1);
        assertThat(products.findById(pc.ram().getId()).orElseThrow().getStock()).isEqualTo(8);
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(pc.cpu().getId()))
                .singleElement().satisfies(m -> {
                    assertThat(m.getDelta()).isEqualTo(-2);
                    assertThat(m.getReference()).isEqualTo(placed.getCode());
                });

        orders.cancelByCustomer(placed.getId(), customer, "Đổi ý");

        assertThat(products.findById(pc.build().getId()).orElseThrow().getStock()).isEqualTo(5);
        assertThat(products.findById(pc.cpu().getId()).orElseThrow().getStock()).isEqualTo(3);
        assertThat(products.findById(pc.ram().getId()).orElseThrow().getStock()).isEqualTo(10);
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(pc.cpu().getId()))
                .extracting(m -> m.getDelta()).containsExactlyInAnyOrder(-2, 2);
    }

    @Test
    void pcBuildCannotBeSoldBeyondItsComponentStock() {
        PcFixture pc = tx.execute(status -> pcBuild(5, 1, 10));
        MockHttpSession session = new MockHttpSession();

        // Chỉ còn 1 CPU nên chỉ lắp được 1 bộ, dù bộ PC còn 5
        assertThatThrownBy(() -> cart.add(auth(customer), session, pc.build().getId(), 2))
                .isInstanceOf(BusinessException.class);
        cart.add(auth(customer), session, pc.build().getId(), 1);

        // CPU bán hết trước khi khách đặt: không đặt được, không trừ gì
        tx.executeWithoutResult(status -> products.findById(pc.cpu().getId()).orElseThrow().setStock(0));
        assertThatThrownBy(() -> orders.place(customer, checkout(PaymentMethod.COD)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("linh kiện");

        assertThat(products.findById(pc.build().getId()).orElseThrow().getStock()).isEqualTo(5);
        assertThat(products.findById(pc.ram().getId()).orElseThrow().getStock()).isEqualTo(10);
        assertThat(orderRepository.findByAccountIdOrderByCreatedAtDesc(customer.getId())).isEmpty();
    }

    @Test
    void bankTransferMustBeReconciledAndOrderMustFollowItsStateMachine() {
        cart.add(auth(customer), new MockHttpSession(), product.getId(), 1);
        CustomerOrder placed = orders.place(customer, checkout(PaymentMethod.BANK_TRANSFER));

        assertThatThrownBy(() -> orders.adminTransition(placed.getId(), "APPROVE", false, "", admin))
                .isInstanceOf(BusinessException.class);
        assertThat(orderRepository.findById(placed.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(orderRepository.findById(placed.getId()).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThatThrownBy(() -> orders.adminTransition(placed.getId(), "SHIP", false, "", admin))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> orders.adminTransition(placed.getId(), "APPROVE", true, "", customer))
                .isInstanceOf(AccessDeniedException.class);

        orders.adminTransition(placed.getId(), "APPROVE", true, "", admin);
        assertThat(orderRepository.findById(placed.getId()).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThatThrownBy(() -> orders.cancelByCustomer(placed.getId(), customer, "Hủy sau duyệt"))
                .isInstanceOf(BusinessException.class);
        orders.adminTransition(placed.getId(), "SHIP", false, "", admin);
        assertThatThrownBy(() -> orders.adminTransition(placed.getId(), "CANCEL", false, "Hủy khi đang giao", admin))
                .isInstanceOf(BusinessException.class);
        orders.adminTransition(placed.getId(), "COMPLETE", false, "", admin);

        CustomerOrder completed = orderRepository.findById(placed.getId()).orElseThrow();
        assertThat(completed.getStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(completed.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(completed.getCompletedAt()).isNotNull();
        assertThatThrownBy(() -> orders.adminTransition(placed.getId(), "COMPLETE", false, "", admin))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void cancellingPaidBankOrderRecordsManualRefundAndDoesNotRestoreTwice() {
        cart.add(auth(customer), new MockHttpSession(), product.getId(), 1);
        CustomerOrder placed = orders.place(customer, checkout(PaymentMethod.BANK_TRANSFER));
        orders.adminTransition(placed.getId(), "APPROVE", true, "", admin);

        assertThatThrownBy(() -> orders.adminTransition(placed.getId(), "CANCEL", false, " ", admin))
                .isInstanceOf(BusinessException.class);
        orders.adminTransition(placed.getId(), "CANCEL", false, "Khách yêu cầu hủy", admin);
        orders.adminTransition(placed.getId(), "CANCEL", false, "Gửi lại", admin);

        assertThat(orderRepository.findById(placed.getId()).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
        assertThat(products.findById(product.getId()).orElseThrow().getStock()).isEqualTo(10);
        assertThatThrownBy(() -> orders.adminTransition(placed.getId(), "REFUND", false, "", admin))
                .isInstanceOf(BusinessException.class);
        orders.adminTransition(placed.getId(), "REFUND", false, "Đã hoàn thủ công, chứng từ TEST-001", admin);
        assertThat(orderRepository.findById(placed.getId()).orElseThrow().getPaymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(products.findById(product.getId()).orElseThrow().getStock()).isEqualTo(10);
        assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.getId())).hasSize(2);
    }

    @Test
    void databaseCartFirstAddAndGuestMergeDoNotInventAnExtraUnit() {
        MockHttpSession session = new MockHttpSession();
        cart.add(auth(customer), session, product.getId(), 1);
        assertThat(cartItems.findByAccountIdAndProductId(customer.getId(), product.getId()).orElseThrow().getQuantity()).isEqualTo(1);

        Product guestOnly = tx.execute(status -> product("GUEST-" + UUID.randomUUID(), "Sản phẩm chỉ trong giỏ khách", 10, "50000.00"));
        cart.add(null, session, guestOnly.getId(), 2);
        cart.mergeGuest(customer, session);
        assertThat(cartItems.findByAccountIdAndProductId(customer.getId(), guestOnly.getId()).orElseThrow().getQuantity()).isEqualTo(2);
        assertThat(cart.view(null, session).count()).isZero();
    }

    @Test
    void guestMergeClampsCombinedQuantityToCurrentStockAndClearsSession() {
        MockHttpSession guestSession = new MockHttpSession();
        cart.add(auth(customer), new MockHttpSession(), product.getId(), 3);
        cart.add(null, guestSession, product.getId(), 4);
        tx.executeWithoutResult(status -> products.findById(product.getId()).orElseThrow().setStock(5));

        List<String> alerts = cart.mergeGuest(customer, guestSession);

        assertThat(alerts).isNotEmpty();
        assertThat(cartItems.findByAccountIdAndProductId(customer.getId(), product.getId()).orElseThrow().getQuantity()).isEqualTo(5);
        assertThat(cart.view(null, guestSession).lines()).isEmpty();
    }

    @Test
    void accountLockedAfterLoginCannotPlaceAnOrder() {
        cart.add(auth(customer), new MockHttpSession(), product.getId(), 1);
        tx.executeWithoutResult(status -> accounts.findById(customer.getId()).orElseThrow().setEnabled(false));

        assertThatThrownBy(() -> orders.place(customer, checkout(PaymentMethod.COD)))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(products.findById(product.getId()).orElseThrow().getStock()).isEqualTo(10);
        assertThat(cartItems.findByAccountId(customer.getId())).hasSize(1);
        assertThat(orderRepository.findByAccountIdOrderByCreatedAtDesc(customer.getId())).isEmpty();
    }

    @Test
    void simultaneousCustomersCannotPurchaseTheSameLastUnit() throws Exception {
        tx.executeWithoutResult(status -> products.findById(product.getId()).orElseThrow().setStock(1));
        cart.add(auth(customer), new MockHttpSession(), product.getId(), 1);
        cart.add(auth(otherCustomer), new MockHttpSession(), product.getId(), 1);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Outcome> first = executor.submit(() -> concurrentCheckout(customer, start));
            Future<Outcome> second = executor.submit(() -> concurrentCheckout(otherCustomer, start));
            start.countDown();
            List<Outcome> outcomes = List.of(first.get(25, TimeUnit.SECONDS), second.get(25, TimeUnit.SECONDS));
            assertThat(outcomes.stream().filter(Outcome::success)).hasSize(1);
            assertThat(outcomes.stream().filter(o -> !o.success())).hasSize(1);
            assertThat(products.findById(product.getId()).orElseThrow().getStock()).isZero();
            long numberOfOrders = orderRepository.findByAccountIdOrderByCreatedAtDesc(customer.getId()).size()
                    + orderRepository.findByAccountIdOrderByCreatedAtDesc(otherCustomer.getId()).size();
            assertThat(numberOfOrders).isEqualTo(1);
            assertThat(movements.findTop100ByProductIdOrderByCreatedAtDescIdDesc(product.getId()))
                    .singleElement().satisfies(m -> assertThat(m.getDelta()).isEqualTo(-1));
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private Outcome concurrentCheckout(UserAccount buyer, CountDownLatch start) throws InterruptedException {
        if (!start.await(10, TimeUnit.SECONDS))
            throw new IllegalStateException("Concurrent test did not start.");
        try {
            CustomerOrder placed = orders.place(buyer, checkout(PaymentMethod.COD));
            return new Outcome(placed.getId() != null, null);
        } catch (RuntimeException failure) {
            return new Outcome(false, failure);
        }
    }

    private record Outcome(boolean success, RuntimeException failure) {
    }

    private UserAccount account(String username, Role role) {
        UserAccount account = new UserAccount();
        account.setUsername(username);
        account.setEmail(username + "@integration.example");
        account.setPasswordHash("integration-fixture-not-used-for-authentication");
        account.setFullName("Khách kiểm thử " + username);
        account.setPhone("0912345678");
        account.setAddress("20 Nguyễn Kiệm, Gò Vấp, TP. Hồ Chí Minh");
        account.setRole(role);
        account.setEnabled(true);
        account.setCreatedAt(LocalDateTime.now());
        return accounts.saveAndFlush(account);
    }

    private Product product(String code, String name, int stock, String price) {
        Product product = new Product();
        product.setCode(code);
        product.setName(name);
        product.setCategory(category);
        product.setBrand("PCSPACE");
        product.setConfigSummary("Cấu hình kiểm thử");
        product.setPrice(new BigDecimal(price));
        product.setPurchasePrice(new BigDecimal(price).multiply(new BigDecimal("0.8")));
        product.setStock(stock);
        product.setLowStockThreshold(2);
        product.setActive(true);
        product.setImageUrl("/images/product-pc.svg");
        return products.saveAndFlush(product);
    }

    private record PcFixture(Product build, Product cpu, Product ram) {
    }

    /** Một bộ PC (loại "PC Gaming") có CPU và RAM liên kết tới sản phẩm thật của cửa hàng. */
    private PcFixture pcBuild(int buildStock, int cpuStock, int ramStock) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Product cpu = product("CPU-" + suffix, "CPU kiểm thử " + suffix, cpuStock, "5000000.00");
        Product ram = product("RAM-" + suffix, "RAM kiểm thử " + suffix, ramStock, "1500000.00");
        Category pcCategory = new Category();
        pcCategory.setName("PC Gaming " + suffix);
        categories.saveAndFlush(pcCategory);
        Product build = product("PC-" + suffix, "Bộ PC kiểm thử " + suffix, buildStock, "20000000.00");
        build.setCategory(pcCategory);
        build.getComponentReferences().put("cpu", new ProductComponentReference(cpu.getName(), cpu, null));
        build.getComponentReferences().put("ram", new ProductComponentReference(ram.getName(), ram, null));
        return new PcFixture(products.saveAndFlush(build), cpu, ram);
    }

    private Authentication auth(UserAccount account) {
        return new UsernamePasswordAuthenticationToken(account.getUsername(), "unused",
                List.of(new SimpleGrantedAuthority("ROLE_" + account.getRole().name())));
    }

    private CheckoutForm checkout(PaymentMethod method) {
        CheckoutForm form = new CheckoutForm();
        form.setRecipient(customer.getFullName());
        form.setPhone("0912345678");
        form.setAddress("20 Nguyễn Kiệm, Gò Vấp, TP. Hồ Chí Minh");
        form.setNote("Giao trong giờ hành chính");
        form.setPaymentMethod(method);
        form.setRequestKey(UUID.randomUUID().toString());
        return form;
    }
}

