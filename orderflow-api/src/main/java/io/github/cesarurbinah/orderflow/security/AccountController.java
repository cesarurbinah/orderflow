package io.github.cesarurbinah.orderflow.security;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/account")
class AccountController {

    private final EmailVerificationService verification;

    private final ApiKeyService apiKeys;

    AccountController(EmailVerificationService verification, ApiKeyService apiKeys) {
        this.verification = verification;
        this.apiKeys = apiKeys;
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

    @PostMapping("/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedApiKey createApiKey(@Valid @RequestBody ApiKeyRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return apiKeys.create(CurrentUser.from(jwt).id(), request);
    }

    @GetMapping("/api-keys")
    public List<ApiKeyResponse> apiKeys(@AuthenticationPrincipal Jwt jwt) {
        return apiKeys.list(CurrentUser.from(jwt).id());
    }

    @DeleteMapping("/api-keys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeApiKey(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        apiKeys.revoke(CurrentUser.from(jwt).id(), id);
    }
}
