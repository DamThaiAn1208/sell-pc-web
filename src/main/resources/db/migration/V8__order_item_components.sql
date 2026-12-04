-- Linh kiện đã trừ kho khi bán một bộ PC (mỗi dòng đơn hàng là bộ PC có thể trừ nhiều linh kiện).
-- Lưu lại để khi hủy đơn hoàn đúng số đã trừ, kể cả khi liên kết linh kiện của bộ PC đã đổi sau đó.
CREATE TABLE order_item_components (
    order_item_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    PRIMARY KEY (order_item_id, product_id),
    CONSTRAINT fk_item_component_item FOREIGN KEY (order_item_id) REFERENCES order_items(id) ON DELETE CASCADE,
    CONSTRAINT fk_item_component_product FOREIGN KEY (product_id) REFERENCES products(id),
    INDEX ix_item_component_product (product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
