package iuh.fit.webpc;

import iuh.fit.webpc.dto.AdminForms.*;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.repository.*;
import iuh.fit.webpc.service.AdminService;
import iuh.fit.webpc.service.ProductShoppingLinks;
import iuh.fit.webpc.service.ReportService;
import jakarta.persistence.EntityManager;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.function.Supplier;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop", "app.seed-demo=false"})
@Import({AdminService.class, ReportService.class, ProductShoppingLinks.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AdminBusinessRulesTests {
    @Autowired AdminService admin;
    @Autowired ReportService reports;
    @Autowired ProductRepository products;
    @Autowired StockReceiptRepository receipts;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager transactionManager;

    private <T> T tx(Supplier<T> task) {
        return new TransactionTemplate(transactionManager).execute(status -> task.get());
    }

    private Fixture fixture() {
        return tx(() -> {
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            UserAccount account = new UserAccount();
            account.setUsername("admin-" + suffix);
            account.setEmail(suffix + "@pcspace.test");
            account.setPasswordHash("not-used-in-this-test");
            account.setFullName("Quản trị kiểm thử");
            account.setEnabled(true);
            account.setRole(Role.ADMIN);
            em.persist(account);
            Category category = new Category();
            category.setName("Loại " + suffix);
            category.setActive(true);
            em.persist(category);
            Product product = new Product();
            product.setCode("TEST-" + suffix);
            product.setName("PC kiểm thử");
            product.setCategory(category);
            product.setPrice(new BigDecimal("100.00"));
            product.setStock(10);
            product.setImageUrl("/images/product-pc.svg");
            em.persist(product);
            iuh.fit.webpc.entity.Supplier supplier = new iuh.fit.webpc.entity.Supplier();
            supplier.setName("Nhà cung cấp " + suffix);
            supplier.setActive(true);
            em.persist(supplier);
            em.flush();
            return new Fixture(account, category, product, supplier);
        });
    }

    private ReceiptForm receiptForm(Fixture f, int quantity) {
        ReceiptForm command = new ReceiptForm();
        command.setRequestKey(UUID.randomUUID().toString());
        command.setSupplierId(f.supplier.getId());
        ReceiptLine line = new ReceiptLine();
        line.setProductId(f.product.getId());
        line.setQuantity(quantity);
        line.setUnitCost(new BigDecimal("60.00"));
        command.getLines().add(line);
        return command;
    }

    @Test
    void repeatingAReceiptRequestAddsStockOnlyOnce() {
        Fixture f = fixture();
        ReceiptForm command = receiptForm(f, 4);
        StockReceipt first = admin.receive(command, f.account);
        StockReceipt replay = admin.receive(command, f.account);
        assertThat(replay.getId()).isEqualTo(first.getId());
        assertThat(products.findById(f.product.getId()).orElseThrow().getStock()).isEqualTo(14);
        assertThat(tx(() -> em.createQuery("select count(m) from StockMovement m where m.product.id=:id", Long.class)
                .setParameter("id", f.product.getId()).getSingleResult())).isEqualTo(1L);
    }

    @Test
    void invalidLaterReceiptLineRollsBackEarlierInventoryChanges() {
        Fixture f = fixture();
        ReceiptForm command = receiptForm(f, 4);
        ReceiptLine missing = new ReceiptLine();
        missing.setProductId(Long.MAX_VALUE);
        missing.setQuantity(1);
        missing.setUnitCost(BigDecimal.ONE);
        command.getLines().add(missing);
        assertThatThrownBy(() -> admin.receive(command, f.account)).isInstanceOf(BusinessException.class);
        assertThat(products.findById(f.product.getId()).orElseThrow().getStock()).isEqualTo(10);
        assertThat(receipts.findByRequestKey(command.getRequestKey())).isEmpty();
        assertThat(tx(() -> em.createQuery("select count(m) from StockMovement m where m.product.id=:id", Long.class)
                .setParameter("id", f.product.getId()).getSingleResult())).isZero();
    }

    @Test
    void duplicateProductLinesAreConsolidatedWithTheirQuantity() {
        Fixture f = fixture();
        ReceiptForm command = receiptForm(f, 2);
        ReceiptLine duplicate = new ReceiptLine();
        duplicate.setProductId(f.product.getId());
        duplicate.setQuantity(3);
        duplicate.setUnitCost(new BigDecimal("60.00"));
        command.getLines().add(duplicate);
        StockReceipt receipt = admin.receive(command, f.account);
        assertThat(receipt.getItems()).hasSize(1);
        assertThat(receipt.getItems().get(0).getQuantity()).isEqualTo(5);
        assertThat(receipt.getTotal()).isEqualByComparingTo("300.00");
        assertThat(products.findById(f.product.getId()).orElseThrow().getStock()).isEqualTo(15);
    }

    @Test
    void confirmingADraftTwiceHasOneInventoryEffect() {
        Fixture f = fixture();
        Long id = tx(() -> {
            StockReceipt receipt = new StockReceipt();
            receipt.setCode("PN-" + UUID.randomUUID());
            receipt.setRequestKey(UUID.randomUUID().toString());
            receipt.setSupplier(em.getReference(iuh.fit.webpc.entity.Supplier.class, f.supplier.getId()));
            receipt.setCreatedBy(em.getReference(UserAccount.class, f.account.getId()));
            receipt.setTotal(new BigDecimal("180.00"));
            StockReceiptItem item = new StockReceiptItem();
            item.setReceipt(receipt);
            item.setProduct(em.getReference(Product.class, f.product.getId()));
            item.setQuantity(3);
            item.setUnitCost(new BigDecimal("60.00"));
            item.setLineTotal(new BigDecimal("180.00"));
            receipt.getItems().add(item);
            em.persist(receipt);
            em.flush();
            return receipt.getId();
        });
        admin.confirmReceipt(id, f.account);
        admin.confirmReceipt(id, f.account);
        assertThat(products.findById(f.product.getId()).orElseThrow().getStock()).isEqualTo(13);
        assertThat(receipts.findById(id).orElseThrow().isConfirmed()).isTrue();
    }

    @Test
    void categoriesAreListedWithParentsBeforeChildren() {
        Fixture f = fixture();
        Long childId = tx(() -> {
            Category child = new Category();
            child.setName("0 con " + UUID.randomUUID());
            child.setSortOrder(-1);
            child.setParent(em.getReference(Category.class, f.category.getId()));
            em.persist(child);
            em.flush();
            return child.getId();
        });
        var ids = tx(() -> admin.allCategories().stream().map(Category::getId).toList());
        assertThat(ids.indexOf(childId)).isGreaterThan(ids.indexOf(f.category.getId()));
        assertThat(ids).doesNotHaveDuplicates();
    }

    @Test
    void categoryCannotBeMovedBelowItsOwnDescendant() {
        Fixture f = fixture();
        Long childId = tx(() -> {
            Category child = new Category();
            child.setName("Danh mục con " + UUID.randomUUID());
            child.setParent(em.getReference(Category.class, f.category.getId()));
            em.persist(child);
            em.flush();
            return child.getId();
        });
        CategoryForm move = new CategoryForm();
        move.setId(f.category.getId());
        move.setName(f.category.getName());
        move.setParentId(childId);
        assertThatThrownBy(() -> admin.saveCategory(move)).isInstanceOf(BusinessException.class).hasMessageContaining("vòng lặp");
        assertThat(admin.category(f.category.getId()).getParent()).isNull();
    }

    @Test
    void administratorCannotLockOrDemoteTheCurrentAccount() {
        Fixture f = fixture();
        AccountForm form = new AccountForm();
        form.setRole(Role.CUSTOMER);
        form.setEnabled(false);
        form.setFullName(f.account.getFullName());
        form.setEmail(f.account.getEmail());
        assertThatThrownBy(() -> admin.updateAccount(f.account.getId(), form, f.account))
                .isInstanceOf(BusinessException.class).hasMessageContaining("chính mình");
        assertThat(admin.account(f.account.getId()).isEnabled()).isTrue();
        assertThat(admin.account(f.account.getId()).getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void reportAndExcelIncludeOnlyOrdersCompletedInsideTheSelectedPeriod() throws Exception {
        Fixture f = fixture();
        LocalDate selected = LocalDate.of(2025, 2, 10);
        tx(() -> {
            addOrder(f, OrderStatus.COMPLETED, selected.atTime(12, 0), 2);
            addOrder(f, OrderStatus.PENDING, selected.atTime(13, 0), 40);
            addOrder(f, OrderStatus.COMPLETED, selected.minusDays(1).atTime(12, 0), 9);
            return null;
        });
        ReportService.ReportResult report = reports.report("day", selected, selected);
        assertThat(report.totalOrders).isEqualTo(1);
        assertThat(report.totalUnits).isEqualTo(2);
        assertThat(report.totalRevenue).isEqualByComparingTo("200.00");
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(reports.excel(report)))) {
            assertThat(workbook.getSheetAt(0).getRow(4).getCell(1).getNumericCellValue()).isEqualTo(200d);
            assertThat(workbook.getSheetAt(0).getRow(4).getCell(3).getNumericCellValue()).isEqualTo(2d);
        }
        byte[] pdf = reports.pdf(report);
        com.lowagie.text.pdf.PdfReader reader = new com.lowagie.text.pdf.PdfReader(pdf);
        try {
            String text = new com.lowagie.text.pdf.parser.PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains("BÁO CÁO DOANH THU", "đơn đã hoàn tất", "200");
        } finally {
        reader.close();
        }
        assertThatThrownBy(() -> reports.report("day", selected.plusDays(1), selected))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Ngày bắt đầu");
    }

    private void addOrder(Fixture fixture, OrderStatus status, LocalDateTime completedAt, int quantity) {
        CustomerOrder order = new CustomerOrder();
        order.setCode("DH-" + UUID.randomUUID());
        order.setRequestKey(UUID.randomUUID().toString());
        order.setAccount(em.getReference(UserAccount.class, fixture.account.getId()));
        order.setRecipient("Khách hàng");
        order.setPhone("0912345678");
        order.setAddress("TP. Hồ Chí Minh");
        order.setPaymentMethod(PaymentMethod.COD);
        order.setPaymentStatus(status == OrderStatus.COMPLETED ? PaymentStatus.PAID : PaymentStatus.UNPAID);
        order.setStatus(status);
        order.setCreatedAt(completedAt.minusHours(2));
        order.setCompletedAt(completedAt);
        order.setTotal(new BigDecimal("100.00").multiply(BigDecimal.valueOf(quantity)));
        OrderItem item = new OrderItem();
        item.setOrder(order);
        item.setProduct(em.getReference(Product.class, fixture.product.getId()));
        item.setProductName(fixture.product.getName());
        item.setQuantity(quantity);
        item.setUnitPrice(new BigDecimal("100.00"));
        item.setLineTotal(order.getTotal());
        order.getItems().add(item);
        em.persist(order);
    }

    private record Fixture(UserAccount account, Category category, Product product, iuh.fit.webpc.entity.Supplier supplier) {
    }
}
