package com.carle7.energytracker.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "USAGE")
public class Usage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "interval_from", nullable = false)
    private LocalDateTime intervalFrom;

    @Column(name = "interval_to", nullable = false)
    private LocalDateTime intervalTo;

    @Column(name = "consumption", nullable = false)
    private BigDecimal consumption;

    @Column(name = "mpan", nullable = false)
    private String mpan;

    // True for a placeholder row the data integrity check inserted to stand in for a half-hour
    // Octopus never reported, rather than a real reading. Recreated fresh on every check run -
    // see DataIntegrityService - so it never lingers once real data arrives. Consumption is 0 for
    // a plain placeholder, or a Growatt-derived estimate when estimated=true below.
    @Column(name = "missing", nullable = false)
    private boolean missing;

    // True when this placeholder's consumption is a Growatt-derived grid import/export estimate
    // rather than a flat zero - always paired with missing=true (an estimated row is still a
    // placeholder, not a real Octopus reading). Kept as its own flag rather than folding into
    // missing, so every existing "missing" reader (the data integrity report,
    // missingIntervalCount) keeps meaning "not a real Octopus reading" unchanged, while callers
    // that care can separately tell a zero placeholder apart from an estimated one - see
    // DataIntegrityService.fillMissingUsage.
    @Column(name = "estimated", nullable = false)
    private boolean estimated;

    public Usage() {}

    public Usage(LocalDateTime intervalFrom, LocalDateTime intervalTo, BigDecimal consumption, String mpan) {
        this(intervalFrom, intervalTo, consumption, mpan, false, false);
    }

    public Usage(LocalDateTime intervalFrom, LocalDateTime intervalTo, BigDecimal consumption, String mpan,
                 boolean missing) {
        this(intervalFrom, intervalTo, consumption, mpan, missing, false);
    }

    public Usage(LocalDateTime intervalFrom, LocalDateTime intervalTo, BigDecimal consumption, String mpan,
                 boolean missing, boolean estimated) {
        this.intervalFrom = intervalFrom;
        this.intervalTo = intervalTo;
        this.consumption = consumption;
        this.mpan = mpan;
        this.missing = missing;
        this.estimated = estimated;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public LocalDateTime getIntervalFrom() {
        return intervalFrom;
    }

    public void setIntervalFrom(LocalDateTime intervalFrom) {
        this.intervalFrom = intervalFrom;
    }

    public LocalDateTime getIntervalTo() {
        return intervalTo;
    }

    public void setIntervalTo(LocalDateTime intervalTo) {
        this.intervalTo = intervalTo;
    }

    public BigDecimal getConsumption() {
        return consumption;
    }

    public void setConsumption(BigDecimal consumption) {
        this.consumption = consumption;
    }

    public String getMpan() {
        return mpan;
    }

    public void setMpan(String mpan) {
        this.mpan = mpan;
    }

    public boolean isMissing() {
        return missing;
    }

    public void setMissing(boolean missing) {
        this.missing = missing;
    }

    public boolean isEstimated() {
        return estimated;
    }

    public void setEstimated(boolean estimated) {
        this.estimated = estimated;
    }
}
