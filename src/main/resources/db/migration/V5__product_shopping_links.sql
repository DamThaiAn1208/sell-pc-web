ALTER TABLE products ADD COLUMN manufacturer_url VARCHAR(1000);

CREATE TABLE product_component_links (
    product_id BIGINT NOT NULL,
    component_code VARCHAR(40) NOT NULL,
    component_name VARCHAR(500) NOT NULL,
    component_product_id BIGINT,
    manufacturer_url VARCHAR(1000),
    PRIMARY KEY (product_id, component_code),
    CONSTRAINT fk_component_link_build FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE,
    CONSTRAINT fk_component_link_target FOREIGN KEY (component_product_id) REFERENCES products(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
