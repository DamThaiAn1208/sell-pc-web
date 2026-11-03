-- PCSPACE schema. Existing databases are never dropped by this migration.
CREATE TABLE user_accounts (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 username VARCHAR(64) NOT NULL, email VARCHAR(254) NOT NULL,
 password_hash VARCHAR(100) NOT NULL, full_name VARCHAR(160) NOT NULL,
 phone VARCHAR(30), address VARCHAR(500), role VARCHAR(32) NOT NULL,
 enabled BIT NOT NULL DEFAULT b'1', created_at DATETIME(6) NOT NULL,
 version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT uk_account_username UNIQUE (username),
 CONSTRAINT uk_account_email UNIQUE (email),
 CONSTRAINT ck_account_role CHECK (role IN ('ADMIN','CUSTOMER')),
 INDEX ix_account_role_enabled (role,enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE categories (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, name VARCHAR(120) NOT NULL,
 parent_id BIGINT, sort_order INT NOT NULL DEFAULT 0,
 active BIT NOT NULL DEFAULT b'1',
 parent_scope BIGINT GENERATED ALWAYS AS (COALESCE(parent_id,0)) PERSISTENT,
 CONSTRAINT fk_category_parent FOREIGN KEY (parent_id) REFERENCES categories(id),
 CONSTRAINT uk_category_sibling_name UNIQUE (parent_scope,name),
 INDEX ix_category_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE products (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 code VARCHAR(64) NOT NULL, name VARCHAR(200) NOT NULL, category_id BIGINT NOT NULL,
 brand VARCHAR(100), cpu VARCHAR(160), ram VARCHAR(100), gpu VARCHAR(160),
 storage VARCHAR(160), config_summary VARCHAR(500), description LONGTEXT,
 price DECIMAL(19,2) NOT NULL, purchase_price DECIMAL(19,2) NOT NULL,
 stock INT NOT NULL DEFAULT 0, low_stock_threshold INT NOT NULL DEFAULT 5,
 active BIT NOT NULL DEFAULT b'1', image_url VARCHAR(500),
 version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT uk_product_code UNIQUE (code),
 CONSTRAINT fk_product_category FOREIGN KEY (category_id) REFERENCES categories(id),
 CONSTRAINT ck_product_price CHECK (price >= 0 AND purchase_price >= 0),
 CONSTRAINT ck_product_stock CHECK (stock >= 0 AND low_stock_threshold >= 0),
 INDEX ix_product_catalog (active,category_id,price), INDEX ix_product_name (name),
 INDEX ix_product_brand (brand), INDEX ix_product_stock (stock)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE product_images (
 product_id BIGINT NOT NULL, sort_order INT NOT NULL, image_url VARCHAR(500) NOT NULL,
 PRIMARY KEY (product_id,sort_order),
 CONSTRAINT fk_product_image_product FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE cart_items (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, account_id BIGINT NOT NULL,
 product_id BIGINT NOT NULL, quantity INT NOT NULL,
 CONSTRAINT fk_cart_account FOREIGN KEY (account_id) REFERENCES user_accounts(id),
 CONSTRAINT fk_cart_product FOREIGN KEY (product_id) REFERENCES products(id),
 CONSTRAINT uk_cart_account_product UNIQUE (account_id,product_id),
 CONSTRAINT ck_cart_quantity CHECK (quantity > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE customer_orders (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 code VARCHAR(64) NOT NULL, request_key VARCHAR(64) NOT NULL, account_id BIGINT NOT NULL,
 recipient VARCHAR(160) NOT NULL, phone VARCHAR(30) NOT NULL, address VARCHAR(500) NOT NULL,
 note VARCHAR(1000), payment_method VARCHAR(32) NOT NULL, payment_status VARCHAR(32) NOT NULL,
 status VARCHAR(32) NOT NULL, created_at DATETIME(6) NOT NULL, completed_at DATETIME(6),
 stock_restored BIT NOT NULL DEFAULT b'0', total DECIMAL(19,2) NOT NULL,
 version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT uk_order_code UNIQUE (code), CONSTRAINT uk_order_request UNIQUE (request_key),
 CONSTRAINT fk_order_account FOREIGN KEY (account_id) REFERENCES user_accounts(id),
 CONSTRAINT ck_order_total CHECK (total >= 0),
 CONSTRAINT ck_order_status CHECK (status IN ('PENDING','APPROVED','SHIPPING','COMPLETED','CANCELLED')),
 CONSTRAINT ck_order_payment_method CHECK (payment_method IN ('COD','BANK_TRANSFER')),
 CONSTRAINT ck_order_payment_status CHECK (payment_status IN ('UNPAID','PAID','REFUND_PENDING','REFUNDED')),
 INDEX ix_order_account_date (account_id,created_at), INDEX ix_order_status_date (status,created_at),
 INDEX ix_order_completed (status,completed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE order_items (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, order_id BIGINT NOT NULL,
 product_id BIGINT NOT NULL, product_name VARCHAR(200) NOT NULL,
 config_summary VARCHAR(500), unit_price DECIMAL(19,2) NOT NULL,
 quantity INT NOT NULL, line_total DECIMAL(19,2) NOT NULL,
 CONSTRAINT fk_order_item_order FOREIGN KEY (order_id) REFERENCES customer_orders(id),
 CONSTRAINT fk_order_item_product FOREIGN KEY (product_id) REFERENCES products(id),
 CONSTRAINT ck_order_item_quantity CHECK (quantity > 0),
 CONSTRAINT ck_order_item_price CHECK (unit_price >= 0 AND line_total >= 0),
 INDEX ix_order_item_order (order_id), INDEX ix_order_item_product (product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE order_events (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, order_id BIGINT NOT NULL,
 actor VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL, note VARCHAR(1000),
 created_at DATETIME(6) NOT NULL,
 CONSTRAINT fk_order_event_order FOREIGN KEY (order_id) REFERENCES customer_orders(id),
 INDEX ix_order_event_order_date (order_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE suppliers (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, name VARCHAR(200) NOT NULL,
 email VARCHAR(254), phone VARCHAR(30), address VARCHAR(500),
 active BIT NOT NULL DEFAULT b'1', INDEX ix_supplier_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE stock_receipts (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, code VARCHAR(64) NOT NULL,
 request_key VARCHAR(64) NOT NULL, supplier_id BIGINT NOT NULL, created_by_id BIGINT NOT NULL,
 created_at DATETIME(6) NOT NULL, confirmed_at DATETIME(6),
 confirmed BIT NOT NULL DEFAULT b'0', total DECIMAL(19,2) NOT NULL,
 version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT uk_receipt_code UNIQUE (code), CONSTRAINT uk_receipt_request UNIQUE (request_key),
 CONSTRAINT fk_receipt_supplier FOREIGN KEY (supplier_id) REFERENCES suppliers(id),
 CONSTRAINT fk_receipt_creator FOREIGN KEY (created_by_id) REFERENCES user_accounts(id),
 CONSTRAINT ck_receipt_total CHECK (total >= 0), INDEX ix_receipt_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE stock_receipt_items (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, receipt_id BIGINT NOT NULL,
 product_id BIGINT NOT NULL, quantity INT NOT NULL,
 unit_cost DECIMAL(19,2) NOT NULL, line_total DECIMAL(19,2) NOT NULL,
 CONSTRAINT fk_receipt_item_receipt FOREIGN KEY (receipt_id) REFERENCES stock_receipts(id),
 CONSTRAINT fk_receipt_item_product FOREIGN KEY (product_id) REFERENCES products(id),
 CONSTRAINT uk_receipt_product UNIQUE (receipt_id,product_id),
 CONSTRAINT ck_receipt_item_quantity CHECK (quantity > 0),
 CONSTRAINT ck_receipt_item_price CHECK (unit_cost >= 0 AND line_total >= 0),
 INDEX ix_receipt_item_product (product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE stock_movements (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, product_id BIGINT NOT NULL,
 delta INT NOT NULL, balance INT NOT NULL, reference VARCHAR(64) NOT NULL,
 reason VARCHAR(500) NOT NULL, actor VARCHAR(128) NOT NULL,
 created_at DATETIME(6) NOT NULL,
 CONSTRAINT fk_movement_product FOREIGN KEY (product_id) REFERENCES products(id),
 CONSTRAINT ck_movement_balance CHECK (balance >= 0),
 INDEX ix_movement_product_date (product_id,created_at), INDEX ix_movement_reference (reference)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE password_reset_tokens (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, token_hash VARCHAR(64) NOT NULL,
 account_id BIGINT NOT NULL, expires_at DATETIME(6) NOT NULL, used_at DATETIME(6),
 CONSTRAINT uk_reset_token_hash UNIQUE (token_hash),
 CONSTRAINT fk_reset_account FOREIGN KEY (account_id) REFERENCES user_accounts(id),
 INDEX ix_reset_account (account_id), INDEX ix_reset_expiry (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

