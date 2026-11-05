package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "order_items")
public class OrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "order_id", nullable = false)
    public CustomerOrder order;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "product_id", nullable = false)
    public Product product;

    @Column(length = 200, nullable = false)
    public String productName;

    @Column(length = 500, nullable = true)
    public String configSummary;

    @Column(nullable = false, precision = 19, scale = 2)
    public BigDecimal unitPrice = BigDecimal.ZERO;

    @Column(nullable = false)
    public int quantity = 1;

    @Column(nullable = false, precision = 19, scale = 2)
    public BigDecimal lineTotal = BigDecimal.ZERO;

    public Long getId() { return id; }
    public CustomerOrder getOrder() { return order; }
    public Product getProduct() { return product; }
    public String getProductName() { return productName; }
    public String getConfigSummary() { return configSummary; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public int getQuantity() { return quantity; }
    public BigDecimal getLineTotal() { return lineTotal; }
}

