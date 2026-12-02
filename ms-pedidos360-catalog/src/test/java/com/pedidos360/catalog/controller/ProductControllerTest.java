package com.pedidos360.catalog.controller;

import com.pedidos360.catalog.exception.GlobalExceptionHandler;
import com.pedidos360.catalog.exception.ResourceNotFoundException;
import com.pedidos360.catalog.model.Category;
import com.pedidos360.catalog.model.Product;
import com.pedidos360.catalog.service.ProductService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProductControllerTest {

    private ProductService productService;
    private MockMvc mockMvc;
    private Product product;

    @BeforeEach
    void setUp() {
        productService = mock(ProductService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ProductController(productService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        product = Product.builder()
                .id(1L)
                .name("Café molido")
                .description("Café 500g")
                .price(new BigDecimal("4990.00"))
                .stock(10)
                .category(Category.builder().id(1L).name("Café").build())
                .build();
    }

    @Test
    void obtieneUnProductoPorId() throws Exception {
        when(productService.findById(1L)).thenReturn(product);

        mockMvc.perform(get("/api/catalog/products/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value("Café molido"))
                .andExpect(jsonPath("$.stock").value(10));
    }

    @Test
    void devuelve404SiElProductoNoExiste() throws Exception {
        when(productService.findById(99L))
                .thenThrow(new ResourceNotFoundException("Producto no encontrado: 99"));

        mockMvc.perform(get("/api/catalog/products/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Producto no encontrado: 99"));
    }

    @Test
    void ajustaElStockConUnDeltaValido() throws Exception {
        Product conStockNuevo = Product.builder()
                .id(1L).name(product.getName()).price(product.getPrice())
                .stock(8).category(product.getCategory()).build();
        when(productService.applyStockChange(1L, -2)).thenReturn(conStockNuevo);

        mockMvc.perform(patch("/api/catalog/products/1/stock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"delta\":-2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(8));
    }

    @Test
    void rechazaUnAjusteSinDelta() throws Exception {
        mockMvc.perform(patch("/api/catalog/products/1/stock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.delta").exists());
    }

    @Test
    void devuelve400SiElStockEsInsuficiente() throws Exception {
        when(productService.applyStockChange(anyLong(), anyInt()))
                .thenThrow(new IllegalStateException("Stock insuficiente para el producto: Café molido"));

        mockMvc.perform(patch("/api/catalog/products/1/stock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"delta\":-100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Stock insuficiente para el producto: Café molido"));
    }
}
