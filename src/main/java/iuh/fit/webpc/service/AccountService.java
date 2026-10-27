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
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
    private final UserAccountRepository accounts;
    private final PasswordEncoder passwords;
    private final Clock clock;private final EntityManager em;
    public AccountService(UserAccountRepository accounts,PasswordEncoder passwords,Clock clock,EntityManager em){this.accounts=accounts;this.passwords=passwords;this.clock=clock;this.em=em;}
    @Transactional(readOnly=true)
    public UserAccount current(Authentication authentication){
        if(authentication==null || !authentication.isAuthenticated() || authentication instanceof AnonymousAuthenticationToken)return null;
        return accounts.findByUsernameIgnoreCase(authentication.getName()).orElse(null);
    }
    public UserAccount require(Authentication authentication){
        UserAccount u=current(authentication);
        if(u==null || !u.isEnabled())throw new AccessDeniedException("Vui lòng đăng nhập.");
        return u;
    }
    @Transactional
    public UserAccount register(RegisterForm f){
        validatePassword(f.password,f.confirmPassword);
        String username=f.username.trim(), email=f.email.trim().toLowerCase(Locale.ROOT);
        if(accounts.existsByUsernameIgnoreCase(username))throw new BusinessException("Tên đăng nhập đã được sử dụng.");
        if(accounts.existsByEmailIgnoreCase(email))throw new BusinessException("Email đã được sử dụng.");
        UserAccount u=new UserAccount();u.setUsername(username);u.setEmail(email);u.setFullName(f.fullName.trim());u.setPhone(clean(f.phone));
        u.setPasswordHash(passwords.encode(f.password));u.setRole(Role.CUSTOMER);u.setEnabled(true);u.setCreatedAt(LocalDateTime.now(clock));
        return accounts.saveAndFlush(u);
    }
    @Transactional
    public void updateProfile(Long id,ProfileForm f){
        UserAccount u=accounts.lockById(id).orElseThrow(NotFoundException::new);
        em.refresh(u,LockModeType.PESSIMISTIC_WRITE);if(!u.isEnabled())throw new AccessDeniedException("Tài khoản đã bị khóa.");
        String email=f.email.trim().toLowerCase(Locale.ROOT);
        accounts.findByEmailIgnoreCase(email).filter(other->!other.getId().equals(id)).ifPresent(other->{throw new BusinessException("Email đã được sử dụng.");});
        u.setFullName(f.fullName.trim());u.setEmail(email);u.setPhone(clean(f.phone));u.setAddress(clean(f.address));u.setBirthDate(f.birthDate);
    }
    @Transactional
    public void changePassword(Long id,PasswordForm f){
        UserAccount u=accounts.lockById(id).orElseThrow(NotFoundException::new);
        em.refresh(u,LockModeType.PESSIMISTIC_WRITE);if(!u.isEnabled())throw new AccessDeniedException("Tài khoản đã bị khóa.");
        if(!passwords.matches(f.currentPassword,u.getPasswordHash()))throw new BusinessException("Mật khẩu hiện tại không đúng.");
        validatePassword(f.newPassword,f.confirmPassword);
        if(passwords.matches(f.newPassword,u.getPasswordHash()))throw new BusinessException("Mật khẩu mới phải khác mật khẩu hiện tại.");
        u.setPasswordHash(passwords.encode(f.newPassword));
    }
    public static void validatePassword(String password,String confirm){
        if(password==null || password.length()<8 || password.getBytes(StandardCharsets.UTF_8).length>72)
            throw new BusinessException("Mật khẩu cần ít nhất 8 ký tự và tối đa 72 byte UTF-8.");
        if(!password.equals(confirm))throw new BusinessException("Mật khẩu xác nhận không khớp.");
    }
    private static String clean(String value){return value==null?"":value.trim();}
}
