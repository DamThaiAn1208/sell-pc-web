package iuh.fit.webpc.service;

import iuh.fit.webpc.dto.AdminForms.*;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Predicate;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional(readOnly = true)
public class AdminService {
    private final ProductRepository products;
    private final CategoryRepository categories;
    private final UserAccountRepository accounts;
    private final CustomerOrderRepository orders;
    private final StockReceiptRepository receipts;
    private final SupplierRepository suppliers;
    private final StockMovementRepository movements;
    private final EntityManager em;
    private final Path uploadDirectory;
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    public AdminService(ProductRepository products, CategoryRepository categories,
                        UserAccountRepository accounts, CustomerOrderRepository orders,
                        StockReceiptRepository receipts, SupplierRepository suppliers,
                        StockMovementRepository movements, EntityManager em,
                        @Value("${app.upload-dir:./uploads}") String uploadDirectory) {
        this.products = products; this.categories = categories; this.accounts = accounts;
        this.orders = orders; this.receipts = receipts; this.suppliers = suppliers;
        this.movements = movements; this.em = em;
        this.uploadDirectory = Path.of(uploadDirectory).toAbsolutePath().normalize();
    }

    public Map<String, Object> dashboard() {
        List<Product> allProducts = products.findAll();
        List<CustomerOrder> allOrders = orders.findAll();
        LocalDate currentMonth = LocalDate.now(ZONE).withDayOfMonth(1);
        LocalDate nextMonth = currentMonth.plusMonths(1);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("revenue", allOrders.stream().filter(o -> o.status == OrderStatus.COMPLETED && o.completedAt != null
                        && !o.completedAt.toLocalDate().isBefore(currentMonth) && o.completedAt.toLocalDate().isBefore(nextMonth))
                .map(o -> o.total).reduce(BigDecimal.ZERO, BigDecimal::add));
        result.put("orderCount", (long) allOrders.size());
        result.put("productCount", (long) allProducts.size());
        result.put("lowStockCount", allProducts.stream().filter(p -> p.active && p.stock <= p.lowStockThreshold).count());
        result.put("accountCount", accounts.count());
        result.put("pendingCount", allOrders.stream().filter(o -> o.status == OrderStatus.PENDING).count());
        return result;
    }

    public List<CustomerOrder> recentOrders() {
        return orders.findAll(Sort.by(Sort.Direction.DESC, "createdAt")).stream().limit(6).toList();
    }

    public List<Product> lowStock() {
        return products.findAll().stream().filter(p -> p.active && p.stock <= p.lowStockThreshold)
                .sorted(Comparator.comparingInt(p -> p.stock)).limit(8).toList();
    }

    public List<Product> allProducts() { return products.findAll(Sort.by("name")); }
    public List<Category> allCategories() { return categories.findAll(Sort.by("sortOrder", "name")); }
    public List<Supplier> allSuppliers() { return suppliers.findAll(Sort.by("name")); }

    public Product product(Long id) {
        return products.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy sản phẩm."));
    }

    public Category category(Long id) {
        return categories.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy loại sản phẩm."));
    }

    public UserAccount account(Long id) {
        return accounts.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy tài khoản."));
    }

    public Page<Product> productPage(String q, Long categoryId, String state, int page) {
        return page(products.findAll().stream()
                .filter(p -> contains(q, p.name, p.code, p.brand))
                .filter(p -> categoryId == null || (p.category != null && Objects.equals(p.category.id, categoryId)))
                .filter(p -> !"active".equals(state) || p.active)
                .filter(p -> !"stopped".equals(state) || !p.active)
                .sorted(Comparator.comparing((Product p) -> p.id).reversed()).toList(), page);
    }

