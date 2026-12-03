package com.baba.repository;

import com.baba.entity.Customer;
import com.baba.enums.CustomerCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Customer c where c.id = :customerId")
    Optional<Customer> findByIdForUpdate(@Param("customerId") Long customerId);

    long countByCategoryAndIsVisibleTrue(CustomerCategory category);

    List<Customer> findByIsVisibleTrue();

    List<Customer> findByIsVisibleTrueOrderByNameAsc();

    List<Customer> findByIsVisibleFalseOrderByNameAsc();

    List<Customer> findByCategoryAndIsVisibleTrue(CustomerCategory category);

    @Query("select c from Customer c where (:includeHidden = true or c.isVisible = true) and " +
            "(:keyword = '' or lower(c.name) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(c.phone, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(c.address, '')) like lower(concat('%', :keyword, '%'))) and " +
            "(:category is null or c.category = :category) and " +
            "(:wholesaleOnly = false or c.category <> com.baba.enums.CustomerCategory.SMALL_WHOLESALE)")
    Page<Customer> searchVisiblePage(@Param("keyword") String keyword,
                                     @Param("category") CustomerCategory category,
                                     @Param("wholesaleOnly") boolean wholesaleOnly,
                                     @Param("includeHidden") boolean includeHidden,
                                     Pageable pageable);
}
