package com.baba.controller;

import com.baba.Service.WarehouseStockService;
import com.baba.dto.WarehouseStockDTO;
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
public class WarehouseStockController {

    private final WarehouseStockService stockService;

    public WarehouseStockController(WarehouseStockService stockService) {
        this.stockService = stockService;
    }

    @GetMapping("/api/warehouses/{warehouseId}/items")
    public List<WarehouseStockDTO> getWarehouseItems(
            @PathVariable Long warehouseId
    ) {
        return stockService.getWarehouseItems(warehouseId);
    }

    @PostMapping("/api/warehouses/{warehouseId}/items")
    @ResponseStatus(HttpStatus.CREATED)
    public WarehouseStockDTO addProductToWarehouse(
            @PathVariable Long warehouseId,
            @Valid @RequestBody WarehouseStockDTO dto
    ) {
        dto.setWarehouseId(warehouseId);
        return stockService.addProductToWarehouse(dto);
    }

    @PutMapping("/api/warehouse-stocks/{stockId}")
    public WarehouseStockDTO updateStock(
            @PathVariable Long stockId,
            @Valid @RequestBody WarehouseStockDTO dto
    ) {
        return stockService.updateWarehouseStock(stockId, dto);
    }

    @DeleteMapping("/api/warehouse-stocks/{stockId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteStock(@PathVariable Long stockId) {
        stockService.deleteWarehouseStock(stockId);
    }
}
