package com.example.orderservice.service;

import com.example.orderservice.domain.Role;
import com.example.orderservice.domain.Usuario;
import com.example.orderservice.dto.*;
import com.example.orderservice.exception.EmailAlreadyExistsException;
import com.example.orderservice.exception.ResourceNotFoundException;
import com.example.orderservice.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UsuarioRepository usuarios;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;

    @Transactional
    public UsuarioResponse register(RegisterRequest request) {
        String email = normalizar(request.email());
        if (usuarios.existsByEmail(email)) {
            throw new EmailAlreadyExistsException();
        }
        Usuario usuario = Usuario.builder()
                .nome(request.nome().trim())
                .email(email)
                .senha(passwordEncoder.encode(request.senha()))
                .pedidosTotais(0)
                .pedidosPendentes(0)
                .pedidosPagos(0)
                .pedidosCancelados(0)
                .role(Role.ROLE_USER)
                .build();
        return UsuarioResponse.from(usuarios.save(usuario));
    }

    public TokenResponse login(LoginRequest request) {
        String email = normalizar(request.email());
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email, request.senha()));

        Usuario usuario = usuarios.findByEmail(email).orElseThrow();
        RefreshTokenResult refreshTokenResult = refreshTokenService.criar(usuario);
        return emitirTokens(usuario, refreshTokenResult.rawToken());
    }

    public TokenResponse refresh(RefreshTokenRequest request) {
        RefreshTokenResult refreshTokenResult = refreshTokenService.rotacionar(request.refreshToken().trim());
        return emitirTokens(refreshTokenResult.entity().getUsuario(), refreshTokenResult.rawToken());
    }

    public void logout(LogoutRequest request) {
        refreshTokenService.revogar(request.refreshToken().trim());
    }

    public void logoutAll(UUID usuarioId) {
        refreshTokenService.revogarTodosDoUsuario(usuarioId);
    }

    @Transactional(readOnly = true)
    public UsuarioResponse buscarPerfil(UUID usuarioId) {
        return usuarios.findById(usuarioId)
                .map(UsuarioResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado"));
    }

    private TokenResponse emitirTokens(Usuario usuario, String refreshToken) {
        return new TokenResponse(jwtService.generateAccessToken(usuario), refreshToken);
    }

    private static String normalizar(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
