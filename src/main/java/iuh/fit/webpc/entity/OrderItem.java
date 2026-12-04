package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Entity
@Table(name = "order_items")
@Getter
@Setter
@NoArgsConstructor
public class OrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "order_id", nullable = false)
    private CustomerOrder order;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(length = 200, nullable = false)
    private String productName;

    @Column(length = 500, nullable = true)
    private String configSummary;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal unitPrice = BigDecimal.ZERO;

    @Column(nullable = false)
    private int quantity = 1;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal lineTotal = BigDecimal.ZERO;

    /**
     * Dòng là bộ PC: các linh kiện đã bị trừ kho khi đặt (sản phẩm linh kiện -> tổng số lượng đã trừ cho dòng này).
     * Hủy đơn hoàn lại đúng các số này. Sản phẩm thường thì để trống.
     */
    @ElementCollection
    @CollectionTable(name = "order_item_components", joinColumns = @JoinColumn(name = "order_item_id"))
    @MapKeyJoinColumn(name = "product_id")
    @Column(name = "quantity", nullable = false)
    private Map<Product, Integer> components = new LinkedHashMap<>();

}

