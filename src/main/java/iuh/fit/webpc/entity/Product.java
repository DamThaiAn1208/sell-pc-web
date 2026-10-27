package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "products", uniqueConstraints = @UniqueConstraint(name = "uk_product_code", columnNames = "code"))
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(length = 64, nullable = false)
    public String code;

    @Column(length = 200, nullable = false)
    public String name;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "category_id", nullable = false)
    public Category category;

    @Column(length = 100, nullable = true)
    public String brand;

    @Column(length = 160, nullable = true)
    public String cpu;

    @Column(length = 100, nullable = true)
    public String ram;

    @Column(length = 160, nullable = true)
    public String gpu;

    @Column(length = 160, nullable = true)
    public String storage;

    @Column(length = 500, nullable = true)
    public String configSummary;

    @Lob
    @Column(columnDefinition = "longtext")
    public String description;

    @Column(nullable = false, precision = 19, scale = 2)
    public BigDecimal price = BigDecimal.ZERO;

    @Column(nullable = false, precision = 19, scale = 2)
    public BigDecimal purchasePrice = BigDecimal.ZERO;

    @Column(nullable = false)
    public int stock = 0;

    @Column(nullable = false)
    public int lowStockThreshold = 5;

    @Column(nullable = false)
    public boolean active = true;

    @Column(length = 500, nullable = true)
    public String imageUrl;

    @ElementCollection
    @CollectionTable(name = "product_images", joinColumns = @JoinColumn(name = "product_id"))
    @OrderColumn(name = "sort_order")
    @Column(name = "image_url", length = 500, nullable = false)
    public List<String> images = new ArrayList<>();

    @Version
    @Column(nullable = false)
    public Long version;

    public Long getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public Category getCategory() { return category; }
    public String getBrand() { return brand; }
    public String getCpu() { return cpu; }
    public String getRam() { return ram; }
    public String getGpu() { return gpu; }
    public String getStorage() { return storage; }
    public String getConfigSummary() { return configSummary; }
    public String getDescription() { return description; }
    public BigDecimal getPrice() { return price; }
    public BigDecimal getPurchasePrice() { return purchasePrice; }
    public int getStock() { return stock; }
    public int getLowStockThreshold() { return lowStockThreshold; }
    public boolean getActive() { return active; }
    public boolean isActive() { return active; }
    public String getImageUrl() { return imageUrl; }
    public List<String> getImages() { return images; }
    public Long getVersion() { return version; }

    public boolean isInStock() { return active && stock > 0; }
    public String getStockLabel() { return stock <= 0 ? "Hết hàng" : stock <= lowStockThreshold ? "Sắp hết hàng" : "Còn hàng"; }
}

