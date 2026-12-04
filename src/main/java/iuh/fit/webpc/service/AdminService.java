package iuh.fit.webpc.service;

import iuh.fit.webpc.config.CategoryAttributeDefaults;
import java.util.stream.Collectors;
import iuh.fit.webpc.dto.AdminForms.*;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.exception.NotFoundException;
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
import org.springframework.beans.factory.ObjectProvider;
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
    private final ObjectProvider<VectorSearchService> vectorSearch;
    private final ProductShoppingLinks shoppingLinks;
    private final Path uploadDirectory;
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    public AdminService(ProductRepository products, CategoryRepository categories,
                        UserAccountRepository accounts, CustomerOrderRepository orders,
                        StockReceiptRepository receipts, SupplierRepository suppliers,
                        StockMovementRepository movements, EntityManager em,
                        ObjectProvider<VectorSearchService> vectorSearch, ProductShoppingLinks shoppingLinks,
                        @Value("${app.upload-dir:./uploads}") String uploadDirectory) {
        this.products = products;
        this.categories = categories;
        this.accounts = accounts;
        this.orders = orders;
        this.receipts = receipts;
        this.suppliers = suppliers;
        this.movements = movements;
        this.em = em;
        this.vectorSearch = vectorSearch;
        this.shoppingLinks = shoppingLinks;
        this.uploadDirectory = Path.of(uploadDirectory).toAbsolutePath().normalize();
    }

    public Map<String, Object> dashboard() {
        List<Product> allProducts = products.findAll();
        List<CustomerOrder> allOrders = orders.findAll();
        LocalDate currentMonth = LocalDate.now(ZONE).withDayOfMonth(1);
        LocalDate nextMonth = currentMonth.plusMonths(1);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("revenue", allOrders.stream().filter(o -> o.getStatus() == OrderStatus.COMPLETED && o.getCompletedAt() != null
 && !o.getCompletedAt().toLocalDate().isBefore(currentMonth) && o.getCompletedAt().toLocalDate().isBefore(nextMonth))
                .map(o -> o.getTotal()).reduce(BigDecimal.ZERO, BigDecimal::add));
        result.put("orderCount", (long) allOrders.size());
        result.put("productCount", (long) allProducts.size());
        result.put("lowStockCount", allProducts.stream().filter(p -> p.isActive() && p.getStock() <= p.getLowStockThreshold()).count());
        result.put("accountCount", accounts.count());
        result.put("pendingCount", allOrders.stream().filter(o -> o.getStatus() == OrderStatus.PENDING).count());
        return result;
    }

    public List<CustomerOrder> recentOrders() {
        return orders.findAll(Sort.by(Sort.Direction.DESC, "createdAt")).stream().limit(6).toList();
    }

    public List<Product> lowStock() {
        return products.findAll().stream().filter(p -> p.isActive() && p.getStock() <= p.getLowStockThreshold())
                .sorted(Comparator.comparingInt(p -> p.getStock())).limit(8).toList();
    }

    public List<Product> allProducts() {
        return products.findAll(Sort.by("name"));
    }

    /** Parents come before their children; siblings keep sort order, then name. */
    public List<Category> allCategories() {
        List<Category> all = categories.findAll(Sort.by("sortOrder", "name"));
        Set<Category> tree = new LinkedHashSet<>();
        all.stream().filter(c -> c.getParent() == null).forEach(c -> addSubtree(c, all, tree));
        tree.addAll(all); // anything unreachable from a root stays listed
        return List.copyOf(tree);
    }

    private static void addSubtree(Category parent, List<Category> all, Set<Category> tree) {
        if (!tree.add(parent))
            return;
        all.stream().filter(c -> c.getParent() != null && Objects.equals(c.getParent().getId(), parent.getId()))
                .forEach(c -> addSubtree(c, all, tree));
    }

    public List<Supplier> allSuppliers() {
        return suppliers.findAll(Sort.by("name"));
    }

    public Product product(Long id) {
        return products.findById(id).orElseThrow(() -> new NotFoundException("Không tìm thấy sản phẩm."));
    }

    public Category category(Long id) {
        return categories.findById(id).orElseThrow(() -> new NotFoundException("Không tìm thấy loại sản phẩm."));
    }

    public UserAccount account(Long id) {
        return accounts.findById(id).orElseThrow(() -> new NotFoundException("Không tìm thấy tài khoản."));
    }

    public Page<Product> productPage(String q, Long categoryId, String state, int page) {
        return page(products.findAll().stream()
                .filter(p -> contains(q, p.getName(), p.getCode(), p.getBrand()))
                .filter(p -> categoryId == null || inCategory(p.getCategory(), categoryId))
                .filter(p -> !"active".equals(state) || p.isActive())
                .filter(p -> !"stopped".equals(state) || !p.isActive())
                .sorted(Comparator.comparing((Product p) -> p.getId()).reversed()).toList(), page);
    }

    private static boolean inCategory(Category c, Long id) {
        for (Set<Long> seen = new HashSet<>(); c != null && seen.add(c.getId()); c = c.getParent())
            if (Objects.equals(c.getId(), id))
                return true;
        return false;
    }

    @Transactional
    public Product saveProduct(ProductForm f, MultipartFile image, List<MultipartFile> gallery, List<String> removeImages) {
        String code = f.getCode() == null || f.getCode().isBlank()
                ? (f.getId() == null ? "PC" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT) : product(f.getId()).getCode())
                : required(f.getCode(), "Mã sản phẩm", 40).toUpperCase(Locale.ROOT);
        String name = required(f.getName(), "Tên sản phẩm", 180);
        if (!code.matches("[A-Z0-9_-]{2,40}"))
            throw new BusinessException("Mã sản phẩm chỉ gồm chữ, số, dấu gạch ngang và gạch dưới.");
        if (f.getCategoryId() == null)
            throw new BusinessException("Vui lòng chọn loại sản phẩm.");
        Category cat = category(f.getCategoryId());
        if (f.isActive() && !cat.isActive())
            throw new BusinessException("Không thể kinh doanh sản phẩm thuộc loại đang ngừng hoạt động.");
        BigDecimal price = money(f.getPrice(), "Giá bán", false);
        if (f.getLowStockThreshold() < 0 || f.getLowStockThreshold() > 1000000)
            throw new BusinessException("Ngưỡng cảnh báo phải từ 0 đến 1.000.000.");
        products.findByCode(code).filter(p -> !Objects.equals(p.getId(), f.getId())).ifPresent(p -> {
            throw new BusinessException("Mã sản phẩm đã tồn tại.");
        });
        Product p = f.getId() == null ? new Product() : products.lockById(f.getId())
                .orElseThrow(() -> new BusinessException("Không tìm thấy sản phẩm."));
        if (f.getId() != null)
            em.refresh(p, LockModeType.PESSIMISTIC_WRITE);
        p.setCode(code);
        p.setName(name);
        p.setCategory(cat);
        p.setBrand(optional(f.getBrand(), 100));
        p.setConfigSummary(optional(f.getConfigSummary(), 500));
        p.setDescription(optional(f.getDescription(), 20000));
        p.setPrice(price);
        p.setActive(f.isActive());
        p.setLowStockThreshold(f.getLowStockThreshold());
        if (cat.isPcBuild() || f.getManufacturerUrl() != null) {
            p.setManufacturerUrl(cat.isPcBuild() ? null : manufacturerLink(f.getManufacturerUrl()));
        }
        applyAttributes(p, cat, f.getAttributes());
        applyComponentLinks(p, f);
        if (p.getPurchasePrice() == null)
            p.setPurchasePrice(BigDecimal.ZERO);
        List<MultipartFile> uploads = gallery == null ? List.of() : gallery.stream().filter(file -> file != null && !file.isEmpty()).toList();
        List<String> images = new ArrayList<>(p.getImages());
        if (removeImages != null)
            images.removeAll(removeImages);
        if (images.size() + uploads.size() > 10)
            throw new BusinessException("Tối đa 10 ảnh bổ sung cho một sản phẩm.");
        if (image != null && !image.isEmpty())
            p.setImageUrl(storeImage(image));
        else if (p.getImageUrl() == null)
            p.setImageUrl("/images/product-pc.svg");
        for (MultipartFile upload : uploads)
            images.add(storeImage(upload));
        p.getImages().clear();
        p.getImages().addAll(images);
        Product saved = products.saveAndFlush(p);
        vectorSearch.ifAvailable(vs -> vs.indexProduct(saved));
        return saved;
    }

    private void applyComponentLinks(Product product, ProductForm form) {
        if (!product.getCategory().isPcBuild()) {
            product.getComponentReferences().clear();
            return;
        }
        Map<String, CategoryAttribute> attrByCode = em.createQuery(
                        "select a from CategoryAttribute a where a.category = :c", CategoryAttribute.class)
                .setParameter("c", product.getCategory())
                .getResultStream()
                .collect(Collectors.toMap(CategoryAttribute::getCode, a -> a, (a, b) -> a));
        Map<String, String> specs = product.getAttributes().entrySet().stream()
                .collect(Collectors.toMap(entry -> entry.getKey().getCode(), Map.Entry::getValue, (a, b) -> a, HashMap::new));
        Map<String, ProductComponentReference> references = product.getComponentReferences();
        for (PcComponent part : PcComponent.values()) {
            String key = part.code();
            if (!form.getComponentProductCodes().containsKey(key)
                    && !form.getComponentManufacturerUrls().containsKey(key)) {
                if (!specs.containsKey(key)) {
                    references.remove(key);
                }
                continue;
            }
            String code = optional(form.getComponentProductCodes().get(key), 64).toUpperCase(Locale.ROOT);
            String url = manufacturerLink(form.getComponentManufacturerUrls().get(key));
            Product target = code.isEmpty() ? null : products.findByCode(code)
                    .filter(candidate -> part.matches(candidate.getCategory()))
                    .orElseThrow(() -> new BusinessException("Mã linh kiện " + code + " không tồn tại hoặc sai loại."));
            if (url == null && target != null)
                url = shoppingLinks.manufacturerUrl(target);
            ProductComponentReference previous = references.get(key);
            boolean unchangedLink = previous != null && Objects.equals(target, previous.getProduct())
                    && Objects.equals(url, previous.getManufacturerUrl());
            String name = specs.get(key);
            if (name == null) {
                CategoryAttribute attr = attrByCode.get(key);
                if (!unchangedLink && target != null && attr != null) {
                    name = optional(target.getName(), 500);
                    product.getAttributes().put(attr, name);
                    specs.put(key, name);
                } else {
                    references.remove(key);
                    continue;
                }
            }
            boolean stale = unchangedLink && !name.equalsIgnoreCase(previous.getComponentName());
            if (stale || (target == null && url == null))
                references.remove(key);
            else
                references.put(key, new ProductComponentReference(name, target, url));
        }
        references.keySet().retainAll(specs.keySet());
    }

    private String manufacturerLink(String value) {
        if (value == null || value.isBlank())
            return null;
        try {
            return ProductShoppingLinks.httpsUrl(value);
        } catch (IllegalArgumentException e) {
            throw new BusinessException("URL trang hãng phải là địa chỉ HTTPS hợp lệ (tối đa 1.000 ký tự).");
        }
    }

    /** Chỉ lưu thông số thuộc loại đã chọn; đổi loại thì thông số của loại cũ bị bỏ. */
    private void applyAttributes(Product product, Category category, Map<Long, String> values) {
        Map<CategoryAttribute, String> result = new HashMap<>();
        for (CategoryAttribute attribute : em.createQuery("select a from CategoryAttribute a where a.category = :c", CategoryAttribute.class)
                .setParameter("c", category).getResultList()) {
            String value = optional(values.get(attribute.getId()), 500);
            if (value.isEmpty())
                continue;
            if (attribute.getDataType().equals("NUMBER") && !value.matches("\\d{1,9}"))
                throw new BusinessException(attribute.getLabel() + " phải là số nguyên không âm.");
            result.put(attribute, value);
        }
        product.getAttributes().keySet().retainAll(result.keySet());
        product.getAttributes().putAll(result);
    }

    /** Thông số của tất cả các loại, gom theo id loại, dùng cho form sản phẩm. */
    public Map<Long, List<CategoryAttribute>> attributesByCategory() {
        return em.createQuery("select a from CategoryAttribute a order by a.category.id, a.sortOrder, a.id", CategoryAttribute.class)
                .getResultStream().collect(Collectors.groupingBy(a -> a.getCategory().getId(), LinkedHashMap::new, Collectors.toList()));
    }

    /** Một sản phẩm có thể chọn làm linh kiện của bộ PC. */
    public record ComponentOption(String code, String name) {
    }

    /**
     * Sản phẩm đang bán gom theo loại linh kiện của bộ PC (cpu, gpu, ram...), cho cửa sổ "Chọn linh kiện"
     * ở form sản phẩm. Mỗi loại chỉ chứa sản phẩm đúng loại đó, giống điều kiện kiểm tra khi lưu.
     */
    public Map<String, List<ComponentOption>> componentOptions() {
        List<Product> active = em.createQuery(
                "select p from Product p join fetch p.category where p.active = true order by p.name", Product.class)
                .getResultList();
        Map<String, List<ComponentOption>> result = new LinkedHashMap<>();
        for (PcComponent part : PcComponent.values()) {
            result.put(part.code(), active.stream()
                    .filter(p -> part.matches(p.getCategory()))
                    .map(p -> new ComponentOption(p.getCode(), p.getName()))
                    .toList());
        }
        return result;
    }

    String storeImage(MultipartFile upload) {
        if (upload.getSize() > 5 * 1024 * 1024)
            throw new BusinessException("Ảnh không được lớn hơn 5 MB.");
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
            if (!target.startsWith(uploadDirectory))
                throw new BusinessException("Đường dẫn ảnh không hợp lệ.");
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
            if (references > 0)
                throw new BusinessException("Sản phẩm có lịch sử giao dịch hoặc đang trong giỏ hàng. Hãy chọn ngừng kinh doanh.");
        }
        em.createQuery("delete from ProductEmbedding pe where pe.productId = :id").setParameter("id", id).executeUpdate();
        products.delete(p);
        vectorSearch.ifAvailable(vs -> vs.removeProduct(id));
    }

    @Transactional
    public void saveCategory(CategoryForm f) {
        String name = required(f.getName(), "Tên loại sản phẩm", 120);
        // Lock the hierarchy so concurrent moves cannot create a cycle.
        List<Category> hierarchy = em.createQuery("select c from Category c order by c.id", Category.class)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        hierarchy.forEach(c -> em.refresh(c, LockModeType.PESSIMISTIC_WRITE));
        Category c = f.getId() == null ? new Category() : category(f.getId());
        Category parent = f.getParentId() == null ? null : category(f.getParentId());
        Set<Long> visited = new HashSet<>();
        for (Category ancestor = parent; ancestor != null; ancestor = ancestor.getParent()) {
            if (!visited.add(ancestor.getId()) || Objects.equals(ancestor.getId(), c.getId()))
                throw new BusinessException("Danh mục cha không hợp lệ: không được tạo vòng lặp.");
        }
        boolean duplicate = hierarchy.stream().anyMatch(other -> !Objects.equals(other.getId(), c.getId())
 && other.getName().equalsIgnoreCase(name)
 && Objects.equals(other.getParent() == null ? null : other.getParent().getId(), f.getParentId()));
        if (duplicate)
            throw new BusinessException("Tên loại đã tồn tại trong cùng danh mục cha.");
        if (f.getSortOrder() < 0 || f.getSortOrder() > 100000)
            throw new BusinessException("Thứ tự hiển thị phải từ 0 đến 100.000.");
        c.setName(name);
        c.setParent(parent);
        c.setSortOrder(f.getSortOrder());
        c.setActive(f.isActive());
        categories.saveAndFlush(c);
        CategoryAttributeDefaults.ensure(em, c);
    }

    @Transactional
    public void deleteCategory(Long id) {
        Category c = em.find(Category.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (c == null)
            throw new BusinessException("Không tìm thấy loại sản phẩm.");
        if (categories.existsByParentId(id))
            throw new BusinessException("Loại sản phẩm vẫn còn danh mục con.");
        long references = em.createQuery("select count(p) from Product p where p.category.id = :id", Long.class)
                .setParameter("id", id).getSingleResult();
        if (references > 0)
            throw new BusinessException("Loại sản phẩm vẫn còn sản phẩm, không thể xóa.");
        em.createQuery("select a from CategoryAttribute a where a.category = :c", CategoryAttribute.class)
                .setParameter("c", c).getResultList().forEach(em::remove);
        em.flush();
        categories.delete(c);
    }

    public Page<CustomerOrder> orderPage(String q, OrderStatus status, LocalDate from, LocalDate to, int page) {
        validateDates(from, to);
        return page(orders.findAll().stream()
                .filter(o -> contains(q, o.getCode(), o.getRecipient(), o.getPhone(), o.getAccount().getUsername()))
                .filter(o -> status == null || o.getStatus() == status)
                .filter(o -> within(o.getCreatedAt(), from, to))
                .sorted(Comparator.comparing((CustomerOrder o) -> o.getCreatedAt()).reversed()).toList(), page);
    }

    public Page<Product> stockPage(String q, String state, int page) {
        Predicate<Product> stateFilter = switch (state == null ? "" : state) {
            case "empty" -> p -> p.getStock() == 0;
            case "low" -> p -> p.getStock() > 0 && p.getStock() <= p.getLowStockThreshold();
            case "available" -> p -> p.getStock() > p.getLowStockThreshold();
            default -> p -> true;
        };
        return page(products.findAll().stream().filter(p -> contains(q, p.getCode(), p.getName()))
                .filter(stateFilter).sorted(Comparator.comparingInt(p -> p.getStock())).toList(), page);
    }

    public List<StockMovement> recentMovements() {
        return movements.findAll(Sort.by(Sort.Direction.DESC, "createdAt", "id")).stream().limit(20).toList();
    }

    @Transactional
    public void updateThreshold(Long id, int threshold) {
        if (threshold < 0 || threshold > 1000000)
            throw new BusinessException("Ngưỡng cảnh báo phải từ 0 đến 1.000.000.");
        Product p = products.lockById(id).orElseThrow(() -> new BusinessException("Không tìm thấy sản phẩm."));
        em.refresh(p, LockModeType.PESSIMISTIC_WRITE);
        p.setLowStockThreshold(threshold);
    }

    public Page<StockReceipt> receiptPage(String q, int page) {
        return page(receipts.findAll().stream().filter(r -> contains(q, r.getCode(), r.getSupplier().getName()))
                .sorted(Comparator.comparing((StockReceipt r) -> r.getCreatedAt()).reversed()).toList(), page);
    }

    public StockReceipt receipt(Long id) {
        return receipts.findById(id).orElseThrow(() -> new NotFoundException("Không tìm thấy phiếu nhập."));
    }

    @Transactional
    public StockReceipt confirmReceipt(Long id, UserAccount actor) {
        UserAccount lockedActor = accounts.lockById(actor.getId()).orElseThrow(() -> new BusinessException("Tài khoản không tồn tại."));
        em.refresh(lockedActor, LockModeType.PESSIMISTIC_WRITE);
        if (!lockedActor.isEnabled() || lockedActor.getRole() != Role.ADMIN)
            throw new BusinessException("Tài khoản không có quyền nhập kho.");
        StockReceipt receipt = receipts.lockById(id).orElseThrow(() -> new BusinessException("Không tìm thấy phiếu nhập."));
        em.refresh(receipt, LockModeType.PESSIMISTIC_WRITE);
        if (receipt.isConfirmed())
            return receipt;
        if (receipt.getItems().isEmpty())
            throw new BusinessException("Phiếu nhập chưa có sản phẩm.");
        if (!receipt.getSupplier().isActive())
            throw new BusinessException("Nhà cung cấp đã ngừng hoạt động.");
        LocalDateTime confirmedAt = LocalDateTime.now(ZONE);
        for (StockReceiptItem item : receipt.getItems().stream().sorted(Comparator.comparing(i -> i.getProduct().getId())).toList()) {
            if (item.getQuantity() <= 0)
                throw new BusinessException("Số lượng phiếu nhập không hợp lệ.");
            money(item.getUnitCost(), "Đơn giá nhập", true);
            Product product = products.lockById(item.getProduct().getId()).orElseThrow(() -> new BusinessException("Sản phẩm không còn tồn tại."));
            em.refresh(product, LockModeType.PESSIMISTIC_WRITE);
            if (product.getStock() > 10000000 - item.getQuantity())
                throw new BusinessException("Số lượng tồn kho vượt giới hạn cho phép.");
            product.setStock(product.getStock() + item.getQuantity());
            product.setPurchasePrice(item.getUnitCost());
            StockMovement movement = new StockMovement();
            movement.setProduct(product);
            movement.setDelta(item.getQuantity());
            movement.setBalance(product.getStock());
            movement.setReference(receipt.getCode());
            movement.setReason("Xác nhận phiếu nhập từ " + receipt.getSupplier().getName());
            movement.setActor(actor.getUsername());
            movement.setCreatedAt(confirmedAt);
            movements.save(movement);
        }
        receipt.setConfirmed(true);
        receipt.setConfirmedAt(confirmedAt);
        return receipts.saveAndFlush(receipt);
    }

    @Transactional
    public StockReceipt receive(ReceiptForm f, UserAccount actor) {
        if (f.getRequestKey() == null || !f.getRequestKey().matches("[A-Za-z0-9_-]{16,64}"))
            throw new BusinessException("Phiên lập phiếu không hợp lệ. Vui lòng mở lại trang nhập hàng.");
        UserAccount lockedActor = accounts.lockById(actor.getId()).orElseThrow(() -> new BusinessException("Tài khoản không tồn tại."));
        em.refresh(lockedActor, LockModeType.PESSIMISTIC_WRITE);
        if (!lockedActor.isEnabled() || lockedActor.getRole() != Role.ADMIN)
            throw new BusinessException("Tài khoản không có quyền nhập kho.");
        Optional<StockReceipt> existing = receipts.findByRequestKey(f.getRequestKey());
        if (existing.isPresent()) {
            if (!Objects.equals(existing.get().getCreatedBy().getId(), actor.getId()))
                throw new BusinessException("Phiếu nhập không thuộc phiên của bạn.");
            return existing.get();
        }
        if (f.getSupplierId() == null)
            throw new BusinessException("Vui lòng chọn nhà cung cấp.");
        Supplier supplier = suppliers.findById(f.getSupplierId()).filter(s -> s.isActive())
                .orElseThrow(() -> new BusinessException("Nhà cung cấp không tồn tại hoặc đã ngừng hoạt động."));
        if (f.getLines() == null || f.getLines().isEmpty() || f.getLines().size() > 100)
            throw new BusinessException("Phiếu nhập phải có từ 1 đến 100 dòng sản phẩm.");
        Map<Long, ReceiptLine> consolidated = new TreeMap<>();
        for (ReceiptLine line : f.getLines()) {
            if (line == null || (line.getProductId() == null && line.getQuantity() == null && line.getUnitCost() == null))
                continue;
            if (line.getProductId() == null || line.getQuantity() == null || line.getQuantity() <= 0 || line.getQuantity() > 1000000)
                throw new BusinessException("Mỗi dòng phải có sản phẩm và số lượng từ 1 đến 1.000.000.");
            BigDecimal cost = money(line.getUnitCost(), "Đơn giá nhập", true);
            ReceiptLine existingLine = consolidated.get(line.getProductId());
            if (existingLine == null) {
                ReceiptLine copy = new ReceiptLine();
                copy.setProductId(line.getProductId());
                copy.setQuantity(line.getQuantity());
                copy.setUnitCost(cost);
                consolidated.put(line.getProductId(), copy);
            } else {
                if (existingLine.getUnitCost().compareTo(cost) != 0)
                    throw new BusinessException("Sản phẩm trùng phải có cùng đơn giá nhập.");
                existingLine.setQuantity(Math.addExact(existingLine.getQuantity(), line.getQuantity()));
                if (existingLine.getQuantity() > 1000000)
                    throw new BusinessException("Tổng số lượng một sản phẩm không được vượt 1.000.000.");
            }
        }
        if (consolidated.isEmpty())
            throw new BusinessException("Vui lòng thêm ít nhất một sản phẩm.");
        StockReceipt receipt = new StockReceipt();
        receipt.setCode("PN" + LocalDate.now(ZONE).toString().replace("-", "") + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT));
        receipt.setRequestKey(f.getRequestKey());
        receipt.setSupplier(supplier);
        receipt.setCreatedBy(lockedActor);
        receipt.setCreatedAt(LocalDateTime.now(ZONE));
        receipt.setConfirmedAt(receipt.getCreatedAt());
        receipt.setConfirmed(true);
        receipt.setTotal(BigDecimal.ZERO);
        for (ReceiptLine line : consolidated.values()) {
            Product p = products.lockById(line.getProductId()).orElseThrow(() -> new BusinessException("Sản phẩm nhập kho không tồn tại."));
            em.refresh(p, LockModeType.PESSIMISTIC_WRITE);
            if (p.getStock() > 10000000 - line.getQuantity())
                throw new BusinessException("Số lượng tồn kho vượt giới hạn cho phép.");
            StockReceiptItem item = new StockReceiptItem();
            item.setReceipt(receipt);
            item.setProduct(p);
            item.setQuantity(line.getQuantity());
            item.setUnitCost(line.getUnitCost());
            item.setLineTotal(line.getUnitCost().multiply(BigDecimal.valueOf(line.getQuantity())));
            receipt.getItems().add(item);
            receipt.setTotal(receipt.getTotal().add(item.getLineTotal()));
            p.setStock(p.getStock() + line.getQuantity());
            p.setPurchasePrice(line.getUnitCost());
            StockMovement movement = new StockMovement();
            movement.setProduct(p);
            movement.setDelta(line.getQuantity());
            movement.setBalance(p.getStock());
            movement.setReference(receipt.getCode());
            movement.setReason("Nhập hàng từ " + supplier.getName());
            movement.setActor(actor.getUsername());
            movement.setCreatedAt(receipt.getCreatedAt());
            movements.save(movement);
        }
        return receipts.saveAndFlush(receipt);
    }

    @Transactional
    public void saveSupplier(SupplierForm f) {
        String name = required(f.getName(), "Tên nhà cung cấp", 180);
        if (suppliers.findAll().stream().anyMatch(s -> s.getName().equalsIgnoreCase(name)))
            throw new BusinessException("Nhà cung cấp đã tồn tại.");
        Supplier s = new Supplier();
        s.setName(name);
        s.setEmail(email(f.getEmail(), false));
        s.setPhone(phone(f.getPhone(), false));
        s.setAddress(optional(f.getAddress(), 500));
        s.setActive(true);
        suppliers.saveAndFlush(s);
    }

    public Page<UserAccount> accountPage(String q, Role role, String state, int page) {
        return page(accounts.findAll().stream().filter(a -> contains(q, a.getUsername(), a.getEmail(), a.getFullName(), a.getPhone()))
                .filter(a -> role == null || a.getRole() == role)
                .filter(a -> !"active".equals(state) || a.isEnabled())
                .filter(a -> !"locked".equals(state) || !a.isEnabled())
                .sorted(Comparator.comparing((UserAccount a) -> a.getId()).reversed()).toList(), page);
    }

    @Transactional
    public void updateAccount(Long id, AccountForm f, UserAccount actor) {
        // All role/lock changes acquire the same ordered admin locks, preserving one active admin.
        em.createQuery("select a from UserAccount a where a.role = :role order by a.id", UserAccount.class)
                .setParameter("role", Role.ADMIN).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList()
                .forEach(a -> em.refresh(a, LockModeType.PESSIMISTIC_WRITE));
        UserAccount currentActor = accounts.lockById(actor.getId()).orElseThrow(() -> new BusinessException("Tài khoản không tồn tại."));
        em.refresh(currentActor, LockModeType.PESSIMISTIC_WRITE);
        if (!currentActor.isEnabled() || currentActor.getRole() != Role.ADMIN)
            throw new BusinessException("Tài khoản không có quyền quản trị.");
        UserAccount a = accounts.lockById(id).orElseThrow(() -> new BusinessException("Không tìm thấy tài khoản."));
        em.refresh(a, LockModeType.PESSIMISTIC_WRITE);
        if (f.getRole() == null)
            throw new BusinessException("Vui lòng chọn vai trò hợp lệ.");
        if (Objects.equals(a.getId(), actor.getId()) && (!f.isEnabled() || f.getRole() != Role.ADMIN))
            throw new BusinessException("Bạn không thể khóa hoặc hạ vai trò của chính mình.");
        if (a.isEnabled() && a.getRole() == Role.ADMIN && (!f.isEnabled() || f.getRole() != Role.ADMIN)
 && accounts.countByRoleAndEnabledTrue(Role.ADMIN) <= 1)
            throw new BusinessException("Phải giữ ít nhất một quản trị viên đang hoạt động.");
        String newEmail = email(f.getEmail(), true);
        accounts.findByEmailIgnoreCase(newEmail).filter(other -> !Objects.equals(other.getId(), id)).ifPresent(other -> {
            throw new BusinessException("Email đã được sử dụng bởi tài khoản khác.");
        });
        a.setFullName(required(f.getFullName(), "Họ tên", 150));
        a.setEmail(newEmail);
        a.setPhone(phone(f.getPhone(), false));
        a.setAddress(optional(f.getAddress(), 500));
        a.setRole(f.getRole());
        a.setEnabled(f.isEnabled());
        accounts.saveAndFlush(a);
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank())
            throw new BusinessException(field + " không được để trống.");
        return optional(value, max);
    }

    private static String optional(String value, int max) {
        if (value == null)
            return "";
        String trimmed = value.trim();
        if (trimmed.length() > max)
            throw new BusinessException("Dữ liệu không được dài quá " + max + " ký tự.");
        return trimmed;
    }

    private static String email(String value, boolean required) {
        String email = required ? required(value, "Email", 180) : optional(value, 180);
        if (!email.isBlank() && !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))
            throw new BusinessException("Email không hợp lệ.");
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
        if (q == null || q.isBlank())
            return true;
        String term = q.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values).anyMatch(value -> value != null && value.toLowerCase(Locale.ROOT).contains(term));
    }

    static void validateDates(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to))
            throw new BusinessException("Ngày bắt đầu không được sau ngày kết thúc.");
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
