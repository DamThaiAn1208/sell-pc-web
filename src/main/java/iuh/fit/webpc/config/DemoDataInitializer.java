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
import java.util.List;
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
        boolean populated = count("UserAccount") > 0 || count("Category") > 0 || count("Product") > 0;
        organiseCategories();
        if (populated) {
            addRealCatalogIfMissing();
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

        Catalog catalog = realCatalog();
        Product r5 = catalog.r5(), gpu = catalog.gpu(), evo = catalog.evo(), ram = catalog.ram();

        Supplier supplier = new Supplier();
        supplier.setName("Công ty phân phối Công Nghệ Việt");
        supplier.setEmail("demo-supplier@pcspace.example");
        supplier.setPhone("02812345678");
        supplier.setAddress("TP. Hồ Chí Minh (dữ liệu minh họa)");
        supplier.setActive(true);
        em.persist(supplier);

        receipt("PN1021", "demo-receipt-opening", supplier, admin, openingStock(catalog), true, now.minusDays(30));
        // Ryzen 7 7800X3D deliberately has stock 0, matching the out-of-stock design.

        order("DH1021", customer, OrderStatus.COMPLETED, PaymentMethod.COD, false,
                Map.of(r5, 1, ram, 1), now.minusDays(5));
        order("DH1022", customer, OrderStatus.CANCELLED, PaymentMethod.COD, false,
                Map.of(gpu, 1), now.minusDays(4));
        order("DH1023", customer, OrderStatus.APPROVED, PaymentMethod.COD, false,
                Map.of(r5, 1), now.minusDays(2));
        order("DH1024", customer, OrderStatus.SHIPPING, PaymentMethod.COD, false,
                Map.of(gpu, 1), now.minusDays(1));
        order("DH1025", customer, OrderStatus.PENDING, PaymentMethod.COD, false,
                Map.of(r5, 1), now.minusHours(1));
        order("DH1026", customer, OrderStatus.CANCELLED, PaymentMethod.BANK_TRANSFER, true,
                Map.of(gpu, 1), now.minusHours(3));
        order("DH1027", customer, OrderStatus.PENDING, PaymentMethod.BANK_TRANSFER, false,
                Map.of(evo, 1), now.minusHours(2));

        receipt("PN1022", "demo-receipt-draft", supplier, admin, Map.of(gpu, 5), false, now.minusMinutes(30));
        em.flush();
        log.info("PCSPACE demo seed created: admin, thaian, 7 real products, 7 orders, 2 stock receipts.");
    }

    private record Catalog(Product r5, Product r7x3d, Product r9700, Product gpu, Product evo, Product pro, Product ram) {}

    private static final String PRICE_NOTE = " Giá bán là giá tham khảo dùng cho bản demo, chưa được đối chiếu với giá thị trường hiện tại.";
    private static final String SPEC_NOTE = " Thông số theo trang sản phẩm của nhà sản xuất.";

    private static final String LEGACY_ROOT = "Linh kiện máy tính";
    private static final String CORE_GROUP = "Main, CPU, VGA";
    private static final String STORAGE_GROUP = "Ổ cứng, RAM, Thẻ nhớ";

    /**
     * Builds the component menu tree on an empty database, or once on a database that still has the old single root.
     * Any other existing tree belongs to the administrator and is left alone.
     */
    private void organiseCategories() {
        Category legacy = em.createQuery("select c from Category c where c.name = :n and c.parent is null", Category.class)
                .setParameter("n", LEGACY_ROOT).getResultList().stream().findFirst().orElse(null);
        if (legacy == null && count("Category") > 0) return;
        Map<String, List<String>> tree = new LinkedHashMap<>();
        tree.put(CORE_GROUP, List.of("Mainboard", "CPU", "VGA"));
        tree.put("Case, Nguồn, Tản nhiệt", List.of("Case", "Nguồn máy tính", "Tản nhiệt"));
        tree.put(STORAGE_GROUP, List.of("RAM", "SSD", "HDD", "Thẻ nhớ / USB"));
        int groupOrder = 1;
        for (var entry : tree.entrySet()) {
            Category group = findOrCreateCategory(entry.getKey(), null, groupOrder++);
            int order = 1;
            for (String name : entry.getValue()) {
                Category existing = legacy == null ? null : child(name, legacy);
                if (existing == null) {
                    findOrCreateCategory(name, group, order++);
                } else {
                    existing.setParent(group);
                    existing.setSortOrder(order++);
                }
            }
        }
        if (legacy == null) return;
        em.flush();
        long used = em.createQuery("select count(c) from Category c where c.parent = :p", Long.class).setParameter("p", legacy).getSingleResult()
                + em.createQuery("select count(p) from Product p where p.category = :p", Long.class).setParameter("p", legacy).getSingleResult();
        if (used == 0) em.remove(legacy);
    }

    private Category child(String name, Category parent) {
        return em.createQuery("select c from Category c where c.name = :n and c.parent = :p", Category.class)
                .setParameter("n", name).setParameter("p", parent).getResultList().stream().findFirst().orElse(null);
    }

    /** Finds or creates the categories and products, so it is safe on both empty and populated databases. */
    private Catalog realCatalog() {
        Category core = findOrCreateCategory(CORE_GROUP, null, 1);
        Category storage = findOrCreateCategory(STORAGE_GROUP, null, 3);
        Category cpu = findOrCreateCategory("CPU", core, 2);
        Category vga = findOrCreateCategory("VGA", core, 3);
        Category ram = findOrCreateCategory("RAM", storage, 1);
        Category ssd = findOrCreateCategory("SSD", storage, 2);
        return new Catalog(
            product("CPU-AMD-R5-7600X", "AMD Ryzen 5 7600X", cpu, "AMD",
                    "AMD Ryzen 5 7600X", null, null, null,
                    "CPU · 6 nhân 12 luồng · Socket AM5 · L3 32MB · TDP 105W", "5490000",
                    "/images/products/amd-ryzen-5-7600x.jpg", 5,
                    "Bộ xử lý AMD Ryzen 5 7600X: 12 luồng, bộ nhớ đệm L3 32MB, TDP mặc định 105W, socket AM5, hỗ trợ RAM DDR5, có đồ họa tích hợp AMD Radeon." + SPEC_NOTE + PRICE_NOTE),
            product("CPU-AMD-R7-7800X3D", "AMD Ryzen 7 7800X3D", cpu, "AMD",
                    "AMD Ryzen 7 7800X3D", null, null, null,
                    "CPU · 8 nhân 16 luồng · Socket AM5 · L3 96MB · TDP 120W", "11990000",
                    "/images/products/amd-ryzen-7-7800x3d.jpg", 5,
                    "Bộ xử lý AMD Ryzen 7 7800X3D với công nghệ 3D V-Cache: 16 luồng, bộ nhớ đệm L3 96MB, TDP mặc định 120W, socket AM5, hỗ trợ RAM DDR5." + SPEC_NOTE + PRICE_NOTE),
            product("CPU-AMD-R7-9700X", "AMD Ryzen 7 9700X", cpu, "AMD",
                    "AMD Ryzen 7 9700X", null, null, null,
                    "CPU · 8 nhân 16 luồng · Socket AM5 · L3 32MB · TDP 65W", "9490000",
                    "/images/products/amd-ryzen-7-9700x.jpg", 5,
                    "Bộ xử lý AMD Ryzen 7 9700X dòng 9000: 16 luồng, bộ nhớ đệm L3 32MB, TDP mặc định 65W, socket AM5, hỗ trợ RAM DDR5." + SPEC_NOTE + PRICE_NOTE),
            product("VGA-AMD-RX7600XT", "AMD Radeon RX 7600 XT 16GB", vga, "AMD",
                    null, null, "AMD Radeon RX 7600 XT 16GB", null,
                    "VGA · 16GB GDDR6 · 128-bit · 2048 Stream Processor · 32 Compute Unit", "8990000",
                    "/images/products/amd-radeon-rx-7600-xt.jpg", 5,
                    "Card đồ họa AMD Radeon RX 7600 XT: 16GB GDDR6, giao tiếp bộ nhớ 128-bit, 2048 Stream Processor, 32 Compute Unit. Ảnh là thiết kế tham chiếu của AMD; mẫu của hãng đối tác có thể khác ngoại hình." + SPEC_NOTE + PRICE_NOTE),
            product("SSD-SAM-990EVO-1TB", "Samsung 990 EVO NVMe M.2 1TB (MZ-V9E1T0BW)", ssd, "Samsung",
                    null, null, null, "SSD NVMe M.2 1TB",
                    "SSD · 1TB · PCIe 4.0 x4 / 5.0 x2 · NVMe 2.0 · M.2 2280", "2590000",
                    "/images/products/samsung-990-evo-1tb.webp", 5,
                    "SSD Samsung 990 EVO dung lượng 1TB, chuẩn M.2 NVMe, giao tiếp PCIe 4.0 x4 / 5.0 x2, NVMe 2.0." + SPEC_NOTE + PRICE_NOTE),
            product("SSD-SAM-990PRO-1TB", "Samsung 990 PRO NVMe M.2 1TB (MZ-V9P1T0BW)", ssd, "Samsung",
                    null, null, null, "SSD NVMe M.2 1TB",
                    "SSD · 1TB · PCIe 4.0 · NVMe · M.2 2280", "3990000",
                    "/images/products/samsung-990-pro-1tb.webp", 5,
                    "SSD Samsung 990 PRO dung lượng 1TB, chuẩn M.2 NVMe, giao tiếp PCIe 4.0." + SPEC_NOTE + PRICE_NOTE),
            product("RAM-COR-VENG-D5-32G-5600", "Corsair Vengeance DDR5 32GB (2x16GB) 5600MT/s CL36 (CMK32GX5M2B5600C36)", ram, "Corsair",
                    null, "32GB DDR5-5600", null, null,
                    "RAM · DDR5 · 2x16GB · 5600MT/s · CL36", "2990000",
                    "/images/products/corsair-vengeance-ddr5-32gb.webp", 5,
                    "Bộ nhớ Corsair Vengeance DDR5 kit 2x16GB (32GB), tốc độ kiểm thử 5600MT/s, độ trễ CL36. Ảnh minh họa dòng Vengeance DDR5 màu đen." + SPEC_NOTE + PRICE_NOTE));
    }

    private Map<Product, Integer> openingStock(Catalog c) {
        Map<Product, Integer> opening = new LinkedHashMap<>();
        opening.put(c.r5(), 20);
        opening.put(c.gpu(), 30);
        opening.put(c.evo(), 25);
        opening.put(c.r9700(), 8);
        opening.put(c.ram(), 12);
        opening.put(c.pro(), 6);
        return opening;
    }

    /** Existing databases keep their data: the real catalog is added once and legacy placeholder products are hidden. */
    private void addRealCatalogIfMissing() {
        boolean present = !em.createQuery("select p.id from Product p where p.code = 'CPU-AMD-R5-7600X'", Long.class)
                .setMaxResults(1).getResultList().isEmpty();
        if (present) {
            log.info("PCSPACE demo seed skipped: real catalog already present.");
            return;
        }
        List<UserAccount> admins = em.createQuery("select u from UserAccount u where u.role = :r order by u.id", UserAccount.class)
                .setParameter("r", Role.ADMIN).setMaxResults(1).getResultList();
        if (admins.isEmpty()) {
            log.info("PCSPACE demo seed skipped: no admin account to own the stock receipt.");
            return;
        }
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).withNano(0);
        Catalog catalog = realCatalog();
        Supplier supplier = em.createQuery("select s from Supplier s order by s.id", Supplier.class)
                .setMaxResults(1).getResultList().stream().findFirst().orElseGet(() -> {
                    Supplier created = new Supplier();
                    created.setName("Nhà phân phối linh kiện (dữ liệu minh họa)");
                    created.setActive(true);
                    em.persist(created);
                    return created;
                });
        receipt("PN2001", "demo-receipt-real-catalog", supplier, admins.get(0), openingStock(catalog), true, now);
        int hidden = em.createQuery("update Product p set p.active = false where p.code in ('PC0001','PC0002','PC0003','PC0004','PC0005','PC0006') and p.active = true")
                .executeUpdate();
        log.info("PCSPACE real catalog added: 7 products; {} legacy placeholder products hidden.", hidden);
    }

    private Category findOrCreateCategory(String name, Category parent, int order) {
        String jpql = "select c from Category c where c.name = :n and " + (parent == null ? "c.parent is null" : "c.parent = :p");
        var query = em.createQuery(jpql, Category.class).setParameter("n", name);
        if (parent != null) query.setParameter("p", parent);
        return query.setMaxResults(1).getResultList().stream().findFirst().orElseGet(() -> category(name, parent, order));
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
                            String summary, String price, String image, int threshold, String description) {
        List<Product> existing = em.createQuery("select p from Product p where p.code = :c", Product.class)
                .setParameter("c", code).setMaxResults(1).getResultList();
        if (!existing.isEmpty()) return existing.get(0);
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
        product.setDescription(description);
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

