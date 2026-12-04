-- Liên kết linh kiện cho các bộ PC Gaming (bảng product_component_links): mỗi dòng nói linh kiện X của bộ PC Y
-- chính là sản phẩm Z đang bán trong cửa hàng, để trang chi tiết bộ PC bấm vào linh kiện là sang đúng sản phẩm đó.
-- Chỉ ghi các linh kiện khớp đúng một sản phẩm của cửa hàng (đối chiếu theo cấu hình công bố, xem
-- src/main/resources/catalog/pc-components.tsv); linh kiện không có sản phẩm tương ứng chỉ có link hãng, không ghi ở đây.
-- component_name trùng giá trị thông số của bộ PC (cpu, ram, gpu, storage) vì ứng dụng so tên này mới dùng liên kết.
-- Chạy seed-products.sql trước và khởi động ứng dụng với app.seed-demo=true để có thông số của bộ PC.
-- Chạy lại nhiều lần không tạo trùng và không ghi đè liên kết đã sửa trong trang quản trị.
SET NAMES utf8mb4;

CREATE TEMPORARY TABLE s_link (build VARCHAR(64), component VARCHAR(40), name VARCHAR(500), sku VARCHAR(64), url VARCHAR(1000)) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO s_link VALUES
('PS-PC-01', 'cpu', 'AMD Ryzen 5 5500', 'PS-CPU-15', 'https://www.amd.com/en/support/downloads/drivers.html/processors/ryzen/ryzen-5000-series/amd-ryzen-5-5500.html'),
('PS-PC-02', 'cpu', 'Intel Core i5-12400F', 'PS-CPU-16', 'https://www.intel.com/content/www/us/en/products/sku/134587/intel-core-i512400f-processor-18m-cache-up-to-4-40-ghz/specifications.html'),
('PS-PC-02', 'gpu', 'GeForce RTX 3050 6GB', 'PS-VGA-01', 'https://www.asus.com/motherboards-components/graphics-cards/dual/dual-rtx3050-o6g/techspec/'),
('PS-PC-03', 'cpu', 'Intel Core i5-12400F', 'PS-CPU-16', 'https://www.intel.com/content/www/us/en/products/sku/134587/intel-core-i512400f-processor-18m-cache-up-to-4-40-ghz/specifications.html'),
('PS-PC-04', 'cpu', 'AMD Ryzen 7 5700X', 'PS-CPU-08', 'https://www.amd.com/en/support/downloads/drivers.html/processors/ryzen/ryzen-5000-series/amd-ryzen-7-5700x.html'),
('PS-PC-05', 'cpu', 'AMD Ryzen 5 7500F', 'PS-CPU-07', 'https://www.amd.com/en/products/processors/desktops/ryzen/7000-series/amd-ryzen-5-7500f.html'),
('PS-PC-05', 'ram', '1 x 16GB', 'PS-RAM-05', 'https://www.xpg.com/index.php/bd/xpg/dram-modules-lancer-blade-rgb-ddr5?tab=spec'),
('PS-PC-06', 'cpu', 'Intel Core Ultra 7 270K Plus', 'PS-CPU-01', 'https://www.intel.com/content/www/us/en/products/sku/245692/intel-core-ultra-7-processor-270k-plus-36m-cache-up-to-5-50-ghz/specifications.html'),
('PS-PC-07', 'cpu', 'Intel Core Ultra 7 270K Plus', 'PS-CPU-01', 'https://www.intel.com/content/www/us/en/products/sku/245692/intel-core-ultra-7-processor-270k-plus-36m-cache-up-to-5-50-ghz/specifications.html'),
('PS-PC-07', 'storage', '1TB SSD', 'PS-SSD-21', 'https://www.sandisk.com/products/ssd/internal-ssd/wd-green-sn3000-nvme-ssd');

INSERT IGNORE INTO product_component_links (product_id, component_code, component_name, component_product_id, manufacturer_url)
SELECT b.id, l.component, l.name, c.id, l.url
FROM s_link l JOIN products b ON b.code = l.build JOIN products c ON c.code = l.sku;

SELECT COUNT(*) AS so_lien_ket FROM product_component_links;

DROP TEMPORARY TABLE s_link;
