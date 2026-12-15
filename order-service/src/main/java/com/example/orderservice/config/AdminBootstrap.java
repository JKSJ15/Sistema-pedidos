package com.example.orderservice.config;

import com.example.orderservice.domain.Role;
import com.example.orderservice.domain.Usuario;
import com.example.orderservice.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Cria o primeiro ADMIN se ADMIN_EMAIL e ADMIN_PASSWORD estiverem definidos.
 * Necessário porque /auth/register só cria ROLE_USER.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminBootstrap implements ApplicationRunner {

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.bootstrap-admin.email:}")
    private String email;

    @Value("${app.bootstrap-admin.password:}")
    private String password;

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) {
            return;
        }
        String normalizado = email.trim().toLowerCase(Locale.ROOT);
        if (usuarioRepository.existsByEmail(normalizado)) {
            return;
        }
        usuarioRepository.save(Usuario.builder()
                .nome("Administrador")
                .email(normalizado)
                .senha(passwordEncoder.encode(password))
                .role(Role.ROLE_ADMIN)
                .build());
        log.info("Usuário ADMIN inicial criado: {}", normalizado);
    }
}
