package iuh.fit.webpc.config;

import iuh.fit.webpc.repository.UserAccountRepository;
import iuh.fit.webpc.security.*;
import iuh.fit.webpc.service.CartService;
import jakarta.servlet.http.*;
import java.util.List;
import org.springframework.context.annotation.*;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.*;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;

@Configuration
public class SecurityConfig {
    @Bean PasswordEncoder passwordEncoder() {return new BCryptPasswordEncoder();}
    @Bean UserDetailsService userDetailsService(UserAccountRepository accounts) {return username -> new AppPrincipal(accounts.findByUsernameIgnoreCase(username).orElseThrow(() -> new UsernameNotFoundException("Thông tin đăng nhập không hợp lệ.")));}
    @Bean SecurityFilterChain securityFilterChain(HttpSecurity http, UserDetailsService users, PasswordEncoder passwords, UserAccountRepository accounts, CartService cart,
            @org.springframework.beans.factory.annotation.Value("${app.remember-me.key:}") String rememberMeKey)throws Exception{
        // Không cấu hình khóa thì dùng khóa ngẫu nhiên: cookie ghi nhớ mất hiệu lực khi khởi động lại.
        String key = rememberMeKey.isBlank()?java.util.UUID.randomUUID().toString():rememberMeKey;
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(passwords);
        http.authenticationProvider(provider);
        SavedRequestAwareAuthenticationSuccessHandler success = new SavedRequestAwareAuthenticationSuccessHandler();
        success.setDefaultTargetUrl("/");
        http.authorizeHttpRequests(a -> a.requestMatchers("/css/**","/js/**","/images/**","/fonts/**","/uploads/**","/error","/error/**","/","/products/**","/cart/**","/register","/login","/forgot-password","/reset-password").permitAll()
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .requestMatchers("/account/**","/checkout","/orders/**").authenticated().anyRequest().permitAll())
            .formLogin(f -> f.loginPage("/login").successHandler((request, response, authentication) -> {
                var account = accounts.findByUsernameIgnoreCase(authentication.getName()).orElseThrow();
                List<String> alerts = cart.mergeGuest(account, request.getSession());
                if (!alerts.isEmpty())
                    request.getSession().setAttribute("cartMergeNotice", String.join(" ", alerts));
                var saved = new org.springframework.security.web.savedrequest.HttpSessionRequestCache().getRequest(request, response);
                if (saved == null && account.getRole() == iuh.fit.webpc.entity.Role.ADMIN) {
                    response.sendRedirect(request.getContextPath()+"/admin");
                    return;
                }
                success.onAuthenticationSuccess(request, response, authentication);
            }).failureUrl("/login?error").permitAll())
            .rememberMe(r -> r.key(key).userDetailsService(users).tokenValiditySeconds((int)java.time.Duration.ofDays(14).toSeconds()))
            .logout(l -> l.logoutSuccessUrl("/login?logout").invalidateHttpSession(true).deleteCookies("JSESSIONID"))
            .exceptionHandling(e -> e.accessDeniedHandler((request, response, denied) -> response.sendError(HttpServletResponse.SC_FORBIDDEN)))
            .addFilterAfter(new AccountStatusFilter(accounts), BasicAuthenticationFilter.class);
        return http.build();
    }
}
