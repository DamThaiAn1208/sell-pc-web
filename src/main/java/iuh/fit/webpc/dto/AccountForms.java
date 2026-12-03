package iuh.fit.webpc.dto;

import iuh.fit.webpc.entity.PaymentMethod;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

public final class AccountForms {
    public static final String PHONE_FORMAT = "(?=.{9,20}$) *\\+?(?:[ ().-]*[0-9]){9,15}[ ().-]*";
    public static final String INVALID_PHONE = "Số điện thoại không hợp lệ.";

    private AccountForms() {
    }

    @Getter
    @Setter
    public static class RegisterForm {
        @NotBlank(message = "Vui lòng nhập tên đăng nhập.")
        @Pattern(regexp = "[A-Za-z0-9_]{3,40}", message = "Tên đăng nhập gồm 3–40 chữ, số hoặc dấu gạch dưới.")
        private String username;

        @NotBlank
        @Email(message = "Email không hợp lệ.")
        @Size(max = 254)
        private String email;

        @NotBlank(message = "Vui lòng nhập họ tên.")
        @Size(max = 160)
        private String fullName;

        @Pattern(regexp = "(?:" + PHONE_FORMAT + ")?", message = INVALID_PHONE)
        private String phone = "";

        @NotBlank
        @Size(min = 8, max = 72, message = "Mật khẩu gồm 8–72 ký tự.")
        private String password;

        @NotBlank
        private String confirmPassword;
    }

    @Getter
    @Setter
    public static class ProfileForm {
        @Past(message = "Ngày sinh phải trước ngày hiện tại.")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate birthDate;

        @NotBlank
        @Size(max = 160)
        private String fullName;

        @NotBlank
        @Email(message = "Email không hợp lệ.")
        @Size(max = 254)
        private String email;

        @Pattern(regexp = "(?:" + PHONE_FORMAT + ")?", message = INVALID_PHONE)
        private String phone = "";

        @Size(max = 500)
        private String address = "";
    }

    @Getter
    @Setter
    public static class PasswordForm {
        @NotBlank
        private String currentPassword;

        @NotBlank
        @Size(min = 8, max = 72, message = "Mật khẩu mới gồm 8–72 ký tự.")
        private String newPassword;

        @NotBlank
        private String confirmPassword;
    }

    @Getter
    @Setter
    public static class ForgotForm {
        @NotBlank
        @Email(message = "Email không hợp lệ.")
        @Size(max = 254)
        private String email;
    }

    @Getter
    @Setter
    public static class ResetForm {
        @NotBlank
        private String token;

        @NotBlank
        @Size(min = 8, max = 72, message = "Mật khẩu gồm 8–72 ký tự.")
        private String password;

        @NotBlank
        private String confirmPassword;
    }

    @Getter
    @Setter
    public static class CheckoutForm {
        @NotBlank
        @Size(max = 160)
        private String recipient;

        @NotBlank(message = INVALID_PHONE)
        @Pattern(regexp = PHONE_FORMAT, message = INVALID_PHONE)
        private String phone;

        @NotBlank
        @Size(min = 10, max = 500, message = "Địa chỉ nhận hàng cần từ 10 đến 500 ký tự.")
        private String address;

        @Size(max = 1000)
        private String note = "";

        @NotNull
        private PaymentMethod paymentMethod = PaymentMethod.COD;

        @NotBlank
        @Pattern(regexp = "[a-fA-F0-9-]{36}")
        private String requestKey;
    }
}
