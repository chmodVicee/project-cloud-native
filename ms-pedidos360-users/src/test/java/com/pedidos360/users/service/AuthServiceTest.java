package com.pedidos360.users.service;

import com.pedidos360.users.dto.AuthResponse;
import com.pedidos360.users.dto.LoginRequest;
import com.pedidos360.users.dto.RegisterRequest;
import com.pedidos360.users.exception.UserAlreadyExistException;
import com.pedidos360.users.model.Role;
import com.pedidos360.users.model.User;
import com.pedidos360.users.repository.UserRepository;
import com.pedidos360.users.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthenticationManager authenticationManager;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        jwtService = mock(JwtService.class);
        authenticationManager = mock(AuthenticationManager.class);
        authService = new AuthService(userRepository, passwordEncoder, jwtService, authenticationManager);
    }

    @Test
    void registraUnUsuarioNuevoConRolUser() {
        RegisterRequest request = registerRequest("ana", "ana@duocuc.cl", "secreta1");
        when(userRepository.existsByUsername("ana")).thenReturn(false);
        when(userRepository.existsByEmail("ana@duocuc.cl")).thenReturn(false);
        when(passwordEncoder.encode("secreta1")).thenReturn("hash");
        when(jwtService.generateToken(any(User.class))).thenReturn("jwt-nuevo");

        AuthResponse response = authService.register(request);

        assertThat(response.getToken()).isEqualTo("jwt-nuevo");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();
        assertThat(saved.getUsername()).isEqualTo("ana");
        assertThat(saved.getEmail()).isEqualTo("ana@duocuc.cl");
        assertThat(saved.getPassword()).isEqualTo("hash");
        assertThat(saved.getRole()).isEqualTo(Role.USER);
    }

    @Test
    void rechazaUnUsernameDuplicado() {
        RegisterRequest request = registerRequest("ana", "ana@duocuc.cl", "secreta1");
        when(userRepository.existsByUsername("ana")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(UserAlreadyExistException.class)
                .hasMessageContaining("username");

        verify(userRepository, never()).save(any());
    }

    @Test
    void rechazaUnEmailDuplicado() {
        RegisterRequest request = registerRequest("ana", "ana@duocuc.cl", "secreta1");
        when(userRepository.existsByUsername("ana")).thenReturn(false);
        when(userRepository.existsByEmail("ana@duocuc.cl")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(UserAlreadyExistException.class)
                .hasMessageContaining("email");

        verify(userRepository, never()).save(any());
    }

    @Test
    void loginAutenticaYDevuelveElTokenDelUsuario() {
        LoginRequest request = loginRequest("ana", "secreta1");
        User user = User.builder()
                .id(1L)
                .username("ana")
                .email("ana@duocuc.cl")
                .password("hash")
                .role(Role.USER)
                .build();
        when(userRepository.findByUsername("ana")).thenReturn(Optional.of(user));
        when(jwtService.generateToken(user)).thenReturn("jwt-login");

        AuthResponse response = authService.login(request);

        assertThat(response.getToken()).isEqualTo("jwt-login");
        verify(authenticationManager).authenticate(
                new UsernamePasswordAuthenticationToken("ana", "secreta1"));
    }

    @Test
    void loginFallaSiElUsuarioNoExisteTrasAutenticar() {
        when(userRepository.findByUsername("ana")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(loginRequest("ana", "secreta1")))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Usuario no encontrado");
    }

    private RegisterRequest registerRequest(String username, String email, String password) {
        RegisterRequest request = new RegisterRequest();
        request.setUsername(username);
        request.setEmail(email);
        request.setPassword(password);
        return request;
    }

    private LoginRequest loginRequest(String username, String password) {
        LoginRequest request = new LoginRequest();
        request.setUsername(username);
        request.setPassword(password);
        return request;
    }
}
