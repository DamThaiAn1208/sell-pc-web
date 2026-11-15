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
@Table(name = "suppliers")
@Getter
@Setter
@NoArgsConstructor
public class Supplier {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 200, nullable = false)
    private String name;

    @Column(length = 254, nullable = true)
    private String email;

    @Column(length = 30, nullable = true)
    private String phone;

    @Column(length = 500, nullable = true)
    private String address;

    @Column(nullable = false)
    private boolean active = true;

}

