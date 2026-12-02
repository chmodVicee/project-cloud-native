package com.pedidos360.bff.config;

import com.pedidos360.bff.security.AuthenticatedUser;
import com.pedidos360.bff.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProxyForwardFilterTest {

    private JwtService jwtService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        jwtService = mock(JwtService.class);
        ProxyForwardFilter filter = new ProxyForwardFilter(mock(RestClient.class), jwtService);
        ReflectionTestUtils.setField(filter, "usersUrl", "http://localhost:8083");
        ReflectionTestUtils.setField(filter, "catalogUrl", "http://localhost:8081");
        ReflectionTestUtils.setField(filter, "ordersUrl", "http://localhost:8082");
        ReflectionTestUtils.setField(filter, "rabbitAdminUrl", "http://localhost:8084");
        ReflectionTestUtils.setField(filter, "kafkaAdminUrl", "http://localhost:8888");
        ReflectionTestUtils.setField(filter, "publicBaseUrl", "http://localhost:8080");

        mockMvc = MockMvcBuilders.standaloneSetup(new DummyController())
                .addFilters(filter)
                .build();
    }

    @Test
    void rechazaUnaRutaProtegidaSinToken() throws Exception {
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Token JWT requerido"));
    }

    @Test
    void rechazaUnTokenInvalido() throws Exception {
        when(jwtService.validate(anyString()))
                .thenThrow(new io.jsonwebtoken.JwtException("firma inválida"));

        mockMvc.perform(get("/api/orders").header("Authorization", "Bearer token-invalido"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Token inválido o expirado"));
    }

    @Test
    void niegaUnaEscrituraDeCatalogoAUnUsuarioSinRolAdmin() throws Exception {
        when(jwtService.validate(anyString()))
                .thenReturn(new AuthenticatedUser("ana@duocuc.cl", "USER"));

        mockMvc.perform(post("/api/catalog/products").header("Authorization", "Bearer token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("No tienes permisos para esta operación"));
    }

    @Test
    void laAdministracionDeKafkaRequiereRolAdmin() throws Exception {
        mockMvc.perform(get("/api/kafka/consumer-groups"))
                .andExpect(status().isUnauthorized());

        when(jwtService.validate(anyString()))
                .thenReturn(new AuthenticatedUser("ana@duocuc.cl", "USER"));

        mockMvc.perform(post("/api/kafka/topics").header("Authorization", "Bearer token"))
                .andExpect(status().isForbidden());
    }

    static class DummyController {
    }
}
