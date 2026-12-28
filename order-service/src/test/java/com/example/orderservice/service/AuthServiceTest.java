package com.example.orderservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.example.orderservice.dto.RefreshTokenResult;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.example.orderservice.domain.RefreshToken;
import com.example.orderservice.domain.Role;
import com.example.orderservice.domain.Usuario;
import com.example.orderservice.dto.LoginRequest;
import com.example.orderservice.dto.LogoutRequest;
import com.example.orderservice.dto.RefreshTokenRequest;
import com.example.orderservice.dto.RegisterRequest;
import com.example.orderservice.dto.TokenResponse;
import com.example.orderservice.dto.UsuarioResponse;
import com.example.orderservice.exception.EmailAlreadyExistsException;
import com.example.orderservice.exception.InvalidRefreshTokenException;
import com.example.orderservice.exception.ResourceNotFoundException;
import com.example.orderservice.repository.UsuarioRepository;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock private UsuarioRepository usuarios;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AuthenticationManager authenticationManager;
    @Mock private JwtService jwtService;
    @Mock private RefreshTokenService refreshTokenService;

    @InjectMocks private AuthService service;

    private final UUID usuarioId = UUID.randomUUID();

    @Test
    @DisplayName("register: normaliza os dados, grava só o hash da senha e zera os contadores")
    void deveRegistrarUsuario() {
        when(usuarios.existsByEmail("ana@exemplo.com")).thenReturn(false);
        when(passwordEncoder.encode("senha-secreta")).thenReturn("hash");
        when(usuarios.save(any(Usuario.class))).thenAnswer(i -> i.getArgument(0));

        UsuarioResponse response = service.register(
                new RegisterRequest("  Ana  ", "  ANA@Exemplo.com ", "senha-secreta"));

        ArgumentCaptor<Usuario> captor = ArgumentCaptor.forClass(Usuario.class);
        verify(usuarios).save(captor.capture());
        Usuario salvo = captor.getValue();
        assertThat(salvo.getNome()).isEqualTo("Ana");
        assertThat(salvo.getEmail()).isEqualTo("ana@exemplo.com");
        assertThat(salvo.getSenha()).isEqualTo("hash");
        assertThat(salvo.getRole()).isEqualTo(Role.ROLE_USER);
        assertThat(salvo.getPedidosTotais()).isZero();
        assertThat(salvo.getPedidosPendentes()).isZero();
        assertThat(salvo.getPedidosPagos()).isZero();
        assertThat(salvo.getPedidosCancelados()).isZero();
        assertThat(response).isEqualTo(UsuarioResponse.from(salvo));
    }

    @Test
    @DisplayName("register: rejeita e-mail já cadastrado")
    void deveRejeitarEmailDuplicado() {
        when(usuarios.existsByEmail("ana@exemplo.com")).thenReturn(true);

        assertThatThrownBy(() -> service.register(
                new RegisterRequest("Ana", "Ana@Exemplo.com", "senha-secreta")))
                .isInstanceOf(EmailAlreadyExistsException.class)
                .hasMessage("E-mail já cadastrado");
        verify(usuarios, never()).save(any());
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    @DisplayName("login: autentica com e-mail normalizado e emite os tokens")
    void deveFazerLogin() {
        Usuario usuario = usuario();
        when(usuarios.findByEmail("ana@exemplo.com")).thenReturn(Optional.of(usuario));
        when(refreshTokenService.criar(usuario)).thenReturn(refreshTokenResult(usuario, "refresh"));
        when(jwtService.generateAccessToken(usuario)).thenReturn("access");

        TokenResponse response = service.login(new LoginRequest(" ANA@exemplo.com ", "senha-secreta"));

        assertThat(response).isEqualTo(new TokenResponse("access", "refresh"));
        verify(authenticationManager).authenticate(
                new UsernamePasswordAuthenticationToken("ana@exemplo.com", "senha-secreta"));
    }

    @Test
    @DisplayName("login: credenciais inválidas não geram tokens")
    void deveFalharComCredenciaisInvalidas() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("inválidas"));

        assertThatThrownBy(() -> service.login(new LoginRequest("ana@exemplo.com", "errada")))
                .isInstanceOf(BadCredentialsException.class);
        verifyNoInteractions(usuarios, jwtService, refreshTokenService);
    }

    @Test
    @DisplayName("login: usuário removido após a autenticação lança NoSuchElementException")
    void deveFalharQuandoUsuarioSomeAposAutenticar() {
        when(usuarios.findByEmail("ana@exemplo.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(new LoginRequest("ana@exemplo.com", "senha-secreta")))
                .isInstanceOf(NoSuchElementException.class);
        verifyNoInteractions(jwtService, refreshTokenService);
    }

    @Test
    @DisplayName("refresh: rotaciona o token (sem espaços) e emite um novo par")
    void deveRenovarTokens() {
        Usuario usuario = usuario();
        when(refreshTokenService.rotacionar("antigo")).thenReturn(refreshTokenResult(usuario, "novo"));
        when(jwtService.generateAccessToken(usuario)).thenReturn("access");

        TokenResponse response = service.refresh(new RefreshTokenRequest(" antigo "));

        assertThat(response).isEqualTo(new TokenResponse("access", "novo"));
    }

    @Test
    @DisplayName("refresh: token inválido não gera access token")
    void deveFalharComRefreshTokenInvalido() {
        when(refreshTokenService.rotacionar("ruim")).thenThrow(new InvalidRefreshTokenException());

        assertThatThrownBy(() -> service.refresh(new RefreshTokenRequest("ruim")))
                .isInstanceOf(InvalidRefreshTokenException.class);
        verifyNoInteractions(jwtService);
    }

    @Test
    @DisplayName("logout: revoga o token informado, sem espaços")
    void deveFazerLogout() {
        service.logout(new LogoutRequest(" token "));

        verify(refreshTokenService).revogar("token");
    }

    @Test
    @DisplayName("logoutAll: revoga todos os tokens do usuário")
    void deveFazerLogoutDeTodasAsSessoes() {
        service.logoutAll(usuarioId);

        verify(refreshTokenService).revogarTodosDoUsuario(usuarioId);
    }

    @Test
    @DisplayName("buscarPerfil: retorna o perfil")
    void deveBuscarPerfil() {
        Usuario usuario = usuario();
        when(usuarios.findById(usuarioId)).thenReturn(Optional.of(usuario));

        assertThat(service.buscarPerfil(usuarioId)).isEqualTo(UsuarioResponse.from(usuario));
    }

    @Test
    @DisplayName("buscarPerfil: usuário não encontrado")
    void deveFalharQuandoPerfilNaoExiste() {
        when(usuarios.findById(usuarioId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarPerfil(usuarioId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Usuário não encontrado");
    }

    private Usuario usuario() {
        return Usuario.builder()
                .id(usuarioId)
                .nome("Ana")
                .email("ana@exemplo.com")
                .role(Role.ROLE_USER)
                .build();
    }

    private static RefreshTokenResult refreshTokenResult(Usuario usuario, String rawToken) {
        RefreshToken entity = RefreshToken.builder()
                .usuario(usuario)
                .token("hash-" + rawToken)
                .build();
        return new RefreshTokenResult(rawToken, entity);
    }
}
