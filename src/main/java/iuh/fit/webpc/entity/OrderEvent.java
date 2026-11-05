package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "order_events")
public class OrderEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "order_id", nullable = false)
    public CustomerOrder order;

    @Column(length = 128, nullable = false)
    public String actor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, columnDefinition = "varchar(32)")
    public OrderStatus status = OrderStatus.PENDING;

    @Column(length = 1000, nullable = true)
    public String note;

    @Column(nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public CustomerOrder getOrder() { return order; }
    public String getActor() { return actor; }
    public OrderStatus getStatus() { return status; }
    public String getNote() { return note; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}

