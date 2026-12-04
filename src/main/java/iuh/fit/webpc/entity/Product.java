package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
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

    @Column(length = 1000)
    private String manufacturerUrl;

    @ElementCollection
    @CollectionTable(name = "product_component_links", joinColumns = @JoinColumn(name = "product_id"))
    @MapKeyColumn(name = "component_code", length = 40)
    private Map<String, ProductComponentReference> componentReferences = new HashMap<>();

    @ElementCollection
    @CollectionTable(name = "product_images", joinColumns = @JoinColumn(name = "product_id"))
    @OrderColumn(name = "sort_order")
    @Column(name = "image_url", length = 500, nullable = false)
    private List<String> images = new ArrayList<>();

    /** Thông số riêng theo loại. EAGER vì phần tìm kiếm đọc sản phẩm ngoài transaction. */
    @ElementCollection(fetch = FetchType.EAGER)
    @Fetch(FetchMode.SUBSELECT)
    @CollectionTable(name = "product_attributes", joinColumns = @JoinColumn(name = "product_id"))
    @MapKeyJoinColumn(name = "attribute_id")
    @Column(name = "attr_value", length = 500, nullable = false)
    private Map<CategoryAttribute, String> attributes = new HashMap<>();

    @Version
    @Column(nullable = false)
    private Long version;

    /** Thông số theo đúng thứ tự hiển thị. */
    public List<Map.Entry<CategoryAttribute, String>> getSpecs() {
        return attributes.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<CategoryAttribute, String> e) -> e.getKey().getSortOrder())
                        .thenComparing(e -> e.getKey().getCode()))
                .toList();
    }

    /** Gallery images other than the cover image, which the page always shows first. */
    public List<String> getExtraImages() {
        return images.stream().filter(i -> !i.equals(imageUrl)).toList();
    }

    public boolean isInStock() {
        return active && stock > 0;
    }

    /**
     * Bộ PC: các sản phẩm linh kiện của cửa hàng đã được liên kết, kèm số chiếc cần cho một bộ
     * (thường là 1; hai ô cùng trỏ một sản phẩm thì là 2). Sản phẩm thường trả về rỗng.
     */
    public Map<Product, Integer> getComponentsPerUnit() {
        Map<Product, Integer> parts = new LinkedHashMap<>();
        if (category == null || !category.isPcBuild())
            return parts;
        for (ProductComponentReference reference : componentReferences.values()) {
            if (reference.getProduct() != null)
                parts.merge(reference.getProduct(), 1, Integer::sum);
        }
        return parts;
    }

    /**
     * Số lượng bán được: bằng tồn kho, riêng bộ PC còn không vượt số bộ lắp được từ tồn của các linh kiện đã liên kết.
     * Dùng ở giỏ hàng và trang chi tiết; khi đặt hàng, OrderService kiểm tra lại sau khi khóa tồn kho.
     */
    public int getSellableStock() {
        int sellable = stock;
        for (Map.Entry<Product, Integer> part : getComponentsPerUnit().entrySet())
            sellable = Math.min(sellable, part.getKey().getStock() / part.getValue());
        return Math.max(sellable, 0);
    }

    public String getStockLabel() {
        return stock <= 0 ? "Hết hàng" : stock <= lowStockThreshold ? "Sắp hết hàng" : "Còn hàng";
    }
}

