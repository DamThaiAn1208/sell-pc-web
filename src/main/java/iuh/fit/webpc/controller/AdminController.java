package iuh.fit.webpc.controller;

import iuh.fit.webpc.dto.AdminForms.*;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.service.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

// Controller cho toàn bộ khu vực quản trị, mọi đường dẫn đều bắt đầu bằng /admin
@Controller
@RequestMapping("/admin")
public class AdminController {
    private final AdminService admin;
    private final ReportService reports;
    private final AccountService accounts;
    private final OrderService orders;
    private final VectorSearchService vectorSearch;
    private final ProductShoppingLinks shoppingLinks;

    public AdminController(AdminService admin, ReportService reports, AccountService accounts,
                           OrderService orders, VectorSearchService vectorSearch, ProductShoppingLinks shoppingLinks) {
        this.admin = admin; this.reports = reports; this.accounts = accounts;
        this.orders = orders; this.vectorSearch = vectorSearch;
        this.shoppingLinks = shoppingLinks;
    }

    // Cấu hình cách đổ dữ liệu form vào object
    @InitBinder
    void bind(WebDataBinder binder) {
        // gán thẳng vào field ko cần set
        binder.initDirectFieldAccess();
        // giới hạn độ dài list
        binder.setAutoGrowCollectionLimit(100);
    }

    // Gán các thông tin chung cho mỗi trang: mục menu đang chọn và tiêu đề
    private void page(Model model, String active, String title) {
        model.addAttribute("activePage", active);
        model.addAttribute("activeNav", active);
        model.addAttribute("title", title);
        model.addAttribute("pageTitle", title);
    }

    // ===================== TỔNG QUAN =====================

    // Trang tổng quan: số liệu chung, đơn gần đây, hàng sắp hết, doanh thu 7 ngày
    @GetMapping({"", "/"})
    public String dashboard(Model model) {
        page(model, "dashboard", "Tổng quan");
        model.addAttribute("stats", admin.dashboard());
        model.addAttribute("recentOrders", admin.recentOrders());
        model.addAttribute("lowStock", admin.lowStock());

        // 7 ngày gần nhất tính cả hôm nay, theo giờ Việt Nam
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        ReportService.ReportResult trend = reports.report("day", today.minusDays(6), today);

        model.addAttribute("trendRows", trend.rows);
        model.addAttribute("trendMaxRevenue", trend.maxRevenue);

        return "admin/dashboard";
    }

    // ===================== SẢN PHẨM =====================

    // Danh sách sản phẩm: tìm theo từ khóa, lọc theo loại và trạng thái, có phân trang
    @GetMapping("/products")
    public String products(@RequestParam(required = false) String q,
                           @RequestParam(required = false) Long categoryId,
                           @RequestParam(defaultValue = "") String state,
                           @RequestParam(defaultValue = "0") int page,
                           Model model) {
        page(model, "products", "Quản lý sản phẩm");
        model.addAttribute("products", admin.productPage(q, categoryId, state, page));
        model.addAttribute("categories", admin.allCategories());

        // trả lại bộ lọc để form giữ nguyên giá trị đã chọn
        model.addAttribute("q", q);
        model.addAttribute("categoryId", categoryId);
        model.addAttribute("state", state);
        model.addAttribute("vectorStats", vectorSearch.stats());
        return "admin/products";
    }

    @PostMapping("/products/reindex-vectors")
    public String reindexVectors(RedirectAttributes redirect) {
        int count = vectorSearch.reindexAll();
        redirect.addFlashAttribute("success", "Đã đồng bộ lại Vector Database cho " + count + " sản phẩm (" + vectorSearch.activeModelName() + ").");
        return "redirect:/admin/products";
    }

    // Mở form thêm sản phẩm mới
    @GetMapping("/products/new")
    public String newProduct(Model model) {
        return productForm(new ProductForm(), model);
    }

    // Mở form sửa, đổ sẵn dữ liệu của sản phẩm
    @GetMapping("/products/{id}/edit")
    public String editProduct(@PathVariable Long id, Model model) {
        return productForm(ProductForm.from(admin.product(id)), model);
    }

    // Dùng chung cho thêm và sửa: id null là thêm mới
    private String productForm(ProductForm form, Model model) {
        page(model, "products", form.id == null ? "Thêm sản phẩm" : "Sửa sản phẩm");
        model.addAttribute("form", form);
        model.addAttribute("categories", admin.allCategories());
        model.addAttribute("attributeGroups", admin.attributesByCategory());
        model.addAttribute("componentKeys", Arrays.stream(PcComponent.values()).map(PcComponent::code).collect(Collectors.toSet()));

        if (form.id != null) {
            Product product = admin.product(form.id);
            model.addAttribute("product", product);
            model.addAttribute("catalogManufacturerUrl", shoppingLinks.catalogManufacturerUrl(product.getCode()));
        }

        return "admin/product-form";
    }

