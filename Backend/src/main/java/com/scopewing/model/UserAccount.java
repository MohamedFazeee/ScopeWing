package com.scopewing.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.math.BigDecimal;

@Entity
@Table(name = "users")
public class UserAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(nullable = false, unique = true, length = 254)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "phone_number", length = 32)
    private String phoneNumber;

    @Column(length = 100)
    private String city;

    @Column(length = 100)
    private String state;

    @Column(length = 500)
    private String address;

    @Column(length = 100)
    private String occupation;

    @Column(name = "preferred_max_price", precision = 14, scale = 2)
    private BigDecimal preferredMaxPrice;

    @Column(name = "preferred_min_market_cap_cr", precision = 16, scale = 2)
    private BigDecimal preferredMinMarketCapCr;

    @Column(name = "preferred_max_pe_ratio", precision = 10, scale = 2)
    private BigDecimal preferredMaxPeRatio;

    @Column(name = "preferred_min_daily_volume")
    private Long preferredMinDailyVolume;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected UserAccount() {}

    public UserAccount(String fullName, String email, String passwordHash) {
        this.fullName = fullName;
        this.email = email;
        this.passwordHash = passwordHash;
    }

    public Long getId() { return id; }
    public String getFullName() { return fullName; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getPhoneNumber() { return phoneNumber; }
    public String getCity() { return city; }
    public String getState() { return state; }
    public String getAddress() { return address; }
    public String getOccupation() { return occupation; }
    public BigDecimal getPreferredMaxPrice() { return preferredMaxPrice; }
    public BigDecimal getPreferredMinMarketCapCr() { return preferredMinMarketCapCr; }
    public BigDecimal getPreferredMaxPeRatio() { return preferredMaxPeRatio; }
    public Long getPreferredMinDailyVolume() { return preferredMinDailyVolume; }
    public Instant getCreatedAt() { return createdAt; }

    public void updatePersonalDetails(
            String fullName, String phoneNumber, String city, String state, String address, String occupation
    ) {
        this.fullName = fullName;
        this.phoneNumber = phoneNumber;
        this.city = city;
        this.state = state;
        this.address = address;
        this.occupation = occupation;
    }

    public void updateInvestmentPreferences(
            BigDecimal preferredMaxPrice,
            BigDecimal preferredMinMarketCapCr,
            BigDecimal preferredMaxPeRatio,
            Long preferredMinDailyVolume
    ) {
        this.preferredMaxPrice = preferredMaxPrice;
        this.preferredMinMarketCapCr = preferredMinMarketCapCr;
        this.preferredMaxPeRatio = preferredMaxPeRatio;
        this.preferredMinDailyVolume = preferredMinDailyVolume;
    }
}
