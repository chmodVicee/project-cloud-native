package com.pedidos360.bff.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Valida los JWT que llegan al BFF. Acepta dos emisores:
 *
 * <ol>
 *   <li>El JWT propio que emite ms-pedidos360-users tras el login OAuth2
 *       (HS512 con {@code jwt.secret}).</li>
 *   <li>Un access token de Microsoft Entra ID validado contra el JWKS del
 *       tenant, si {@code azure.tenant-id}/{@code azure.client-id} están
 *       configurados.</li>
 * </ol>
 *
 * <p>El emisor se inspecciona sin verificar la firma solo para enrutar al
 * validador correcto; la firma y los claims (iss, aud, exp) siempre se
 * verifican antes de autenticar la petición.</p>
 */
@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    private static final Pattern ISSUER_PATTERN =
            Pattern.compile("\"iss\"\\s*:\\s*\"([^\"]+)\"");

    private final String secret;
    private final String issuer;
    private final String audience;
    private final EntraTokenValidator entraTokenValidator;

    public JwtService(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.issuer:pedidos360-users}") String issuer,
            @Value("${jwt.audience:pedidos360-api}") String audience,
            EntraTokenValidator entraTokenValidator) {
        this.secret = secret;
        this.issuer = issuer;
        this.audience = audience;
        this.entraTokenValidator = entraTokenValidator;
    }

    public AuthenticatedUser validate(String token) {
        String tokenIssuer = readIssuer(token);

        if (entraTokenValidator.isEnabled() && entraTokenValidator.isEntraIssuer(tokenIssuer)) {
            log.debug("Validando token contra Entra ID (iss={})", tokenIssuer);
            return entraTokenValidator.validate(token);
        }

        Claims claims = Jwts.parser()
                .verifyWith(getSignInKey())
                .requireIssuer(issuer)
                .requireAudience(audience)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        return new AuthenticatedUser(claims.getSubject(), claims.get("role", String.class));
    }

    private String readIssuer(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) {
                return null;
            }
            byte[] payload = Base64.getUrlDecoder().decode(parts[1]);
            Matcher matcher = ISSUER_PATTERN.matcher(new String(payload, StandardCharsets.UTF_8));
            return matcher.find() ? matcher.group(1) : null;
        } catch (Exception ex) {
            return null;
        }
    }

    private SecretKey getSignInKey() {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