    // Lưu sản phẩm (thêm hoặc sửa), kèm ảnh upload nếu có
    @PostMapping("/products/save")
    public String saveProduct(@ModelAttribute("form") ProductForm form,
                              BindingResult result,
                              @RequestParam(name = "imageUpload", required = false) MultipartFile image,
                              Model model,
                              RedirectAttributes redirect) {
        // lỗi kiểu dữ liệu thì quay lại form
        if (result.hasErrors()) {
            model.addAttribute("error", "Vui lòng kiểm tra kiểu dữ liệu giá và các trường bắt buộc.");
            return productForm(form, model);
        }

        // lỗi nghiệp vụ cũng quay lại form kèm thông báo
        try {
            admin.saveProduct(form, image);
        } catch (BusinessException ex) {
            model.addAttribute("error", ex.getMessage());
            return productForm(form, model);
        }

        redirect.addFlashAttribute("success", "Đã lưu sản phẩm.");
        return "redirect:/admin/products";
    }

    // Xóa sản phẩm
    @PostMapping("/products/{id}/delete")
    public String deleteProduct(@PathVariable Long id, RedirectAttributes redirect) {
        try {
            admin.deleteProduct(id);
            redirect.addFlashAttribute("success", "Đã xóa sản phẩm.");
        } catch (BusinessException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }

        return "redirect:/admin/products";
    }

    // ===================== LOẠI SẢN PHẨM =====================

    // Danh sách loại sản phẩm, nếu có ?edit=id thì form hiện dữ liệu để sửa
    @GetMapping("/categories")
    public String categories(@RequestParam(required = false) Long edit, Model model) {
        CategoryForm form = edit == null ? new CategoryForm() : CategoryForm.from(admin.category(edit));
        return categoryForm(form, model);
    }

    // Chuẩn bị dữ liệu cho trang loại sản phẩm
    private String categoryForm(CategoryForm form, Model model) {
        page(model, "categories", "Loại sản phẩm");
        model.addAttribute("categories", admin.allCategories());
        model.addAttribute("form", form);
        return "admin/categories";
    }

    // Lưu loại sản phẩm (thêm hoặc sửa)
    @PostMapping("/categories/save")
    public String saveCategory(@ModelAttribute("form") CategoryForm form,
                               BindingResult result,
                               Model model,
                               RedirectAttributes redirect) {
        if (result.hasErrors()) {
            model.addAttribute("error", "Thứ tự hiển thị hoặc danh mục cha không hợp lệ.");
            return categoryForm(form, model);
        }

        try {
            admin.saveCategory(form);
        } catch (BusinessException ex) {
            model.addAttribute("error", ex.getMessage());
            return categoryForm(form, model);
        }

        redirect.addFlashAttribute("success", "Đã lưu loại sản phẩm.");
        return "redirect:/admin/categories";
    }

    // Xóa loại sản phẩm
    @PostMapping("/categories/{id}/delete")
    public String deleteCategory(@PathVariable Long id, RedirectAttributes redirect) {
        try {
            admin.deleteCategory(id);
            redirect.addFlashAttribute("success", "Đã xóa loại sản phẩm.");
        } catch (BusinessException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }

        return "redirect:/admin/categories";
    }

    // ===================== ĐƠN HÀNG =====================

    // Danh sách đơn hàng: tìm kiếm, lọc theo trạng thái và khoảng ngày
    @GetMapping("/orders")
    public String orders(@RequestParam(required = false) String q,
                         @RequestParam(required = false) OrderStatus status,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                         @RequestParam(defaultValue = "0") int page,
                         Model model) {
        page(model, "orders", "Quản lý đơn hàng");

        // bộ lọc không hợp lệ thì hiện lỗi và danh sách rỗng
        try {
            model.addAttribute("orders", admin.orderPage(q, status, from, to, page));
        } catch (BusinessException ex) {
            model.addAttribute("error", ex.getMessage());
            model.addAttribute("orders", Page.empty());
        }

        model.addAttribute("q", q);
        model.addAttribute("status", status);
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("statuses", OrderStatus.values());
        return "admin/orders";
    }

    // Chi tiết một đơn hàng
    @GetMapping("/orders/{id}")
    public String order(@PathVariable Long id, Model model) {
        CustomerOrder order = orders.findForAdmin(id);
        page(model, "orders", "Đơn hàng #" + order.getCode());
        model.addAttribute("order", order);
        return "admin/order-detail";
    }

