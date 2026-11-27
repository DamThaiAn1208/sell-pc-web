package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.LocalDateTime;

@Entity
@Table(name = "product_embeddings")
@Getter
@Setter
@NoArgsConstructor
public class ProductEmbedding {
    @Id
    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "model_name", length = 100, nullable = false)
    private String modelName;

    @Column(name = "dimensions", nullable = false)
    private int dimensions;

    @Column(name = "content_hash", length = 64, nullable = false)
    private String contentHash;

    @Lob
    @Column(name = "embedding_json", columnDefinition = "longtext", nullable = false)
    private String embeddingJson;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();
}

