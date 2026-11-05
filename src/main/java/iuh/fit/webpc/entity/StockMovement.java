package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "stock_movements")
public class StockMovement {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "product_id", nullable = false)
    public Product product;

    @Column(nullable = false)
    public int delta;

    @Column(nullable = false)
    public int balance;

    @Column(length = 64, nullable = false)
    public String reference;

    @Column(length = 500, nullable = false)
    public String reason;

    @Column(length = 128, nullable = false)
    public String actor;

    @Column(nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public Product getProduct() { return product; }
    public int getDelta() { return delta; }
    public int getBalance() { return balance; }
    public String getReference() { return reference; }
    public String getReason() { return reason; }
    public String getActor() { return actor; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}

