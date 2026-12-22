package io.github.cesarurbinah.orderflow.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class JwtSigningKeyTest {

    @Test
    void rejectsShortSecrets() {
        assertThatThrownBy(() -> SecurityConfig.signingKey("too-short"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void generatesARandomKeyWhenNoSecretIsConfigured() {
        byte[] first = SecurityConfig.signingKey("").getEncoded();
        byte[] second = SecurityConfig.signingKey(null).getEncoded();

        assertThat(first).hasSize(32).isNotEqualTo(second);
    }
}
