package com.baba.repository;

import com.baba.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {

    @Query("select product from Product product where replace(product.name, ' ', '') = :name")
    List<Product> findByNameWithoutSpaces(@Param("name") String name);

    List<Product> findAllByOrderByNameAsc();
}
