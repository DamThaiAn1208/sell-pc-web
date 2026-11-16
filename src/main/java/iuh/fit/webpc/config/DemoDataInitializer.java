package iuh.fit.webpc.config;

import iuh.fit.webpc.entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Optional demo fixture. It never overwrites existing business data.
 * All quantities, receipts, orders and movements are generated together.
 */
@Component
@ConditionalOnProperty(name = "app.seed-demo", havingValue = "true")
public class DemoDataInitializer implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);
    @PersistenceContext private EntityManager em;
    private final PasswordEncoder encoder;
    private final String adminPassword;
    private final String customerPassword;

    public DemoDataInitializer(PasswordEncoder encoder,
            @Value("${app.demo.admin-password}") String adminPassword,
            @Value("${app.demo.customer-password}") String customerPassword) {
        this.encoder = encoder;
        this.adminPassword = adminPassword;
        this.customerPassword = customerPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (count("UserAccount") > 0 || count("Category") > 0 || count("Product") > 0) {
            log.info("PCSPACE demo seed skipped: existing accounts, categories or products detected.");
            return;
        }
        if (adminPassword.isBlank() || customerPassword.isBlank()) {
            throw new IllegalArgumentException("Demo account passwords must be configured when app.seed-demo=true.");
        }
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).withNano(0);
        UserAccount admin = account("admin", "admin@pcspace.example", "Quản trị viên", Role.ADMIN, adminPassword, now);
        UserAccount customer = account("thaian", "thaian@pcspace.example", "Đàm Thái An", Role.CUSTOMER, customerPassword, now);
        customer.setPhone("0912345678");
        customer.setAddress("20 Nguyễn Kiệm, Gò Vấp, TP. Hồ Chí Minh");

        Category gaming = category("PC Gaming", null, 1);
        Category office = category("PC Văn phòng", null, 2);
        Category creator = category("PC đồ họa", null, 3);
        Category components = category("Linh kiện máy tính", null, 4);
        Category vga = category("VGA", components, 1);
        Category cpu = category("CPU", components, 2);
        category("RAM", components, 3);
        category("SSD", components, 4);

        Product nova = product("PC0001", "PC Gaming Nova R5", gaming, "PCSPACE",
                "AMD Ryzen 5 5600", "16GB DDR4", "GeForce RTX 4060 8GB", "SSD 512GB",
                "Ryzen 5 · RTX 4060 · 16GB · 512GB", "18990000", "/images/product-pc.svg", 5);
        Product gpu = product("PC0002", "GeForce RTX 4060 8GB", vga, "NVIDIA",
                null, null, "GeForce RTX 4060 8GB", null,
                "VGA · GDDR6 · PCIe 4.0", "7490000", "/images/product-gpu.svg", 5);
        Product intel = product("PC0003", "Intel Core i5-14400F", cpu, "Intel",
                "Intel Core i5-14400F", null, null, null,
                "CPU · 10 nhân · Socket LGA1700", "4590000", "/images/product-cpu.svg", 5);
        Product studio = product("PC0004", "PC Creator Studio", creator, "PCSPACE",
                "Intel Core i7-14700F", "32GB DDR5", "GeForce RTX 4070", "SSD 1TB",
                "Core i7 · RTX 4070 · 32GB · 1TB", "32990000", "/images/product-pc.svg", 3);
        Product orbit = product("PC0005", "PC Gaming Orbit R7", gaming, "PCSPACE",
                "AMD Ryzen 7 7700", "32GB DDR5", "GeForce RTX 4060 Ti", "SSD 1TB",
                "Ryzen 7 · RTX 4060 Ti · 32GB · 1TB", "26990000", "/images/product-pc.svg", 3);
        Product work = product("PC0006", "PC Office Essential", office, "PCSPACE",
                "Intel Core i5-12400", "16GB DDR4", "Intel UHD Graphics", "SSD 512GB",
                "Core i5 · 16GB · SSD 512GB", "9990000", "/images/product-pc.svg", 5);

        Supplier supplier = new Supplier();
        supplier.setName("Công ty phân phối Công Nghệ Việt");
        supplier.setEmail("demo-supplier@pcspace.example");
        supplier.setPhone("02812345678");
        supplier.setAddress("TP. Hồ Chí Minh (dữ liệu minh họa)");
        supplier.setActive(true);
        em.persist(supplier);

        Map<Product, Integer> opening = new LinkedHashMap<>();
        opening.put(nova, 20);
        opening.put(gpu, 30);
        opening.put(intel, 25);
        opening.put(orbit, 8);
        opening.put(work, 12);
        receipt("PN1021", "demo-receipt-opening", supplier, admin, opening, true, now.minusDays(30));
        // Creator Studio deliberately has stock 0, matching the out-of-stock design.
        studio.setStock(0);

        order("DH1021", customer, OrderStatus.COMPLETED, PaymentMethod.COD, false,
                Map.of(nova, 1, intel, 1), now.minusDays(5));
        order("DH1022", customer, OrderStatus.CANCELLED, PaymentMethod.COD, false,
                Map.of(gpu, 1), now.minusDays(4));
        order("DH1023", customer, OrderStatus.APPROVED, PaymentMethod.COD, false,
                Map.of(nova, 1), now.minusDays(2));
        order("DH1024", customer, OrderStatus.SHIPPING, PaymentMethod.COD, false,
                Map.of(gpu, 1), now.minusDays(1));
        order("DH1025", customer, OrderStatus.PENDING, PaymentMethod.COD, false,
                Map.of(nova, 1), now.minusHours(1));
        order("DH1026", customer, OrderStatus.CANCELLED, PaymentMethod.BANK_TRANSFER, true,
                Map.of(gpu, 1), now.minusHours(3));
        order("DH1027", customer, OrderStatus.PENDING, PaymentMethod.BANK_TRANSFER, false,
                Map.of(intel, 1), now.minusHours(2));

        receipt("PN1022", "demo-receipt-draft", supplier, admin, Map.of(gpu, 5), false, now.minusMinutes(30));
        em.flush();
        log.info("PCSPACE demo seed created: admin, thaian, 6 products, 7 orders, 2 stock receipts. RAM category is intentionally empty.");
    }

    private long count(String entity) {
        return em.createQuery("select count(e) from " + entity + " e", Long.class).getSingleResult();
    }

    private UserAccount account(String username, String email, String name, Role role,
                                String password, LocalDateTime now) {
        UserAccount account = new UserAccount();
        account.setUsername(username);
        account.setEmail(email);
        account.setFullName(name);
        account.setPasswordHash(encoder.encode(password));
        account.setRole(role);
        account.setEnabled(true);
        account.setCreatedAt(now.minusDays(45));
        em.persist(account);
        return account;
    }

    private Category category(String name, Category parent, int order) {
        Category category = new Category();
        category.setName(name);
        category.setParent(parent);
        category.setSortOrder(order);
        category.setActive(true);
        em.persist(category);
        return category;
    }

    private Product product(String code, String name, Category category, String brand,
                            String cpu, String ram, String gpu, String storage,
                            String summary, String price, String image, int threshold) {
        Product product = new Product();
        product.setCode(code);
        product.setName(name);
        product.setCategory(category);
        product.setBrand(brand);
        product.setCpu(cpu);
        product.setRam(ram);
        product.setGpu(gpu);
        product.setStorage(storage);
        product.setConfigSummary(summary);
        product.setDescription(name + " là lựa chọn phù hợp cho học tập, làm việc và giải trí. "
                + "Sản phẩm chính hãng, thông tin cấu hình và giá bán minh bạch. "
                + "Dữ liệu này dùng để trình diễn ứng dụng PCSPACE.");
        product.setPrice(new BigDecimal(price));
        product.setPurchasePrice(product.getPrice().multiply(new BigDecimal("0.80")).setScale(2));
        product.setImageUrl(image);
        product.getImages().add(image);
        product.setStock(0);
        product.setLowStockThreshold(threshold);
        product.setActive(true);
        em.persist(product);
        return product;
    }

    private void receipt(String code, String key, Supplier supplier, UserAccount admin,
                         Map<Product, Integer> lines, boolean confirmed, LocalDateTime time) {
        StockReceipt receipt = new StockReceipt();
        receipt.setCode(code);
        receipt.setRequestKey(key);
        receipt.setSupplier(supplier);
        receipt.setCreatedBy(admin);
        receipt.setCreatedAt(time);
        receipt.setConfirmed(confirmed);
        receipt.setConfirmedAt(confirmed ? time.plusMinutes(5) : null);
        receipt.setTotal(BigDecimal.ZERO);
        for (Map.Entry<Product, Integer> entry : lines.entrySet()) {
            Product product = entry.getKey();
            StockReceiptItem item = new StockReceiptItem();
            item.setReceipt(receipt);
            item.setProduct(product);
            item.setQuantity(entry.getValue());
            item.setUnitCost(product.getPurchasePrice());
            item.setLineTotal(item.getUnitCost().multiply(BigDecimal.valueOf(item.getQuantity())));
            receipt.getItems().add(item);
            receipt.setTotal(receipt.getTotal().add(item.getLineTotal()));
            if (confirmed) {
                product.setStock(product.getStock() + item.getQuantity());
                movement(product, item.getQuantity(), code, "Nhập hàng theo phiếu nhập", admin.getUsername(), receipt.getConfirmedAt());
            }
        }
        em.persist(receipt);
    }

    private void order(String code, UserAccount customer, OrderStatus status,
                       PaymentMethod method, boolean paidBankCancellation,
                       Map<Product, Integer> lines, LocalDateTime time) {
        CustomerOrder order = new CustomerOrder();
        order.setCode(code);
        order.setRequestKey("demo-order-" + code);
        order.setAccount(customer);
        order.setRecipient(customer.getFullName());
        order.setPhone(customer.getPhone());
        order.setAddress(customer.getAddress());
        order.setNote("Đơn hàng mẫu để kiểm thử nghiệp vụ.");
        order.setPaymentMethod(method);
        order.setPaymentStatus(status == OrderStatus.COMPLETED ? PaymentStatus.PAID
                : paidBankCancellation ? PaymentStatus.REFUND_PENDING : PaymentStatus.UNPAID);
        order.setStatus(status);
        order.setCreatedAt(time);
        order.setCompletedAt(status == OrderStatus.COMPLETED ? time.plusHours(3) : null);
        order.setStockRestored(status == OrderStatus.CANCELLED);
        order.setTotal(BigDecimal.ZERO);
        for (Map.Entry<Product, Integer> entry : lines.entrySet()) {
            Product product = entry.getKey();
            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setProduct(product);
            item.setProductName(product.getName());
            item.setConfigSummary(product.getConfigSummary());
            item.setUnitPrice(product.getPrice());
            item.setQuantity(entry.getValue());
            item.setLineTotal(item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())));
            order.getItems().add(item);
            order.setTotal(order.getTotal().add(item.getLineTotal()));
            product.setStock(product.getStock() - item.getQuantity());
            movement(product, -item.getQuantity(), code, "Đặt hàng", customer.getUsername(), time);
            if (status == OrderStatus.CANCELLED) {
                product.setStock(product.getStock() + item.getQuantity());
                movement(product, item.getQuantity(), code, "Hoàn tồn khi hủy đơn", "admin", time.plusHours(1));
            }
        }
        event(order, OrderStatus.PENDING, customer.getUsername(), "Khách hàng tạo đơn", time);
        if (status == OrderStatus.APPROVED || status == OrderStatus.SHIPPING || status == OrderStatus.COMPLETED
                || paidBankCancellation) {
            event(order, OrderStatus.APPROVED, "admin",
                    paidBankCancellation ? "Đã đối soát đủ tiền chuyển khoản" : "Quản trị viên duyệt đơn", time.plusMinutes(20));
        }
        if (status == OrderStatus.SHIPPING || status == OrderStatus.COMPLETED) {
            event(order, OrderStatus.SHIPPING, "admin", "Bắt đầu giao hàng", time.plusHours(1));
        }
        if (status == OrderStatus.COMPLETED) {
            event(order, OrderStatus.COMPLETED, "admin", "Giao hàng và thu tiền thành công", order.getCompletedAt());
        }
        if (status == OrderStatus.CANCELLED) {
            event(order, OrderStatus.CANCELLED, "admin",
                    paidBankCancellation ? "Khách yêu cầu hủy; cần hoàn tiền chuyển khoản thủ công"
                            : "Khách yêu cầu hủy; đã hoàn tồn", time.plusHours(1));
        }
        em.persist(order);
    }

    private void event(CustomerOrder order, OrderStatus status, String actor, String note, LocalDateTime time) {
        OrderEvent event = new OrderEvent();
        event.setOrder(order);
        event.setStatus(status);
        event.setActor(actor);
        event.setNote(note);
        event.setCreatedAt(time);
        order.getHistory().add(event);
    }

    private void movement(Product product, int delta, String reference, String reason, String actor, LocalDateTime time) {
        StockMovement movement = new StockMovement();
        movement.setProduct(product);
        movement.setDelta(delta);
        movement.setBalance(product.getStock());
        movement.setReference(reference);
        movement.setReason(reason);
        movement.setActor(actor);
        movement.setCreatedAt(time);
        em.persist(movement);
    }
}

