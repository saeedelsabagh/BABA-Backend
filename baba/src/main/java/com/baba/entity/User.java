package com.baba.entity;
import com.baba.enums.Role;
import jakarta.persistence.*;
import java.time.Instant;
@Entity @Table(name="app_users")
public class User {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(nullable=false,columnDefinition="TEXT") private String name;
 @Column(nullable=false,unique=true,length=254) private String email;
 @Column(nullable=false) private String passwordHash;
 @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private Role role;
 @Column(nullable=false) private boolean enabled=true;
 @Column(nullable=false) private long tokenVersion=0;
 @Column(nullable=false,updatable=false) private Instant createdAt=Instant.now();
 protected User() {}
 public User(String name,String email,String passwordHash,Role role){this.name=name;this.email=email;this.passwordHash=passwordHash;this.role=role;}
 public Long getId(){return id;} public String getName(){return name;} public String getEmail(){return email;}
 public String getPasswordHash(){return passwordHash;} public Role getRole(){return role;}
 public void updateCredentials(String email,String hash){this.email=email;if(hash!=null)this.passwordHash=hash;this.tokenVersion++;}
 public boolean isEnabled(){return enabled;} public long getTokenVersion(){return tokenVersion;}
}
