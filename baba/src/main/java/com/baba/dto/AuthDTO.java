package com.baba.dto;
import jakarta.validation.constraints.*;
import com.baba.entity.User;
public final class AuthDTO {
 private AuthDTO(){}
 public record RegisterRequest(@NotBlank @Size(max=100) String name,@NotBlank @Email @Size(max=254) String email,
  @NotBlank @Pattern(regexp=com.baba.security.PasswordPolicy.PATTERN,message=com.baba.security.PasswordPolicy.MESSAGE) String password,@NotBlank @Size(max=128) String code){}
 public record LoginRequest(@NotBlank @Email @Size(max=254) String email,@NotBlank @Size(max=64) String password){}
 public record UpdateCredentialsRequest(@NotBlank @Email @Size(max=254) String email,
  @Size(max=64) String newPassword,@NotBlank @Size(max=64) String currentPassword){}
 public record CodeRequest(@NotBlank @Size(max=100) String label){}
 public record UserView(Long id,String name,String email,String role){
  public static UserView from(User u){return new UserView(u.getId(),u.getName(),u.getEmail(),u.getRole().name());}
 }
 public record AuthResponse(String token,String tokenType,long expiresIn,UserView user){}
}
