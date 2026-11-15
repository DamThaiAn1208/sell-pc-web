package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "user_accounts", uniqueConstraints = {@UniqueConstraint(name = "uk_account_username", columnNames = "username"), @UniqueConstraint(name = "uk_account_email", columnNames = "email")})
@Getter
@Setter
@NoArgsConstructor
public class UserAccount {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 64, nullable = false)
    private String username;

    @Column(length = 254, nullable = false)
    private String email;

    @Column(length = 100, nullable = false)
    private String passwordHash;

    @Column(length = 160, nullable = false)
    private String fullName;

    @Column(length = 30, nullable = true)
    private String phone;

    @Column(length = 500, nullable = true)
    private String address;

    @Column
    private LocalDate birthDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, columnDefinition = "varchar(32)")
    private Role role = Role.CUSTOMER;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Version
    @Column(nullable = false)
    private Long version;

}

