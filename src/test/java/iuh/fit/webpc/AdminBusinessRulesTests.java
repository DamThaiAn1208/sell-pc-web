package iuh.fit.webpc;

import iuh.fit.webpc.dto.AdminForms.*;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.repository.*;
import iuh.fit.webpc.service.AdminService;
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
@Import({AdminService.class, ReportService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AdminBusinessRulesTests {
    @Autowired AdminService admin;
    @Autowired ReportService reports;
    @Autowired ProductRepository products;
    @Autowired StockReceiptRepository receipts;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager transactionManager;

    private <T> T tx(Supplier<T> task) { return new TransactionTemplate(transactionManager).execute(status -> task.get()); }

    private Fixture fixture() {
        return tx(() -> {
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            UserAccount account = new UserAccount(); account.username = "admin-" + suffix;
            account.email = suffix + "@pcspace.test"; account.passwordHash = "not-used-in-this-test";
            account.fullName = "Quản trị kiểm thử"; account.enabled = true; account.role = Role.ADMIN;
            em.persist(account);
            Category category = new Category(); category.name = "Loại " + suffix; category.active = true; em.persist(category);
            Product product = new Product(); product.code = "TEST-" + suffix; product.name = "PC kiểm thử";
            product.category = category; product.price = new BigDecimal("100.00"); product.stock = 10;
            product.imageUrl = "/images/product-pc.svg"; em.persist(product);
            iuh.fit.webpc.entity.Supplier supplier = new iuh.fit.webpc.entity.Supplier();
            supplier.name = "Nhà cung cấp " + suffix; supplier.active = true; em.persist(supplier);
            em.flush();
            return new Fixture(account, category, product, supplier);
        });
    }

    private ReceiptForm receiptForm(Fixture f, int quantity) {
        ReceiptForm command = new ReceiptForm(); command.requestKey = UUID.randomUUID().toString(); command.supplierId = f.supplier.id;
        ReceiptLine line = new ReceiptLine(); line.productId = f.product.id; line.quantity = quantity; line.unitCost = new BigDecimal("60.00");
        command.lines.add(line); return command;
    }

    @Test
    void repeatingAReceiptRequestAddsStockOnlyOnce() {
        Fixture f = fixture(); ReceiptForm command = receiptForm(f, 4);
        StockReceipt first = admin.receive(command, f.account);
        StockReceipt replay = admin.receive(command, f.account);
        assertThat(replay.id).isEqualTo(first.id);
        assertThat(products.findById(f.product.id).orElseThrow().stock).isEqualTo(14);
        assertThat(tx(() -> em.createQuery("select count(m) from StockMovement m where m.product.id=:id", Long.class)
                .setParameter("id", f.product.id).getSingleResult())).isEqualTo(1L);
    }

    @Test
    void invalidLaterReceiptLineRollsBackEarlierInventoryChanges() {
        Fixture f = fixture(); ReceiptForm command = receiptForm(f, 4);
        ReceiptLine missing = new ReceiptLine(); missing.productId = Long.MAX_VALUE; missing.quantity = 1; missing.unitCost = BigDecimal.ONE;
        command.lines.add(missing);
        assertThatThrownBy(() -> admin.receive(command, f.account)).isInstanceOf(BusinessException.class);
        assertThat(products.findById(f.product.id).orElseThrow().stock).isEqualTo(10);
        assertThat(receipts.findByRequestKey(command.requestKey)).isEmpty();
        assertThat(tx(() -> em.createQuery("select count(m) from StockMovement m where m.product.id=:id", Long.class)
                .setParameter("id", f.product.id).getSingleResult())).isZero();
    }

    @Test
    void duplicateProductLinesAreConsolidatedWithTheirQuantity() {
        Fixture f = fixture(); ReceiptForm command = receiptForm(f, 2);
        ReceiptLine duplicate = new ReceiptLine(); duplicate.productId = f.product.id; duplicate.quantity = 3; duplicate.unitCost = new BigDecimal("60.00");
        command.lines.add(duplicate);
        StockReceipt receipt = admin.receive(command, f.account);
        assertThat(receipt.items).hasSize(1);
        assertThat(receipt.items.get(0).quantity).isEqualTo(5);
        assertThat(receipt.total).isEqualByComparingTo("300.00");
        assertThat(products.findById(f.product.id).orElseThrow().stock).isEqualTo(15);
    }

    @Test
    void confirmingADraftTwiceHasOneInventoryEffect() {
        Fixture f = fixture();
        Long id = tx(() -> {
            StockReceipt receipt = new StockReceipt(); receipt.code = "PN-" + UUID.randomUUID();
            receipt.requestKey = UUID.randomUUID().toString(); receipt.supplier = em.getReference(iuh.fit.webpc.entity.Supplier.class, f.supplier.id);
            receipt.createdBy = em.getReference(UserAccount.class, f.account.id); receipt.total = new BigDecimal("180.00");
            StockReceiptItem item = new StockReceiptItem(); item.receipt = receipt;
            item.product = em.getReference(Product.class, f.product.id); item.quantity = 3;
            item.unitCost = new BigDecimal("60.00"); item.lineTotal = new BigDecimal("180.00");
            receipt.items.add(item); em.persist(receipt); em.flush(); return receipt.id;
        });
        admin.confirmReceipt(id, f.account); admin.confirmReceipt(id, f.account);
        assertThat(products.findById(f.product.id).orElseThrow().stock).isEqualTo(13);
        assertThat(receipts.findById(id).orElseThrow().confirmed).isTrue();
    }

    @Test
    void categoryCannotBeMovedBelowItsOwnDescendant() {
        Fixture f = fixture();
        Long childId = tx(() -> {
            Category child = new Category(); child.name = "Danh mục con " + UUID.randomUUID();
            child.parent = em.getReference(Category.class, f.category.id); em.persist(child); em.flush(); return child.id;
        });
        CategoryForm move = new CategoryForm(); move.id = f.category.id; move.name = f.category.name; move.parentId = childId;
        assertThatThrownBy(() -> admin.saveCategory(move)).isInstanceOf(BusinessException.class).hasMessageContaining("vòng lặp");
        assertThat(admin.category(f.category.id).parent).isNull();
    }

    @Test
    void administratorCannotLockOrDemoteTheCurrentAccount() {
        Fixture f = fixture(); AccountForm form = new AccountForm(); form.role = Role.CUSTOMER; form.enabled = false;
        form.fullName = f.account.fullName; form.email = f.account.email;
        assertThatThrownBy(() -> admin.updateAccount(f.account.id, form, f.account))
                .isInstanceOf(BusinessException.class).hasMessageContaining("chính mình");
        assertThat(admin.account(f.account.id).enabled).isTrue();
        assertThat(admin.account(f.account.id).role).isEqualTo(Role.ADMIN);
    }

    @Test
    void reportAndExcelIncludeOnlyOrdersCompletedInsideTheSelectedPeriod() throws Exception {
        Fixture f = fixture(); LocalDate selected = LocalDate.of(2025, 2, 10);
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
        } finally { reader.close(); }
        assertThatThrownBy(() -> reports.report("day", selected.plusDays(1), selected))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Ngày bắt đầu");
    }

    private void addOrder(Fixture fixture, OrderStatus status, LocalDateTime completedAt, int quantity) {
        CustomerOrder order = new CustomerOrder(); order.code = "DH-" + UUID.randomUUID();
        order.requestKey = UUID.randomUUID().toString(); order.account = em.getReference(UserAccount.class, fixture.account.id);
        order.recipient = "Khách hàng"; order.phone = "0912345678"; order.address = "TP. Hồ Chí Minh";
        order.paymentMethod = PaymentMethod.COD; order.paymentStatus = status == OrderStatus.COMPLETED ? PaymentStatus.PAID : PaymentStatus.UNPAID;
        order.status = status; order.createdAt = completedAt.minusHours(2); order.completedAt = completedAt;
        order.total = new BigDecimal("100.00").multiply(BigDecimal.valueOf(quantity));
        OrderItem item = new OrderItem(); item.order = order; item.product = em.getReference(Product.class, fixture.product.id);
        item.productName = fixture.product.name; item.quantity = quantity; item.unitPrice = new BigDecimal("100.00"); item.lineTotal = order.total;
        order.items.add(item); em.persist(order);
    }

    private record Fixture(UserAccount account, Category category, Product product, iuh.fit.webpc.entity.Supplier supplier) {}
}
