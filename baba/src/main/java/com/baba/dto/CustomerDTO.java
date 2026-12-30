package com.baba.dto;

import com.baba.enums.CustomerCategory;
import java.math.BigDecimal;

public class CustomerDTO {
    private Boolean adminOnly;
    public Boolean getAdminOnly(){return adminOnly;}
    public void setAdminOnly(Boolean value){this.adminOnly=value;}
    private Long id;

    private String name;

    private String phone;

    private String address;

    private String bankName;
    private String bankAccountNumber;
    private String vodafoneCashNumber;
    private String orangeCashNumber;
    private String etisalatCashNumber;
    private String wePayNumber;
    private String instaPayAddress;
    private String otherWalletName;
    private String otherWalletNumber;

    private CustomerCategory category;

    private Boolean hasFixedPrices;

    private BigDecimal balance;

    private Boolean visible;

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getPhone() { return phone; }
    public String getAddress() { return address; }
    public String getBankName() { return bankName; }
    public String getBankAccountNumber() { return bankAccountNumber; }
    public String getVodafoneCashNumber() { return vodafoneCashNumber; }
    public String getOrangeCashNumber() { return orangeCashNumber; }
    public String getEtisalatCashNumber() { return etisalatCashNumber; }
    public String getWePayNumber() { return wePayNumber; }
    public String getInstaPayAddress() { return instaPayAddress; }
    public String getOtherWalletName() { return otherWalletName; }
    public String getOtherWalletNumber() { return otherWalletNumber; }
    public CustomerCategory getCategory() { return category; }
    public Boolean getHasFixedPrices() { return hasFixedPrices; }
    public BigDecimal getBalance() { return balance; }
    public Boolean getVisible() { return visible; }

    public void setId(Long id) { this.id = id; }
    public void setName(String name) { this.name = name; }
    public void setPhone(String phone) { this.phone = phone; }
    public void setAddress(String address) { this.address = address; }
    public void setBankName(String bankName) { this.bankName = bankName; }
    public void setBankAccountNumber(String bankAccountNumber) { this.bankAccountNumber = bankAccountNumber; }
    public void setVodafoneCashNumber(String value) { this.vodafoneCashNumber = value; }
    public void setOrangeCashNumber(String value) { this.orangeCashNumber = value; }
    public void setEtisalatCashNumber(String value) { this.etisalatCashNumber = value; }
    public void setWePayNumber(String value) { this.wePayNumber = value; }
    public void setInstaPayAddress(String instaPayAddress) { this.instaPayAddress = instaPayAddress; }
    public void setOtherWalletName(String otherWalletName) { this.otherWalletName = otherWalletName; }
    public void setOtherWalletNumber(String otherWalletNumber) { this.otherWalletNumber = otherWalletNumber; }
    public void setCategory(CustomerCategory category) { this.category = category; }
    public void setHasFixedPrices(Boolean hasFixedPrices) { this.hasFixedPrices = hasFixedPrices; }
    public void setBalance(BigDecimal balance) { this.balance = balance; }
    public void setVisible(Boolean visible) { this.visible = visible; }
}
