# PCSPACE

Website bán PC và linh kiện máy tính, đồ án môn WWW Java (IUH).

## Giới thiệu ứng dụng

PCSPACE là cửa hàng trực tuyến chuyên bán bộ PC lắp sẵn và linh kiện (CPU, VGA, RAM, SSD, mainboard, nguồn, case, tản nhiệt...). Ứng dụng có hai phía:

- **Khách hàng:** xem và tìm sản phẩm, lọc theo thông số và khoảng giá, so sánh sản phẩm, xem bộ PC gồm những linh kiện nào, bỏ vào giỏ hàng, đặt hàng (COD hoặc chuyển khoản), theo dõi và hủy đơn, quản lý tài khoản. Có khung chat tư vấn bằng AI giúp gợi ý sản phẩm theo nhu cầu và ngân sách.
- **Quản trị viên:** quản lý đơn hàng (duyệt, giao, hoàn tất, hủy), sản phẩm và ảnh, danh mục, nhà cung cấp, phiếu nhập kho, tồn kho, tài khoản, banner trang chủ và xem báo cáo doanh thu (xuất Excel, PDF).

## Công nghệ sử dụng

| Nhóm | Công nghệ |
| --- | --- |
| Ngôn ngữ | Java 17 |
| Framework | Spring Boot 3.5 (Spring MVC) |
| Giao diện | Thymeleaf, HTML, CSS, JavaScript, htmx, Toastify |
| Truy cập dữ liệu | Spring Data JPA (Hibernate) |
| Bảo mật | Spring Security (đăng nhập, phân quyền, CSRF, mã hóa mật khẩu BCrypt) |
| Cơ sở dữ liệu | MariaDB, quản lý phiên bản schema bằng Flyway |
| Báo cáo | Apache POI (Excel), OpenPDF (PDF) |
| Khác | Lombok, Bean Validation, Spring Mail, API AI kiểu OpenAI (chat box) |
| Kiểm thử | JUnit 5, Spring Boot Test, H2 (chỉ dùng cho test) |
| Công cụ | Maven Wrapper, Git, HeidiSQL |

## Hướng dẫn cài đặt trên Windows

### Bước 1. Cài phần mềm cần thiết

| Phần mềm | Dùng để | Ghi chú |
| --- | --- | --- |
| JDK 17 trở lên | Chạy ứng dụng | Sau khi cài, mở PowerShell gõ `java -version` để kiểm tra |
| MariaDB | Cơ sở dữ liệu | Trong lúc cài sẽ yêu cầu đặt mật khẩu cho tài khoản `root`, hãy nhớ mật khẩu này |
| HeidiSQL | Chạy các file `.sql` | Thường có sẵn khi cài MariaDB; nếu chưa có thì tải riêng |
| Git | Tải mã nguồn về | Có thể bỏ qua nếu tải ZIP từ GitHub |

Không cần cài Maven vì dự án có sẵn Maven Wrapper. Lần chạy đầu cần có mạng để tải thư viện.

### Bước 2. Tải mã nguồn

Mở PowerShell và chạy:

```powershell
git clone https://github.com/DamThaiAn1208/sell-pc-web.git
cd sell-pc-web
```

### Bước 3. Kết nối HeidiSQL với MariaDB

1. Mở HeidiSQL, bấm **New** để tạo session mới.
2. Chọn **Network type**: `MariaDB or MySQL (TCP/IP)`.
3. Điền **Hostname** `127.0.0.1`, **User** `root`, **Password** là mật khẩu root đã đặt khi cài MariaDB, **Port** `3306`.
4. Bấm **Open** để kết nối.

### Bước 4. Tạo database

1. Trong HeidiSQL chọn **File → Load SQL file...**, mở file `database/create-database.sql` trong thư mục dự án.
2. Bấm **Execute** (F9). Kết quả là database rỗng tên `pcspace_db`.
3. Chuột phải vào danh sách bên trái, chọn **Refresh** để thấy `pcspace_db`.

### Bước 5. Tạo file cấu hình

Trong thư mục dự án, chạy:

```powershell
mkdir .local
copy config\application-local.example.properties .local\application-local.properties
```

Mở file `.local\application-local.properties` bằng Notepad hoặc VS Code, sửa các dòng sau (file này không được đưa lên Git):

```properties
spring.datasource.url=jdbc:mariadb://localhost:3306/pcspace_db
spring.datasource.username=root
spring.datasource.password=mật_khẩu_root_của_bạn
app.seed-demo=true
app.demo.admin-password=mật_khẩu_bạn_muốn_cho_admin
app.demo.customer-password=mật_khẩu_bạn_muốn_cho_thaian
```

Các dòng còn lại (AI, email, ghi nhớ đăng nhập) là tùy chọn, có thể để trống.

### Bước 5b. Chạy ứng dụng lần đầu

```powershell
.\mvnw.cmd spring-boot:run
```

Đợi đến khi log hiện dòng `Started WebPcApplication`. Ở bước này ứng dụng tự tạo các bảng, hai tài khoản `admin` và `thaian`, và 7 sản phẩm gốc. Sau đó bấm `Ctrl + C` trong PowerShell để dừng.

