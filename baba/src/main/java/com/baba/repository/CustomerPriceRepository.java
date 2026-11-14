package com.baba.repository;

import com.baba.entity.CustomerPrice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CustomerPriceRepository extends JpaRepository<CustomerPrice, Long> {

    List<CustomerPrice> findByCustomerId(Long customerId);

    List<CustomerPrice> findByProductId(Long productId);

    List<CustomerPrice> findByProductIdInAndCustomerIdIn(List<Long> productIds, List<Long> customerIds);

    boolean existsByCustomerId(Long customerId);

    boolean existsByProductId(Long productId);

    Optional<CustomerPrice> findByCustomerIdAndProductId(Long customerId, Long productId);
}
