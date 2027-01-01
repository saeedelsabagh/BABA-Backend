package com.baba.controller;

import com.baba.Service.WarehouseStockService;
import com.baba.Service.WarehouseProductCreationService;
import com.baba.dto.PagedResponse;
import com.baba.dto.WarehouseStockDTO;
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
public class WarehouseStockController {

    private final WarehouseStockService stockService;
    private final WarehouseProductCreationService productCreationService;

    public WarehouseStockController(WarehouseStockService stockService,
            WarehouseProductCreationService productCreationService) {
        this.stockService = stockService;
        this.productCreationService = productCreationService;
    }

    @GetMapping("/api/warehouses/{warehouseId}/items")
    public List<WarehouseStockDTO> getWarehouseItems(
            @PathVariable Long warehouseId
    ) {
        return stockService.getWarehouseItems(warehouseId);
    }

    @GetMapping("/api/warehouses/{warehouseId}/items/page")
    public PagedResponse<WarehouseStockDTO> getWarehouseItemsPage(
            @PathVariable Long warehouseId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword
    ) {
        return stockService.getWarehouseItemsPage(warehouseId, keyword, page, size);
    }

    @GetMapping("/api/warehouses/{warehouseId}/items/summary")
    public WarehouseStockService.WarehouseItemsSummary getWarehouseItemsSummary(
            @PathVariable Long warehouseId
    ) {
        return stockService.getWarehouseItemsSummary(warehouseId);
    }

    @GetMapping("/api/warehouse-stocks/low-stock/page")
    public PagedResponse<WarehouseStockDTO> getLowStockPage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long warehouseId
    ) {
        return stockService.getLowStockPage(keyword, warehouseId, page, size);
    }

    @GetMapping("/api/warehouse-stocks/low-stock")
    public List<WarehouseStockDTO> getLowStockItems() {
        return stockService.getLowStockItems();
    }

    @GetMapping("/api/warehouse-stocks/low-stock/count")
    public long countLowStockItems() {
        return stockService.countLowStockItems();
    }

    public record LowStockThresholdRequest(java.math.BigDecimal threshold, Long version) {}

    @PutMapping("/api/warehouse-stocks/{stockId}/low-stock-threshold")
    public WarehouseStockDTO updateLowStockThreshold(@PathVariable Long stockId,
            @RequestBody(required = false) LowStockThresholdRequest request) {
        return stockService.updateLowStockThreshold(stockId, request == null ? null : request.threshold(), request == null ? null : request.version());
    }

    @PostMapping("/api/warehouses/{warehouseId}/items")
    @ResponseStatus(HttpStatus.CREATED)
    public WarehouseStockDTO addProductToWarehouse(
            @PathVariable Long warehouseId,
            @RequestBody(required = false) WarehouseStockDTO dto
    ) {
        if (dto == null) dto = new WarehouseStockDTO();
        dto.setWarehouseId(warehouseId);
        return stockService.addProductToWarehouse(dto);
    }

    @PostMapping("/api/warehouses/{warehouseId}/products")
    @ResponseStatus(HttpStatus.CREATED)
    public WarehouseStockDTO createProductAndStock(@PathVariable Long warehouseId,
            @RequestBody(required = false) WarehouseProductCreationService.CreateRequest request) {
        return productCreationService.create(warehouseId, request);
    }

    @PutMapping("/api/warehouse-stocks/{stockId}/product")
    public WarehouseStockDTO updateProductAndStock(@PathVariable Long stockId,
            @RequestBody(required = false) WarehouseProductCreationService.UpdateRequest request) {
        return productCreationService.update(stockId, request);
    }

    @PutMapping("/api/warehouse-stocks/{stockId}")
    public WarehouseStockDTO updateStock(
            @PathVariable Long stockId,
            @RequestBody(required = false) WarehouseStockDTO dto
    ) {
        return stockService.updateWarehouseStock(stockId, dto);
    }

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/api/warehouse-stocks/{stockId}/valuation-suppliers")
    public List<WarehouseStockService.StockSupplierOption> getValuationSuppliers(@PathVariable Long stockId) {
        return stockService.getValuationSuppliers(stockId);
    }

    public record ValuationSupplierRequest(Long supplierId, Long version) {}

    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/api/warehouse-stocks/{stockId}/valuation-supplier")
    public WarehouseStockDTO setValuationSupplier(@PathVariable Long stockId,
            @RequestBody(required = false) ValuationSupplierRequest request) {
        return stockService.setValuationSupplier(stockId, request == null ? null : request.supplierId(), request == null ? null : request.version());
    }

    @DeleteMapping("/api/warehouse-stocks/{stockId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteStock(@PathVariable Long stockId) {
        stockService.deleteWarehouseStock(stockId);
    }
}
