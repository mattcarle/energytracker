package com.carle7.energytracker.repository;

import com.carle7.energytracker.model.Agreement;
import com.carle7.energytracker.model.MeterPoint;
import com.carle7.energytracker.model.StandingChargeByDay;
import com.carle7.energytracker.model.UnitRateByHalfHour;
import com.carle7.energytracker.model.Usage;
import com.carle7.energytracker.model.UtcToLocal;
import com.carle7.energytracker.model.VatOverride;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Octopus reports value_inc_vat == value_exc_vat from 1 Oct 2026, so a VAT override has to switch
// the cost to value_exc_vat * (1 + rate/100) for its dates - and only for import electricity.
// Runs the real queries against H2 with an import, export and gas meter point each using 2 kWh at
// a 20p rate (exc-VAT == inc-VAT, as Octopus now reports) in the same half hour.
@SpringBootTest
@Transactional
class UsageRepositoryVatOverrideTest {

    private static final String IMPORT_MPAN = "9200000000001";
    private static final String EXPORT_MPAN = "9200000000002";
    private static final String GAS_MPAN = "9200000000003";
    private static final LocalDate DAY = LocalDate.parse("2026-01-05");
    private static final LocalDateTime SLOT = DAY.atTime(9, 0);
    private static final List<String> PAYMENT_METHODS = List.of("DIRECT_DEBIT");

    @Autowired
    private UsageRepository usageRepository;

    @Autowired
    private MeterPointRepository meterPointRepository;

    @Autowired
    private AgreementRepository agreementRepository;

    @Autowired
    private UnitRateByHalfHourRepository unitRateByHalfHourRepository;

    @Autowired
    private StandingChargeByDayRepository standingChargeByDayRepository;

    @Autowired
    private UtcToLocalRepository utcToLocalRepository;

    @Autowired
    private VatOverrideRepository vatOverrideRepository;

    @BeforeEach
    void seed() {
        // One shared time mapping: the queries join through it, so a copy per meter point would
        // double every row.
        utcToLocalRepository.save(new UtcToLocal(SLOT, SLOT, "GMT"));
        utcToLocalRepository.save(new UtcToLocal(DAY.atStartOfDay(), DAY.atStartOfDay(), "GMT"));

        seedMeterPoint(IMPORT_MPAN, false, "ELEC");
        seedMeterPoint(EXPORT_MPAN, true, "ELEC");
        seedMeterPoint(GAS_MPAN, false, "GAS");
    }

    @Test
    void withoutAnOverrideTheIncVatRateIsUsed() {
        // 2 kWh * 20p
        assertThat(dayCost(IMPORT_MPAN)).isEqualByComparingTo("0.40");
        assertThat(standingCharge(IMPORT_MPAN)).isEqualByComparingTo("0.60");
    }

    @Test
    void anOverrideRatesImportUsageAtExcVatPlusTheOverrideRate() {
        vatOverrideRepository.save(new VatOverride(DAY, null, new BigDecimal("5")));

        // 2 kWh * 20p * 1.05
        assertThat(dayCost(IMPORT_MPAN)).isEqualByComparingTo("0.42");

        vatOverrideRepository.deleteAll();
        vatOverrideRepository.save(new VatOverride(DAY, DAY, new BigDecimal("20")));

        // 2 kWh * 20p * 1.20
        assertThat(dayCost(IMPORT_MPAN)).isEqualByComparingTo("0.48");
        // 60p * 1.20
        assertThat(standingCharge(IMPORT_MPAN)).isEqualByComparingTo("0.72");
        assertThat(breakdownRate(IMPORT_MPAN)).isEqualByComparingTo("24");
    }

    @Test
    void anOverrideEndDateIsInclusiveAndAStartDateIsRespected() {
        vatOverrideRepository.save(new VatOverride(DAY.minusDays(10), DAY, new BigDecimal("20")));
        assertThat(dayCost(IMPORT_MPAN)).isEqualByComparingTo("0.48");

        vatOverrideRepository.deleteAll();
        vatOverrideRepository.save(new VatOverride(DAY.plusDays(1), null, new BigDecimal("20")));
        assertThat(dayCost(IMPORT_MPAN)).isEqualByComparingTo("0.40");

        vatOverrideRepository.deleteAll();
        vatOverrideRepository.save(new VatOverride(DAY.minusDays(10), DAY.minusDays(1), new BigDecimal("20")));
        assertThat(dayCost(IMPORT_MPAN)).isEqualByComparingTo("0.40");
    }

    @Test
    void exportAndGasAreNeverAffectedByAnOverride() {
        vatOverrideRepository.save(new VatOverride(DAY, null, new BigDecimal("20")));

        assertThat(dayCost(EXPORT_MPAN)).isEqualByComparingTo("0.40");
        assertThat(dayCost(GAS_MPAN)).isEqualByComparingTo("0.40");
        assertThat(standingCharge(GAS_MPAN)).isEqualByComparingTo("0.60");
    }

    private void seedMeterPoint(String mpan, boolean isExport, String meterType) {
        MeterPoint meterPoint = meterPointRepository.save(new MeterPoint(mpan, isExport, meterType));
        Agreement agreement = agreementRepository.save(
                new Agreement("TARIFF-" + mpan, LocalDateTime.parse("2026-01-01T00:00:00"), null, meterPoint.getId()));
        unitRateByHalfHourRepository.save(new UnitRateByHalfHour(
                agreement.getId(), BigDecimal.valueOf(20), BigDecimal.valueOf(20), SLOT, SLOT.plusMinutes(30), "DIRECT_DEBIT", "STANDARD"));
        standingChargeByDayRepository.save(new StandingChargeByDay(
                agreement.getId(), BigDecimal.valueOf(60), BigDecimal.valueOf(60), DAY.atStartOfDay(), DAY.plusDays(1).atStartOfDay(), "DIRECT_DEBIT"));
        usageRepository.save(new Usage(SLOT, SLOT.plusMinutes(30), BigDecimal.valueOf(2), mpan));
    }

    private BigDecimal dayCost(String mpan) {
        List<UsageByDayProjection> days = usageRepository.findUsageByDay(mpan, DAY, DAY.plusDays(1), PAYMENT_METHODS);
        assertThat(days).hasSize(1);
        return days.get(0).getCost();
    }

    private BigDecimal breakdownRate(String mpan) {
        List<UsageByDayGroupByRateAndRateTypeProjection> rows =
                usageRepository.findUsageByDayGroupByRateAndRateType(mpan, DAY.atStartOfDay(), DAY.plusDays(1).atStartOfDay());
        assertThat(rows).hasSize(1);
        return rows.get(0).getRate();
    }

    private BigDecimal standingCharge(String mpan) {
        List<StandingChargeByDayAggregateProjection> rows =
                standingChargeByDayRepository.findByMpanAndDateRange(mpan, DAY, DAY.plusDays(1), PAYMENT_METHODS);
        assertThat(rows).hasSize(1);
        return rows.get(0).getAmount();
    }
}
