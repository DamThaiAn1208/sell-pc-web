package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "suppliers")
public class Supplier {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(length = 200, nullable = false)
    public String name;

    @Column(length = 254, nullable = true)
    public String email;

    @Column(length = 30, nullable = true)
    public String phone;

    @Column(length = 500, nullable = true)
    public String address;

    @Column(nullable = false)
    public boolean active = true;

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public String getAddress() { return address; }
    public boolean getActive() { return active; }
    public boolean isActive() { return active; }
}

