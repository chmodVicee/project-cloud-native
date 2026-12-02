package com.pedidos360.catalog.repository;

import com.pedidos360.catalog.model.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {
    List<Product> findByCategoryId(Long categoryId);

    /**
     * Ajusta el stock en una sola sentencia, sin leer y reescribir el valor desde Java.
     * Así dos descuentos concurrentes se aplican en serie dentro de la base
     * (UPDATE ... SET stock = stock + delta) y no se pisan entre sí.
     *
     * @return filas afectadas: 0 si el producto no existe o si el stock quedaría negativo
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Product p
               set p.stock = p.stock + :delta
             where p.id = :id
               and p.stock + :delta >= 0
            """)
    int adjustStock(@Param("id") Long id, @Param("delta") int delta);
}