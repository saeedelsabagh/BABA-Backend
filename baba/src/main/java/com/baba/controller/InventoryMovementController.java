package com.baba.controller;

import com.baba.Service.InventoryMovementService;
import com.baba.dto.InventoryMovementDTO;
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
            @Valid @RequestBody InventoryMovementDTO dto
    ) {
        return movementService.create(dto);
    }

    @PutMapping("/{movementId}")
    public InventoryMovementDTO updateMovement(
            @PathVariable Long movementId,
            @Valid @RequestBody InventoryMovementDTO dto
    ) {
        return movementService.update(movementId, dto);
    }

    @DeleteMapping("/{movementId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMovement(@PathVariable Long movementId) {
        movementService.delete(movementId);
    }
}
