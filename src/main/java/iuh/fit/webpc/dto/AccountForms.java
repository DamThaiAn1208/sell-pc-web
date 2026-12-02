package iuh.fit.webpc.dto;

import jakarta.validation.constraints.*;
import iuh.fit.webpc.entity.PaymentMethod;

public final class AccountForms {
    public static final String PHONE_FORMAT = "(?=.{9,20}$) *\\+?(?:[ ().-]*[0-9]){9,15}[ ().-]*";
    public static final String INVALID_PHONE = "Số điện thoại không hợp lệ.";

    private AccountForms() { }
    public static class RegisterForm {
        @NotBlank(message="Vui lòng nhập tên đăng nhập.") @Pattern(regexp="[A-Za-z0-9_]{3,40}",message="Tên đăng nhập gồm 3–40 chữ, số hoặc dấu gạch dưới.") public String username;
        @NotBlank @Email(message="Email không hợp lệ.") @Size(max=254) public String email;
        @NotBlank(message="Vui lòng nhập họ tên.") @Size(max=160) public String fullName;
        @Pattern(regexp="(?:" + PHONE_FORMAT + ")?",message=INVALID_PHONE) public String phone="";
        @NotBlank @Size(min=8,max=72,message="Mật khẩu gồm 8–72 ký tự.") public String password;
        @NotBlank public String confirmPassword;
        public String getUsername(){return username;} public String getEmail(){return email;} public String getFullName(){return fullName;} public String getPhone(){return phone;}
        public String getPassword(){return password;} public String getConfirmPassword(){return confirmPassword;}
    }
    public static class ProfileForm {
        @Past(message="Ngày sinh phải trước ngày hiện tại.") @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) public java.time.LocalDate birthDate;
        @NotBlank @Size(max=160) public String fullName;
        @NotBlank @Email(message="Email không hợp lệ.") @Size(max=254) public String email;
        @Pattern(regexp="(?:" + PHONE_FORMAT + ")?",message=INVALID_PHONE) public String phone="";
        @Size(max=500) public String address="";
        public java.time.LocalDate getBirthDate(){return birthDate;} public String getFullName(){return fullName;} public String getEmail(){return email;} public String getPhone(){return phone;} public String getAddress(){return address;}
    }
    public static class PasswordForm {
        @NotBlank public String currentPassword;
        @NotBlank @Size(min=8,max=72,message="Mật khẩu mới gồm 8–72 ký tự.") public String newPassword;
        @NotBlank public String confirmPassword;
        public String getCurrentPassword(){return currentPassword;} public String getNewPassword(){return newPassword;} public String getConfirmPassword(){return confirmPassword;}
    }
    public static class ForgotForm {
        @NotBlank @Email(message="Email không hợp lệ.") @Size(max=254) public String email;
        public String getEmail(){return email;}
    }
    public static class ResetForm {
        @NotBlank public String token;
        @NotBlank @Size(min=8,max=72,message="Mật khẩu gồm 8–72 ký tự.") public String password;
        @NotBlank public String confirmPassword;
        public String getToken(){return token;} public String getPassword(){return password;} public String getConfirmPassword(){return confirmPassword;}
    }
    public static class CheckoutForm {
        @NotBlank @Size(max=160) public String recipient;
        @NotBlank(message=INVALID_PHONE) @Pattern(regexp=PHONE_FORMAT,message=INVALID_PHONE) public String phone;
        @NotBlank @Size(min=10,max=500,message="Địa chỉ nhận hàng cần từ 10 đến 500 ký tự.") public String address;
        @Size(max=1000) public String note="";
        @NotNull public PaymentMethod paymentMethod=PaymentMethod.COD;
        @NotBlank @Pattern(regexp="[a-fA-F0-9-]{36}") public String requestKey;
        public String getRecipient(){return recipient;} public String getPhone(){return phone;} public String getAddress(){return address;} public String getNote(){return note;} public PaymentMethod getPaymentMethod(){return paymentMethod;} public String getRequestKey(){return requestKey;}
    }
}
