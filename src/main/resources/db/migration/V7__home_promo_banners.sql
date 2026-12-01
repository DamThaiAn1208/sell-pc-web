-- Poster chương trình đi kèm mã nguồn; giá in trên ảnh lấy theo giá thấp nhất của dữ liệu mẫu.
-- Thứ tự xen kẽ với ba poster sản phẩm của V6; quản trị viên đổi được tại /admin/banners.
INSERT INTO banners (title,image_url,link,sort_order) VALUES
 ('Laptop học tập và làm việc, chỉ từ 16.990.000đ','/images/banners/promo-laptop.jpg','/products?q=laptop',0),
 ('Màn hình sắc nét cho chơi game, chỉ từ 1.290.000đ','/images/banners/promo-monitor.jpg','/products?q=m%C3%A0n+h%C3%ACnh',2),
 ('Chuột, bàn phím và tai nghe, chuột từ 149.000đ','/images/banners/promo-gear.jpg','/products?q=chu%E1%BB%99t+b%C3%A0n+ph%C3%ADm+tai+nghe',3),
 ('Tự ráp PC với đủ linh kiện, CPU từ 1.790.000đ','/images/banners/promo-build.jpg','/products?q=linh+ki%E1%BB%87n+pc',4);
