package com.pedidos360.users.controller;

import com.pedidos360.users.dto.AuthResponse;
import com.pedidos360.users.dto.RegisterRequest;
import com.pedidos360.users.exception.GlobalExceptionHandler;
import com.pedidos360.users.exception.UserAlreadyExistException;
import com.pedidos360.users.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerTest {

    private AuthService authService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void registraUnUsuarioValido() throws Exception {
        when(authService.register(any(RegisterRequest.class))).thenReturn(new AuthResponse("jwt-nuevo"));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"ana","email":"ana@duocuc.cl","password":"secreta1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("jwt-nuevo"));
    }

    @Test
    void rechazaUnEmailInvalido() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"ana","email":"no-es-email","password":"secreta1"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.email").exists());
    }

    @Test
    void rechazaUnaPasswordCorta() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"ana","email":"ana@duocuc.cl","password":"123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.password").exists());
    }

    @Test
    void devuelveConflictoSiElUsuarioYaExiste() throws Exception {
        when(authService.register(any(RegisterRequest.class)))
                .thenThrow(new UserAlreadyExistException("Ya se ha utilizado el username de: ana"));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"ana","email":"ana@duocuc.cl","password":"secreta1"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Ya se ha utilizado el username de: ana"));
    }

    @Test
    void loginDevuelveElToken() throws Exception {
        when(authService.login(any())).thenReturn(new AuthResponse("jwt-login"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"ana","password":"secreta1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("jwt-login"));
    }
}
