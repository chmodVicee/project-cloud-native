package com.pedidos360.catalog.service;

import com.pedidos360.catalog.model.Category;
import com.pedidos360.catalog.model.Product;
import com.pedidos360.catalog.repository.CategoryRepository;
import com.pedidos360.catalog.repository.ProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class ProductStockServiceTest {

    @Autowired
    private ProductService productService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    private Long productId;
    private Long categoryId;

    @AfterEach
    void cleanup() {
        if (productId != null) {
            productRepository.deleteById(productId);
        }
        if (categoryId != null) {
            categoryRepository.deleteById(categoryId);
        }
    }

    @Test
    void descuentaStockConUnDeltaNegativo() {
        Product product = givenProduct(10);

        Product updated = productService.applyStockChange(product.getId(), -3);

        assertThat(updated.getStock()).isEqualTo(7);
    }

    @Test
    void reponeStockConUnDeltaPositivo() {
        Product product = givenProduct(10);

        Product updated = productService.applyStockChange(product.getId(), 5);

        assertThat(updated.getStock()).isEqualTo(15);
    }

    @Test
    void rechazaElDescuentoSiDejariaStockNegativo() {
        Product product = givenProduct(5);

        assertThatThrownBy(() -> productService.applyStockChange(product.getId(), -6))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Stock insuficiente");

        assertThat(productRepository.findById(product.getId()).orElseThrow().getStock()).isEqualTo(5);
    }

    @Test
    void rechazaUnProductoInexistente() {
        assertThatThrownBy(() -> productService.applyStockChange(999_999L, -1))
                .isInstanceOf(com.pedidos360.catalog.exception.ResourceNotFoundException.class);
    }

    /**
     * Regresión del fix de lost updates: con 25 descuentos concurrentes el stock
     * final debe ser exactamente 75, no un valor mayor por lecturas pisadas.
     */
    @Test
    void losDescuentosConcurrentesNoPierdenActualizaciones() throws Exception {
        Product product = givenProduct(100);
        int descuentos = 25;

        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < descuentos; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    productService.applyStockChange(product.getId(), -1);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(productRepository.findById(product.getId()).orElseThrow().getStock())
                .isEqualTo(100 - descuentos);
    }

    private Product givenProduct(int stock) {
        String suffix = UUID.randomUUID().toString();
        Category category = categoryRepository.save(Category.builder().name("Test " + suffix).build());
        categoryId = category.getId();

        Product product = productRepository.save(Product.builder()
                .name("Producto " + suffix)
                .description("Producto de prueba")
                .price(new BigDecimal("1000.00"))
                .stock(stock)
                .category(category)
                .build());
        productId = product.getId();
        return product;
    }
}
