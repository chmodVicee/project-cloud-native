package com.pedidos360.bff.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EntraTokenValidatorTest {

    private static final String TENANT = "11111111-2222-3333-4444-555555555555";
    private static final String CLIENT = "api-client-id";
    private static final String ISSUER = "https://login.microsoftonline.com/" + TENANT + "/v2.0";

    @Test
    void reconoceLosIssuersV1YV2DelTenant() {
        EntraTokenValidator validator = new EntraTokenValidator(TENANT, CLIENT, null);

        assertThat(validator.isEntraIssuer(ISSUER)).isTrue();
        assertThat(validator.isEntraIssuer("https://sts.windows.net/" + TENANT + "/")).isTrue();
        assertThat(validator.isEntraIssuer("https://login.microsoftonline.com/otro/v2.0")).isFalse();
        assertThat(validator.isEntraIssuer(null)).isFalse();
    }

    @Test
    void quedaDeshabilitadoSinTenantOClient() {
        EntraTokenValidator sinConfiguracion = new EntraTokenValidator("", "", null);

        assertThat(sinConfiguracion.isEnabled()).isFalse();
        assertThatThrownBy(() -> sinConfiguracion.validate("token"))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void extraeEmailYRoleDeUnTokenValido() {
        EntraTokenValidator validator = validatorReturning(jwt("admin@duocuc.cl", "ADMIN"));

        AuthenticatedUser user = validator.validate("token");

        assertThat(user.subject()).isEqualTo("admin@duocuc.cl");
        assertThat(user.isAdmin()).isTrue();
    }

    @Test
    void usaPreferredUsernameSiNoHayEmail() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .issuer(ISSUER)
                .subject("subject")
                .audience(List.of(CLIENT))
                .claim("preferred_username", "usuario@duocuc.cl")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .build();
        EntraTokenValidator validator = validatorReturning(jwt);

        AuthenticatedUser user = validator.validate("token");

        assertThat(user.subject()).isEqualTo("usuario@duocuc.cl");
        assertThat(user.isAdmin()).isFalse();
    }

    @Test
    void rechazaUnTokenDeOtraAudience() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .issuer(ISSUER)
                .subject("subject")
                .audience(List.of("otra-api"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .build();

        assertThatThrownBy(() -> validatorReturning(jwt).validate("token"))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("destinado");
    }

    @Test
    void rechazaUnTokenDeOtroEmisor() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .issuer("https://login.microsoftonline.com/otro-tenant/v2.0")
                .subject("subject")
                .audience(List.of(CLIENT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .build();

        assertThatThrownBy(() -> validatorReturning(jwt).validate("token"))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("tenant");
    }

    private EntraTokenValidator validatorReturning(Jwt jwt) {
        JwtDecoder decoder = token -> jwt;
        return new EntraTokenValidator(TENANT, CLIENT, decoder);
    }

    private Jwt jwt(String email, String role) {
        return Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .issuer(ISSUER)
                .subject("subject")
                .audience(List.of(CLIENT))
                .claim("email", email)
                .claim("roles", List.of(role))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .build();
    }
}
