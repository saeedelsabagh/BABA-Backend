package com.baba.repository;

import com.baba.entity.ProductPrice;
import com.baba.enums.PriceCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductPriceRepository extends JpaRepository<ProductPrice, Long> {

    List<ProductPrice> findByProductId(Long productId);

    boolean existsByProductId(Long productId);

    Optional<ProductPrice> findByProductIdAndCategory(Long productId, PriceCategory category);
}
