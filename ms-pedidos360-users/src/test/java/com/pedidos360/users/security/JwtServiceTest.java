package com.pedidos360.users.security;

import com.pedidos360.users.model.Role;
import com.pedidos360.users.model.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET =
            "5f2a91c4e8b7d34a6190f2c8a7b5e4d921c3f0a8e6d7b5c4a3f2e9d8c7b6a5f4"
                    + "e3d2c1b0a9f8e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b2a1";
    private static final String ISSUER = "pedidos360-users";
    private static final String AUDIENCE = "pedidos360-api";

    private JwtService jwtService;
    private User user;

    @BeforeEach
    void setUp() {
        jwtService = service(ISSUER, AUDIENCE, 3_600_000);
        user = User.builder()
                .id(1L)
                .username("ana@duocuc.cl")
                .email("ana@duocuc.cl")
                .password("hash")
                .role(Role.ADMIN)
                .build();
    }

    @Test
    void generaUnTokenConSubjectIssuerAudienceYRol() {
        String token = jwtService.generateToken(user);
        Claims claims = jwtService.extractAllClaims(token);

        assertThat(claims.getSubject()).isEqualTo("ana@duocuc.cl");
        assertThat(claims.getIssuer()).isEqualTo(ISSUER);
        assertThat(claims.getAudience()).containsExactly(AUDIENCE);
        assertThat(claims.get("role", String.class)).isEqualTo("ADMIN");
        assertThat(jwtService.extractUsername(token)).isEqualTo("ana@duocuc.cl");
        assertThat(jwtService.isTokenValid(token, user)).isTrue();
    }

    @Test
    void detectaUnTokenExpirado() {
        JwtService expirado = service(ISSUER, AUDIENCE, -60_000);
        String token = expirado.generateToken(user);

        assertThat(expirado.isTokenExpired(token)).isTrue();
        assertThat(expirado.isTokenValid(token, user)).isFalse();
    }

    @Test
    void rechazaUnTokenConOtroIssuer() {
        JwtService otroEmisor = service("otro-emisor", AUDIENCE, 3_600_000);
        String token = otroEmisor.generateToken(user);

        assertThatThrownBy(() -> jwtService.extractAllClaims(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rechazaUnTokenConOtraAudience() {
        JwtService otraApi = service(ISSUER, "otra-api", 3_600_000);
        String token = otraApi.generateToken(user);

        assertThatThrownBy(() -> jwtService.extractAllClaims(token))
                .isInstanceOf(JwtException.class);
    }

    private JwtService service(String issuer, String audience, long expiration) {
        JwtService service = new JwtService();
        ReflectionTestUtils.setField(service, "secretKey", SECRET);
        ReflectionTestUtils.setField(service, "jwtExpiration", expiration);
        ReflectionTestUtils.setField(service, "jwtIssuer", issuer);
        ReflectionTestUtils.setField(service, "jwtAudience", audience);
        return service;
    }
}
