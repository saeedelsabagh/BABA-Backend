package com.baba.controller;
import com.baba.Service.RegistrationCodeService;
import com.baba.dto.AuthDTO.CodeRequest;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.List;
@RestController @RequestMapping("/api/admin/registration-codes") @PreAuthorize("hasRole('ADMIN')")
public class RegistrationCodeController {
 private final RegistrationCodeService codes;
 public RegistrationCodeController(RegistrationCodeService codes){this.codes=codes;}
 @PostMapping public ResponseEntity<RegistrationCodeService.CreatedCode> create(@RequestBody(required = false) CodeRequest req,Principal p){return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(codes.create(req==null?null:req.label(),p.getName()));}
 @GetMapping("/page") public com.baba.dto.PagedResponse<RegistrationCodeService.CodeView> page(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@RequestParam(required=false) String keyword){return codes.page(keyword,page,size);}
 @GetMapping public List<RegistrationCodeService.CodeView> list(){return codes.list();}
 @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void revoke(@PathVariable Long id){codes.revoke(id);}
}
