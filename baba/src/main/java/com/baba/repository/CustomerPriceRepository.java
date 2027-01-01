package com.baba.repository;

import com.baba.entity.CustomerPrice;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CustomerPriceRepository extends JpaRepository<CustomerPrice, Long> {

    List<CustomerPrice> findByCustomerId(Long customerId);

    List<CustomerPrice> findByProductId(Long productId);

    List<CustomerPrice> findByProductIdInAndCustomerIdIn(List<Long> productIds, List<Long> customerIds);

    boolean existsByCustomerId(Long customerId);

    boolean existsByProductId(Long productId);

    Optional<CustomerPrice> findByCustomerIdAndProductId(Long customerId, Long productId);

    // Paginated customer-price search: keyword on product or customer name,
    // optional customer filter, ordered by product then customer name.
    @Query("select price from CustomerPrice price " +
            "join price.product product join price.customer customer " +
            "where (:keyword = '' " +
            "or lower(coalesce(product.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(customer.name, '')) like lower(concat('%', :keyword, '%'))) " +
            "and (:customerId is null or customer.id = :customerId) " +
            "order by product.name asc, customer.name asc, price.id asc")
    Page<CustomerPrice> searchPage(@Param("keyword") String keyword,
                                   @Param("customerId") Long customerId,
                                   Pageable pageable);

    // One row per product for the fixed-prices screen, with the customer's
    // own price when one exists. wholesalePrice is the MEDIUM_WHOLESALE
    // product price and retailPrice the SMALL_WHOLESALE one, each falling
    // back to the product wholesale price exactly as the frontend derived
    // them before. Columns: id, name, unit, code, retailPrice,
    // wholesalePrice, purchasePrice, customerPrice, customerPriceId.
    @Query(value = "select product.id, product.name, product.unit, product.code, " +
            "coalesce(small.price, product.wholesalePrice), " +
            "coalesce(medium.price, product.wholesalePrice), " +
            "product.purchasePrice, customerPrice.price, customerPrice.id " +
            "from Product product " +
            "left join ProductPrice medium on medium.product = product " +
            "and medium.category = com.baba.enums.PriceCategory.MEDIUM_WHOLESALE " +
            "left join ProductPrice small on small.product = product " +
            "and small.category = com.baba.enums.PriceCategory.SMALL_WHOLESALE " +
            "left join CustomerPrice customerPrice on customerPrice.product = product " +
            "and customerPrice.customer.id = :customerId " +
            "where (:keyword = '' " +
            "or lower(coalesce(product.name, '')) like lower(concat('%', :keyword, '%')) " +
            "or lower(coalesce(product.code, '')) like lower(concat('%', :keyword, '%')) " +
            "or cast(product.id as string) like concat('%', :keyword, '%')) " +
            "order by product.name asc, product.id asc",
            countQuery = "select count(product) from Product product " +
                    "where (:keyword = '' " +
                    "or lower(coalesce(product.name, '')) like lower(concat('%', :keyword, '%')) " +
                    "or lower(coalesce(product.code, '')) like lower(concat('%', :keyword, '%')) " +
                    "or cast(product.id as string) like concat('%', :keyword, '%'))")
    Page<Object[]> searchProductRowsPage(@Param("customerId") Long customerId,
                                         @Param("keyword") String keyword,
                                         Pageable pageable);
}
