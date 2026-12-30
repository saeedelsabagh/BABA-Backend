package com.baba;

import com.baba.dto.InvoiceItemDTO;
import com.baba.dto.ProductDTO;
import com.baba.Service.ProductService;
import com.baba.dto.WarehouseStockDTO;
import com.baba.entity.Product;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FractionalQuantityValidationTests {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void fractionalQuantityIsAccepted() {
        InvoiceItemDTO item = new InvoiceItemDTO();
        item.setProductId(1L);
        item.setWarehouseId(1L);
        item.setQuantity(new BigDecimal("1.25"));

        assertTrue(validator.validate(item).isEmpty());
    }

    @Test
    void fractionalWarehouseQuantityIsAccepted() {
        WarehouseStockDTO stock = new WarehouseStockDTO();
        stock.setWarehouseId(1L);
        stock.setProductId(1L);
        stock.setQuantity(new BigDecimal("1.25"));

        assertTrue(validator.validate(stock).isEmpty());
    }

    @Test
    void wholesalePriceMayBeLeftEmpty() {
        ProductDTO product = new ProductDTO();
        product.setName("صنف تجريبي");
        product.setPurchasePrice(new BigDecimal("10.50"));
        product.setWholesalePrice(null);

        assertTrue(validator.validate(product).isEmpty());
    }

    @Test
    void purchasePriceMayBeLeftEmpty() {
        ProductDTO product = new ProductDTO();
        product.setName("صنف تجريبي");
        product.setPurchasePrice(null);
        product.setWholesalePrice(null);

        assertTrue(validator.validate(product).isEmpty());
    }

    @Test
    void emptyPurchasePriceIsSavedAsNull() {
        ProductDTO dto = new ProductDTO();
        dto.setName("صنف من غير سعر تاجر");
        dto.setPurchasePrice(null);
        dto.setWholesalePrice(null);

        ProductService service = new ProductService(null, null, null, null, null, null, null, null);
        Product product = service.convertToEntity(dto);

        assertNull(product.getPurchasePrice());
        assertNull(product.getWholesalePrice());
        assertEquals(0, BigDecimal.ZERO.compareTo(product.getCostPrice()));
    }
}
