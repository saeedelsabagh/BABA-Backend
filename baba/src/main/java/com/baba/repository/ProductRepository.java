package com.baba.repository;

import com.baba.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {

    List<Product> findAllByOrderByNameAsc();

    // Paginated product search: keyword on name/code/unit/id, ordered by
    // name (id as a stable tie-breaker), like findAllByOrderByNameAsc.
    @Query("select product from Product product " +
            "where (:keyword = '' " +
            "or lower(coalesce(product.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(product.code, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(product.unit, '')) like lower(concat('%', :keyword, '%')) " +
            "or cast(product.id as string) like concat('%', :keyword, '%')) " +
            "order by product.name asc, product.id asc")
    Page<Product> searchPage(@Param("keyword") String keyword, Pageable pageable);
}
