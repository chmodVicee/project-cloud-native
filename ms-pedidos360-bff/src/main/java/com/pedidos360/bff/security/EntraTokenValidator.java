package com.pedidos360.bff.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import java.util.Collection;

/**
 * Valida access tokens emitidos por Microsoft Entra ID (IDaaS) contra el JWKS
 * público del tenant. Es opcional: si no se configuran
 * {@code azure.tenant-id} y {@code azure.client-id}, el BFF solo acepta el JWT
 * propio emitido por ms-pedidos360-users después del login OAuth2.
 *
 * <p>El JWKS se descarga de forma perezosa en la primera validación, así que
 * arrancar el BFF no depende de la disponibilidad de Entra ID.</p>
 */
@Component
public class EntraTokenValidator {

    private static final Logger log = LoggerFactory.getLogger(EntraTokenValidator.class);

    private final String tenantId;
    private final String clientId;
    private final JwtDecoder decoder;

    @Autowired
    public EntraTokenValidator(
            @Value("${azure.tenant-id:}") String tenantId,
            @Value("${azure.client-id:}") String clientId) {
        this(tenantId, clientId, buildDecoder(tenantId, clientId));
    }

    EntraTokenValidator(String tenantId, String clientId, JwtDecoder decoder) {
        this.tenantId = trim(tenantId);
        this.clientId = trim(clientId);
        this.decoder = decoder;
    }

    public boolean isEnabled() {
        return decoder != null;
    }

    public boolean isEntraIssuer(String issuer) {
        return isEntraIssuer(issuer, tenantId);
    }

    public AuthenticatedUser validate(String token) {
        if (decoder == null) {
            throw new JwtException("La validación de tokens de Entra ID no está configurada");
        }

        Jwt jwt = decoder.decode(token);

        String issuer = jwt.getIssuer() == null ? null : jwt.getIssuer().toString();
        if (!isEntraIssuer(issuer)) {
            throw new JwtException("El token no fue emitido por el tenant de Entra ID configurado");
        }
        if (jwt.getAudience() == null || !jwt.getAudience().contains(clientId)) {
            throw new JwtException("El token de Entra ID no está destinado a esta API");
        }

        String subject = firstNonBlank(
                jwt.getClaimAsString("email"),
                jwt.getClaimAsString("preferred_username"),
                jwt.getClaimAsString("upn"),
                jwt.getSubject());

        return new AuthenticatedUser(subject, extractRole(jwt));
    }

    private static JwtDecoder buildDecoder(String tenantId, String clientId) {
        String tenant = trim(tenantId);
        String audience = trim(clientId);
        if (tenant.isEmpty() || audience.isEmpty()) {
            log.info("Validación de tokens de Entra ID deshabilitada (faltan azure.tenant-id/azure.client-id)");
            return null;
        }

        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withJwkSetUri("https://login.microsoftonline.com/" + tenant + "/discovery/v2.0/keys")
                .build();

        OAuth2TokenValidator<Jwt> issuerValidator = jwt -> {
            String issuer = jwt.getIssuer() == null ? null : jwt.getIssuer().toString();
            return isEntraIssuer(issuer, tenant)
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error(
                            "invalid_token", "Emisor distinto al tenant de Entra ID configurado", null));
        };

        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> jwt.getAudience() != null
                && jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error(
                        "invalid_token", "El token no está destinado a esta API", null));

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(), issuerValidator, audienceValidator));

        log.info("Validación de tokens de Entra ID habilitada para el tenant {}", tenant);
        return decoder;
    }

    private static boolean isEntraIssuer(String issuer, String tenantId) {
        if (issuer == null || tenantId == null || tenantId.isBlank()) {
            return false;
        }
        return issuer.equals("https://login.microsoftonline.com/" + tenantId + "/v2.0")
                || issuer.equals("https://sts.windows.net/" + tenantId + "/");
    }

    private static String extractRole(Jwt jwt) {
        Object roles = jwt.getClaim("roles");
        if (roles instanceof Collection<?> collection) {
            for (Object value : collection) {
                if ("ADMIN".equalsIgnoreCase(String.valueOf(value))) {
                    return "ADMIN";
                }
            }
        }
        return jwt.getClaimAsString("role");
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
