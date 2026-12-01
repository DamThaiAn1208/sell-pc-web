package iuh.fit.webpc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Embeddable
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ProductComponentReference {
    @Column(name = "component_name", nullable = false, length = 500)
    private String componentName;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "component_product_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Product product;

    @Column(name = "manufacturer_url", length = 1000)
    private String manufacturerUrl;
}
