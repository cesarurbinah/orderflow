package io.github.cesarurbinah.orderflow.security;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;
import jakarta.validation.Valid;

/**
 * Abrir el enlace solo muestra un botón: los filtros de correo visitan los enlaces y no deben
 * verificar la cuenta por su cuenta. Un frontend puede usar en su lugar el POST con JSON.
 */
@RestController
@RequestMapping("/api/v1/auth/verify-email")
class EmailVerificationController {

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,100}");
    private static final String INVALID = "El enlace no es válido o ya venció.";

    private final EmailVerificationService verification;

    EmailVerificationController(EmailVerificationService verification) {
        this.verification = verification;
    }

    @GetMapping(produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> confirmationPage(@RequestParam String token) {
        // Solo se escribe en el HTML un token con caracteres inofensivos.
        if (!TOKEN.matcher(token).matches()) {
            return html(HttpStatus.BAD_REQUEST, "<p>" + INVALID + "</p>");
        }
        return html(HttpStatus.OK, """
                <p>Confirma que este correo es tuyo.</p>
                <form method="post" action="verify-email">
                  <input type="hidden" name="token" value="%s">
                  <button type="submit">Confirmar correo</button>
                </form>
                """.formatted(token));
    }

    @PostMapping(consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> verifyFromPage(@RequestParam String token) {
        return verification.verify(token)
                ? html(HttpStatus.OK, "<p>Correo verificado. Ya puedes hacer pedidos.</p>")
                : html(HttpStatus.BAD_REQUEST, "<p>" + INVALID + "</p>");
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verify(@Valid @RequestBody VerifyEmailRequest request) {
        if (!verification.verify(request.token())) {
            throw new InvalidRequestException("Invalid or expired verification token");
        }
    }

    private static ResponseEntity<String> html(HttpStatus status, String body) {
        return ResponseEntity.status(status)
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .header("Referrer-Policy", "no-referrer")
                .body("<!doctype html><html lang=\"es\"><meta charset=\"utf-8\"><title>OrderFlow</title>" + body);
    }
}
