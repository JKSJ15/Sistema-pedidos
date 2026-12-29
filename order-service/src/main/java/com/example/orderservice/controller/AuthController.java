package com.example.orderservice.controller;

import com.example.orderservice.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.example.orderservice.config.AuthenticatedUser;
import com.example.orderservice.dto.*;
import com.example.orderservice.service.AuthService;
import com.example.orderservice.service.RateLimitService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import java.time.Duration;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Autenticação", description = "Cadastro, sessão e perfil")
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final RateLimitService rateLimitService;

    @Operation(summary = "Cadastrar usuário")
    @ApiResponse(responseCode = "400", description = "Dados inválidos")
    @ApiResponse(responseCode = "409", description = "E-mail já cadastrado")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<UsuarioResponse> register(@Valid @RequestBody RegisterRequest request, HttpServletRequest httpRequest) {
        String chave = "register:" + extrairIp(httpRequest);
        rateLimitService.verificarLimite(
                chave,
                5,
                Duration.ofHours(1),
                "Limite de cadastros atingido. Tenta novamente mais tarde."
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @Operation(summary = "Entrar e obter os tokens")
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Dados inválidos")
    @ApiResponse(responseCode = "401", description = "Credenciais inválidas")
    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        String ip = extrairIp(httpRequest);
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String chave = "login:" + ip + ":" + email;

        rateLimitService.verificarLimite(
                chave,
                5,
                Duration.ofMinutes(15),
                "Muitas tentativas de login. Tenta novamente mais tarde."
        );

        TokenResponse tokens = authService.login(request);
        // Se o login funcionou, zera as tentativas
        rateLimitService.limpar(chave);
        return tokens;
    }

    @Operation(summary = "Renovar os tokens",
            description = "O refresh token é de uso único.")
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Dados inválidos")
    @ApiResponse(responseCode = "401", description = "Refresh token inválido ou expirado")
    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshTokenRequest request, HttpServletRequest httpRequest) {
        String chave = "refresh:" + extrairIp(httpRequest);
        rateLimitService.verificarLimite(
                chave,
                20,
                Duration.ofMinutes(1),
                "Muitas requisições de renovação de token. Aguarda um momento."
        );
        return authService.refresh(request);
    }

    @Operation(summary = "Encerrar a sessão")
    @ApiResponse(responseCode = "400", description = "Dados inválidos")
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody LogoutRequest request) {
        authService.logout(request);
    }

    @Operation(summary = "Encerrar todas as sessões",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "401", description = "Não autenticado")
    @PostMapping("/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logoutAll(@AuthenticationPrincipal AuthenticatedUser user) {
        authService.logoutAll(user.id());
    }

    @Operation(summary = "Perfil com contadores de pedidos",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "401", description = "Não autenticado")
    @GetMapping("/me")
    public UsuarioResponse me(@AuthenticationPrincipal AuthenticatedUser user) {
        return authService.buscarPerfil(user.id());
    }

    private String extrairIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
