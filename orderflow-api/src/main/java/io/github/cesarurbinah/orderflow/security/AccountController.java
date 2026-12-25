package io.github.cesarurbinah.orderflow.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/account")
class AccountController {

    private final EmailVerificationService verification;

    AccountController(EmailVerificationService verification) {
        this.verification = verification;
    }

    @GetMapping
    public AccountResponse account(@AuthenticationPrincipal Jwt jwt) {
        return verification.account(CurrentUser.from(jwt).id());
    }

    /** Solo al propio correo, así no sirve para escribir a otros ni para saber quién está registrado. */
    @PostMapping("/verification-email")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void resend(@AuthenticationPrincipal Jwt jwt) {
        verification.resend(CurrentUser.from(jwt).id());
    }
}
