package com.pedidos360.catalog.service;

import com.pedidos360.catalog.exception.ResourceNotFoundException;
import com.pedidos360.catalog.model.Product;
import com.pedidos360.catalog.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final CategoryService categoryService;

    public List<Product> findAll(Long categoryId) {
        return categoryId == null
                ? productRepository.findAll()
                : productRepository.findByCategoryId(categoryId);
    }

    public Product findById(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado: " + id));
    }

    public Product create(Product product) {
        product.setId(null);
        product.setCategory(categoryService.findById(product.getCategory().getId()));
        return productRepository.save(product);
    }

    public Product update(Long id, Product product) {
        Product existing = findById(id);
        existing.setName(product.getName());
        existing.setDescription(product.getDescription());
        existing.setPrice(product.getPrice());
        existing.setStock(product.getStock());
        existing.setCategory(categoryService.findById(product.getCategory().getId()));
        return productRepository.save(existing);
    }

    public void delete(Long id) {
        productRepository.delete(findById(id));
    }

    /**
     * Ajuste de stock atómico. Bajo concurrencia, leer el stock, sumarle el delta y
     * guardarlo desde Java provoca "lost updates" (varias peticiones leen el mismo
     * valor y la última sobrescribe los descuentos de las demás). Aquí el cálculo y
     * la escritura ocurren en un único UPDATE en la base.
     */
    @Transactional
    public Product applyStockChange(Long id, int delta) {
        // Se valida la existencia antes del UPDATE para poder distinguir "no existe"
        // de "stock insuficiente" y reutilizar el nombre del producto en el mensaje.
        Product product = findById(id);
        if (productRepository.adjustStock(id, delta) == 0) {
            throw new IllegalStateException("Stock insuficiente para el producto: " + product.getName());
        }
        return findById(id);
    }
}