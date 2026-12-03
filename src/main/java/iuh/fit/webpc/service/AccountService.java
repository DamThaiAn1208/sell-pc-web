package iuh.fit.webpc.service;

import iuh.fit.webpc.dto.AccountForms.*;
import iuh.fit.webpc.entity.*;
import iuh.fit.webpc.exception.*;
import iuh.fit.webpc.repository.UserAccountRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
    private final UserAccountRepository accounts;
    private final PasswordEncoder passwords;
    private final Clock clock;
    private final EntityManager em;

    public AccountService(UserAccountRepository accounts, PasswordEncoder passwords, Clock clock, EntityManager em) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.clock = clock;
        this.em = em;
    }

    @Transactional(readOnly = true)
    public UserAccount current(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
 || authentication instanceof AnonymousAuthenticationToken) {
            return null;
        }
        return accounts.findByUsernameIgnoreCase(authentication.getName()).orElse(null);
    }

    public UserAccount require(Authentication authentication) {
        UserAccount user = current(authentication);
        if (user == null || !user.isEnabled()) {
            throw new AccessDeniedException("Vui lòng đăng nhập.");
        }
        return user;
    }

    @Transactional
    public UserAccount register(RegisterForm form) {
        validatePassword(form.getPassword(), form.getConfirmPassword());
        String username = form.getUsername().trim();
        String email = form.getEmail().trim().toLowerCase(Locale.ROOT);
        if (accounts.existsByUsernameIgnoreCase(username)) {
            throw new BusinessException("Tên đăng nhập đã được sử dụng.");
        }
        if (accounts.existsByEmailIgnoreCase(email)) {
            throw new BusinessException("Email đã được sử dụng.");
        }
        UserAccount user = new UserAccount();
        user.setUsername(username);
        user.setEmail(email);
        user.setFullName(form.getFullName().trim());
        user.setPhone(clean(form.getPhone()));
        user.setPasswordHash(passwords.encode(form.getPassword()));
        user.setRole(Role.CUSTOMER);
        user.setEnabled(true);
        user.setCreatedAt(LocalDateTime.now(clock));
        return accounts.saveAndFlush(user);
    }

    @Transactional
    public void updateProfile(Long id, ProfileForm form) {
        UserAccount user = lockEnabled(id);
        String email = form.getEmail().trim().toLowerCase(Locale.ROOT);
        accounts.findByEmailIgnoreCase(email)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> {
                    throw new BusinessException("Email đã được sử dụng.");
                });
        user.setFullName(form.getFullName().trim());
        user.setEmail(email);
        user.setPhone(clean(form.getPhone()));
        user.setAddress(clean(form.getAddress()));
        user.setBirthDate(form.getBirthDate());
    }

    @Transactional
    public void changePassword(Long id, PasswordForm form) {
        UserAccount user = lockEnabled(id);
        if (!passwords.matches(form.getCurrentPassword(), user.getPasswordHash())) {
            throw new BusinessException("Mật khẩu hiện tại không đúng.");
        }
        validatePassword(form.getNewPassword(), form.getConfirmPassword());
        if (passwords.matches(form.getNewPassword(), user.getPasswordHash())) {
            throw new BusinessException("Mật khẩu mới phải khác mật khẩu hiện tại.");
        }
        user.setPasswordHash(passwords.encode(form.getNewPassword()));
    }

    public static void validatePassword(String password, String confirm) {
        if (password == null || password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException("Mật khẩu cần ít nhất 8 ký tự và tối đa 72 byte UTF-8.");
        }
        if (!password.equals(confirm)) {
            throw new BusinessException("Mật khẩu xác nhận không khớp.");
        }
    }

    /** Khóa dòng tài khoản để sửa; tài khoản đã bị khóa thì không được sửa. */
    private UserAccount lockEnabled(Long id) {
        UserAccount user = accounts.lockById(id).orElseThrow(NotFoundException::new);
        em.refresh(user, LockModeType.PESSIMISTIC_WRITE);
        if (!user.isEnabled()) {
            throw new AccessDeniedException("Tài khoản đã bị khóa.");
        }
        return user;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
