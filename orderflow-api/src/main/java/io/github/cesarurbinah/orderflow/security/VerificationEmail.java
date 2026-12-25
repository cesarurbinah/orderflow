package io.github.cesarurbinah.orderflow.security;

/** Lleva el token en claro, así que no se guarda ni se escribe en los logs. */
record VerificationEmail(String to, String link) {

    @Override
    public String toString() {
        return "VerificationEmail[redacted]";
    }
}
