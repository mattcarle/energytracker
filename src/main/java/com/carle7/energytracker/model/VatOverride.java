package com.carle7.energytracker.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "VAT_OVERRIDE")
public class VatOverride {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Local dates; validTo is inclusive and null means open-ended.
    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    @Column(name = "valid_to")
    private LocalDate validTo;

    // A percentage (e.g. 5 for 5%), not a fraction.
    @Column(name = "vat_rate", nullable = false)
    private BigDecimal vatRate;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public VatOverride() {
        this.createdAt = LocalDateTime.now();
    }

    public VatOverride(LocalDate validFrom, LocalDate validTo, BigDecimal vatRate) {
        this.validFrom = validFrom;
        this.validTo = validTo;
        this.vatRate = vatRate;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public LocalDate getValidFrom() { return validFrom; }
    public void setValidFrom(LocalDate validFrom) { this.validFrom = validFrom; }

    public LocalDate getValidTo() { return validTo; }
    public void setValidTo(LocalDate validTo) { this.validTo = validTo; }

    public BigDecimal getVatRate() { return vatRate; }
    public void setVatRate(BigDecimal vatRate) { this.vatRate = vatRate; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
