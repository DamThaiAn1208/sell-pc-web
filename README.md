# PCSPACE

Web app bán PC và linh kiện: Spring Boot MVC, Thymeleaf, Spring Data JPA, Spring Security và MariaDB. Giao diện tiếng Việt dựa trên [Figma PCSPACE](https://www.figma.com/design/bwoU0tm2scTDtN5hMN649n/Untitled?node-id=0-1). Báo cáo nghiệp vụ tham chiếu `N1_REPORT_V3.pdf`; nội dung nhà thuốc bị lẫn ở cuối báo cáo không thuộc ứng dụng.

## Chạy trên máy hiện tại

MariaDB 12.2 đã được kết nối tại `localhost:3306`, database `pcspace_db`. File `.local/application-local.properties` đã được cấu hình riêng trên máy; file này được Git bỏ qua. Không đưa file đó vào kho mã nguồn.

Mở terminal tại thư mục project và chạy:

```powershell
.\mvnw.cmd spring-boot:run
```

Truy cập [http://localhost:8081](http://localhost:8081) (cổng mặc định). Cổng được đổi bằng biến môi trường `PORT`, ví dụ `$env:PORT='8080'` trong PowerShell. Máy hiện tại có JDK 25; mã ứng dụng được biên dịch với `--release 17` và cũng chạy bằng JDK 17. Maven Wrapper tự tải Maven 3.9.11; không cần cài Maven toàn cục.

Tài khoản dữ liệu mẫu của bản local hiện tại:

| Vai trò | Tên đăng nhập | Mật khẩu demo |
| --- | --- | --- |
| Quản trị | `admin` | `Admin@123456` |
| Khách hàng | `thaian` | `Customer@123456` |

## Catalog sản phẩm thật

Catalog khởi tạo gồm 7 sản phẩm của AMD, Samsung và Corsair. [Seed mở rộng](database/seed-products.sql) có thêm 504 sản phẩm và thư viện ảnh cục bộ. Thông số chi tiết theo mã linh kiện, nguồn đối chiếu và phạm vi dữ liệu nằm trong [docs/CATALOG_SOURCES.md](docs/CATALOG_SOURCES.md). Giá và tồn kho dùng cho bản demo.

Khi `app.seed-demo=true`, ứng dụng tạo catalog khởi tạo và tự bổ sung thông số đã đối chiếu cho SKU mẫu hiện có. Các giá trị seed cũ được sửa khi còn khớp với giá trị gốc. Để nhập catalog mở rộng trên máy mới, chạy ứng dụng một lần để tạo schema và tài khoản mẫu, chạy `database/seed-products.sql` trong MariaDB, rồi khởi động lại ứng dụng với cấu hình demo.

Đây là tài khoản minh họa; mật khẩu khởi tạo nằm trong cấu hình local, được BCrypt trước khi lưu database. Dữ liệu mẫu chỉ được tạo khi `app.seed-demo=true` và các bảng nghiệp vụ còn trống; khởi động lại không nhân bản hay đặt lại dữ liệu.

## Cài trên máy khác

1. Cài JDK 17 trở lên, MariaDB và HeidiSQL.
2. Trong HeidiSQL, tạo session kiểu **MariaDB or MySQL (TCP/IP)**, host `localhost`, port `3306`, user `root` và mật khẩu MariaDB của máy đó.
3. Chạy `database/create-database.sql` trong tab Query của HeidiSQL.
4. Tạo thư mục `.local`, sao chép `config/application-local.example.properties` thành `.local/application-local.properties`, nhập mật khẩu database. Nếu bật dữ liệu mẫu, nhập cả `app.demo.admin-password` và `app.demo.customer-password`.
5. Chạy Maven Wrapper như trên. Flyway tạo schema; Hibernate chỉ kiểm tra schema (`ddl-auto=validate`), không tự xóa/tạo lại bảng.

Có thể dùng biến môi trường thay cấu hình file: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `SEED_DEMO`, `DEMO_ADMIN_PASSWORD`, `DEMO_CUSTOMER_PASSWORD`, `PORT`, `UPLOAD_DIR`, `APP_BASE_URL`. Cấu hình local chỉ phục vụ máy phát triển; khi dùng môi trường khác, bỏ file local và truyền cấu hình phù hợp.

## Chức năng

- Cửa hàng: trang chủ, tìm/lọc sản phẩm và cấu hình, khoảng giá, sắp xếp, phân trang, chi tiết và tình trạng hàng.
- Giỏ hàng khách lưu session; giỏ tài khoản lưu MariaDB. Đăng nhập gộp giỏ, cộng số lượng và giới hạn theo tồn kho, có thông báo điều chỉnh.
- Tài khoản: đăng ký, đăng nhập/đăng xuất, hồ sơ và ngày sinh, đổi mật khẩu, quên/đặt lại mật khẩu.
- Checkout: địa chỉ, COD hoặc chuyển khoản thủ công; đơn hàng và lịch sử trạng thái của chính khách hàng.
- Quản trị: tổng quan, đơn hàng, sản phẩm/ảnh, danh mục cha–con, nhà cung cấp, phiếu nhập, tồn kho/ngưỡng cảnh báo, tài khoản và doanh thu.
- Báo cáo: ngày/tháng/loại sản phẩm, khoảng thời gian, biểu đồ và tải Excel/PDF tiếng Việt từ dữ liệu thật.
- Giao diện responsive; font và asset Figma được lưu trong project. Không cần tài khoản Figma để chạy ứng dụng.

Các đường dẫn chính: `/`, `/products`, `/cart`, `/checkout`, `/orders`, `/account/profile`, `/account/password`, `/admin`, `/admin/orders`, `/admin/products`, `/admin/categories`, `/admin/receipts`, `/admin/stock`, `/admin/accounts`, `/admin/reports`.

## Quy tắc nghiệp vụ

**Đặt hàng:** khóa tài khoản và sản phẩm theo thứ tự ID, đọc lại tồn kho sau khi khóa, tính giá ở server, lưu snapshot tên/cấu hình/đơn giá. Tạo đơn, chi tiết, lịch sử, giảm tồn và xóa giỏ nằm trong một transaction. Khóa request duy nhất ngăn tạo đơn lặp.

**Trạng thái:** `PENDING → APPROVED → SHIPPING → COMPLETED`. Khách chỉ hủy `PENDING`; quản trị hủy trước `SHIPPING` và phải nhập lý do. Hủy hoàn tồn đúng một lần. COD ghi nhận đã thanh toán khi hoàn tất; chuyển khoản phải đối soát đủ tiền trước khi duyệt. Đơn đã thu tiền rồi hủy chuyển sang `REFUND_PENDING`; quản trị xác nhận hoàn thủ công có ghi chú để chuyển `REFUNDED`.

**Nhập kho:** một phiếu có nhiều dòng; dòng trùng sản phẩm được cộng số lượng, chỉ chấp nhận cùng đơn giá. Xác nhận phiếu một lần sẽ tăng tồn, ghi biến động và cập nhật giá nhập gần nhất. Không sửa tồn trực tiếp bằng form sản phẩm.

**Dữ liệu:** không xóa sản phẩm đã phát sinh giao dịch/biến động hoặc đang trong giỏ; có thể ngừng kinh doanh. Danh mục không tạo vòng lặp, không trùng tên cùng cha, không xóa nếu còn con/sản phẩm. Tài khoản không tự khóa/hạ vai trò; luôn giữ ít nhất một quản trị viên hoạt động.

**Doanh thu:** chỉ tính đơn `COMPLETED` theo ngày hoàn tất. Khi thống kê theo loại, một đơn có thể xuất hiện ở nhiều loại; tổng số đơn luôn là số đơn duy nhất trong kỳ.

## Email và chuyển khoản

Mặc định local dùng `app.mail-mode=console`: yêu cầu quên mật khẩu ghi đường dẫn dùng một lần vào log máy chủ, có nhãn `[LOCAL EMAIL PREVIEW]`. Token hết hạn sau 30 phút, chỉ lưu SHA-256 trong database, giới hạn tạo lại trong một phút. Không tự gửi email thật ở chế độ này.

Để thử: mở `/forgot-password`, nhập email tài khoản mẫu; lấy link trong terminal chạy server (bản chạy nền được bàn giao ghi vào `.local/server-final.log`). Sau khi đặt lại, link cũ và các phiên đăng nhập cũ không dùng tiếp được.

Để dùng SMTP, đặt `MAIL_MODE=smtp`, `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH`, `SMTP_STARTTLS` và `APP_BASE_URL`. Có thể dùng máy chủ SMTP kiểm thử local như Mailpit tại port 1025. Các cấu hình này chỉ được dùng khi người dùng yêu cầu đặt lại mật khẩu trên ứng dụng.

Thông tin chuyển khoản lấy từ `BANK_NAME`, `BANK_ACCOUNT`, `BANK_HOLDER`, `BANK_DEMO`. Mặc định là **thông tin minh họa**, giao diện có nhãn rõ. Đây là chuyển khoản và hoàn tiền thủ công, chưa tích hợp API ngân hàng/cổng thanh toán.

## Trợ lý tư vấn (chat box)

Nút tin nhắn tư vấn (góc dưới bên phải) chỉ hiện ở trang cửa hàng khi đã cấu hình cả khóa và model; khách mới vào thấy lời chào và chấm đỏ báo tin nhắn. Chat box gọi API kiểu OpenAI (`POST {base-url}/chat/completions`). Thêm vào `.local/application-local.properties`, không đưa khóa lên Git:

```properties
app.ai.chat.base-url=https://danglamgiau.com/v1
app.ai.chat.api-key=
app.ai.chat.model=
```

Tên model phải đúng với danh sách của nhà cung cấp (`GET {base-url}/models`). Có thể dùng biến môi trường `AI_CHAT_BASE_URL`, `AI_CHAT_API_KEY`, `AI_CHAT_MODEL`, `AI_CHAT_DAILY_LIMIT`.

- Mỗi câu hỏi, server tìm sản phẩm đang bán (hiểu các cụm giá như “dưới 15 triệu”, “tầm 20tr”) rồi gửi danh sách đó kèm chính sách mua hàng cho model. Giá và tình trạng trên thẻ sản phẩm lấy từ database.
- Gửi ra ngoài: câu hỏi, vài lượt hội thoại gần nhất và thông tin sản phẩm. Không gửi tài khoản hay đơn hàng; email và số điện thoại dạng thường gặp trong câu hỏi được che trước khi gửi.
- Giới hạn: 500 ký tự mỗi câu; 6 câu mỗi phút cho một phiên; 10 câu mỗi phút và 50 câu mỗi ngày cho một địa chỉ IP; 50 câu mỗi ngày cho một tài khoản; 300 câu mỗi ngày cho cả cửa hàng. Đổi các số này bằng `app.ai.chat.*` (xem `application.properties`). Bộ đếm đặt lại khi khởi động lại server. Hội thoại chỉ nằm trong session.
- Giới hạn theo IP chặn việc đổi trình duyệt hoặc xóa cookie, nhưng không chặn được người đổi mạng/VPN, và nhiều người chung một mạng bị tính chung. Khi chạy sau reverse proxy, đặt `server.forward-headers-strategy=native` để server đọc đúng IP của khách.
- Nhà cung cấp là bên thứ ba đọc được nội dung gửi đi, và câu trả lời của AI có thể sai.

## Ghi nhớ đăng nhập

Chọn “Ghi nhớ đăng nhập” để không phải đăng nhập lại trong 14 ngày, kể cả khi phiên hết hạn. Đặt `app.remember-me.key` trong `.local/application-local.properties` (hoặc biến `REMEMBER_ME_KEY`) bằng một chuỗi ngẫu nhiên dài; để trống thì cookie mất hiệu lực mỗi khi khởi động lại. Đăng xuất xóa cookie trên trình duyệt đó; đổi hoặc đặt lại mật khẩu và khóa tài khoản làm mọi cookie cũ mất hiệu lực. Không nên chọn trên máy dùng chung.

## Cấu trúc và dữ liệu

```text
src/main/java/iuh/fit/webpc/
  config/       Cấu hình MVC, Security, tiền tệ và dữ liệu mẫu
  security/     Principal và kiểm tra hiệu lực phiên
  controller/   HTTP, model giao diện, xử lý lỗi
  service/      Nghiệp vụ và transaction
  repository/   Spring Data JPA
  entity/       Mô hình dữ liệu và enum
  dto/          Form được phép nhận từ trình duyệt
src/main/resources/
  db/migration/ Schema có phiên bản Flyway
  templates/    Thymeleaf và fragments dùng chung
  static/       CSS, JavaScript, ảnh Figma, font địa phương
```

Quan hệ chính:

```mermaid
erDiagram
  USER_ACCOUNTS ||--o{ CART_ITEMS : owns
  USER_ACCOUNTS ||--o{ CUSTOMER_ORDERS : places
  USER_ACCOUNTS ||--o{ PASSWORD_RESET_TOKENS : requests
  CATEGORIES ||--o{ CATEGORIES : parent
  CATEGORIES ||--o{ PRODUCTS : contains
  PRODUCTS ||--o{ CART_ITEMS : selected
  CUSTOMER_ORDERS ||--|{ ORDER_ITEMS : contains
  CUSTOMER_ORDERS ||--o{ ORDER_EVENTS : history
  PRODUCTS ||--o{ ORDER_ITEMS : referenced
  SUPPLIERS ||--o{ STOCK_RECEIPTS : supplies
  USER_ACCOUNTS ||--o{ STOCK_RECEIPTS : creates
  STOCK_RECEIPTS ||--|{ STOCK_RECEIPT_ITEMS : contains
  PRODUCTS ||--o{ STOCK_RECEIPT_ITEMS : received
  PRODUCTS ||--o{ STOCK_MOVEMENTS : tracks
```

Vai trò được lưu bằng enum `ADMIN/CUSTOMER` trong tài khoản, cùng hồ sơ khách. `category_attributes` định nghĩa bộ trường theo danh mục. `product_attributes` chứa giá trị của từng SKU. Ảnh bổ sung dùng bảng `product_images`. Tiền dùng `BigDecimal`/`DECIMAL(19,2)`.

## Kiểm tra và đóng gói

```powershell
.\mvnw.cmd test
.\mvnw.cmd package
java -jar target/web-pc-0.0.1-SNAPSHOT.jar
```

Đã chạy thành công **41 test**, không lỗi hoặc bỏ qua, và đóng gói JAR. Test dùng H2 riêng trong bộ nhớ, không xóa hoặc thay đổi database MariaDB local. Các test kiểm tra transaction rollback, gửi lặp, quyền sở hữu, cổng chuyển trạng thái/thanh toán, hoàn tồn, gộp giỏ, hai khách mua sản phẩm cuối, nhập kho, cây danh mục, bảo vệ quản trị viên, dữ liệu Excel và chữ Việt PDF. Kiểm thử HTTP còn bao gồm CSRF, session fixation và vô hiệu hóa phiên; kiểm thử đồng thời có tình huống dữ liệu cũ trong persistence context.

Đã kiểm tra trình duyệt với MariaDB: các trang chính và các trạng thái lọc, ảnh/font local, responsive 390px, tải Excel/PDF, giỏ khách → đăng nhập → đơn COD hoàn tất; chuyển khoản → đối soát → hủy → ghi nhận hoàn tiền. Hai giao dịch minh họa tạo lúc kiểm tra có ghi chú “Kiểm thử”. Chi tiết đối chiếu chức năng nằm trong `docs/USE_CASES.md`.

Bản bàn giao có thể được chạy nền; cổng do biến `PORT` quyết định (mặc định 8081). PID được lưu trong `.local/server.pid`; để dừng bản đó trong PowerShell:

```powershell
Stop-Process -Id ([int](Get-Content .local/server.pid))
```

Sau đó có thể chạy lại bằng Maven Wrapper hoặc lệnh `java -jar` bên trên.

Ảnh tải lên nằm tại `uploads/` (tối đa 5 MB PNG/JPEG/GIF, kiểm tra dữ liệu ảnh và ghi lại PNG). Khi sao lưu cần sao lưu cả database và thư mục ảnh. Font PDF tiếng Việt được nhúng từ `static/fonts/BeVietnamPro-Regular.ttf`; có thể thay bằng đường dẫn `app.pdf-font`.

Phiên đăng nhập được kiểm tra với database mỗi yêu cầu: khóa tài khoản, đổi vai trò hoặc mật khẩu sẽ vô hiệu hóa phiên cũ. CSRF giữ bật cho POST, đăng xuất bằng POST; dữ liệu hiển thị được Thymeleaf escape.

## Giới hạn hiện tại

- Chưa cấu hình SMTP thật hoặc ngân hàng thật; hai phần này có chế độ minh họa/local nêu trên.
- Tìm kiếm cửa hàng phân trang tại database. Một số danh sách và thống kê quản trị đang xử lý trên dữ liệu tải trong service, phù hợp quy mô đồ án; khi dữ liệu lớn cần chuyển sang truy vấn tổng hợp/phân trang tại database.
- Bật Open EntityManager in View để Thymeleaf đọc quan hệ khi render; mọi thay đổi nghiệp vụ vẫn thực hiện trong transaction ở service.
- Flyway kèm Spring Boot hiện cảnh báo MariaDB 12.2 mới hơn phiên bản đã kiểm chứng của nó; schema đã được áp dụng và ứng dụng chạy với MariaDB 12.2.2 trên máy này.
- Thông số, nội dung và đơn hàng có sẵn là dữ liệu minh họa, không đại diện cửa hàng đang vận hành.

Tham khảo tương thích runtime: [Spring Boot 3.5 system requirements](https://docs.spring.io/spring-boot/3.5/system-requirements.html).
