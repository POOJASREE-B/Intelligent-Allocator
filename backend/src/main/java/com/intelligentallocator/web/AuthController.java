package com.intelligentallocator.web;

import com.intelligentallocator.dto.AuthDtos.ChangePasswordIn;
import com.intelligentallocator.dto.AuthDtos.ForgotPasswordIn;
import com.intelligentallocator.dto.AuthDtos.LoginIn;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.dto.AuthDtos.RefreshIn;
import com.intelligentallocator.dto.AuthDtos.RegisterIn;
import com.intelligentallocator.dto.AuthDtos.ResetPasswordIn;
import com.intelligentallocator.dto.AuthDtos.TokenOut;
import com.intelligentallocator.dto.AuthDtos.UserOut;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) { this.auth = auth; }

    @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
    public TokenOut register(@Valid @RequestBody RegisterIn in) { in.validate(); return auth.register(in); }

    @PostMapping("/login")
    public TokenOut login(@Valid @RequestBody LoginIn in) { return auth.login(in); }

    @PostMapping("/refresh")
    public TokenOut refresh(@Valid @RequestBody RefreshIn in) { return auth.refresh(in); }

    @PostMapping("/logout")
    public MessageOut logout(@Valid @RequestBody RefreshIn in) { return auth.logout(in); }

    @GetMapping("/me")
    public UserOut me(@AuthenticationPrincipal AuthUser me) { return auth.me(me); }

    @PostMapping("/change-password")
    public TokenOut changePassword(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody ChangePasswordIn in) { return auth.changePassword(me, in); }

    @PostMapping("/logout-all")
    public TokenOut logoutAll(@AuthenticationPrincipal AuthUser me) { return auth.logoutEverywhere(me); }

    @PostMapping("/forgot-password") @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageOut forgotPassword(@Valid @RequestBody ForgotPasswordIn in) { return auth.forgotPassword(in); }

    @PostMapping("/reset-password")
    public MessageOut resetPassword(@Valid @RequestBody ResetPasswordIn in) { return auth.resetPassword(in); }
}
