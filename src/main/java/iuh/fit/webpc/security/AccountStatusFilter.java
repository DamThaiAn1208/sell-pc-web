package iuh.fit.webpc.security;

import iuh.fit.webpc.repository.UserAccountRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Revokes existing sessions on account lock, role change or password reset. */
public class AccountStatusFilter extends OncePerRequestFilter {
    private final UserAccountRepository accounts;

    public AccountStatusFilter(UserAccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String p = request.getServletPath();
        return p.startsWith("/css/") || p.startsWith("/js/") || p.startsWith("/images/") || p.startsWith("/fonts/");
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)throws ServletException, IOException{
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AppPrincipal principal) {
            var current = accounts.findById(principal.id()).orElse(null);
            if (current == null || !current.isEnabled() || !current.getRole().name().equals(principal.role()) || !current.getPasswordHash().equals(principal.passwordHash())) {
                SecurityContextHolder.clearContext();
                var session = request.getSession(false);
                if (session != null)
                    session.invalidate();
                response.sendRedirect(request.getContextPath()+"/login?expired");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
