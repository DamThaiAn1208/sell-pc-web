package iuh.fit.webpc.security;

import iuh.fit.webpc.entity.UserAccount;
import java.util.Collection;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public record AppPrincipal(Long id, String username, String passwordHash, String role, boolean enabled) implements UserDetails {
    public AppPrincipal(UserAccount u) {
        this(u.getId(), u.getUsername(), u.getPasswordHash(), u.getRole().name(), u.isEnabled());
    }

    @Override public Collection<? extends GrantedAuthority> getAuthorities() {return List.of(new SimpleGrantedAuthority("ROLE_"+role));}
    @Override public String getPassword() {return passwordHash;}
    @Override public String getUsername() {return username;}
    @Override public boolean isEnabled() {return enabled;}
    @Override public boolean isAccountNonExpired() {return true;}
    @Override public boolean isAccountNonLocked() {return enabled;}
    @Override public boolean isCredentialsNonExpired() {return true;}
}
