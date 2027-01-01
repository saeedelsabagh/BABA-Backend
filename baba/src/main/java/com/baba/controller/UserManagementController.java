package com.baba.controller;
import com.baba.Service.UserManagementService;
import com.baba.dto.AuthDTO.UserView;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.List;
@RestController @RequestMapping("/api/admin/users") @PreAuthorize("hasRole('ADMIN')")
public class UserManagementController {
 private final UserManagementService service;
 public UserManagementController(UserManagementService service){this.service=service;}
 @PutMapping("/{id}/credentials") public org.springframework.http.ResponseEntity<UserView> updateCredentials(@PathVariable Long id,@jakarta.validation.Valid @RequestBody com.baba.dto.AuthDTO.UpdateCredentialsRequest request,Principal actor){
  return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(service.updateCredentials(id,request,actor.getName()));
 }
 @GetMapping("/page") public com.baba.dto.PagedResponse<UserView> page(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@RequestParam(required=false) String keyword){return service.page(keyword,page,size);}
 @GetMapping public List<UserView> list(){return service.list();}
 @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@PathVariable Long id,Principal actor){service.delete(id,actor.getName());}
}
