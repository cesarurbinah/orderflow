package io.github.cesarurbinah.orderflow.security;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
class PasswordController {

    private static final String RESET = "/api/v1/auth/reset-password";
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,100}");
    private static final String INVALID = "El enlace no es válido o ya venció.";

    private final PasswordService passwords;

    PasswordController(PasswordService passwords) {
        this.passwords = passwords;
    }

    @PostMapping("/api/v1/account/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void change(@Valid @RequestBody ChangePasswordRequest request, @AuthenticationPrincipal Jwt jwt) {
        passwords.change(CurrentUser.from(jwt).id(), request.currentPassword(), request.newPassword());
    }

    @PostMapping("/api/v1/auth/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgot(@Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest http) {
        passwords.forgot(request.email(), http.getRemoteAddr());
    }

    /** El enlace del correo abre un formulario; un frontend puede usar el POST con JSON. */
    @GetMapping(path = RESET, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> resetForm(@RequestParam String token) {
        if (!TOKEN.matcher(token).matches()) {
            return html(HttpStatus.BAD_REQUEST, "<p>" + INVALID + "</p>");
        }
        return html(HttpStatus.OK, """
                <form method="post" action="reset-password">
                  <input type="hidden" name="token" value="%s">
                  <label>Contraseña nueva
                    <input type="password" name="newPassword" minlength="8" maxlength="72" required></label>
                  <button type="submit">Cambiar contraseña</button>
                </form>
                """.formatted(token));
    }

    @PostMapping(path = RESET, consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> resetFromForm(@RequestParam String token, @RequestParam String newPassword) {
        return passwords.reset(token, newPassword)
                ? html(HttpStatus.OK, "<p>Contraseña cambiada. Ya puedes iniciar sesión.</p>")
                : html(HttpStatus.BAD_REQUEST, "<p>" + INVALID + "</p>");
    }

    @PostMapping(path = RESET, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@Valid @RequestBody ResetPasswordRequest request) {
        if (!passwords.reset(request.token(), request.newPassword())) {
            throw new InvalidRequestException("Invalid or expired reset token");
        }
    }

    private static ResponseEntity<String> html(HttpStatus status, String body) {
        return ResponseEntity.status(status)
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .header("Referrer-Policy", "no-referrer")
                .body("<!doctype html><html lang=\"es\"><meta charset=\"utf-8\"><title>OrderFlow</title>" + body);
    }
}
