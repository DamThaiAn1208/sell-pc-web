package iuh.fit.webpc.controller;

import iuh.fit.webpc.dto.AccountForms.*;
import iuh.fit.webpc.entity.UserAccount;
import iuh.fit.webpc.exception.BusinessException;
import iuh.fit.webpc.service.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mail.MailException;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class AuthController {
    private final AccountService accounts;
    private final PasswordResetService reset;

    public AuthController(AccountService accounts, PasswordResetService reset) {
        this.accounts = accounts;
        this.reset = reset;
    }

    @GetMapping("/login")
    public String login() {
        return "auth/login";
    }

    @GetMapping("/register")
    public String register(Model model) {
        model.addAttribute("form", new RegisterForm());
        return "auth/register";
    }

    @PostMapping("/register")
    public String register(@Valid @ModelAttribute("form") RegisterForm form, BindingResult result,
                           Model model, RedirectAttributes redirect) {
        if (!result.hasErrors()) {
            try {
                accounts.register(form);
                redirect.addFlashAttribute("success", "Đăng ký thành công. Bạn có thể đăng nhập ngay.");
                return "redirect:/login";
            } catch (BusinessException e) {
                model.addAttribute("error", e.getMessage());
            } catch (DataIntegrityViolationException e) {
                model.addAttribute("error", "Tên đăng nhập hoặc email đã được sử dụng.");
            }
        }
        fieldErrors(result, model);
        return "auth/register";
    }

    @GetMapping("/account/profile")
    public String profile(Authentication auth, Model model) {
        UserAccount user = accounts.require(auth);
        ProfileForm form = new ProfileForm();
        form.setFullName(user.getFullName());
        form.setEmail(user.getEmail());
        form.setPhone(user.getPhone());
        form.setAddress(user.getAddress());
        form.setBirthDate(user.getBirthDate());
        model.addAttribute("form", form);
        return "account/profile";
    }

    @PostMapping("/account/profile")
    public String profile(@Valid @ModelAttribute("form") ProfileForm form, BindingResult result,
                          Authentication auth, Model model, RedirectAttributes redirect) {
        if (!result.hasErrors()) {
            try {
                accounts.updateProfile(accounts.require(auth).getId(), form);
                redirect.addFlashAttribute("success", "Đã cập nhật hồ sơ.");
                return "redirect:/account/profile";
            } catch (BusinessException e) {
                model.addAttribute("error", e.getMessage());
            } catch (DataIntegrityViolationException e) {
                model.addAttribute("error", "Email đã được sử dụng.");
            }
        }
        fieldErrors(result, model);
        return "account/profile";
    }

    @GetMapping("/account/password")
    public String password(Model model) {
        model.addAttribute("form", new PasswordForm());
        return "account/password";
    }

    @PostMapping("/account/password")
    public String password(@Valid @ModelAttribute("form") PasswordForm form, BindingResult result, Authentication auth,
                           HttpServletRequest request, HttpServletResponse response, Model model,
                           RedirectAttributes redirect) {
        if (!result.hasErrors()) {
            try {
                accounts.changePassword(accounts.require(auth).getId(), form);
                new SecurityContextLogoutHandler().logout(request, response, auth);
                redirect.addFlashAttribute("success", "Đã đổi mật khẩu. Vui lòng đăng nhập lại bằng mật khẩu mới.");
                return "redirect:/login?changed";
            } catch (BusinessException e) {
                model.addAttribute("error", e.getMessage());
            }
        }
        fieldErrors(result, model);
        return "account/password";
    }

    @GetMapping("/forgot-password")
    public String forgot(Model model) {
        model.addAttribute("form", new ForgotForm());
        return "auth/forgot";
    }

    @PostMapping("/forgot-password")
    public String forgot(@Valid @ModelAttribute("form") ForgotForm form, BindingResult result, Model model) {
        if (!result.hasErrors()) {
            try {
                reset.requestReset(form.getEmail());
                model.addAttribute("sent", true);
                model.addAttribute("success", "Nếu email thuộc tài khoản đang hoạt động, hướng dẫn đặt lại mật khẩu sẽ được gửi. Ở chế độ local, kiểm tra log máy chủ.");
            } catch (MailException e) {
                model.addAttribute("error", "Không thể kết nối máy chủ email. Vui lòng thử lại sau.");
            } catch (BusinessException e) {
                model.addAttribute("error", e.getMessage());
            }
        }
        fieldErrors(result, model);
        return "auth/forgot";
    }

    @GetMapping("/reset-password")
    public String reset(@RequestParam(defaultValue = "") String token, Model model) {
        ResetForm form = new ResetForm();
        form.setToken(token);
        model.addAttribute("form", form);
        model.addAttribute("invalidToken", !reset.valid(token));
        return "auth/reset";
    }

    @PostMapping("/reset-password")
    public String reset(@Valid @ModelAttribute("form") ResetForm form, BindingResult result, Model model,
                        RedirectAttributes redirect) {
        if (!result.hasErrors()) {
            try {
                reset.reset(form.getToken(), form.getPassword(), form.getConfirmPassword());
                redirect.addFlashAttribute("success", "Đã đặt lại mật khẩu. Bạn có thể đăng nhập bằng mật khẩu mới.");
                return "redirect:/login?reset";
            } catch (BusinessException e) {
                model.addAttribute("error", e.getMessage());
            }
        }
        fieldErrors(result, model);
        model.addAttribute("invalidToken", !reset.valid(form.getToken()));
        return "auth/reset";
    }

    static void fieldErrors(BindingResult result, Model model) {
        Map<String, String> fields = new LinkedHashMap<>();
        result.getFieldErrors().forEach(e -> fields.putIfAbsent(e.getField(), e.getDefaultMessage()));
        model.addAttribute("fieldErrors", fields);
        if (result.hasErrors() && !model.containsAttribute("error")) {
            model.addAttribute("error", "Vui lòng kiểm tra lại các trường được đánh dấu.");
        }
    }
}
