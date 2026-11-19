package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "products", uniqueConstraints = @UniqueConstraint(name = "uk_product_code", columnNames = "code"))
@Getter
@Setter
@NoArgsConstructor
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 64, nullable = false)
    private String code;

    @Column(length = 200, nullable = false)
    private String name;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(length = 100, nullable = true)
    private String brand;

    @Column(length = 160, nullable = true)
    private String cpu;

    @Column(length = 100, nullable = true)
    private String ram;

    @Column(length = 160, nullable = true)
    private String gpu;

    @Column(length = 160, nullable = true)
    private String storage;

    @Column(length = 500, nullable = true)
    private String configSummary;

    @Lob
    @Column(columnDefinition = "longtext")
    private String description;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal price = BigDecimal.ZERO;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal purchasePrice = BigDecimal.ZERO;

    @Column(nullable = false)
    private int stock = 0;

    @Column(nullable = false)
    private int lowStockThreshold = 5;

    @Column(nullable = false)
    private boolean active = true;

    @Column(length = 500, nullable = true)
    private String imageUrl;

    @ElementCollection
    @CollectionTable(name = "product_images", joinColumns = @JoinColumn(name = "product_id"))
    @OrderColumn(name = "sort_order")
    @Column(name = "image_url", length = 500, nullable = false)
    private List<String> images = new ArrayList<>();

    @Version
    @Column(nullable = false)
    private Long version;

    /** Gallery images other than the cover image, which the page always shows first. */
    public List<String> getExtraImages() { return images.stream().filter(i -> !i.equals(imageUrl)).toList(); }
    public boolean isInStock() { return active && stock > 0; }
    public String getStockLabel() { return stock <= 0 ? "Hết hàng" : stock <= lowStockThreshold ? "Sắp hết hàng" : "Còn hàng"; }
}

