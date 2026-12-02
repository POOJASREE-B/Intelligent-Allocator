package com.intelligentallocator.web;

import com.intelligentallocator.dto.AuthDtos.DeleteAccountIn;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.dto.AuthDtos.MfaCodeIn;
import com.intelligentallocator.dto.AuthDtos.MfaDisableIn;
import com.intelligentallocator.dto.AuthDtos.MfaEnabledOut;
import com.intelligentallocator.dto.AuthDtos.MfaSetupOut;
import com.intelligentallocator.dto.AuthDtos.MfaStatus;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.AccountService;
import com.intelligentallocator.service.MfaService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/account")
public class AccountController {
    private final AccountService account;
    private final MfaService mfa;

    public AccountController(AccountService account, MfaService mfa) {
        this.account = account;
        this.mfa = mfa;
    }

    /** Everything the system holds about this account, as one JSON file. */
    @GetMapping("/export") @RateLimit(value = "export", perMinute = 5)
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal AuthUser me) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"my-data.json\"").body(account.export(me));
    }

    @DeleteMapping
    public MessageOut delete(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody DeleteAccountIn in) { return account.delete(me, in); }

    // ------------------------------------------------------------------------------------------------ two-factor
    @GetMapping("/mfa") @RateLimit(value = "mfa", perMinute = 20)
    public MfaStatus mfaState(@AuthenticationPrincipal AuthUser me) { return mfa.state(me); }

    @PostMapping("/mfa/setup") @RateLimit(value = "mfa", perMinute = 20)
    public MfaSetupOut mfaSetup(@AuthenticationPrincipal AuthUser me) { return mfa.setup(me); }

    @PostMapping("/mfa/enable") @RateLimit(value = "mfa", perMinute = 20)
    public MfaEnabledOut mfaEnable(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody MfaCodeIn in) { return mfa.enable(me, in.code()); }

    @PostMapping("/mfa/recovery-codes") @RateLimit(value = "mfa", perMinute = 20)
    public MfaEnabledOut mfaRecoveryCodes(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody MfaCodeIn in) { return mfa.newRecoveryCodes(me, in.code()); }

    @PostMapping("/mfa/disable") @RateLimit(value = "mfa", perMinute = 20)
    public MessageOut mfaDisable(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody MfaDisableIn in) { return mfa.disable(me, in.password(), in.code()); }
}
