package com.baba.controller;

import com.baba.Service.ProductService;
import com.baba.dto.PagedResponse;
import com.baba.dto.ProductDTO;
import com.baba.dto.WarehouseStockDTO;
import com.baba.enums.InvoiceType;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductService productService;
    private final com.baba.Service.InvoiceProductSearchService invoiceSearch;

    public ProductController(ProductService productService,com.baba.Service.InvoiceProductSearchService invoiceSearch) {
        this.invoiceSearch=invoiceSearch;
        this.productService = productService;
    }

    @GetMapping
    public List<ProductDTO> getAllProducts() {
        return productService.getAllProducts();
    }

    @GetMapping("/page")
    public PagedResponse<ProductDTO> getProductPage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword
    ) {
        return productService.getProductPage(keyword, page, size);
    }

    @GetMapping("/{productId}")
    public ProductDTO getProduct(@PathVariable Long productId) {
        return productService.getProduct(productId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductDTO createProduct(@RequestBody(required = false) ProductDTO dto) {
        return productService.create(dto);
    }

    @PutMapping("/{productId}")
    public ProductDTO updateProduct(
            @PathVariable Long productId,
            @RequestBody(required = false) ProductDTO dto
    ) {
        return productService.update(productId, dto);
    }

    @DeleteMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProduct(@PathVariable Long productId) {
        productService.delete(productId);
    }

    @GetMapping("/invoice-options")
    public com.baba.Service.InvoiceProductSearchService.Result invoiceOptions(
      @RequestParam(required=false) String keyword,@RequestParam(defaultValue="SMALL_WHOLESALE") InvoiceType invoiceType,
      @RequestParam(defaultValue="SALE") com.baba.enums.InvoiceDirection direction,@RequestParam(required=false) Long customerId,
      @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return invoiceSearch.search(keyword,invoiceType,direction,customerId,page,size);}

    @GetMapping("/search")
    public List<WarehouseStockDTO> searchProductsGlobally(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) InvoiceType invoiceType,
            @RequestParam(required = false) Long customerId
    ) {
        return productService.searchProductsGloballyForInvoice(
                keyword, invoiceType, customerId
        );
    }

    @GetMapping("/search/warehouse/{warehouseId}")
    public List<WarehouseStockDTO> searchProductsInWarehouse(
            @PathVariable Long warehouseId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) InvoiceType invoiceType,
            @RequestParam(required = false) Long customerId
    ) {
        return productService.searchProductsInWarehouseForInvoice(
                warehouseId, keyword, invoiceType, customerId
        );
    }
}
