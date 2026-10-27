package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "user_accounts", uniqueConstraints = {@UniqueConstraint(name = "uk_account_username", columnNames = "username"), @UniqueConstraint(name = "uk_account_email", columnNames = "email")})
public class UserAccount {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(length = 64, nullable = false)
    public String username;

    @Column(length = 254, nullable = false)
    public String email;

    @Column(length = 100, nullable = false)
    public String passwordHash;

    @Column(length = 160, nullable = false)
    public String fullName;

    @Column(length = 30, nullable = true)
    public String phone;

    @Column(length = 500, nullable = true)
    public String address;

    @Column
    public LocalDate birthDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, columnDefinition = "varchar(32)")
    public Role role = Role.CUSTOMER;

    @Column(nullable = false)
    public boolean enabled = true;

    @Column(nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    @Version
    @Column(nullable = false)
    public Long version;

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getFullName() { return fullName; }
    public String getPhone() { return phone; }
    public String getAddress() { return address; }
    public LocalDate getBirthDate() { return birthDate; }
    public Role getRole() { return role; }
    public boolean getEnabled() { return enabled; }
    public boolean isEnabled() { return enabled; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public Long getVersion() { return version; }
}

