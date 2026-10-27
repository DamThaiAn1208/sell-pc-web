# Đối chiếu 29 use case PCSPACE

Các nhóm nghiệp vụ trong báo cáo V3 được triển khai thành các luồng dưới đây, tương ứng bản đồ 29 use case trong Figma. Các màn bản đồ và kiểm thử prototype không phải trang bán hàng.

| STT | Use case | Điểm vào và xử lý |
| --- | --- | --- |
| 1 | Đăng nhập | `/login`; Spring Security form login, đổi session ID, kiểm tra khóa tài khoản |
| 2 | Đăng ký | `/register`; kiểm tra dữ liệu, tên/email duy nhất, chỉ tạo CUSTOMER |
| 3 | Thông tin cá nhân | `/account/profile`; họ tên, ngày sinh, liên hệ, địa chỉ |
| 4 | Quên/đặt lại mật khẩu | `/forgot-password`, `/reset-password`; token băm, một lần, 30 phút |
| 5 | Đổi mật khẩu | `/account/password`; kiểm tra mật khẩu hiện tại, vô hiệu hóa phiên cũ |
| 6 | Đăng xuất | POST `/logout`, CSRF, xóa session |
| 7 | Tra cứu sản phẩm | `/products`; từ khóa, danh mục con, thương hiệu, cấu hình, giá, sắp xếp và phân trang |
| 8 | Chi tiết sản phẩm | `/products/{id}`; ảnh, cấu hình, giá, mô tả và tình trạng hàng |
| 9 | Thêm vào giỏ | POST `/cart/add`; cộng số lượng, kiểm tra tồn |
| 10 | Xem/cập nhật giỏ | `/cart`, POST update/remove; session khách, database tài khoản và gộp khi đăng nhập |
| 11 | Đặt hàng | `/checkout`; yêu cầu đăng nhập, kiểm tra lại giá/tồn, transaction, chống gửi lặp |
| 12 | Thanh toán | COD và BANK_TRANSFER; cấu hình ngân hàng, đối soát thủ công |
| 13 | Xem đơn hàng | `/orders`, `/orders/{id}`; chỉ chủ đơn được xem, bộ lọc trạng thái và lịch sử |
| 14 | Khách hủy đơn | POST `/orders/{id}/cancel`; chỉ PENDING, hoàn tồn một lần |
| 15 | Quản trị tra cứu/chi tiết đơn | `/admin/orders`; mã/khách/trạng thái/thời gian |
| 16 | Duyệt/đối soát đơn | `/admin/orders/{id}`; BANK_TRANSFER phải xác nhận nhận đủ tiền |
| 17 | Cập nhật giao hàng | APPROVED → SHIPPING → COMPLETED; ghi nhận thời gian và doanh thu |
| 18 | Quản trị hủy đơn | Trước SHIPPING, bắt buộc lý do; hoàn tồn và ghi nhận hoàn tiền thủ công nếu đã thu |
| 19 | Thêm sản phẩm | `/admin/products/new`; mã tự tạo nếu trống, cấu hình, giá, ảnh |
| 20 | Sửa sản phẩm | `/admin/products/{id}/edit`; bảo toàn snapshot giao dịch, có ngừng kinh doanh |
| 21 | Xóa sản phẩm | POST delete; chặn nếu có giao dịch, biến động hoặc giỏ hàng liên quan |
| 22 | Thêm loại | `/admin/categories`; danh mục cha, thứ tự, trạng thái và tên duy nhất cùng cha |
| 23 | Sửa loại | Kiểm tra cây cha–con không tạo vòng lặp |
| 24 | Xóa loại | Chặn khi còn sản phẩm hoặc danh mục con |
| 25 | Nhập hàng | `/admin/receipts`; nhà cung cấp, nhiều dòng, gộp dòng trùng cùng giá, xác nhận một lần |
| 26 | Tồn kho/cảnh báo | `/admin/stock`; còn/sắp hết/hết hàng, ngưỡng từng sản phẩm, lịch sử biến động |
| 27 | Quản lý tài khoản | `/admin/accounts`; tìm/lọc, sửa, phân quyền, khóa/mở; bảo vệ bản thân và quản trị cuối |
| 28 | Thống kê doanh thu | `/admin/reports`; ngày/tháng/loại, khoảng thời gian, bảng và biểu đồ, đơn hoàn tất |
| 29 | Xuất báo cáo | `/admin/reports/export`; Excel/PDF tiếng Việt cùng bộ lọc với màn hình |

Các trạng thái ngoại lệ có xử lý: dữ liệu trống, lọc giá/ngày sai, hết hàng, tồn thay đổi, dữ liệu form sai, tài khoản bị khóa, link hết hạn/đã dùng, chuyển trạng thái sai, không đủ quyền, sản phẩm/danh mục không thể xóa, không thể hạ/khóa quản trị cuối, và xuất báo cáo thất bại.

## Bằng chứng kiểm tra

- `CoreCommerceIntegrationTests`: giá ở server và snapshot, rollback, chống gửi lặp, quyền sở hữu, hủy/hoàn tồn, thanh toán/trạng thái và tranh mua đơn vị tồn cuối.
- `AdminBusinessRulesTests`: phiếu nhập gửi lặp, rollback, gộp dòng, xác nhận nháp, vòng danh mục, bảo vệ quản trị, dữ liệu Excel và chữ Việt PDF.
- `HttpSecurityIntegrationTests`: CSRF, session fixation, luồng quay lại checkout, khóa/đổi vai trò/đổi mật khẩu, quyền sở hữu và token reset.
- `SessionCartConcurrencyTests`: thao tác giỏ đồng thời, khôi phục giỏ khi rollback và đọc lại dữ liệu sau khóa khi persistence context có dữ liệu cũ.
- Kiểm tra trình duyệt với MariaDB: trang công khai và quản trị, ảnh, bộ lọc, responsive, đăng nhập, giỏ khách → checkout → đơn COD hoàn tất; đơn chuyển khoản → đối soát → hủy → ghi nhận hoàn tiền. Các giao dịch chạy thử có ghi chú “Kiểm thử”, chỉ là dữ liệu minh họa.

SMTP và ngân hàng thật cần cấu hình riêng. Chế độ local email được kiểm thử qua log; chuyển khoản và hoàn tiền vẫn là thao tác đối soát thủ công.
