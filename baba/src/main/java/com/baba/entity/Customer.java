
package com.baba.entity;

import com.baba.enums.CustomerCategory;
import jakarta.persistence.*;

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

    @Column(columnDefinition = "TEXT")
    private String name;

    @Column(columnDefinition = "TEXT")
    private String phone;
    @Column(columnDefinition = "TEXT")
    private String address;

    @Column(columnDefinition = "TEXT")
    private String bankName;

    @Column(columnDefinition = "TEXT")
    private String bankAccountNumber;

    @Column(columnDefinition = "TEXT")
    private String vodafoneCashNumber;

    @Column(columnDefinition = "TEXT")
    private String orangeCashNumber;

    @Column(columnDefinition = "TEXT")
    private String etisalatCashNumber;

    @Column(columnDefinition = "TEXT")
    private String wePayNumber;

    @Column(columnDefinition = "TEXT")
    private String instaPayAddress;

    @Column(columnDefinition = "TEXT")
    private String otherWalletName;

    @Column(columnDefinition = "TEXT")
    private String otherWalletNumber;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "TEXT")
    private CustomerCategory category;

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean hasFixedPrices = true;

    @Column(nullable = false, precision = 30, scale = 10)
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

