
package com.baba.entity;

import com.baba.enums.CustomerCategory;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;

@org.hibernate.annotations.FilterDef(name="customerPrivacy", parameters=@org.hibernate.annotations.ParamDef(name="canSeePrivate",type=Boolean.class,resolver=com.baba.security.CustomerPrivacyAccess.class),autoEnabled=true,applyToLoadByKey=true)
@org.hibernate.annotations.Filter(name="customerPrivacy", condition="(:canSeePrivate = true or ({alias}.admin_only = false))", deduceAliasInjectionPoints=false)
@Entity
@Table(name = "customers")
public class Customer {
    @Column(name="admin_only",nullable=false,columnDefinition="boolean not null default false")
    private boolean adminOnly=false;
    public boolean isAdminOnly(){return adminOnly;}
    public void setAdminOnly(boolean value){this.adminOnly=value;}

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Column(nullable = false)
    private String name;

    private String phone;
    private String address;

    @Column(length = 100)
    private String bankName;

    @Column(length = 100)
    private String bankAccountNumber;

    @Column(length = 30)
    private String vodafoneCashNumber;

    @Column(length = 30)
    private String orangeCashNumber;

    @Column(length = 30)
    private String etisalatCashNumber;

    @Column(length = 30)
    private String wePayNumber;

    @Column(length = 100)
    private String instaPayAddress;

    @Column(length = 100)
    private String otherWalletName;

    @Column(length = 30)
    private String otherWalletNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CustomerCategory category;

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean hasFixedPrices = true;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO;

    @Column(nullable = false)
    private boolean isVisible = true;

    public Customer() {
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getPhone() {
        return phone;
    }

    public String getAddress() {
        return address;
    }

    public String getBankName() { return bankName; }
    public String getBankAccountNumber() { return bankAccountNumber; }
    public String getVodafoneCashNumber() { return vodafoneCashNumber; }
    public String getOrangeCashNumber() { return orangeCashNumber; }
    public String getEtisalatCashNumber() { return etisalatCashNumber; }
    public String getWePayNumber() { return wePayNumber; }
    public String getInstaPayAddress() { return instaPayAddress; }
    public String getOtherWalletName() { return otherWalletName; }
    public String getOtherWalletNumber() { return otherWalletNumber; }

    public CustomerCategory getCategory() {
        return category;
    }

    public boolean hasFixedPrices() { return hasFixedPrices; }

    public BigDecimal getBalance() {
        return balance;
    }

    public boolean isVisible() {
        return isVisible;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public void setBankName(String bankName) { this.bankName = bankName; }
    public void setBankAccountNumber(String bankAccountNumber) { this.bankAccountNumber = bankAccountNumber; }
    public void setVodafoneCashNumber(String value) { this.vodafoneCashNumber = value; }
    public void setOrangeCashNumber(String value) { this.orangeCashNumber = value; }
    public void setEtisalatCashNumber(String value) { this.etisalatCashNumber = value; }
    public void setWePayNumber(String value) { this.wePayNumber = value; }
    public void setInstaPayAddress(String instaPayAddress) { this.instaPayAddress = instaPayAddress; }
    public void setOtherWalletName(String otherWalletName) { this.otherWalletName = otherWalletName; }
    public void setOtherWalletNumber(String otherWalletNumber) { this.otherWalletNumber = otherWalletNumber; }

    public void setCategory(CustomerCategory category) {
        this.category = category;
    }

    public void setHasFixedPrices(boolean hasFixedPrices) { this.hasFixedPrices = hasFixedPrices; }

    public void setBalance(BigDecimal balance) {
        this.balance = balance;
    }

    public void setVisible(boolean visible) {
        isVisible = visible;
    }
}

