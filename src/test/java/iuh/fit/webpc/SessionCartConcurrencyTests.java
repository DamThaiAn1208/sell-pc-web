package iuh.fit.webpc;

import iuh.fit.webpc.dto.AccountForms.CheckoutForm;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.repository.*;
import iuh.fit.webpc.service.CartService;
import iuh.fit.webpc.service.OrderService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:session-cart-safety;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.seed-demo=false"
})
@ActiveProfiles("test")
class SessionCartConcurrencyTests {
    @Autowired CartService carts;
    @Autowired OrderService orders;
    @Autowired UserAccountRepository accounts;
    @Autowired CartItemRepository cartItems;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired CustomerOrderRepository orderRepository;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired DataSource dataSource;

    private TransactionTemplate tx;
    private UserAccount buyer;
    private Product product;

    @BeforeEach
    void fixture() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getURL()).startsWith("jdbc:h2:mem:session-cart-safety");
        }
        tx = new TransactionTemplate(transactionManager);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        tx.executeWithoutResult(status -> {
            buyer = new UserAccount();
            buyer.setUsername("cartbuyer_" + suffix);
            buyer.setEmail(buyer.getUsername() + "@integration.example");
            buyer.setPasswordHash("fixture-only-no-authentication");
            buyer.setFullName("Khách đồng thời " + suffix);
            buyer.setRole(Role.CUSTOMER);
            buyer.setEnabled(true);
            accounts.saveAndFlush(buyer);
            Category category = new Category();
            category.setName("Đồng thời " + suffix);
            categories.saveAndFlush(category);
            product = new Product();
            product.setCode("CONCURRENT-" + suffix);
            product.setName("PC đồng thời " + suffix);
            product.setCategory(category);
            product.setPrice(new BigDecimal("1000000.00"));
            product.setPurchasePrice(new BigDecimal("800000.00"));
            product.setStock(100);
            products.saveAndFlush(product);
        });
    }

    @Test
    void concurrentGuestAddsToSameSessionDoNotLoseAnyQuantity() throws Exception {
        MockHttpSession session = new MockHttpSession();
        ExecutorService executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 24; i++) {
                futures.add(executor.submit(() -> {
                    await(start);
                    carts.add(null, session, product.getId(), 1);
                }));
            }
            start.countDown();
            for (Future<?> future : futures)
                future.get(25, TimeUnit.SECONDS);
            assertThat(carts.view(null, session).count()).isEqualTo(24);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void failedGuestMergeRestoresSnapshotAndPreservesNewGuestAdditions() {
        MockHttpSession session = new MockHttpSession();
        carts.add(null, session, product.getId(), 2);

        tx.executeWithoutResult(status -> {
            carts.mergeGuest(buyer, session);
            assertThat(carts.view(null, session).count()).isZero();
            // A later guest addition must survive rollback of the claimed snapshot.
            carts.add(null, session, product.getId(), 1);
            status.setRollbackOnly();
        });

        assertThat(cartItems.findByAccountId(buyer.getId())).isEmpty();
        assertThat(carts.view(null, session).count()).isEqualTo(3);
        carts.mergeGuest(buyer, session);
        assertThat(cartItems.findByAccountIdAndProductId(buyer.getId(), product.getId()).orElseThrow().getQuantity()).isEqualTo(3);
        assertThat(carts.view(null, session).lines()).isEmpty();
    }

    @Test
    void twoSimultaneousLoginMergesCannotImportTheSameGuestSnapshotTwice() throws Exception {
        MockHttpSession session = new MockHttpSession();
        carts.add(null, session, product.getId(), 2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> first = executor.submit(() -> { await(start); carts.mergeGuest(buyer, session); });
            Future<?> second = executor.submit(() -> { await(start); carts.mergeGuest(buyer, session); });
            start.countDown();
            first.get(25, TimeUnit.SECONDS);
            second.get(25, TimeUnit.SECONDS);
            assertThat(cartItems.findByAccountId(buyer.getId())).hasSize(1);
            assertThat(cartItems.findByAccountIdAndProductId(buyer.getId(), product.getId()).orElseThrow().getQuantity()).isEqualTo(2);
            assertThat(carts.view(null, session).lines()).isEmpty();
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void checkoutRefreshesAnAccountCachedByOsivBeforeConcurrentLock() throws Exception {
        carts.add(auth(), new MockHttpSession(), product.getId(), 1);
        try (RequestPersistenceContext ignored = requestPersistenceContext()) {
            // Same first-level cache shape as AccountStatusFilter/CommonModelAdvice.
            assertThat(accounts.findById(buyer.getId()).orElseThrow().isEnabled()).isTrue();
            inAnotherRequest(() -> tx.executeWithoutResult(status -> 
                    accounts.findById(buyer.getId()).orElseThrow().setEnabled(false)));

            assertThatThrownBy(() -> orders.place(buyer, checkout()))
                    .isInstanceOf(AccessDeniedException.class);
        }
        assertThat(orderRepository.findByAccountIdOrderByCreatedAtDesc(buyer.getId())).isEmpty();
        assertThat(products.findById(product.getId()).orElseThrow().getStock()).isEqualTo(100);
        assertThat(cartItems.findByAccountId(buyer.getId())).hasSize(1);
    }

    @Test
    void authenticatedCartIncrementRefreshesItemCachedByHeaderCount() throws Exception {
        carts.add(auth(), new MockHttpSession(), product.getId(), 1);
        try (RequestPersistenceContext ignored = requestPersistenceContext()) {
            assertThat(carts.count(auth(), null)).isEqualTo(1);
            inAnotherRequest(() -> carts.add(auth(), new MockHttpSession(), product.getId(), 1));

            carts.add(auth(), new MockHttpSession(), product.getId(), 1);
        }
        assertThat(cartItems.findByAccountIdAndProductId(buyer.getId(), product.getId()).orElseThrow().getQuantity()).isEqualTo(3);
    }

    private RequestPersistenceContext requestPersistenceContext() {
        assertThat(TransactionSynchronizationManager.hasResource(entityManagerFactory)).isFalse();
        EntityManager manager = entityManagerFactory.createEntityManager();
        TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(manager));
        return new RequestPersistenceContext(manager);
    }

    private final class RequestPersistenceContext implements AutoCloseable {
        private final EntityManager manager;
        private RequestPersistenceContext(EntityManager manager) {
            this.manager = manager;
        }
        @Override public void close() {
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            manager.close();
        }
    }

    private void inAnotherRequest(Runnable work) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(work).get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS))
                throw new IllegalStateException("Concurrent test did not start.");
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interruption);
        }
    }

    private Authentication auth() {
        return new UsernamePasswordAuthenticationToken(buyer.getUsername(), "unused",
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
    }

    private CheckoutForm checkout() {
        CheckoutForm form = new CheckoutForm();
        form.setRecipient(buyer.getFullName());
        form.setPhone("0912345678");
        form.setAddress("Địa chỉ khách kiểm thử đồng thời");
        form.setPaymentMethod(PaymentMethod.COD);
        form.setRequestKey(UUID.randomUUID().toString());
        return form;
    }
}

