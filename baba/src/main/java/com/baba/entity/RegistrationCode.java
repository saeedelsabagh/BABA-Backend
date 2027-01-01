package com.baba.entity;
import jakarta.persistence.*;
import java.time.Instant;
@Entity @Table(name="registration_codes", indexes=@Index(name="idx_registration_codes_created", columnList="created_at"))
public class RegistrationCode {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(nullable=false,unique=true,length=64) private String codeHash;
 @Column(nullable=false,columnDefinition="TEXT") private String label;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="created_by") private User createdBy;
 @Column(nullable=false,updatable=false) private Instant createdAt=Instant.now();
 private Instant revokedAt;
 @Column(nullable=false) private long useCount=0;
 protected RegistrationCode(){}
 public RegistrationCode(String hash,String label,User creator){this.codeHash=hash;this.label=label;this.createdBy=creator;}
 public Long getId(){return id;} public String getLabel(){return label;} public Instant getCreatedAt(){return createdAt;}
 public Instant getRevokedAt(){return revokedAt;} public long getUseCount(){return useCount;}
 public boolean isActive(){return revokedAt==null && useCount==0;} public void revoke(){if(revokedAt==null)revokedAt=Instant.now();}
 public void recordUse(){useCount++;}
}
