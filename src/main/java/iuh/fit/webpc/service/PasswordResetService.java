package iuh.fit.webpc.service;

import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.repository.*;
import jakarta.persistence.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.HexFormat;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasswordResetService {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private final UserAccountRepository accounts;
    private final PasswordResetTokenRepository tokens;
    private final PasswordEncoder encoder;
    private final JavaMailSender mail;
    private final Clock clock;
    private final EntityManager em;
    @Value("${app.base-url:http://localhost:8080}") private String baseUrl;
    @Value("${app.mail-mode:console}") private String mailMode;
    public PasswordResetService(UserAccountRepository accounts, PasswordResetTokenRepository tokens, PasswordEncoder encoder, JavaMailSender mail, Clock clock, EntityManager em) {
        this.accounts = accounts;
        this.tokens = tokens;
        this.encoder = encoder;
        this.mail = mail;
        this.clock = clock;
        this.em = em;
    }

    @Transactional
    public void requestReset(String email) {
        UserAccount u = accounts.findByEmailIgnoreCase(email.trim()).orElse(null);
        if (u == null || !u.isEnabled())
            return;
        u = accounts.lockById(u.getId()).orElseThrow();
        LocalDateTime now = LocalDateTime.now(clock);
        Long recent = em.createQuery("select count(t) from PasswordResetToken t where t.account.id=:id and t.expiresAt>:time", Long.class).setParameter("id", u.getId()).setParameter("time", now.plusMinutes(29)).getSingleResult();
        if (recent > 0)
            return;
        em.createQuery("update PasswordResetToken t set t.usedAt=:now where t.account.id=:id and t.usedAt is null").setParameter("now", now).setParameter("id", u.getId()).executeUpdate();
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String raw = HexFormat.of().formatHex(bytes);
        PasswordResetToken token = new PasswordResetToken();
        token.setAccount(u);
        token.setTokenHash(hash(raw));
        token.setExpiresAt(now.plusMinutes(30));
        tokens.save(token);
        String link = baseUrl.replaceAll("/$","")+"/reset-password?token="+raw;
        if ("console".equals(mailMode)) {
            log.info("[LOCAL EMAIL PREVIEW] Reset link for {}: {} (expires in 30 minutes)", u.getEmail(), link);
        }
        else if ("smtp".equals(mailMode)) {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setTo(u.getEmail());
            message.setSubject("PCSPACE — Đặt lại mật khẩu");
            message.setText("Bạn đã yêu cầu đặt lại mật khẩu. Mở liên kết trong 30 phút:\n"+link+"\nBỏ qua email nếu bạn không yêu cầu.");
            mail.send(message);
        }
        else
            throw new BusinessException("Chưa gửi được email đặt lại mật khẩu. Vui lòng thử lại sau.");
    }

    @Transactional(readOnly = true)
    public boolean valid(String raw) {
        if (raw == null || !raw.matches("[a-fA-F0-9]{64}"))
            return false;
        return tokens.findByTokenHash(hash(raw)).filter(t -> t.getUsedAt() == null && t.getExpiresAt().isAfter(LocalDateTime.now(clock)) && t.getAccount().isEnabled()).isPresent();
    }

    @Transactional
    public void reset(String raw, String password, String confirm) {
        AccountService.validatePassword(password, confirm);
        if (raw == null || !raw.matches("[a-fA-F0-9]{64}"))
            throw invalid();
        PasswordResetToken t = tokens.findByTokenHash(hash(raw)).orElseThrow(this::invalid);
        UserAccount u = accounts.lockById(t.getAccount().getId()).orElseThrow(this::invalid);
        em.refresh(t, LockModeType.PESSIMISTIC_WRITE);
        LocalDateTime now = LocalDateTime.now(clock);
        if (t.getUsedAt() != null || !t.getExpiresAt().isAfter(now) || !u.isEnabled())
            throw invalid();
        u.setPasswordHash(encoder.encode(password));
        t.setUsedAt(now);
        tokens.flush();
        em.createQuery("update PasswordResetToken t set t.usedAt=:now where t.account.id=:id and t.usedAt is null").setParameter("now", now).setParameter("id", u.getId()).executeUpdate();
    }

    private BusinessException invalid() {
        return new BusinessException("Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn.");
    }

    private String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
