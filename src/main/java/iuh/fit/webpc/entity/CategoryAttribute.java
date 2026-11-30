package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Khai báo một loại sản phẩm có thông số gì, ví dụ loại RAM có "bus". */
@Entity
@Table(name = "category_attributes", uniqueConstraints = @UniqueConstraint(name = "uk_category_attribute", columnNames = {"category_id", "code"}))
@Getter
@Setter
@NoArgsConstructor
public class CategoryAttribute {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(length = 40, nullable = false)
    private String code;

    @Column(length = 100, nullable = false)
    private String label;

    /** TEXT hoặc NUMBER. */
    @Column(length = 16, nullable = false)
    private String dataType = "TEXT";

    @Column(nullable = false)
    private int sortOrder;
}
