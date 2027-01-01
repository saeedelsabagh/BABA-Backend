package com.baba.controller;

import com.baba.Service.CustomerPriceService;
import com.baba.dto.CustomerPriceDTO;
import com.baba.dto.PagedResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/customer-prices")
public class CustomerPriceController {

    private final CustomerPriceService priceService;

    public CustomerPriceController(CustomerPriceService priceService) {
        this.priceService = priceService;
    }

    @GetMapping
    public List<CustomerPriceDTO> getAllPrices() {
        return priceService.getAllCustomerPrices();
    }

    @GetMapping("/page")
    public PagedResponse<CustomerPriceDTO> getCustomerPricePage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long customerId
    ) {
        return priceService.getCustomerPricePage(keyword, customerId, page, size);
    }

    @GetMapping("/product-rows/page")
    public PagedResponse<CustomerPriceService.ProductPriceRow> getProductRowsPage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) String keyword
    ) {
        return priceService.getProductRowsPage(customerId, keyword, page, size);
    }

    @GetMapping("/customer/{customerId}")
    public List<CustomerPriceDTO> getCustomerPrices(@PathVariable Long customerId) {
        return priceService.getCustomerPrices(customerId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerPriceDTO createPrice(@RequestBody(required = false) CustomerPriceDTO dto) {
        return priceService.create(dto);
    }

    @PutMapping("/{priceId}")
    public CustomerPriceDTO updatePrice(
            @PathVariable Long priceId,
            @RequestBody(required = false) CustomerPriceDTO dto
    ) {
        return priceService.update(priceId, dto);
    }

    @DeleteMapping("/{priceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePrice(@PathVariable Long priceId) {
        priceService.delete(priceId);
    }
}
