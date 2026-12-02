package com.pedidos360.bff.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET =
            "5f2a91c4e8b7d34a6190f2c8a7b5e4d921c3f0a8e6d7b5c4a3f2e9d8c7b6a5f4"
                    + "e3d2c1b0a9f8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b2a1";
    private static final String ISSUER = "pedidos360-users";
    private static final String AUDIENCE = "pedidos360-api";

    private JwtService service() {
        return service(ISSUER, AUDIENCE);
    }

    private JwtService service(String issuer, String audience) {
        return new JwtService(SECRET, issuer, audience, new EntraTokenValidator("", "", null));
    }

    @Test
    void aceptaUnJwtPropioConIssuerAudienceYRol() {
        String token = token(ISSUER, AUDIENCE, "ana@duocuc.cl", "ADMIN", 60_000);

        AuthenticatedUser user = service().validate(token);

        assertThat(user.subject()).isEqualTo("ana@duocuc.cl");
        assertThat(user.role()).isEqualTo("ADMIN");
        assertThat(user.isAdmin()).isTrue();
    }

    @Test
    void rechazaUnTokenConOtroIssuer() {
        String token = token("otro-emisor", AUDIENCE, "ana@duocuc.cl", "USER", 60_000);

        assertThatThrownBy(() -> service().validate(token))
                .isInstanceOf(io.jsonwebtoken.JwtException.class);
    }

    @Test
    void rechazaUnTokenConOtraAudience() {
        String token = token(ISSUER, "otra-api", "ana@duocuc.cl", "USER", 60_000);

        assertThatThrownBy(() -> service().validate(token))
                .isInstanceOf(io.jsonwebtoken.JwtException.class);
    }

    @Test
    void rechazaUnTokenExpirado() {
        String token = token(ISSUER, AUDIENCE, "ana@duocuc.cl", "USER", -60_000);

        assertThatThrownBy(() -> service().validate(token))
                .isInstanceOf(io.jsonwebtoken.JwtException.class);
    }

    @Test
    void rechazaUnTokenConFirmaManipulada() {
        String token = token(ISSUER, AUDIENCE, "ana@duocuc.cl", "USER", 60_000);
        String tampered = token.substring(0, token.length() - 2) + "xx";

        assertThatThrownBy(() -> service().validate(tampered))
                .isInstanceOf(io.jsonwebtoken.JwtException.class);
    }

    @Test
    void enrutaLosTokensDeEntraAlValidadorDelTenant() {
        String tenant = "11111111-2222-3333-4444-555555555555";
        String entraIssuer = "https://login.microsoftonline.com/" + tenant + "/v2.0";
        Jwt entraJwt = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .issuer(entraIssuer)
                .subject("subject-entra")
                .audience(List.of("api-client-id"))
                .claim("preferred_username", "admin@duocuc.cl")
                .claim("roles", List.of("ADMIN"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .build();
        JwtDecoder decoder = token -> entraJwt;
        JwtService service = new JwtService(
                SECRET, ISSUER, AUDIENCE,
                new EntraTokenValidator(tenant, "api-client-id", decoder));

        // El payload declara el issuer de Entra; la firma la resuelve el decoder simulado.
        String token = unsignedTokenWithIssuer(entraIssuer);

        AuthenticatedUser user = service.validate(token);

        assertThat(user.subject()).isEqualTo("admin@duocuc.cl");
        assertThat(user.isAdmin()).isTrue();
    }

    private String token(String issuer, String audience, String subject, String role, long ttlMillis) {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        Date now = new Date();
        return Jwts.builder()
                .subject(subject)
                .issuer(issuer)
                .audience().add(audience).and()
                .claim("role", role)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttlMillis))
                .signWith(key)
                .compact();
    }

    private String unsignedTokenWithIssuer(String issuer) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String header = encoder.encodeToString("{\"alg\":\"RS256\"}".getBytes(StandardCharsets.UTF_8));
        String payload = encoder.encodeToString(
                ("{\"iss\":\"" + issuer + "\",\"sub\":\"subject-entra\"}").getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".firma-simulada";
    }
}
