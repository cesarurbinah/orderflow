package io.github.cesarurbinah.orderflow.notifications;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.cesarurbinah.orderflow.security.CurrentUser;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/notifications")
class NotificationController {

    private final NotificationStore store;

    NotificationController(NotificationStore store) {
        this.store = store;
    }

    /** Preferencia del usuario autenticado. */
    @GetMapping("/preferences")
    public EmailSetting preferences(@AuthenticationPrincipal Jwt jwt) {
        return new EmailSetting(store.isEmailEnabledFor(CurrentUser.from(jwt).id()));
    }

    @PutMapping("/preferences")
    public EmailSetting updatePreferences(@Valid @RequestBody EmailSetting request,
            @AuthenticationPrincipal Jwt jwt) {
        store.setEmailEnabledFor(CurrentUser.from(jwt).id(), request.emailEnabled());
        return request;
    }

    /** Interruptor general, solo para administradores. */
    @GetMapping("/settings")
    public EmailSetting settings() {
        return new EmailSetting(store.isEmailEnabled());
    }

    @PutMapping("/settings")
    public EmailSetting updateSettings(@Valid @RequestBody EmailSetting request) {
        store.setEmailEnabled(request.emailEnabled());
        return request;
    }
}
