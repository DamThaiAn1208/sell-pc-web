-- Poster trên trang chủ, do quản trị viên quản lý.
CREATE TABLE banners (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 title VARCHAR(150) NOT NULL,
 image_url VARCHAR(500) NOT NULL,
 link VARCHAR(500),
 sort_order INT NOT NULL DEFAULT 0,
 active BOOLEAN NOT NULL DEFAULT TRUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Ba poster mẫu đi kèm mã nguồn để trang chủ không trống trước khi quản trị viên tải ảnh lên.
INSERT INTO banners (title,image_url,link,sort_order) VALUES
 ('Nâng cấp hiệu năng chơi game với card đồ họa','/images/banners/poster-vga.jpg','/products?q=card+m%C3%A0n+h%C3%ACnh',1),
 ('Nền tảng AM5 cho cấu hình mới','/images/banners/poster-cpu.jpg','/products?q=cpu+am5',2),
 ('Khởi động nhanh với SSD NVMe','/images/banners/poster-ssd.jpg','/products?q=ssd+nvme',3);
