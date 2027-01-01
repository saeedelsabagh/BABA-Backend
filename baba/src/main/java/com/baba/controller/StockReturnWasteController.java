package com.baba.controller;

import com.baba.Service.StockReturnWasteService;
import com.baba.dto.PagedResponse;
import com.baba.dto.StockReturnWasteDTO;
import com.baba.dto.ReturnableInvoiceItemDTO;
import com.baba.enums.InvoiceType;
import com.baba.enums.StockOperationType;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/returns-waste")
public class StockReturnWasteController {
    private final StockReturnWasteService service;

    public StockReturnWasteController(StockReturnWasteService service) { this.service = service; }

    @GetMapping
    public List<StockReturnWasteDTO> getAll() { return service.getAll(); }

    @GetMapping("/page")
    public PagedResponse<StockReturnWasteDTO> getPage(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) StockOperationType type,
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate
    ) { return service.getPage(keyword, type, warehouseId, fromDate, toDate, page, size); }

    @GetMapping("/summary")
    public StockReturnWasteService.ReturnsWasteSummary getSummary(
            @RequestParam(required = false) String keyword
    ) { return service.getSummary(keyword); }

    @GetMapping("/sale-items")
    public List<ReturnableInvoiceItemDTO> getReturnableItems(
            @RequestParam(required = false) LocalDate date,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) InvoiceType invoiceType
    ) { return service.getReturnableInvoiceItems(date, customerId, invoiceType); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StockReturnWasteDTO create(@RequestBody(required = false) StockReturnWasteDTO dto) { return service.create(dto); }

    @PutMapping("/{id}")
    public StockReturnWasteDTO update(@PathVariable Long id, @RequestBody(required = false) StockReturnWasteDTO dto) { return service.update(id, dto); }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) { service.delete(id); }
}
