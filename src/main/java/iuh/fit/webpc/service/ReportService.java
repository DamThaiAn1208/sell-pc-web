package iuh.fit.webpc.service;

import com.lowagie.text.Document;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.*;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.repository.CustomerOrderRepository;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.List;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ReportService {
    private final CustomerOrderRepository orders;
    private final String configuredFont;
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public ReportService(CustomerOrderRepository orders, @Value("${app.pdf-font:}") String configuredFont) {
        this.orders = orders;
        this.configuredFont = configuredFont;
    }

    public ReportResult report(String group, LocalDate from, LocalDate to) {
        String actualGroup = group == null || group.isBlank() ? "day" : group;
        if (!Set.of("day", "month", "category").contains(actualGroup))
            throw new BusinessException("Tiêu chí báo cáo không hợp lệ.");
        LocalDate actualTo = to == null ? LocalDate.now(ZONE) : to;
        LocalDate actualFrom = from == null ? actualTo.withDayOfMonth(1) : from;
        AdminService.validateDates(actualFrom, actualTo);
        if (ChronoUnit.DAYS.between(actualFrom, actualTo) > 3660)
            throw new BusinessException("Khoảng báo cáo tối đa là 10 năm.");
        List<CustomerOrder> completed = orders.findAll().stream()
                .filter(o -> o.getStatus() == OrderStatus.COMPLETED && o.getCompletedAt() != null)
                .filter(o -> !o.getCompletedAt().toLocalDate().isBefore(actualFrom) && !o.getCompletedAt().toLocalDate().isAfter(actualTo))
                .sorted(Comparator.comparing(o -> o.getCompletedAt())).toList();
        Map<String, Accumulator> buckets = new TreeMap<>();
        // Include zero periods so the chart accurately reflects days without revenue.
        if (actualGroup.equals("day")) {
            for (LocalDate date = actualFrom; !date.isAfter(actualTo); date = date.plusDays(1))
                buckets.put(date.toString(), new Accumulator(date.format(DATE)));
        } else if (actualGroup.equals("month")) {
            for (LocalDate date = actualFrom.withDayOfMonth(1); !date.isAfter(actualTo); date = date.plusMonths(1))
                buckets.put(date.toString().substring(0, 7), new Accumulator(date.format(DateTimeFormatter.ofPattern("MM/yyyy"))));
        }
        for (CustomerOrder order : completed) {
            if (actualGroup.equals("category")) {
                for (OrderItem item : order.getItems()) {
                    String label = item.getProduct() != null && item.getProduct().getCategory() != null ? item.getProduct().getCategory().getName() : "Chưa phân loại";
                    Accumulator a = buckets.computeIfAbsent(label, Accumulator::new);
                    a.revenue = a.revenue.add(item.getLineTotal());
                    a.units += item.getQuantity();
                    a.orderIds.add(order.getId());
                }
            } else {
                LocalDate date = order.getCompletedAt().toLocalDate();
                String key = actualGroup.equals("month") ? date.toString().substring(0, 7) : date.toString();
                Accumulator a = buckets.get(key);
                a.revenue = a.revenue.add(order.getTotal());
                a.units += order.getItems().stream().mapToLong(item -> item.getQuantity()).sum();
                a.orderIds.add(order.getId());
            }
        }
        List<ReportRow> rows = buckets.values().stream()
                .map(a -> new ReportRow(a.label, a.revenue, a.orderIds.size(), a.units)).toList();
        BigDecimal totalRevenue = completed.stream().map(o -> o.getTotal()).reduce(BigDecimal.ZERO, BigDecimal::add);
        long totalUnits = completed.stream().flatMap(o -> o.getItems().stream()).mapToLong(i -> i.getQuantity()).sum();
        BigDecimal maxRevenue = rows.stream().map(ReportRow::getRevenue).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        return new ReportResult(actualGroup, actualFrom, actualTo, rows, totalRevenue, completed.size(), totalUnits, maxRevenue);
    }

    public byte[] excel(ReportResult report) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Doanh thu PCSPACE");
            CellStyle heading = workbook.createCellStyle();
            org.apache.poi.ss.usermodel.Font font = workbook.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            heading.setFont(font);
            heading.setFillForegroundColor(IndexedColors.ROYAL_BLUE.getIndex());
            heading.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            CellStyle currency = workbook.createCellStyle();
            currency.setDataFormat(workbook.createDataFormat().getFormat("#,##0\"đ\""));
            sheet.createRow(0).createCell(0).setCellValue("PCSPACE — Báo cáo doanh thu từ đơn hoàn tất");
            sheet.createRow(1).createCell(0).setCellValue("Từ " + DATE.format(report.from) + " đến " + DATE.format(report.to) + " · " + report.getGroupLabel());
            String[] headings = {"Kỳ / Loại sản phẩm", "Doanh thu (VND)", "Số đơn", "Sản phẩm đã bán"};
            Row header = sheet.createRow(3);
            for (int i = 0; i < headings.length; i++) {
                Cell c = header.createCell(i);
                c.setCellValue(headings[i]);
                c.setCellStyle(heading);
            }
            int rowNumber = 4;
            for (ReportRow data : report.rows) {
                Row row = sheet.createRow(rowNumber++);
                row.createCell(0).setCellValue(data.label);
                Cell amount = row.createCell(1);
                amount.setCellValue(data.revenue.doubleValue());
                amount.setCellStyle(currency);
                row.createCell(2).setCellValue(data.orders);
                row.createCell(3).setCellValue(data.units);
            }
            Row totals = sheet.createRow(rowNumber + 1);
            totals.createCell(0).setCellValue("Tổng cộng");
            Cell amount = totals.createCell(1);
            amount.setCellValue(report.totalRevenue.doubleValue());
            amount.setCellStyle(currency);
            totals.createCell(2).setCellValue(report.totalOrders);
            totals.createCell(3).setCellValue(report.totalUnits);
            sheet.createFreezePane(0, 4);
            sheet.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(3, Math.max(3, rowNumber - 1), 0, 3));
            sheet.setColumnWidth(0, 34 * 256);
            sheet.setColumnWidth(1, 26 * 256);
            sheet.setColumnWidth(2, 16 * 256);
            sheet.setColumnWidth(3, 24 * 256);
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
        throw new BusinessException("Không thể xuất báo cáo Excel. Vui lòng thử lại.");
        }
    }

    public byte[] pdf(ReportResult report) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] bytes;
            if (configuredFont != null && !configuredFont.isBlank())
                bytes = Files.readAllBytes(Path.of(configuredFont));
            else
                try (var in = new ClassPathResource("static/fonts/BeVietnamPro-Regular.ttf").getInputStream()) {
                bytes = in.readAllBytes();
            }
            BaseFont baseFont = BaseFont.createFont("BeVietnamPro-Regular.ttf", BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, bytes, null);
            com.lowagie.text.Font titleFont = new com.lowagie.text.Font(baseFont, 20, com.lowagie.text.Font.BOLD, new Color(20, 33, 61));
            com.lowagie.text.Font normal = new com.lowagie.text.Font(baseFont, 10);
            com.lowagie.text.Font white = new com.lowagie.text.Font(baseFont, 10, com.lowagie.text.Font.NORMAL, Color.WHITE);
            Document doc = new Document(PageSize.A4, 36, 36, 40, 40);
            PdfWriter.getInstance(doc, out);
            doc.open();
            doc.add(new Paragraph("PCSPACE · BÁO CÁO DOANH THU", titleFont));
            Paragraph subtitle = new Paragraph("Từ " + DATE.format(report.from) + " đến " + DATE.format(report.to) + " · " + report.getGroupLabel() + "\nChỉ tính các đơn đã hoàn tất.", normal);
            subtitle.setSpacingAfter(18);
            doc.add(subtitle);
            PdfPTable table = new PdfPTable(new float[]{4, 3, 1.5f, 2});
            table.setWidthPercentage(100);
            table.setHeaderRows(1);
            for (String label : List.of("Kỳ / Loại sản phẩm", "Doanh thu (VND)", "Số đơn", "SL bán")) {
                PdfPCell cell = new PdfPCell(new Phrase(label, white));
                cell.setBackgroundColor(new Color(36, 91, 232));
                cell.setPadding(8);
                table.addCell(cell);
            }
            NumberFormat money = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN"));
            for (ReportRow row : report.rows) {
                for (String value : List.of(row.label, money.format(row.revenue) + "đ", Long.toString(row.orders), Long.toString(row.units))) {
                    PdfPCell cell = new PdfPCell(new Phrase(value, normal));
                    cell.setPadding(7);
                    cell.setBorderColor(new Color(223, 229, 239));
                    table.addCell(cell);
                }
            }
            doc.add(table);
            Paragraph totals = new Paragraph("Tổng doanh thu: " + money.format(report.totalRevenue) + "đ\n" + report.totalOrders + " đơn hoàn tất · " + report.totalUnits + " sản phẩm", normal);
            totals.setSpacingBefore(18);
            doc.add(totals);
            if (report.group.equals("category")) {
                doc.add(new Paragraph("Một đơn có thể gồm nhiều loại sản phẩm. Tổng số đơn là số đơn duy nhất trong kỳ.", normal));
            }
            doc.close();
            return out.toByteArray();
        } catch (Exception ex) {
        throw new BusinessException("Không thể xuất PDF. Kiểm tra font tiếng Việt trong cấu hình hoặc thử xuất Excel.");
        }
    }

    private static class Accumulator {
        final String label;
        BigDecimal revenue = BigDecimal.ZERO;
        long units;
        Set<Long> orderIds = new HashSet<>();
        Accumulator(String label) {
            this.label = label;
        }
    }

    public static final class ReportRow {
        public final String label;
        public final BigDecimal revenue;
        public final long orders;
        public final long units;
        public ReportRow(String label, BigDecimal revenue, long orders, long units) {
            this.label = label;
            this.revenue = revenue;
            this.orders = orders;
            this.units = units;
        }
        public String getLabel() {
            return label;
        }
        public BigDecimal getRevenue() {
            return revenue;
        }
        public long getOrders() {
            return orders;
        }
        public long getUnits() {
            return units;
        }
    }

    public static final class ReportResult {
        public final String group;
        public final LocalDate from;
        public final LocalDate to;
        public final List<ReportRow> rows;
        public final BigDecimal totalRevenue;
        public final long totalOrders;
        public final long totalUnits;
        public final BigDecimal maxRevenue;
        public ReportResult(String group, LocalDate from, LocalDate to, List<ReportRow> rows, BigDecimal totalRevenue,
                            long totalOrders, long totalUnits, BigDecimal maxRevenue) {
            this.group = group;
            this.from = from;
            this.to = to;
            this.rows = rows;
            this.totalRevenue = totalRevenue;
            this.totalOrders = totalOrders;
            this.totalUnits = totalUnits;
            this.maxRevenue = maxRevenue;
        }
        public String getGroup() {
            return group;
        }
        public LocalDate getFrom() {
            return from;
        }
        public LocalDate getTo() {
            return to;
        }
        public List<ReportRow> getRows() {
            return rows;
        }
        public BigDecimal getTotalRevenue() {
            return totalRevenue;
        }
        public long getTotalOrders() {
            return totalOrders;
        }
        public long getTotalUnits() {
            return totalUnits;
        }
        public BigDecimal getMaxRevenue() {
            return maxRevenue;
        }
        public String getGroupLabel() {
            return switch (group) {
                case "month" -> "Theo tháng";
                case "category" -> "Theo loại sản phẩm";
                default -> "Theo ngày";
            }
            ;
        }
    }
}
