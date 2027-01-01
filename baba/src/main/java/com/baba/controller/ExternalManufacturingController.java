package com.baba.controller;

import com.baba.Service.ExternalManufacturingService;
import com.baba.dto.ExternalManufacturingOrderDTO;
import com.baba.dto.PagedResponse;
import com.baba.enums.ExternalManufacturingStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/external-manufacturing")
public class ExternalManufacturingController {
    private final ExternalManufacturingService service;

    public ExternalManufacturingController(ExternalManufacturingService service) { this.service = service; }

    @GetMapping
    public List<ExternalManufacturingOrderDTO> getAll() { return service.getAll(); }

    @GetMapping("/page")
    public PagedResponse<ExternalManufacturingOrderDTO> getPage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String factory,
            @RequestParam(required = false) ExternalManufacturingStatus status,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) { return service.getPage(keyword, factory, status, fromDate, toDate, page, size); }

    @GetMapping("/factories")
    public List<String> getFactories() { return service.getFactories(); }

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