    // Chuyển trạng thái đơn hàng, người thao tác là tài khoản đang đăng nhập
    @PostMapping("/orders/{id}/transition")
    public String transition(@PathVariable Long id,
                             @RequestParam String action,
                             @RequestParam(defaultValue = "false") boolean received,
                             @RequestParam(defaultValue = "") String note,
                             Authentication authentication,
                             RedirectAttributes redirect) {
        try {
            orders.adminTransition(id, action, received, note, accounts.current(authentication));
            redirect.addFlashAttribute("success", "Đã cập nhật trạng thái đơn hàng.");
        } catch (BusinessException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }

        return "redirect:/admin/orders/" + id;
    }

    // ===================== TỒN KHO =====================

    // Danh sách tồn kho và các biến động kho gần đây
    @GetMapping("/stock")
    public String stock(@RequestParam(required = false) String q,
                        @RequestParam(defaultValue = "") String state,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        page(model, "stock", "Quản lý tồn kho");
        model.addAttribute("products", admin.stockPage(q, state, page));
        model.addAttribute("movements", admin.recentMovements());
        model.addAttribute("q", q);
        model.addAttribute("state", state);
        return "admin/stock";
    }

    // Cập nhật ngưỡng cảnh báo sắp hết hàng của một sản phẩm
    @PostMapping("/stock/{id}/threshold")
    public String threshold(@PathVariable Long id, @RequestParam int threshold, RedirectAttributes redirect) {
        try {
            admin.updateThreshold(id, threshold);
            redirect.addFlashAttribute("success", "Đã cập nhật ngưỡng cảnh báo.");
        } catch (BusinessException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }

        return "redirect:/admin/stock";
    }

    // ===================== NHẬP HÀNG =====================

    // Danh sách phiếu nhập
    @GetMapping("/receipts")
    public String receipts(@RequestParam(required = false) String q,
                           @RequestParam(defaultValue = "0") int page,
                           Model model) {
        page(model, "receipts", "Phiếu nhập hàng");
        model.addAttribute("receipts", admin.receiptPage(q, page));
        model.addAttribute("q", q);
        return "admin/receipts";
    }

    // Mở form lập phiếu nhập, có sẵn một dòng trống
    @GetMapping("/receipts/new")
    public String newReceipt(Model model) {
        ReceiptForm form = new ReceiptForm();
        // mã riêng cho mỗi lần lập phiếu (dùng để nhận ra phiếu gửi trùng)
        form.requestKey = UUID.randomUUID().toString();
        form.lines.add(new ReceiptLine());
        return receiptForm(form, model);
    }

    // Chuẩn bị dữ liệu cho form phiếu nhập
    private String receiptForm(ReceiptForm form, Model model) {
        page(model, "receipts", "Lập phiếu nhập hàng");
        model.addAttribute("form", form);
        model.addAttribute("products", admin.allProducts());
        model.addAttribute("suppliers", admin.allSuppliers());
        return "admin/receipt-form";
    }

    // Gửi phiếu nhập, thành công thì chuyển sang trang chi tiết phiếu
    @PostMapping("/receipts")
    public String receive(@ModelAttribute("form") ReceiptForm form,
                          BindingResult result,
                          Authentication authentication,
                          Model model,
                          RedirectAttributes redirect) {
        if (result.hasErrors()) {
            model.addAttribute("error", "Vui lòng kiểm tra sản phẩm, số lượng và đơn giá nhập.");
            return receiptForm(form, model);
        }

        try {
            StockReceipt receipt = admin.receive(form, accounts.current(authentication));
            redirect.addFlashAttribute("success", "Đã xác nhận phiếu nhập và cập nhật tồn kho.");
            return "redirect:/admin/receipts/" + receipt.getId();
        } catch (BusinessException ex) {
            model.addAttribute("error", ex.getMessage());
            return receiptForm(form, model);
        }
    }

    // Chi tiết một phiếu nhập
    @GetMapping("/receipts/{id}")
    public String receipt(@PathVariable Long id, Model model) {
        StockReceipt receipt = admin.receipt(id);
        page(model, "receipts", "Phiếu nhập #" + receipt.getCode());
        model.addAttribute("receipt", receipt);
        return "admin/receipt-detail";
    }

