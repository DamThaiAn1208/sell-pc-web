# Nguồn dữ liệu catalog

Đợt đối chiếu ngày **01/12/2026** dùng mã linh kiện của hãng hoặc tên phiên bản đầy đủ. Thông số ưu tiên trang kỹ thuật và datasheet chính thức. Các trang bán lẻ giúp xác định đúng biến thể tại Việt Nam, nhất là khi tên trong seed rút gọn hoặc thiếu hậu tố. [Danh mục SSD GEARVN](https://gearvn.com/collections/ssd-1tb), [linh kiện TNC Store](https://tncstore.vn/collections/linh-kien-may-tinh), [CPU AMD Ryzen 5 5600GT tại GEARVN](https://gearvn.com/products/bo-vi-xu-ly-amd-ryzen-5-5600gt).

SKU là mã nội bộ PCSPACE. Mã của hãng nằm trong trường **Mã linh kiện** khi đã xác định được. Từng nguồn nằm ngay trên nhóm dữ liệu của SKU:

| Nhóm | Dữ liệu |
| --- | --- |
| CPU, RAM, SSD | [Thông số và nguồn](../src/main/resources/catalog/specs-cpu-ram-ssd.tsv) |
| VGA, bo mạch chủ, màn hình | [Thông số và nguồn](../src/main/resources/catalog/specs-gpu-mainboard.tsv) |
| Nguồn, case, tản nhiệt, quạt, HDD | [Thông số và nguồn](../src/main/resources/catalog/specs-power-case-cooling.tsv) |
| Thẻ nhớ và PC lắp sẵn | [Thông số và nguồn](../src/main/resources/catalog/specs-memory-cards-and-pcs.tsv) |
| Tên, tóm tắt và ảnh bổ sung | [Giá trị hiệu chỉnh](../src/main/resources/catalog/specs-product-metadata.tsv), [nguồn ảnh](../src/main/resources/catalog/specs-gallery.tsv) |

Với VGA, nguồn hệ thống khuyến nghị và công suất card là hai trường riêng. Công suất của GPU theo thiết kế tham chiếu được ghi rõ trong giá trị. Tốc độ SSD và RAM theo dung lượng hoặc bộ kit được chọn. Một số biến thể chưa đủ mã linh kiện để xác nhận thời gian bảo hành, hiệu năng hoặc cấu hình phụ, nên các trường đó để trống. Bảy cấu hình PCSPACE dùng danh sách linh kiện đã có trong seed, gồm CPU, GPU, RAM và ổ lưu trữ.

File TSV có ba cột `code`, `attribute`, `value`. Cột `previous` tùy chọn lưu đúng giá trị seed cũ để áp dụng cập nhật có điều kiện. Ảnh tĩnh nằm trong `src/main/resources/static/images/products/`. Bản mở rộng lưu ảnh dưới thư mục `shop/`, còn ảnh mới của Samsung 990 EVO và 990 PRO dùng gallery chính thức.

Các tệp `manufacturer-*.tsv` chứa đường dẫn chính hãng cho sản phẩm bán lẻ theo SKU. `pc-components.tsv` lưu liên kết linh kiện của các bộ PC mẫu và giá trị cấu hình tương ứng. Trang chi tiết ưu tiên mở sản phẩm đúng model còn hàng, sau đó dùng trang hãng đã đối chiếu nếu có. Khi cấu hình chỉ ghi dung lượng hoặc thiếu thông tin nhận diện, tên linh kiện hiển thị dưới dạng văn bản. Quản trị viên có thể nhập URL hãng hoặc gắn mã sản phẩm tại PCSPACE trong form sản phẩm.

## Bảy sản phẩm khởi tạo

Ảnh AMD nền trắng được lưu ngày **03/11/2026**. Bảng sau ghi nguồn ảnh gốc. Dữ liệu TSV ở trên chứa các thông số đã đối chiếu lại.

| SKU | Sản phẩm | Nguồn thông số | Nguồn ảnh | Ảnh đã lưu | Ghi chú |
| --- | --- | --- | --- | --- | --- |
| CPU-AMD-R5-7600X | AMD Ryzen 5 7600X | [amd.com](https://www.amd.com/en/products/processors/desktops/ryzen/7000-series/amd-ryzen-5-7600x.html): 12 luồng, L3 32MB, TDP 105W, AM5, DDR5 | [ảnh hộp nền trắng trên trang AMD](https://www.amd.com/content/dam/amd/en/images/products/processors/ryzen/2505503-ryzen-5-7600x.jpg) | `amd-ryzen-5-7600x.jpg` | Ảnh là hộp Ryzen 5 dòng 7000 (hình chung của dòng, không in tên 7600X). Số nhân (6) suy ra từ 12 luồng. |
| CPU-AMD-R7-7800X3D | AMD Ryzen 7 7800X3D | [amd.com](https://www.amd.com/en/products/processors/desktops/ryzen/7000-series/amd-ryzen-7-7800x3d.html): 16 luồng, L3 96MB, TDP 120W, AM5 | [ảnh hộp nền trắng trên trang AMD](https://www.amd.com/content/dam/amd/en/images/products/processors/ryzen/2505503-ryzen-7-7800x3d.jpg) | `amd-ryzen-7-7800x3d.jpg` | Hộp có nhãn 3D V-Cache, đúng model. Số nhân (8) suy ra từ 16 luồng. |
| CPU-AMD-R7-9700X | AMD Ryzen 7 9700X | [amd.com](https://www.amd.com/en/products/processors/desktops/ryzen/9000-series/amd-ryzen-7-9700x.html): 16 luồng, L3 32MB, TDP 65W, AM5 | [ảnh hộp nền trắng trên trang AMD](https://www.amd.com/content/dam/amd/en/images/products/processors/ryzen/2613900-ryzen-7-9700x.jpg) | `amd-ryzen-7-9700x.jpg` | Hộp Ryzen 7 dòng 9000. Số nhân (8) suy ra từ 16 luồng. |
| VGA-AMD-RX7600XT | AMD Radeon RX 7600 XT 16GB | [amd.com](https://www.amd.com/en/products/graphics/desktops/radeon/7000-series/amd-radeon-rx-7600-xt.html): 16GB GDDR6, 128-bit, 2048 Stream Processor, 32 Compute Unit | [ảnh sản phẩm trên trang AMD](https://www.amd.com/content/dam/amd/en/images/products/graphics/2648997-amd-radeon-7600xt.jpg) | `amd-radeon-rx-7600-xt.jpg` | Thiết kế tham chiếu của AMD; mẫu của hãng đối tác khác ngoại hình. Đã cắt phần nền trắng thừa. |
| SSD-SAM-990EVO-1TB | Samsung 990 EVO NVMe M.2 1TB (MZ-V9E1T0BW) | [Samsung 990 EVO 1TB](https://www.samsung.com/at/memory-storage/nvme-ssd/990-evo-1tb-mz-v9e1t0bw/) | Gallery Samsung | `samsung-990-evo-1tb.webp`, `samsung-990-evo-1tb-box.webp` | Mặt trước ổ và ảnh hộp. |
| SSD-SAM-990PRO-1TB | Samsung 990 PRO NVMe M.2 1TB (MZ-V9P1T0BW) | [Samsung 990 PRO 1TB](https://www.samsung.com/de/memory-storage/nvme-ssd/990-pro-1tb-nvme-pcie-gen-4-mz-v9p1t0bw/) | Gallery Samsung | `samsung-990-pro-1tb.webp`, `samsung-990-pro-1tb-box.webp` | Mặt trước ổ và ảnh hộp. |
| RAM-COR-VENG-D5-32G-5600 | Corsair Vengeance DDR5 32GB (2x16GB) 5600MT/s CL36 (CMK32GX5M2B5600C36) | [corsair.com](https://www.corsair.com/us/en/p/memory/cmk32gx5m2b5600c36/vengeance-32gb-2x16gb-ddr5-dram-5600mt-s-cl36-memory-kit-black-cmk32gx5m2b5600c36): tốc độ kiểm thử 5600MT/s, CL36, DDR5 | Gallery trang corsair.com (Vengeance DDR5 2UP, đen) | `corsair-vengeance-ddr5-32gb.webp` | Ảnh là bộ 2 thanh Vengeance DDR5 màu đen dùng chung cho các dung lượng của dòng. |

## Giá và quyền sử dụng ảnh

- **Giá bán** trong seed là giá demo/tham khảo, chưa đối chiếu với giá thị trường Việt Nam hiện tại.
- **Ảnh** thuộc bản quyền của nhà sản xuất hoặc nhà bán lẻ. Dự án dùng ảnh trong catalog demo học tập.
- Tài khoản, tồn kho, phiếu nhập và đơn hàng trong seed là **dữ liệu demo**. Không có đánh giá khách hàng.
