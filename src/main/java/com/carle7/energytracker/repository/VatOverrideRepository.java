package com.carle7.energytracker.repository;

import com.carle7.energytracker.model.VatOverride;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface VatOverrideRepository extends JpaRepository<VatOverride, Long> {
    List<VatOverride> findAllByOrderByValidFromAsc();
}
