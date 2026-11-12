package com.baba.controller;

import com.baba.Service.ProductPriceService;
import com.baba.dto.ProductPriceDTO;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/product-prices")
public class ProductPriceController {

    private final ProductPriceService priceService;

    public ProductPriceController(ProductPriceService priceService) {
        this.priceService = priceService;
    }

    @GetMapping
    public List<ProductPriceDTO> getAllPrices() {
        return priceService.getAllProductPrices();
    }

    @GetMapping("/product/{productId}")
    public List<ProductPriceDTO> getProductPrices(@PathVariable Long productId) {
        return priceService.getProductPrices(productId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductPriceDTO createPrice(@Valid @RequestBody ProductPriceDTO dto) {
        return priceService.create(dto);
    }

    @PutMapping("/{priceId}")
    public ProductPriceDTO updatePrice(
            @PathVariable Long priceId,
            @Valid @RequestBody ProductPriceDTO dto
    ) {
        return priceService.update(priceId, dto);
    }

    @DeleteMapping("/{priceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePrice(@PathVariable Long priceId) {
        priceService.delete(priceId);
    }
}
