package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "password_reset_tokens", uniqueConstraints = @UniqueConstraint(name = "uk_reset_token_hash", columnNames = "token_hash"))
public class PasswordResetToken {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(length = 64, nullable = false)
    public String tokenHash;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "account_id", nullable = false)
    public UserAccount account;

    @Column(nullable = false)
    public LocalDateTime expiresAt;

    @Column(nullable = true)
    public LocalDateTime usedAt;

    public Long getId() { return id; }
    public String getTokenHash() { return tokenHash; }
    public UserAccount getAccount() { return account; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public LocalDateTime getUsedAt() { return usedAt; }
}

