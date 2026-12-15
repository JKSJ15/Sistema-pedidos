package com.example.orderservice.service;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.example.orderservice.config.AuthenticatedUser;
import com.example.orderservice.config.JwtProperties;
import com.example.orderservice.domain.Role;
import com.example.orderservice.domain.Usuario;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

@Service
public class JwtService {

    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_ROLE = "role";

    private final JwtProperties props;
    private final Algorithm algorithm;
    private final JWTVerifier verifier;

    public JwtService(JwtProperties props) {
        this.props = props;
        this.algorithm = Algorithm.HMAC256(props.secret());
        this.verifier = JWT.require(algorithm).withIssuer(props.issuer()).build();
    }

    public String generateAccessToken(Usuario usuario) {
        Instant now = Instant.now();
        return JWT.create()
                .withIssuer(props.issuer())
                .withSubject(usuario.getId().toString())
                .withClaim(CLAIM_EMAIL, usuario.getEmail())
                .withClaim(CLAIM_ROLE, usuario.getRole().name())
                .withJWTId(UUID.randomUUID().toString())
                .withIssuedAt(now)
                .withExpiresAt(now.plus(props.accessTokenTtl()))
                .sign(algorithm);
    }

    /**
     * Valida assinatura, issuer e expiração. Lança {@link JWTVerificationException}
     * (ou IllegalArgumentException) se o token for inválido.
     */
    public AuthenticatedUser parseAccessToken(String token) {
        DecodedJWT jwt = verifier.verify(token);

        String role = jwt.getClaim(CLAIM_ROLE).asString();
        String email = jwt.getClaim(CLAIM_EMAIL).asString();
        if (jwt.getSubject() == null || role == null || email == null) {
            throw new JWTVerificationException("Claims obrigatórias ausentes");
        }
        return new AuthenticatedUser(UUID.fromString(jwt.getSubject()), email, Role.valueOf(role));
    }
}
