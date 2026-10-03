package com.carle7.energytracker.controller;

import com.carle7.energytracker.dto.ErrorResponse;
import com.carle7.energytracker.model.VatOverride;
import com.carle7.energytracker.repository.VatOverrideRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/vat-overrides")
public class VatOverrideController {

    private static final BigDecimal MAX_VAT_RATE = new BigDecimal("100");

    private final VatOverrideRepository vatOverrideRepository;

    public VatOverrideController(VatOverrideRepository vatOverrideRepository) {
        this.vatOverrideRepository = vatOverrideRepository;
    }

    @GetMapping
    public List<VatOverride> getAll() {
        return vatOverrideRepository.findAllByOrderByValidFromAsc();
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody VatOverride vatOverride) {
        if (vatOverride.getId() != null) {
            return ResponseEntity.badRequest().body(new ErrorResponse("New VAT override must not specify an id"));
        }
        if (vatOverride.getValidFrom() == null || vatOverride.getVatRate() == null) {
            return ResponseEntity.badRequest().body(new ErrorResponse("Start date and VAT rate are required"));
        }
        if (vatOverride.getValidTo() != null && vatOverride.getValidTo().isBefore(vatOverride.getValidFrom())) {
            return ResponseEntity.badRequest().body(new ErrorResponse("End date cannot be before start date"));
        }
        if (vatOverride.getVatRate().signum() < 0 || vatOverride.getVatRate().compareTo(MAX_VAT_RATE) > 0) {
            return ResponseEntity.badRequest().body(new ErrorResponse("VAT rate must be between 0 and 100"));
        }
        // Costs are rate-joined against VAT_OVERRIDE with a plain LEFT JOIN (see
        // UsageRepositoryImpl), so two overlapping rows would silently double-count consumption
        // for the overlap - rejected here so a given day never matches more than one row.
        // Both ends are inclusive and a null end is open-ended.
        boolean overlaps = vatOverrideRepository.findAll().stream()
                .anyMatch(existing ->
                        (vatOverride.getValidTo() == null || !vatOverride.getValidTo().isBefore(existing.getValidFrom()))
                                && (existing.getValidTo() == null || !existing.getValidTo().isBefore(vatOverride.getValidFrom())));
        if (overlaps) {
            return ResponseEntity.badRequest().body(new ErrorResponse("This period overlaps an existing VAT override"));
        }
        VatOverride saved = vatOverrideRepository.save(vatOverride);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        if (!vatOverrideRepository.existsById(id)) {
            return ResponseEntity.notFound().build();
        }
        vatOverrideRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }
}