    // Xác nhận phiếu nhập để cộng tồn kho
    @PostMapping("/receipts/{id}/confirm")
    public String confirmReceipt(@PathVariable Long id, Authentication authentication, RedirectAttributes redirect) {
        try {
            admin.confirmReceipt(id, accounts.current(authentication));
            redirect.addFlashAttribute("success", "Đã xác nhận phiếu nhập. Tồn kho đã được cập nhật.");
        } catch (BusinessException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }

        return "redirect:/admin/receipts/" + id;
    }

    // Thêm nhà cung cấp rồi quay lại form lập phiếu nhập
    @PostMapping("/suppliers")
    public String supplier(@ModelAttribute SupplierForm form, BindingResult result, RedirectAttributes redirect) {
        if (result.hasErrors()) {
            redirect.addFlashAttribute("error", "Thông tin nhà cung cấp chưa hợp lệ.");
        } else {
            try {
                admin.saveSupplier(form);
                redirect.addFlashAttribute("success", "Đã thêm nhà cung cấp.");
            } catch (BusinessException ex) {
                redirect.addFlashAttribute("error", ex.getMessage());
            }
        }

        return "redirect:/admin/receipts/new";
    }

    // ===================== TÀI KHOẢN =====================

    // Danh sách tài khoản: tìm kiếm, lọc theo vai trò và trạng thái
    @GetMapping("/accounts")
    public String accounts(@RequestParam(required = false) String q,
                           @RequestParam(required = false) Role role,
                           @RequestParam(defaultValue = "") String state,
                           @RequestParam(defaultValue = "0") int page,
                           Model model) {
        page(model, "accounts", "Quản lý tài khoản");
        model.addAttribute("accounts", admin.accountPage(q, role, state, page));
        model.addAttribute("q", q);
        model.addAttribute("role", role);
        model.addAttribute("state", state);
        model.addAttribute("roles", Role.values());
        return "admin/accounts";
    }

    // Chi tiết một tài khoản
    @GetMapping("/accounts/{id}")
    public String account(@PathVariable Long id, Model model) {
        page(model, "accounts", "Chi tiết tài khoản");
        model.addAttribute("account", admin.account(id));
        model.addAttribute("roles", Role.values());
        return "admin/account-detail";
    }

    // Cập nhật thông tin và vai trò của tài khoản
    @PostMapping("/accounts/{id}/update")
    public String updateAccount(@PathVariable Long id,
                                @ModelAttribute AccountForm form,
                                BindingResult result,
                                Authentication authentication,
                                RedirectAttributes redirect) {
        if (result.hasErrors()) {
            redirect.addFlashAttribute("error", "Vui lòng kiểm tra vai trò và các thông tin tài khoản.");
        } else {
            try {
                admin.updateAccount(id, form, accounts.current(authentication));
                redirect.addFlashAttribute("success", "Đã cập nhật tài khoản.");
            } catch (BusinessException ex) {
                redirect.addFlashAttribute("error", ex.getMessage());
            }
        }

        return "redirect:/admin/accounts/" + id;
    }

    // ===================== BÁO CÁO DOANH THU =====================

    // Trang thống kê doanh thu theo kiểu gom nhóm và khoảng ngày
    @GetMapping("/reports")
    public String reports(@RequestParam(defaultValue = "day") String group,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                          Model model) {
        page(model, "reports", "Thống kê doanh thu");

        try {
            model.addAttribute("report", reports.report(group, from, to));
        } catch (BusinessException ex) {
            // điều kiện lọc sai: hiện lỗi và một báo cáo rỗng để trang vẫn hiển thị được
            model.addAttribute("error", ex.getMessage());
            LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
            model.addAttribute("report", new ReportService.ReportResult(
                    "day",
                    from == null ? today : from,
                    to == null ? today : to,
                    java.util.List.of(),
                    java.math.BigDecimal.ZERO,
                    0,
                    0,
                    java.math.BigDecimal.ZERO));
        }

        return "admin/reports";
    }

    // Xuất báo cáo ra file Excel hoặc PDF để tải về
    @GetMapping("/reports/export")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = "xlsx") String format,
                                         @RequestParam(defaultValue = "day") String group,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReportService.ReportResult report = reports.report(group, from, to);

        if (!format.equals("xlsx") && !format.equals("pdf")) {
            throw new BusinessException("Định dạng xuất chỉ hỗ trợ Excel hoặc PDF.");
        }

        byte[] data = format.equals("pdf") ? reports.pdf(report) : reports.excel(report);
        String contentType = format.equals("pdf")
                ? MediaType.APPLICATION_PDF_VALUE
                : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        String filename = "pcspace-revenue-" + report.from + "-" + report.to + "." + format;

        // attachment: trình duyệt tải file về; noStore: không lưu cache
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .cacheControl(CacheControl.noStore())
                .body(data);
    }
}