### Bước 6. Nạp dữ liệu mẫu bằng HeidiSQL

Chọn database `pcspace_db` ở cột bên trái, rồi với **từng file** dưới đây, làm theo cách: **File → Load SQL file...** → chọn file → bấm **Execute** (F9). Chạy **đúng thứ tự**:

| Thứ tự | File trong thư mục `database/` | Tác dụng |
| --- | --- | --- |
| 1 | `seed-accounts.sql` | Thêm 100 tài khoản khách mẫu |
| 2 | `seed-products.sql` | Thêm hơn 500 sản phẩm, ảnh và thông số |
| 3 | (chạy lại ứng dụng, xem bên dưới) | Nạp thông số kỹ thuật cho sản phẩm |
| 4 | `seed-orders.sql` | Thêm hơn 300 đơn hàng mẫu và phiếu nhập kho |
| 5 | `seed-component-links.sql` | Gắn linh kiện của bộ PC với sản phẩm trong cửa hàng |

Ở thứ tự 3: sau khi chạy xong `seed-products.sql`, mở PowerShell tại thư mục dự án, chạy `.\mvnw.cmd spring-boot:run`, đợi dòng `Started WebPcApplication` rồi bấm `Ctrl + C`. Sau đó mới chạy tiếp file thứ 4 và thứ 5.

Các file seed chạy lại nhiều lần không bị trùng dữ liệu. Nếu không cần dữ liệu mẫu, bạn có thể bỏ qua cả bước này (shop chỉ còn 7 sản phẩm gốc).

### Bước 7. Chạy ứng dụng

```powershell
.\mvnw.cmd spring-boot:run
```

Mở trình duyệt vào <http://localhost:8081> (muốn đổi cổng: `$env:PORT='8080'` trước khi chạy).

| Vai trò | Tên đăng nhập | Mật khẩu |
| --- | --- | --- |
| Quản trị | `admin` | mật khẩu bạn đặt ở `app.demo.admin-password` |
| Khách hàng | `thaian` | mật khẩu bạn đặt ở `app.demo.customer-password` |

Trang quản trị nằm ở <http://localhost:8081/admin>. 100 tài khoản khách trong `seed-accounts.sql` dùng chung mật khẩu với `thaian`.

### Lỗi thường gặp

- **`Access denied for user 'root'`:** sai mật khẩu trong `.local\application-local.properties`.
- **`Unknown database 'pcspace_db'`:** chưa làm Bước 4.
- **`Port 8081 was already in use`:** đang có chương trình khác dùng cổng này, đổi cổng bằng biến `PORT`.
- **HeidiSQL báo thiếu bảng khi chạy `seed-products.sql`:** chưa chạy ứng dụng lần đầu (Bước 5b).
- **Chữ tiếng Việt bị lỗi trong database:** tạo lại database bằng đúng file `create-database.sql` (đã đặt sẵn bộ mã `utf8mb4`).

## Cấu hình tùy chọn

Đặt trong `.local\application-local.properties`. Không đưa khóa và mật khẩu lên Git.

- **Chat box tư vấn:** cần cả `app.ai.chat.api-key` và `app.ai.chat.model` (cùng `app.ai.chat.base-url`). Để trống thì chat box tắt. Câu hỏi và thông tin sản phẩm được gửi tới nhà cung cấp AI.
- **Tìm kiếm bằng vector:** `app.ai.gemini.api-key`; để trống thì dùng bộ tìm kiếm cục bộ.
- **Quên mật khẩu:** mặc định link đặt lại mật khẩu được in ra cửa sổ chạy server, không gửi email thật.
- **Ghi nhớ đăng nhập:** đặt `app.remember-me.key` là một chuỗi ngẫu nhiên dài.

## Kiểm thử và đóng gói

```powershell
.\mvnw.cmd test
.\mvnw.cmd package
java -jar target\web-pc-0.0.1-SNAPSHOT.jar
```

Test dùng H2 trong bộ nhớ, không đụng tới database MariaDB của bạn.

## Cấu trúc thư mục

```text
src/main/java/iuh/fit/webpc/
  config/       Cấu hình MVC, Security, dữ liệu mẫu
  security/     Người dùng đăng nhập, kiểm tra hiệu lực phiên
  controller/   Xử lý HTTP
  service/      Nghiệp vụ và transaction
  repository/   Truy vấn JPA
  entity/       Mô hình dữ liệu
  dto/          Form nhận từ trình duyệt
src/main/resources/
  db/migration/ Schema Flyway (V1 đến V7)
  templates/    Thymeleaf
  static/       CSS, JavaScript, ảnh, font
  catalog/      Thông số sản phẩm mẫu
database/       create-database.sql và các file seed dữ liệu mẫu
docs/           Nguồn dữ liệu sản phẩm và đối chiếu use case
```

## Lưu ý

- Dữ liệu sản phẩm, giá, tồn kho, đơn hàng và tài khoản mẫu chỉ để minh họa.
- Ảnh tải lên được lưu trong thư mục `uploads/` (tối đa 5 MB); khi sao lưu cần sao lưu cả database và thư mục này.
- Chưa tích hợp cổng thanh toán hay SMTP thật.