    @Transactional
    public Product saveProduct(ProductForm f, MultipartFile image) {
        String code = f.code == null || f.code.isBlank()
                ? (f.id == null ? "PC" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT) : product(f.id).code)
                : required(f.code, "Mã sản phẩm", 40).toUpperCase(Locale.ROOT);
        String name = required(f.name, "Tên sản phẩm", 180);
        if (!code.matches("[A-Z0-9_-]{2,40}")) throw new BusinessException("Mã sản phẩm chỉ gồm chữ, số, dấu gạch ngang và gạch dưới.");
        if (f.categoryId == null) throw new BusinessException("Vui lòng chọn loại sản phẩm.");
        Category cat = category(f.categoryId);
        if (f.active && !cat.active) throw new BusinessException("Không thể kinh doanh sản phẩm thuộc loại đang ngừng hoạt động.");
        BigDecimal price = money(f.price, "Giá bán", false);
        if (f.lowStockThreshold < 0 || f.lowStockThreshold > 1000000) throw new BusinessException("Ngưỡng cảnh báo phải từ 0 đến 1.000.000.");
        products.findByCode(code).filter(p -> !Objects.equals(p.id, f.id)).ifPresent(p -> {
            throw new BusinessException("Mã sản phẩm đã tồn tại.");
        });
        Product p = f.id == null ? new Product() : products.lockById(f.id)
                .orElseThrow(() -> new BusinessException("Không tìm thấy sản phẩm."));
        if (f.id != null) em.refresh(p, LockModeType.PESSIMISTIC_WRITE);
        p.code = code; p.name = name; p.category = cat;
        p.brand = optional(f.brand, 100); p.cpu = optional(f.cpu, 150);
        p.ram = optional(f.ram, 100); p.gpu = optional(f.gpu, 150);
        p.storage = optional(f.storage, 150); p.configSummary = optional(f.configSummary, 500);
        p.description = optional(f.description, 20000); p.price = price;
        p.active = f.active; p.lowStockThreshold = f.lowStockThreshold;
        if (p.purchasePrice == null) p.purchasePrice = BigDecimal.ZERO;
        p.imageUrl = localImagePath(f.imageUrl == null || f.imageUrl.isBlank() ? "/images/product-pc.svg" : f.imageUrl);
        List<String> additional = new ArrayList<>();
        if (f.additionalImages != null && !f.additionalImages.isBlank()) {
            for (String item : f.additionalImages.split("[\\r\\n]+")) {
                if (!item.isBlank()) additional.add(localImagePath(item));
            }
        }
        if (additional.size() > 10) throw new BusinessException("Tối đa 10 ảnh bổ sung cho một sản phẩm.");
        if (image != null && !image.isEmpty()) p.imageUrl = storeImage(image);
        p.images.clear(); p.images.addAll(additional.stream().distinct().toList());
        return products.saveAndFlush(p);
    }

    private String localImagePath(String value) {
        String path = value.trim();
        if (!(path.startsWith("/images/") || path.startsWith("/uploads/")) || path.contains("..") || path.contains("\\")
                || !path.matches("/[A-Za-z0-9/_ .-]+")) {
            throw new BusinessException("Ảnh phải là đường dẫn /images/ hoặc /uploads/ hợp lệ trong ứng dụng.");
        }
        return path;
    }

    private String storeImage(MultipartFile upload) {
        if (upload.getSize() > 5 * 1024 * 1024) throw new BusinessException("Ảnh không được lớn hơn 5 MB.");
        String contentType = upload.getContentType();
        if (!Set.of("image/png", "image/jpeg", "image/gif").contains(contentType == null ? "" : contentType))
            throw new BusinessException("Chỉ chấp nhận ảnh PNG, JPEG hoặc GIF.");
        try {
            BufferedImage decoded = ImageIO.read(upload.getInputStream());
            if (decoded == null || decoded.getWidth() > 8000 || decoded.getHeight() > 8000)
                throw new BusinessException("Tệp không phải ảnh hợp lệ hoặc kích thước ảnh quá lớn.");
            Files.createDirectories(uploadDirectory);
            String name = UUID.randomUUID() + ".png";
            Path target = uploadDirectory.resolve(name).normalize();
            if (!target.startsWith(uploadDirectory)) throw new BusinessException("Đường dẫn ảnh không hợp lệ.");
            ImageIO.write(decoded, "png", target.toFile());
            return "/uploads/" + name;
        } catch (IOException ex) {
            throw new BusinessException("Không thể lưu ảnh. Vui lòng kiểm tra thư mục uploads.");
        }
    }

    @Transactional
    public void deleteProduct(Long id) {
        Product p = products.lockById(id).orElseThrow(() -> new BusinessException("Không tìm thấy sản phẩm."));
        em.refresh(p, LockModeType.PESSIMISTIC_WRITE);
        for (String entity : List.of("OrderItem", "StockReceiptItem", "StockMovement", "CartItem")) {
            Long references = em.createQuery("select count(x) from " + entity + " x where x.product.id = :id", Long.class)
                    .setParameter("id", id).getSingleResult();
            if (references > 0) throw new BusinessException("Sản phẩm có lịch sử giao dịch hoặc đang trong giỏ hàng. Hãy chọn ngừng kinh doanh.");
        }
        products.delete(p);
    }

    @Transactional
    public void saveCategory(CategoryForm f) {
        String name = required(f.name, "Tên loại sản phẩm", 120);
        // Lock the hierarchy so concurrent moves cannot create a cycle.
        List<Category> hierarchy = em.createQuery("select c from Category c order by c.id", Category.class)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        hierarchy.forEach(c -> em.refresh(c, LockModeType.PESSIMISTIC_WRITE));
        Category c = f.id == null ? new Category() : category(f.id);
        Category parent = f.parentId == null ? null : category(f.parentId);
        Set<Long> visited = new HashSet<>();
        for (Category ancestor = parent; ancestor != null; ancestor = ancestor.parent) {
            if (!visited.add(ancestor.id) || Objects.equals(ancestor.id, c.id))
                throw new BusinessException("Danh mục cha không hợp lệ: không được tạo vòng lặp.");
        }
        boolean duplicate = hierarchy.stream().anyMatch(other -> !Objects.equals(other.id, c.id)
                && other.name.equalsIgnoreCase(name)
                && Objects.equals(other.parent == null ? null : other.parent.id, f.parentId));
        if (duplicate) throw new BusinessException("Tên loại đã tồn tại trong cùng danh mục cha.");
        if (f.sortOrder < 0 || f.sortOrder > 100000) throw new BusinessException("Thứ tự hiển thị phải từ 0 đến 100.000.");
        c.name = name; c.parent = parent; c.sortOrder = f.sortOrder; c.active = f.active;
        categories.saveAndFlush(c);
    }

    @Transactional
    public void deleteCategory(Long id) {
        Category c = em.find(Category.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (c == null) throw new BusinessException("Không tìm thấy loại sản phẩm.");
        if (categories.existsByParentId(id)) throw new BusinessException("Loại sản phẩm vẫn còn danh mục con.");
        long references = em.createQuery("select count(p) from Product p where p.category.id = :id", Long.class)
                .setParameter("id", id).getSingleResult();
        if (references > 0) throw new BusinessException("Loại sản phẩm vẫn còn sản phẩm, không thể xóa.");
        categories.delete(c);
    }

    public Page<CustomerOrder> orderPage(String q, OrderStatus status, LocalDate from, LocalDate to, int page) {
        validateDates(from, to);
        return page(orders.findAll().stream()
                .filter(o -> contains(q, o.code, o.recipient, o.phone, o.account.username))
                .filter(o -> status == null || o.status == status)
                .filter(o -> within(o.createdAt, from, to))
                .sorted(Comparator.comparing((CustomerOrder o) -> o.createdAt).reversed()).toList(), page);
    }

    public Page<Product> stockPage(String q, String state, int page) {
        Predicate<Product> stateFilter = switch (state == null ? "" : state) {
            case "empty" -> p -> p.stock == 0;
            case "low" -> p -> p.stock > 0 && p.stock <= p.lowStockThreshold;
            case "available" -> p -> p.stock > p.lowStockThreshold;
            default -> p -> true;
        };
        return page(products.findAll().stream().filter(p -> contains(q, p.code, p.name))
                .filter(stateFilter).sorted(Comparator.comparingInt(p -> p.stock)).toList(), page);
    }

    public List<StockMovement> recentMovements() {
        return movements.findAll(Sort.by(Sort.Direction.DESC, "createdAt", "id")).stream().limit(20).toList();
    }

    @Transactional
    public void updateThreshold(Long id, int threshold) {
        if (threshold < 0 || threshold > 1000000) throw new BusinessException("Ngưỡng cảnh báo phải từ 0 đến 1.000.000.");
        Product p = products.lockById(id).orElseThrow(() -> new BusinessException("Không tìm thấy sản phẩm."));
        em.refresh(p, LockModeType.PESSIMISTIC_WRITE);
        p.lowStockThreshold = threshold;
    }

    public Page<StockReceipt> receiptPage(String q, int page) {
        return page(receipts.findAll().stream().filter(r -> contains(q, r.code, r.supplier.name))
                .sorted(Comparator.comparing((StockReceipt r) -> r.createdAt).reversed()).toList(), page);
    }

    public StockReceipt receipt(Long id) {
        return receipts.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy phiếu nhập."));
    }

    @Transactional
    public StockReceipt confirmReceipt(Long id, UserAccount actor) {
        UserAccount lockedActor = accounts.lockById(actor.id).orElseThrow(() -> new BusinessException("Tài khoản không tồn tại."));
        em.refresh(lockedActor, LockModeType.PESSIMISTIC_WRITE);
        if (!lockedActor.enabled || lockedActor.role != Role.ADMIN) throw new BusinessException("Tài khoản không có quyền nhập kho.");
        StockReceipt receipt = receipts.lockById(id).orElseThrow(() -> new BusinessException("Không tìm thấy phiếu nhập."));
        em.refresh(receipt, LockModeType.PESSIMISTIC_WRITE);
        if (receipt.confirmed) return receipt;
        if (receipt.items.isEmpty()) throw new BusinessException("Phiếu nhập chưa có sản phẩm.");
        if (!receipt.supplier.active) throw new BusinessException("Nhà cung cấp đã ngừng hoạt động.");
        LocalDateTime confirmedAt = LocalDateTime.now(ZONE);
        for (StockReceiptItem item : receipt.items.stream().sorted(Comparator.comparing(i -> i.product.id)).toList()) {
            if (item.quantity <= 0) throw new BusinessException("Số lượng phiếu nhập không hợp lệ.");
            money(item.unitCost, "Đơn giá nhập", true);
            Product product = products.lockById(item.product.id).orElseThrow(() -> new BusinessException("Sản phẩm không còn tồn tại."));
            em.refresh(product, LockModeType.PESSIMISTIC_WRITE);
            if (product.stock > 10000000 - item.quantity) throw new BusinessException("Số lượng tồn kho vượt giới hạn cho phép.");
            product.stock += item.quantity; product.purchasePrice = item.unitCost;
            StockMovement movement = new StockMovement(); movement.product = product;
            movement.delta = item.quantity; movement.balance = product.stock;
            movement.reference = receipt.code; movement.reason = "Xác nhận phiếu nhập từ " + receipt.supplier.name;
            movement.actor = actor.username; movement.createdAt = confirmedAt; movements.save(movement);
        }
        receipt.confirmed = true; receipt.confirmedAt = confirmedAt;
        return receipts.saveAndFlush(receipt);
    }

    @Transactional
    public StockReceipt receive(ReceiptForm f, UserAccount actor) {
        if (f.requestKey == null || !f.requestKey.matches("[A-Za-z0-9_-]{16,64}"))
            throw new BusinessException("Phiên lập phiếu không hợp lệ. Vui lòng mở lại trang nhập hàng.");
        UserAccount lockedActor = accounts.lockById(actor.id).orElseThrow(() -> new BusinessException("Tài khoản không tồn tại."));
        em.refresh(lockedActor, LockModeType.PESSIMISTIC_WRITE);
        if (!lockedActor.enabled || lockedActor.role != Role.ADMIN) throw new BusinessException("Tài khoản không có quyền nhập kho.");
        Optional<StockReceipt> existing = receipts.findByRequestKey(f.requestKey);
        if (existing.isPresent()) {
            if (!Objects.equals(existing.get().createdBy.id, actor.id)) throw new BusinessException("Phiếu nhập không thuộc phiên của bạn.");
            return existing.get();
        }
        if (f.supplierId == null) throw new BusinessException("Vui lòng chọn nhà cung cấp.");
        Supplier supplier = suppliers.findById(f.supplierId).filter(s -> s.active)
                .orElseThrow(() -> new BusinessException("Nhà cung cấp không tồn tại hoặc đã ngừng hoạt động."));
        if (f.lines == null || f.lines.isEmpty() || f.lines.size() > 100)
            throw new BusinessException("Phiếu nhập phải có từ 1 đến 100 dòng sản phẩm.");
        Map<Long, ReceiptLine> consolidated = new TreeMap<>();
        for (ReceiptLine line : f.lines) {
            if (line == null || (line.productId == null && line.quantity == null && line.unitCost == null)) continue;
            if (line.productId == null || line.quantity == null || line.quantity <= 0 || line.quantity > 1000000)
                throw new BusinessException("Mỗi dòng phải có sản phẩm và số lượng từ 1 đến 1.000.000.");
            BigDecimal cost = money(line.unitCost, "Đơn giá nhập", true);
            ReceiptLine existingLine = consolidated.get(line.productId);
            if (existingLine == null) {
                ReceiptLine copy = new ReceiptLine(); copy.productId = line.productId;
                copy.quantity = line.quantity; copy.unitCost = cost; consolidated.put(line.productId, copy);
            } else {
                if (existingLine.unitCost.compareTo(cost) != 0) throw new BusinessException("Sản phẩm trùng phải có cùng đơn giá nhập.");
                existingLine.quantity = Math.addExact(existingLine.quantity, line.quantity);
                if (existingLine.quantity > 1000000) throw new BusinessException("Tổng số lượng một sản phẩm không được vượt 1.000.000.");
            }
        }
        if (consolidated.isEmpty()) throw new BusinessException("Vui lòng thêm ít nhất một sản phẩm.");
        StockReceipt receipt = new StockReceipt();
        receipt.code = "PN" + LocalDate.now(ZONE).toString().replace("-", "") + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        receipt.requestKey = f.requestKey; receipt.supplier = supplier; receipt.createdBy = lockedActor;
        receipt.createdAt = LocalDateTime.now(ZONE); receipt.confirmedAt = receipt.createdAt;
        receipt.confirmed = true; receipt.total = BigDecimal.ZERO;
        for (ReceiptLine line : consolidated.values()) {
            Product p = products.lockById(line.productId).orElseThrow(() -> new BusinessException("Sản phẩm nhập kho không tồn tại."));
            em.refresh(p, LockModeType.PESSIMISTIC_WRITE);
            if (p.stock > 10000000 - line.quantity) throw new BusinessException("Số lượng tồn kho vượt giới hạn cho phép.");
            StockReceiptItem item = new StockReceiptItem();
            item.receipt = receipt; item.product = p; item.quantity = line.quantity; item.unitCost = line.unitCost;
            item.lineTotal = line.unitCost.multiply(BigDecimal.valueOf(line.quantity));
            receipt.items.add(item); receipt.total = receipt.total.add(item.lineTotal);
            p.stock += line.quantity; p.purchasePrice = line.unitCost;
            StockMovement movement = new StockMovement();
            movement.product = p; movement.delta = line.quantity; movement.balance = p.stock;
            movement.reference = receipt.code; movement.reason = "Nhập hàng từ " + supplier.name;
            movement.actor = actor.username; movement.createdAt = receipt.createdAt;
            movements.save(movement);
        }
        return receipts.saveAndFlush(receipt);
    }

    @Transactional
    public void saveSupplier(SupplierForm f) {
        String name = required(f.name, "Tên nhà cung cấp", 180);
        if (suppliers.findAll().stream().anyMatch(s -> s.name.equalsIgnoreCase(name)))
            throw new BusinessException("Nhà cung cấp đã tồn tại.");
        Supplier s = new Supplier(); s.name = name; s.email = email(f.email, false);
        s.phone = phone(f.phone, false); s.address = optional(f.address, 500); s.active = true;
        suppliers.saveAndFlush(s);
    }

    public Page<UserAccount> accountPage(String q, Role role, String state, int page) {
        return page(accounts.findAll().stream().filter(a -> contains(q, a.username, a.email, a.fullName, a.phone))
                .filter(a -> role == null || a.role == role)
                .filter(a -> !"active".equals(state) || a.enabled)
                .filter(a -> !"locked".equals(state) || !a.enabled)
                .sorted(Comparator.comparing((UserAccount a) -> a.id).reversed()).toList(), page);
    }

    @Transactional
    public void updateAccount(Long id, AccountForm f, UserAccount actor) {
        // All role/lock changes acquire the same ordered admin locks, preserving one active admin.
        em.createQuery("select a from UserAccount a where a.role = :role order by a.id", UserAccount.class)
                .setParameter("role", Role.ADMIN).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList()
                .forEach(a -> em.refresh(a, LockModeType.PESSIMISTIC_WRITE));
        UserAccount currentActor = accounts.lockById(actor.id).orElseThrow(() -> new BusinessException("Tài khoản không tồn tại."));
        em.refresh(currentActor, LockModeType.PESSIMISTIC_WRITE);
        if (!currentActor.enabled || currentActor.role != Role.ADMIN) throw new BusinessException("Tài khoản không có quyền quản trị.");
        UserAccount a = accounts.lockById(id).orElseThrow(() -> new BusinessException("Không tìm thấy tài khoản."));
        em.refresh(a, LockModeType.PESSIMISTIC_WRITE);
        if (f.role == null) throw new BusinessException("Vui lòng chọn vai trò hợp lệ.");
        if (Objects.equals(a.id, actor.id) && (!f.enabled || f.role != Role.ADMIN))
            throw new BusinessException("Bạn không thể khóa hoặc hạ vai trò của chính mình.");
        if (a.enabled && a.role == Role.ADMIN && (!f.enabled || f.role != Role.ADMIN)
                && accounts.countByRoleAndEnabledTrue(Role.ADMIN) <= 1)
            throw new BusinessException("Phải giữ ít nhất một quản trị viên đang hoạt động.");
        String newEmail = email(f.email, true);
        accounts.findByEmailIgnoreCase(newEmail).filter(other -> !Objects.equals(other.id, id)).ifPresent(other -> {
            throw new BusinessException("Email đã được sử dụng bởi tài khoản khác.");
        });
        a.fullName = required(f.fullName, "Họ tên", 150); a.email = newEmail;
        a.phone = phone(f.phone, false); a.address = optional(f.address, 500);
        a.role = f.role; a.enabled = f.enabled;
        accounts.saveAndFlush(a);
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank()) throw new BusinessException(field + " không được để trống.");
        return optional(value, max);
    }
    private static String optional(String value, int max) {
        if (value == null) return "";
        String trimmed = value.trim();
        if (trimmed.length() > max) throw new BusinessException("Dữ liệu không được dài quá " + max + " ký tự.");
        return trimmed;
    }
    private static String email(String value, boolean required) {
        String email = required ? required(value, "Email", 180) : optional(value, 180);
        if (!email.isBlank() && !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw new BusinessException("Email không hợp lệ.");
        return email.toLowerCase(Locale.ROOT);
    }
    private static String phone(String value, boolean required) {
        String phone = required ? required(value, "Số điện thoại", 30) : optional(value, 30);
        if (!phone.isBlank() && !phone.replaceAll("[ ()-]", "").matches("\\+?[0-9]{9,15}"))
            throw new BusinessException("Số điện thoại không hợp lệ.");
        return phone;
    }
    private static BigDecimal money(BigDecimal value, String field, boolean zeroAllowed) {
        if (value == null || value.signum() < 0 || (!zeroAllowed && value.signum() == 0)
                || value.compareTo(new BigDecimal("1000000000000")) > 0 || value.scale() > 2)
            throw new BusinessException(field + " không hợp lệ (tối đa 2 chữ số thập phân).");
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }
    private static boolean contains(String q, String... values) {
        if (q == null || q.isBlank()) return true;
        String term = q.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values).anyMatch(value -> value != null && value.toLowerCase(Locale.ROOT).contains(term));
    }
    static void validateDates(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) throw new BusinessException("Ngày bắt đầu không được sau ngày kết thúc.");
    }
    private static boolean within(LocalDateTime date, LocalDate from, LocalDate to) {
        return (from == null || !date.toLocalDate().isBefore(from)) && (to == null || !date.toLocalDate().isAfter(to));
    }
    private static <T> Page<T> page(List<T> rows, int number) {
        int size = 12;
        int safeNumber = Math.max(0, Math.min(number, Math.max(0, (rows.size() - 1) / size)));
        int start = Math.min(rows.size(), safeNumber * size), end = Math.min(rows.size(), start + size);
        return new PageImpl<>(rows.subList(start, end), PageRequest.of(safeNumber, size), rows.size());
    }
}
