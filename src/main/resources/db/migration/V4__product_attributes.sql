-- Thông số riêng theo loại sản phẩm, thay cho 4 cột cpu/ram/gpu/storage trong bảng products.
CREATE TABLE category_attributes (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 category_id BIGINT NOT NULL,
 code VARCHAR(40) NOT NULL,
 label VARCHAR(100) NOT NULL,
 data_type VARCHAR(16) NOT NULL DEFAULT 'TEXT',
 sort_order INT NOT NULL DEFAULT 0,
 CONSTRAINT uk_category_attribute UNIQUE (category_id,code),
 CONSTRAINT fk_attribute_category FOREIGN KEY (category_id) REFERENCES categories(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE product_attributes (
 product_id BIGINT NOT NULL,
 attribute_id BIGINT NOT NULL,
 attr_value VARCHAR(500) NOT NULL,
 PRIMARY KEY (product_id,attribute_id),
 CONSTRAINT fk_product_attribute_product FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE,
 CONSTRAINT fk_product_attribute_definition FOREIGN KEY (attribute_id) REFERENCES category_attributes(id),
 INDEX ix_product_attribute_definition (attribute_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Chuyển dữ liệu cũ của máy bộ sang bảng mới TRƯỚC khi xóa cột.
-- Linh kiện lẻ (CPU, VGA, RAM, SSD) không chuyển: giá trị ở các cột cũ chỉ lặp lại tên sản phẩm.
INSERT INTO category_attributes (category_id,code,label,sort_order)
SELECT DISTINCT p.category_id,'cpu','CPU',1 FROM products p JOIN categories c ON c.id=p.category_id
 WHERE c.name NOT IN ('CPU','VGA','RAM','SSD') AND COALESCE(p.cpu,'')<>'';
INSERT INTO category_attributes (category_id,code,label,sort_order)
SELECT DISTINCT p.category_id,'ram','RAM',2 FROM products p JOIN categories c ON c.id=p.category_id
 WHERE c.name NOT IN ('CPU','VGA','RAM','SSD') AND COALESCE(p.ram,'')<>'';
INSERT INTO category_attributes (category_id,code,label,sort_order)
SELECT DISTINCT p.category_id,'gpu','VGA',3 FROM products p JOIN categories c ON c.id=p.category_id
 WHERE c.name NOT IN ('CPU','VGA','RAM','SSD') AND COALESCE(p.gpu,'')<>'';
INSERT INTO category_attributes (category_id,code,label,sort_order)
SELECT DISTINCT p.category_id,'storage','Ổ lưu trữ',4 FROM products p JOIN categories c ON c.id=p.category_id
 WHERE c.name NOT IN ('CPU','VGA','RAM','SSD') AND COALESCE(p.storage,'')<>'';

INSERT INTO product_attributes (product_id,attribute_id,attr_value)
SELECT p.id,a.id,p.cpu FROM products p JOIN category_attributes a ON a.category_id=p.category_id AND a.code='cpu' WHERE COALESCE(p.cpu,'')<>'';
INSERT INTO product_attributes (product_id,attribute_id,attr_value)
SELECT p.id,a.id,p.ram FROM products p JOIN category_attributes a ON a.category_id=p.category_id AND a.code='ram' WHERE COALESCE(p.ram,'')<>'';
INSERT INTO product_attributes (product_id,attribute_id,attr_value)
SELECT p.id,a.id,p.gpu FROM products p JOIN category_attributes a ON a.category_id=p.category_id AND a.code='gpu' WHERE COALESCE(p.gpu,'')<>'';
INSERT INTO product_attributes (product_id,attribute_id,attr_value)
SELECT p.id,a.id,p.storage FROM products p JOIN category_attributes a ON a.category_id=p.category_id AND a.code='storage' WHERE COALESCE(p.storage,'')<>'';

ALTER TABLE products DROP COLUMN cpu, DROP COLUMN ram, DROP COLUMN gpu, DROP COLUMN storage;
