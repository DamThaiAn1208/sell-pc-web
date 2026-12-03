package iuh.fit.webpc.controller;

import iuh.fit.webpc.service.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@ControllerAdvice
public class CommonModelAdvice {
    private final AccountService accounts;
    private final CartService carts;
    private final CatalogService catalog;
    private final ChatModelClient chatModel;

    @Value("${app.bank.name}")
    private String bankName;
    @Value("${app.bank.account}")
    private String bankAccount;
    @Value("${app.bank.holder}")
    private String bankHolder;
    @Value("${app.bank.demo:true}")
    private boolean bankDemo;
    @Value("${app.base-url}")
    private String baseUrl;

    public CommonModelAdvice(AccountService accounts, CartService carts, CatalogService catalog, ChatModelClient chatModel) {
        this.accounts = accounts;
        this.carts = carts;
        this.catalog = catalog;
        this.chatModel = chatModel;
    }

    @ModelAttribute public void common(Authentication auth, HttpServletRequest request, Model model) {
        model.addAttribute("currentUser", accounts.current(auth));
        model.addAttribute("cartCount", carts.count(auth, request.getSession(false)));
        var categories = catalog.categories();
        model.addAttribute("categories", categories);
        model.addAttribute("shortcuts", catalog.shortcuts(categories));
        model.addAttribute("menu", catalog.menu());
        model.addAttribute("bankName", bankName);
        model.addAttribute("bankAccount", bankAccount);
        model.addAttribute("bankHolder", bankHolder);
        model.addAttribute("bankDemo", bankDemo);
        model.addAttribute("baseUrl", baseUrl);
        model.addAttribute("fieldErrors", Map.of());
        model.addAttribute("requestPath", request.getRequestURI());
        model.addAttribute("chatEnabled", chatModel.isConfigured());
        // Tạo CSRF token (và session) trước khi render. Header có menu lớn nên trang bị gửi đi giữa chừng;
        // nếu để form ở cuối trang mới tạo token thì khách chưa có session sẽ nhận trang bị cắt.
        if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken csrf)
            csrf.getToken();
    }
}
