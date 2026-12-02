package com.pedidos360.users.security;

import com.pedidos360.users.model.Role;
import com.pedidos360.users.model.User;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    private JwtService jwtService;
    private UserDetailsService userDetailsService;
    private JwtAuthenticationFilter filter;
    private User user;

    @BeforeEach
    void setUp() {
        jwtService = mock(JwtService.class);
        userDetailsService = mock(UserDetailsService.class);
        filter = new JwtAuthenticationFilter(jwtService, userDetailsService);
        user = User.builder()
                .id(1L)
                .username("ana@duocuc.cl")
                .email("ana@duocuc.cl")
                .password("hash")
                .role(Role.ADMIN)
                .build();
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void autenticaUnaPeticionConUnTokenValido() throws Exception {
        when(jwtService.extractUsername("token")).thenReturn("ana@duocuc.cl");
        when(userDetailsService.loadUserByUsername("ana@duocuc.cl")).thenReturn(user);
        when(jwtService.isTokenValid("token", user)).thenReturn(true);

        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("Bearer token"), new MockHttpServletResponse(), chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName())
                .isEqualTo("ana@duocuc.cl");
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_ADMIN");
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void dejaLaPeticionSinAutenticarSiElTokenEsInvalido() throws Exception {
        when(jwtService.extractUsername("token")).thenThrow(new JwtException("firma inválida"));

        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("Bearer token"), new MockHttpServletResponse(), chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void noConsultaElTokenSiNoHayCabeceraAuthorization() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request(null), new MockHttpServletResponse(), chain);

        verify(jwtService, never()).extractUsername(org.mockito.ArgumentMatchers.anyString());
        assertThat(chain.getRequest()).isNotNull();
    }

    private MockHttpServletRequest request(String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/users/profile");
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        return request;
    }
}
