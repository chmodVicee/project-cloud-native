package com.pedidos360.bff.security;

/**
 * Usuario autenticado que el BFF propaga a los microservicios.
 *
 * <p>{@code subject} es el identificador que se envía como {@code X-User-Email}
 * a orders; {@code role} se usa para las reglas de administración.</p>
 */
public record AuthenticatedUser(String subject, String role) {

    public boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(role);
    }
}
