package io.github.cesarurbinah.orderflow.security;

import java.io.IOException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import io.github.cesarurbinah.orderflow.common.error.ServiceUnavailableException;
import io.github.cesarurbinah.orderflow.common.error.TooManyRequestsException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Frena a un agente que entra en bucle. Se cuenta por usuario, no por clave, para que crear más
 * claves no amplíe el límite. No es un bean: solo se añade a la cadena de /mcp.
 */
class McpRateLimitFilter extends OncePerRequestFilter {

    private final AuthThrottle throttle;

    McpRateLimitFilter(AuthThrottle throttle) {
        this.throttle = throttle;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && !(authentication instanceof AnonymousAuthenticationToken)) {
            // Estos errores ocurren antes de @RestControllerAdvice: se escriben aquí.
            try {
                throttle.checkMcp(authentication.getName());
            } catch (TooManyRequestsException e) {
                response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(e.retryAfterSeconds()));
                write(response, 429, "Too many requests", e.getMessage());
                return;
            } catch (ServiceUnavailableException e) {
                logger.error(e.getMessage(), e);
                write(response, 503, "Service unavailable", e.getMessage());
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private static void write(HttpServletResponse response, int status, String title, String detail)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("""
                {"title":"%s","status":%d,"detail":"%s"}""".formatted(title, status, detail));
    }
}
