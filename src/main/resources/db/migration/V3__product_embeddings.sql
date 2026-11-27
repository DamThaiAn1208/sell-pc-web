CREATE TABLE product_embeddings (
 product_id BIGINT NOT NULL PRIMARY KEY,
 model_name VARCHAR(100) NOT NULL,
 dimensions INT NOT NULL,
 content_hash VARCHAR(64) NOT NULL,
 embedding_json LONGTEXT NOT NULL,
 updated_at DATETIME(6) NOT NULL,
 CONSTRAINT fk_embedding_product FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE,
 CONSTRAINT ck_embedding_dimensions CHECK (dimensions > 0),
 INDEX ix_embedding_model (model_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

