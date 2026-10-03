package com.carle7.energytracker.repository;

import com.carle7.energytracker.model.StandingChargeByDay;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface StandingChargeByDayRepository extends JpaRepository<StandingChargeByDay, Long> {

    // Inside a vat_override window (import electricity only - see UsageRepositoryImpl's
    // VAT_OVERRIDE_JOIN, which this mirrors) the charge is value_exc_vat plus the override's VAT
    // percentage instead of Octopus's value_inc_vat.
    @Query(value = """
            SELECT CAST(z.local_time AS DATE) AS chargeDate,
                   SUM(CASE WHEN v.id IS NOT NULL THEN sc.value_exc_vat * (1 + v.vat_rate / 100)
                            ELSE sc.value_inc_vat END) / 100 AS amount
            FROM meter_point mp
                     JOIN agreement a ON mp.id = a.meter_point_id
                     JOIN standing_charge_by_day sc ON sc.agreement_id = a.id
                     JOIN utc_to_local z ON sc.valid_from = z.utc_time
                     LEFT JOIN vat_override v ON CAST(z.local_time AS DATE) >= v.valid_from
                          AND (v.valid_to IS NULL OR CAST(z.local_time AS DATE) <= v.valid_to)
                          AND mp.meter_type = 'ELEC' AND mp.is_export = FALSE
            WHERE mp.mpan = :mpan
              AND z.local_time >= :fromDate
              AND z.local_time < :toDate
              AND sc.valid_from >= a.valid_from
              AND (sc.valid_from < a.valid_to or a.valid_to is null)
              AND sc.payment_method IN (:paymentMethods)
            GROUP BY CAST(z.local_time AS DATE)
            ORDER BY CAST(z.local_time AS DATE)
            """, nativeQuery = true)
    List<StandingChargeByDayAggregateProjection> findByMpanAndDateRange(@Param("mpan") String mpan,
                                                                         @Param("fromDate") LocalDate fromDate,
                                                                         @Param("toDate") LocalDate toDate,
                                                                         @Param("paymentMethods") List<String> paymentMethods);

    @Query(value = """
            SELECT DISTINCT sc.valid_from AS validFrom, sc.valid_to AS validTo
            FROM meter_point mp
                     JOIN agreement a ON mp.id = a.meter_point_id
                     JOIN standing_charge_by_day sc ON sc.agreement_id = a.id
            WHERE mp.mpan = :mpan
            ORDER BY sc.valid_from
            """, nativeQuery = true)
    List<IntervalProjection> findDistinctIntervalsByMpan(@Param("mpan") String mpan);
}
