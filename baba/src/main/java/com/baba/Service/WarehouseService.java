package com.baba.Service;

import com.baba.dto.WarehouseDTO;
import com.baba.entity.Warehouse;
import com.baba.exception.BusinessRuleException;
import com.baba.exception.DuplicateResourceException;
import com.baba.exception.ResourceNotFoundException;
import com.baba.repository.WarehouseRepository;
import com.baba.repository.WarehouseStockRepository;
import com.baba.repository.InventoryMovementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional
public class WarehouseService {

    private final WarehouseRepository warehouseRepository;
    private final WarehouseStockRepository stockRepository;
    private final InventoryMovementRepository movementRepository;

    public WarehouseService(
            WarehouseRepository warehouseRepository,
            WarehouseStockRepository stockRepository,
            InventoryMovementRepository movementRepository
    ) {
        this.warehouseRepository = warehouseRepository;
        this.stockRepository = stockRepository;
        this.movementRepository = movementRepository;
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getAllWarehouses() {
        return warehouseRepository.findAllByOrderByNameAsc()
                .stream()
                .map(this::convertToDTO)
                .toList();
    }

    public WarehouseDTO create(WarehouseDTO dto) {
        if (dto == null || dto.getName() == null || dto.getName().isBlank()) {
            throw new BusinessRuleException("Warehouse name is required");
        }

        String name = dto.getName().trim();
        if (warehouseRepository.existsByName(name)) {
            throw new DuplicateResourceException(
                    "Warehouse already exists: " + name
            );
        }

        Warehouse savedWarehouse = warehouseRepository.save(
                convertToEntity(dto)
        );
        return convertToDTO(savedWarehouse);
    }

    public WarehouseDTO update(Long warehouseId, WarehouseDTO dto) {
        Warehouse warehouse = findWarehouse(warehouseId);
        Warehouse updatedValues = convertToEntity(dto);

        warehouseRepository.findByName(updatedValues.getName())
                .filter(existing -> !existing.getId().equals(warehouseId))
                .ifPresent(existing -> {
                    throw new DuplicateResourceException(
                            "Warehouse already exists: " + updatedValues.getName()
                    );
                });

        warehouse.setName(updatedValues.getName());
        warehouse.setAddress(updatedValues.getAddress());
        return convertToDTO(warehouseRepository.save(warehouse));
    }

    public void delete(Long warehouseId) {
        if (warehouseId == null) {
            throw new BusinessRuleException("Warehouse ID is required");
        }
        Warehouse warehouse = warehouseRepository.findByIdForUpdate(warehouseId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Warehouse not found: " + warehouseId
                ));
        if (stockRepository.existsByWarehouseId(warehouseId)
                || movementRepository.existsByWarehouseId(warehouseId)) {
            throw new BusinessRuleException(
                    "Warehouse cannot be deleted while it has stock records or inventory history"
            );
        }
        warehouseRepository.delete(warehouse);
    }

    public Warehouse convertToEntity(WarehouseDTO dto) {
        if (dto == null || dto.getName() == null || dto.getName().isBlank()) {
            throw new BusinessRuleException("Warehouse name is required");
        }

        Warehouse warehouse = new Warehouse();
        warehouse.setName(dto.getName().trim());
        warehouse.setAddress(dto.getAddress());
        return warehouse;
    }

    public WarehouseDTO convertToDTO(Warehouse warehouse) {
        if (warehouse == null) {
            return null;
        }

        WarehouseDTO dto = new WarehouseDTO();
        dto.setId(warehouse.getId());
        dto.setName(warehouse.getName());
        dto.setAddress(warehouse.getAddress());
        return dto;
    }

    private Warehouse findWarehouse(Long warehouseId) {
        if (warehouseId == null) {
            throw new BusinessRuleException("Warehouse ID is required");
        }
        return warehouseRepository.findById(warehouseId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Warehouse not found: " + warehouseId
                ));
    }
}
