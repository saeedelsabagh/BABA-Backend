package com.baba.controller;

import com.baba.Service.ExternalManufacturingService;
import com.baba.dto.ExternalManufacturingOrderDTO;
import com.baba.enums.ExternalManufacturingStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/external-manufacturing")
public class ExternalManufacturingController {
    private final ExternalManufacturingService service;

    public ExternalManufacturingController(ExternalManufacturingService service) { this.service = service; }

    @GetMapping
    public List<ExternalManufacturingOrderDTO> getAll() { return service.getAll(); }

    @GetMapping("/{id}")
    public ExternalManufacturingOrderDTO getById(@PathVariable Long id) { return service.getById(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ExternalManufacturingOrderDTO create(@RequestBody(required = false) ExternalManufacturingOrderDTO dto) { return service.create(dto); }

    @PutMapping("/{id}")
    public ExternalManufacturingOrderDTO update(@PathVariable Long id, @RequestBody(required = false) ExternalManufacturingOrderDTO dto) { return service.update(id, dto); }

    @PatchMapping("/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateStatus(@PathVariable Long id, @RequestParam(required = false) ExternalManufacturingStatus status) { service.updateStatus(id, status); }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) { service.delete(id); }
}
