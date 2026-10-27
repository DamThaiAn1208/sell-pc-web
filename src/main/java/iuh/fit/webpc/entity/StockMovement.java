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
@Table(name = "stock_movements")
@Getter
@Setter
@NoArgsConstructor
public class StockMovement {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false)
    private int delta;

    @Column(nullable = false)
    private int balance;

    @Column(length = 64, nullable = false)
    private String reference;

    @Column(length = 500, nullable = false)
    private String reason;

    @Column(length = 128, nullable = false)
    private String actor;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

}

