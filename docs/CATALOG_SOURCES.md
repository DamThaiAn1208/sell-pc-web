# Nguồn dữ liệu catalog

Ngày xác minh: **02/11/2026**. Ảnh AMD được đổi sang bản nền trắng ngày **03/11/2026**. Các trang nhà sản xuất được truy cập trực tiếp; ảnh được tải về `src/main/resources/static/images/products/`, cắt viền trống, đổi sang WebP/JPEG và xem trực quan để đối chiếu model.

SKU là mã nội bộ của cửa hàng demo, không phải mã linh kiện của hãng (mã hãng nằm trong tên sản phẩm nếu đã xác minh).

| SKU | Sản phẩm | Nguồn thông số | Nguồn ảnh | Ảnh đã lưu | Ghi chú |
| --- | --- | --- | --- | --- | --- |
| CPU-AMD-R5-7600X | AMD Ryzen 5 7600X | [amd.com](https://www.amd.com/en/products/processors/desktops/ryzen/7000-series/amd-ryzen-5-7600x.html): 12 luồng, L3 32MB, TDP 105W, AM5, DDR5 | [ảnh hộp nền trắng trên trang AMD](https://www.amd.com/content/dam/amd/en/images/products/processors/ryzen/2505503-ryzen-5-7600x.jpg) | `amd-ryzen-5-7600x.jpg` | Ảnh là hộp Ryzen 5 dòng 7000 (hình chung của dòng, không in tên 7600X). Số nhân (6) suy ra từ 12 luồng. |
| CPU-AMD-R7-7800X3D | AMD Ryzen 7 7800X3D | [amd.com](https://www.amd.com/en/products/processors/desktops/ryzen/7000-series/amd-ryzen-7-7800x3d.html): 16 luồng, L3 96MB, TDP 120W, AM5 | [ảnh hộp nền trắng trên trang AMD](https://www.amd.com/content/dam/amd/en/images/products/processors/ryzen/2505503-ryzen-7-7800x3d.jpg) | `amd-ryzen-7-7800x3d.jpg` | Hộp có nhãn 3D V-Cache, đúng model. Số nhân (8) suy ra từ 16 luồng. |
| CPU-AMD-R7-9700X | AMD Ryzen 7 9700X | [amd.com](https://www.amd.com/en/products/processors/desktops/ryzen/9000-series/amd-ryzen-7-9700x.html): 16 luồng, L3 32MB, TDP 65W, AM5 | [ảnh hộp nền trắng trên trang AMD](https://www.amd.com/content/dam/amd/en/images/products/processors/ryzen/2613900-ryzen-7-9700x.jpg) | `amd-ryzen-7-9700x.jpg` | Hộp Ryzen 7 dòng 9000. Số nhân (8) suy ra từ 16 luồng. |
| VGA-AMD-RX7600XT | AMD Radeon RX 7600 XT 16GB | [amd.com](https://www.amd.com/en/products/graphics/desktops/radeon/7000-series/amd-radeon-rx-7600-xt.html): 16GB GDDR6, 128-bit, 2048 Stream Processor, 32 Compute Unit | [ảnh sản phẩm trên trang AMD](https://www.amd.com/content/dam/amd/en/images/products/graphics/2648997-amd-radeon-7600xt.jpg) | `amd-radeon-rx-7600-xt.jpg` | Thiết kế tham chiếu của AMD; mẫu của hãng đối tác khác ngoại hình. Đã cắt phần nền trắng thừa. |
| SSD-SAM-990EVO-1TB | Samsung 990 EVO NVMe M.2 1TB (MZ-V9E1T0BW) | [samsung.com/at](https://www.samsung.com/at/memory-storage/nvme-ssd/990-evo-1tb-mz-v9e1t0bw/): PCIe 4.0 x4 / 5.0 x2, NVMe, M.2 2280; [datasheet](https://download.axilogi.com/Samsung/Datasheet/samsung_nvme_ssd_990_evo.pdf): NVMe 2.0 | Gallery trang samsung.com/at (ảnh thứ 2, nhãn "990 EVO 1TB" đọc được) | `samsung-990-evo-1tb.webp` | Riêng "NVMe 2.0" lấy từ bản datasheet do nhà phân phối lưu. Không ghi tốc độ đọc/ghi vì chưa xác minh từ nguồn hãng. |
| SSD-SAM-990PRO-1TB | Samsung 990 PRO NVMe M.2 1TB (MZ-V9P1T0BW) | [samsung.com/at](https://www.samsung.com/at/memory-storage/nvme-ssd/990-pro-1tb-nvme-pcie-gen-4-mz-v9p1t0bw/): PCIe 4.0, NVMe, M.2 2280 | Gallery trang samsung.com/at (ảnh thứ 2, nhãn "990 PRO ... 1TB") | `samsung-990-pro-1tb.webp` | Chỉ ghi giao tiếp; chưa xác minh tốc độ. |
| RAM-COR-VENG-D5-32G-5600 | Corsair Vengeance DDR5 32GB (2x16GB) 5600MT/s CL36 (CMK32GX5M2B5600C36) | [corsair.com](https://www.corsair.com/us/en/p/memory/cmk32gx5m2b5600c36/vengeance-32gb-2x16gb-ddr5-dram-5600mt-s-cl36-memory-kit-black-cmk32gx5m2b5600c36): tốc độ kiểm thử 5600MT/s, CL36, DDR5 | Gallery trang corsair.com (Vengeance DDR5 2UP, đen) | `corsair-vengeance-ddr5-32gb.webp` | Ảnh là bộ 2 thanh Vengeance DDR5 màu đen dùng chung cho các dung lượng của dòng. |

## Giá và quyền sử dụng ảnh

- **Giá bán** trong seed là **giá demo/tham khảo**, chưa đối chiếu với giá thị trường Việt Nam hiện tại. Mô tả từng sản phẩm đều ghi rõ điều này.
- **Ảnh** thuộc bản quyền của AMD, Samsung và Corsair, lấy từ trang sản phẩm chính thức. Dự án phục vụ học tập, không thương mại. Nếu triển khai thật, cần xin phép hoặc dùng tài liệu truyền thông (press kit) của từng hãng.
- Tài khoản, tồn kho, phiếu nhập và đơn hàng trong seed là **dữ liệu demo**. Không có đánh giá khách hàng.

## Chưa xác minh

- Intel Core, GPU NVIDIA, bo mạch chủ, case, nguồn và PC lắp sẵn: trang Intel, MSI và GIGABYTE trả HTTP 403 khi tải tự động, trang ASUS cần JavaScript để hiển thị thông số và ảnh. Vì vậy chưa đưa các sản phẩm này vào catalog; danh mục "PC Gaming / Văn phòng / đồ họa" cũ không còn trong seed mới vì chưa có PC lắp sẵn thật nào được xác minh.
- Tốc độ đọc/ghi của SSD, xung nhịp CPU và giá thị trường.
