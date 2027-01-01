package com.baba.controller;

import com.baba.Service.InventoryMovementService;
import com.baba.dto.InventoryMovementDTO;
import com.baba.dto.PagedResponse;
import com.baba.enums.MovementType;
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

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/inventory-movements")
@org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
public class InventoryMovementController {

    private final InventoryMovementService movementService;

    public InventoryMovementController(InventoryMovementService movementService) {
        this.movementService = movementService;
    }

    @GetMapping
    public List<InventoryMovementDTO> getAllMovements() {
        return movementService.getAllMovements();
    }

    @GetMapping("/page")
    public PagedResponse<InventoryMovementDTO> getMovementPage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) MovementType type,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) {
        return movementService.getMovementPage(keyword, warehouseId, productId, type,
                fromDate, toDate, page, size);
    }

    @GetMapping("/summary")
    public InventoryMovementService.MovementSummary getMovementSummary(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) MovementType type,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) {
        return movementService.getMovementSummary(keyword, warehouseId, productId, type,
                fromDate, toDate);
    }

    @GetMapping("/warehouse/{warehouseId}")
    public List<InventoryMovementDTO> getWarehouseMovements(
            @PathVariable Long warehouseId
    ) {
        return movementService.getWarehouseMovements(warehouseId);
    }

    @GetMapping("/product/{productId}")
    public List<InventoryMovementDTO> getProductMovements(
            @PathVariable Long productId
    ) {
        return movementService.getProductMovements(productId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryMovementDTO createMovement(
            @RequestBody(required = false) InventoryMovementDTO dto
    ) {
        return movementService.create(dto);
    }

    @PutMapping("/{movementId}")
    public InventoryMovementDTO updateMovement(
            @PathVariable Long movementId,
            @RequestBody(required = false) InventoryMovementDTO dto
    ) {
        return movementService.update(movementId, dto);
    }

    @DeleteMapping("/{movementId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMovement(@PathVariable Long movementId) {
        movementService.delete(movementId);
    }
}
