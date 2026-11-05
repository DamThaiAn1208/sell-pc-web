package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "customer_orders", uniqueConstraints = {@UniqueConstraint(name = "uk_order_code", columnNames = "code"), @UniqueConstraint(name = "uk_order_request", columnNames = "request_key")})
public class CustomerOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(length = 64, nullable = false)
    public String code;

    @Column(length = 64, nullable = false)
    public String requestKey;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "account_id", nullable = false)
    public UserAccount account;

    @Column(length = 160, nullable = false)
    public String recipient;

    @Column(length = 30, nullable = false)
    public String phone;

    @Column(length = 500, nullable = false)
    public String address;

    @Column(length = 1000, nullable = true)
    public String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, columnDefinition = "varchar(32)")
    public PaymentMethod paymentMethod = PaymentMethod.COD;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, columnDefinition = "varchar(32)")
    public PaymentStatus paymentStatus = PaymentStatus.UNPAID;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, columnDefinition = "varchar(32)")
    public OrderStatus status = OrderStatus.PENDING;

    @Column(nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    @Column(nullable = true)
    public LocalDateTime completedAt;

    @Column(nullable = false)
    public boolean stockRestored = false;

    @Column(nullable = false, precision = 19, scale = 2)
    public BigDecimal total = BigDecimal.ZERO;

    @Version
    @Column(nullable = false)
    public Long version;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    public List<OrderItem> items = new ArrayList<>();

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt ASC, id ASC")
    public List<OrderEvent> history = new ArrayList<>();

    public Long getId() { return id; }
    public String getCode() { return code; }
    public String getRequestKey() { return requestKey; }
    public UserAccount getAccount() { return account; }
    public String getRecipient() { return recipient; }
    public String getPhone() { return phone; }
    public String getAddress() { return address; }
    public String getNote() { return note; }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public PaymentStatus getPaymentStatus() { return paymentStatus; }
    public OrderStatus getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public boolean getStockRestored() { return stockRestored; }
    public boolean isStockRestored() { return stockRestored; }
    public BigDecimal getTotal() { return total; }
    public Long getVersion() { return version; }
    public List<OrderItem> getItems() { return items; }
    public List<OrderEvent> getHistory() { return history; }
}

