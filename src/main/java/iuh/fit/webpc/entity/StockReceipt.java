package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "stock_receipts", uniqueConstraints = {@UniqueConstraint(name = "uk_receipt_code", columnNames = "code"), @UniqueConstraint(name = "uk_receipt_request", columnNames = "request_key")})
public class StockReceipt {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(length = 64, nullable = false)
    public String code;

    @Column(length = 64, nullable = false)
    public String requestKey;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "supplier_id", nullable = false)
    public Supplier supplier;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "created_by_id", nullable = false)
    public UserAccount createdBy;

    @Column(nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    @Column(nullable = true)
    public LocalDateTime confirmedAt;

    @Column(nullable = false)
    public boolean confirmed = false;

    @Column(nullable = false, precision = 19, scale = 2)
    public BigDecimal total = BigDecimal.ZERO;

    @Version
    @Column(nullable = false)
    public Long version;

    @OneToMany(mappedBy = "receipt", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    public List<StockReceiptItem> items = new ArrayList<>();

    public Long getId() { return id; }
    public String getCode() { return code; }
    public String getRequestKey() { return requestKey; }
    public Supplier getSupplier() { return supplier; }
    public UserAccount getCreatedBy() { return createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getConfirmedAt() { return confirmedAt; }
    public boolean getConfirmed() { return confirmed; }
    public boolean isConfirmed() { return confirmed; }
    public BigDecimal getTotal() { return total; }
    public Long getVersion() { return version; }
    public List<StockReceiptItem> getItems() { return items; }
}

