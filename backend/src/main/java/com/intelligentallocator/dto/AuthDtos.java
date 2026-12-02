package com.intelligentallocator.dto;

import com.intelligentallocator.domain.Role;
import com.intelligentallocator.exception.ApiException;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class AuthDtos {
    private AuthDtos() {}

    public record RegisterIn(@NotBlank @Email @Size(max = 254) String email, @NotNull @Size(max = 200) String password,
                             @NotBlank @Size(max = 120) String fullName, @NotNull @Pattern(regexp = "EMPLOYEE|EMPLOYER", message = "must be EMPLOYEE or EMPLOYER") String role,
                             @Size(max = 160) String company) {
        public void validate() {
            if ("EMPLOYER".equals(role) && (company == null || company.isBlank())) throw ApiException.unprocessable("Employers must give a company name");
        }
    }

    public record LoginIn(@NotBlank @Email String email, @NotNull @Size(max = 200) String password, @Size(max = 40) String otp) {}
    public record RefreshIn(@NotBlank String refreshToken) {}
    public record ChangePasswordIn(@NotBlank @Size(max = 128) String currentPassword, @NotNull @Size(max = 200) String newPassword) {}
    public record ForgotPasswordIn(@NotBlank @Email String email) {}
    public record ResetPasswordIn(@NotBlank @Size(min = 20, max = 200) String token, @NotNull @Size(max = 200) String password) {}
    public record DeleteAccountIn(@NotBlank @Size(max = 128) String password) {}

    public record TokenOut(String accessToken, String refreshToken, String tokenType, int expiresIn) {
        public static TokenOut of(String access, String refresh, int expiresIn) { return new TokenOut(access, refresh, "bearer", expiresIn); }
    }

    public record UserOut(Long id, String email, String fullName, Role role, String company) {}
    public record MessageOut(String message) {}

    public record MfaStatus(boolean enabled, int recoveryCodesLeft) {}
    public record MfaSetupOut(String secret, String otpauthUri) {}
    public record MfaCodeIn(@NotBlank @Size(max = 40) String code) {}
    public record MfaEnabledOut(List<String> recoveryCodes, TokenOut tokens) {}
    public record MfaDisableIn(@NotBlank @Size(max = 128) String password, @NotBlank @Size(max = 40) String code) {}
}
