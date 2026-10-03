package com.carle7.energytracker.service;

import com.carle7.energytracker.dto.DataIntegrityReport;
import com.carle7.energytracker.dto.IntegrityCheckResult;
import com.carle7.energytracker.dto.MpanIntegrityReport;
import com.carle7.energytracker.model.MeterPoint;
import com.carle7.energytracker.model.Usage;
import com.carle7.energytracker.repository.AgreementRepository;
import com.carle7.energytracker.repository.IntervalProjection;
import com.carle7.energytracker.repository.MeterPointRepository;
import com.carle7.energytracker.repository.StandingChargeByDayRepository;
import com.carle7.energytracker.repository.UnitRateByHalfHourRepository;
import com.carle7.energytracker.repository.UsageRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DataIntegrityServiceTest {

    @Mock
    private MeterPointRepository meterPointRepository;

    @Mock
    private AgreementRepository agreementRepository;

    @Mock
    private StandingChargeByDayRepository standingChargeByDayRepository;

    @Mock
    private UnitRateByHalfHourRepository unitRateByHalfHourRepository;

    @Mock
    private UsageRepository usageRepository;

    @Mock
    private GrowattService growattService;

    @InjectMocks
    private DataIntegrityService dataIntegrityService;

    private record TestInterval(LocalDateTime validFrom, LocalDateTime validTo) implements IntervalProjection {
        @Override
        public LocalDateTime getValidFrom() {
            return validFrom;
        }

        @Override
        public LocalDateTime getValidTo() {
            return validTo;
        }
    }

    private MeterPoint gasMeterPoint(String mpan) {
        MeterPoint meterPoint = new MeterPoint(mpan, false, "GAS");
        meterPoint.setId(1L);
        return meterPoint;
    }

    private MeterPoint importMeterPoint(String mpan) {
        MeterPoint meterPoint = new MeterPoint(mpan, false, "ELEC");
        meterPoint.setId(2L);
        return meterPoint;
    }

    private MeterPoint exportMeterPoint(String mpan) {
        MeterPoint meterPoint = new MeterPoint(mpan, true, "ELEC");
        meterPoint.setId(3L);
        return meterPoint;
    }

    // UK clocks go back at 2am BST -> 1am GMT on the last Sunday of October. The half-hour
    // reading spanning that instant is genuinely stored with validTo (01:00) reading earlier
    // than validFrom (01:30) - correct per how the transition instant resolves, not corrupt
    // data - and the repeated 01:00-01:59 hour produces two real readings sharing identical
    // (validFrom, validTo) labels. Both should be recognised as present data, not gaps.
    @Test
    void usageCheckIgnoresDstFallBackArtifactsAsGaps() {
        String mpan = "1234567890123";
        when(meterPointRepository.findAll()).thenReturn(List.of(gasMeterPoint(mpan)));
        when(agreementRepository.findByMeterPointIdOrderByValidFrom(anyLong())).thenReturn(List.of());
        when(standingChargeByDayRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());
        when(unitRateByHalfHourRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());

        LocalDateTime d = LocalDateTime.of(2025, 10, 26, 0, 0);
        // Extends the real data all the way to "now" (the same cutoff checkDataIntegrity itself
        // computes - see nowFloorToHalfHour) so the new trailing-gap behaviour (see
        // usageCheckAddsATrailingGapFromLatestDataToNow below, which covers that behaviour
        // directly) has nothing to add here - this test stays focused on the DST artifact itself.
        LocalDateTime nowFloor = DataIntegrityService.nowFloorToHalfHour();
        when(usageRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of(
                new TestInterval(d.withHour(0).withMinute(30), d.withHour(1).withMinute(0)),
                new TestInterval(d.withHour(1).withMinute(0), d.withHour(1).withMinute(30)),  // BST occurrence
                new TestInterval(d.withHour(1).withMinute(0), d.withHour(1).withMinute(30)),  // GMT occurrence (duplicate)
                new TestInterval(d.withHour(1).withMinute(30), d.withHour(1).withMinute(0)),  // straddles the clock change
                new TestInterval(d.withHour(1).withMinute(30), d.withHour(2).withMinute(0)),  // GMT occurrence
                new TestInterval(d.withHour(2).withMinute(0), d.withHour(2).withMinute(30)),
                new TestInterval(d.withHour(2).withMinute(30), nowFloor)
        ));

        DataIntegrityReport report = dataIntegrityService.checkDataIntegrity();

        IntegrityCheckResult usage = report.getMpans().get(0).getUsage();
        assertThat(usage.getGaps()).isEmpty();
        assertThat(usage.getEarliest()).isEqualTo(d.withHour(0).withMinute(30));
        assertThat(usage.getLatest()).isEqualTo(nowFloor);
        // No real gap found, so nothing should have been backfilled.
        verify(usageRepository, never()).saveAll(any());
    }

    // The span from the latest real usage reading through now is the central case this feature
    // exists for (Octopus lags a day or more behind Growatt) - checkContiguity's own pairwise
    // scan has no "next" interval to compare the last one against, so without this it would never
    // be detected as a gap at all, by either this report or fillMissingUsage.
    @Test
    void usageCheckAddsATrailingGapFromLatestDataToNow() {
        String mpan = "1234567890123";
        when(meterPointRepository.findAll()).thenReturn(List.of(gasMeterPoint(mpan)));
        when(agreementRepository.findByMeterPointIdOrderByValidFrom(anyLong())).thenReturn(List.of());
        when(standingChargeByDayRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());
        when(unitRateByHalfHourRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());

        // A full day behind "now" - comfortably longer than Octopus's real-world lag, so this can
        // never coincide with nowFloorToHalfHour() by chance.
        LocalDateTime latestRealReading = DataIntegrityService.nowFloorToHalfHour().minusDays(1);
        when(usageRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of(
                new TestInterval(latestRealReading.minusMinutes(30), latestRealReading)
        ));

        DataIntegrityReport report = dataIntegrityService.checkDataIntegrity();

        IntegrityCheckResult usage = report.getMpans().get(0).getUsage();
        assertThat(usage.getGaps()).hasSize(1);
        assertThat(usage.getGaps().get(0).getFrom()).isEqualTo(latestRealReading);
        // Re-read after the call, same reasoning as GrowattServiceTodayTest's before/after
        // window - a half-hour rollover between the two calls is vanishingly unlikely but not
        // worth letting flake the test.
        assertThat(usage.getGaps().get(0).getTo()).isBetween(latestRealReading, DataIntegrityService.nowFloorToHalfHour());
    }

    @Test
    void usageCheckStillReportsARealGap() {
        String mpan = "1234567890123";
        when(meterPointRepository.findAll()).thenReturn(List.of(gasMeterPoint(mpan)));
        when(agreementRepository.findByMeterPointIdOrderByValidFrom(anyLong())).thenReturn(List.of());
        when(standingChargeByDayRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());
        when(unitRateByHalfHourRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());

        LocalDateTime beforeGap = LocalDateTime.of(2025, 1, 6, 0, 0);
        LocalDateTime afterGap = LocalDateTime.of(2025, 2, 7, 14, 0);
        // Extends real data to "now" so the trailing-gap behaviour (covered separately by
        // usageCheckAddsATrailingGapFromLatestDataToNow) doesn't add a second gap here.
        LocalDateTime nowFloor = DataIntegrityService.nowFloorToHalfHour();
        when(usageRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of(
                new TestInterval(beforeGap.minusMinutes(30), beforeGap),
                new TestInterval(afterGap, afterGap.plusMinutes(30)),
                new TestInterval(afterGap.plusMinutes(30), nowFloor)
        ));

        DataIntegrityReport report = dataIntegrityService.checkDataIntegrity();

        IntegrityCheckResult usage = report.getMpans().get(0).getUsage();
        assertThat(usage.getGaps()).hasSize(1);
        assertThat(usage.getGaps().get(0).getFrom()).isEqualTo(beforeGap);
        assertThat(usage.getGaps().get(0).getTo()).isEqualTo(afterGap);
    }

    // Every check run should start clean, so a gap that's since been backfilled with real data
    // doesn't keep getting re-filled with a now-stale placeholder.
    @Test
    void checkClearsPreviousPlaceholdersBeforeScanning() {
        when(meterPointRepository.findAll()).thenReturn(List.of());

        dataIntegrityService.checkDataIntegrity();

        verify(usageRepository).deleteByMissingTrue();
    }

    @Test
    void usageGapIsBackfilledWithZeroConsumptionPlaceholders() {
        String mpan = "1234567890123";
        when(meterPointRepository.findAll()).thenReturn(List.of(gasMeterPoint(mpan)));
        when(agreementRepository.findByMeterPointIdOrderByValidFrom(anyLong())).thenReturn(List.of());
        when(standingChargeByDayRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());
        when(unitRateByHalfHourRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());

        LocalDateTime beforeGap = LocalDateTime.of(2025, 6, 1, 1, 0);
        LocalDateTime afterGap = beforeGap.plusHours(1);
        // Extends real data to "now" so the trailing-gap behaviour doesn't add extra placeholders
        // here - see usageCheckAddsATrailingGapFromLatestDataToNow for that behaviour on its own.
        LocalDateTime nowFloor = DataIntegrityService.nowFloorToHalfHour();
        when(usageRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of(
                new TestInterval(beforeGap.minusMinutes(30), beforeGap),
                new TestInterval(afterGap, afterGap.plusMinutes(30)),
                new TestInterval(afterGap.plusMinutes(30), nowFloor)
        ));

        dataIntegrityService.checkDataIntegrity();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Usage>> captor = ArgumentCaptor.forClass(List.class);
        verify(usageRepository).saveAll(captor.capture());
        List<Usage> placeholders = captor.getValue();

        assertThat(placeholders).hasSize(2);
        assertThat(placeholders).allSatisfy(usage -> {
            assertThat(usage.getMpan()).isEqualTo(mpan);
            assertThat(usage.getConsumption()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(usage.isMissing()).isTrue();
            // Gas has no Growatt equivalent - never estimated, even though growattService is
            // mocked in this test class (it's simply never called for a gas meter point).
            assertThat(usage.isEstimated()).isFalse();
        });
        assertThat(placeholders.get(0).getIntervalFrom()).isEqualTo(beforeGap);
        assertThat(placeholders.get(0).getIntervalTo()).isEqualTo(beforeGap.plusMinutes(30));
        assertThat(placeholders.get(1).getIntervalFrom()).isEqualTo(beforeGap.plusMinutes(30));
        assertThat(placeholders.get(1).getIntervalTo()).isEqualTo(afterGap);
        verify(growattService, never()).getGridEstimateByHalfHour(any());
    }

    // Growatt estimation only ever applies to the trailing gap (latest real reading -> now) -
    // never to an ordinary mid-stream gap, which can be arbitrarily old and has nothing to do
    // with Octopus's current lag (see fillMissingUsage). So this gives the mocked meter exactly
    // one real reading, ending one half-hour short of "now", with nothing after it - the gap
    // that produces is the trailing one, not a mid-stream one.
    @Test
    void electricityImportGapIsBackfilledWithGrowattEstimateWhenAvailable() {
        String mpan = "2000016292581";
        when(meterPointRepository.findAll()).thenReturn(List.of(importMeterPoint(mpan)));
        when(agreementRepository.findByMeterPointIdOrderByValidFrom(anyLong())).thenReturn(List.of());
        when(standingChargeByDayRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());
        when(unitRateByHalfHourRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());

        LocalDateTime nowFloor = DataIntegrityService.nowFloorToHalfHour();
        LocalDateTime gapSlot = nowFloor.minusMinutes(30);
        when(usageRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of(
                new TestInterval(gapSlot.minusMinutes(30), gapSlot)
        ));

        GrowattService.GridEstimate estimate = new GrowattService.GridEstimate(BigDecimal.valueOf(1.2345), BigDecimal.valueOf(0.1));
        when(growattService.getGridEstimateByHalfHour(gapSlot.toLocalDate()))
                .thenReturn(Map.of(gapSlot.toLocalTime(), estimate));

        dataIntegrityService.checkDataIntegrity();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Usage>> captor = ArgumentCaptor.forClass(List.class);
        verify(usageRepository).saveAll(captor.capture());
        Usage placeholder = captor.getValue().get(0);

        assertThat(placeholder.getIntervalFrom()).isEqualTo(gapSlot);
        assertThat(placeholder.isMissing()).isTrue();
        assertThat(placeholder.isEstimated()).isTrue();
        // Import meter -> importKwh, rounded to the column's 4dp scale.
        assertThat(placeholder.getConsumption()).isEqualByComparingTo("1.2345");
    }

    @Test
    void electricityExportGapUsesExportKwhAndFallsBackToZeroWhenGrowattHasNoEstimate() {
        String mpan = "2000060589738";
        when(meterPointRepository.findAll()).thenReturn(List.of(exportMeterPoint(mpan)));
        when(agreementRepository.findByMeterPointIdOrderByValidFrom(anyLong())).thenReturn(List.of());
        when(standingChargeByDayRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());
        when(unitRateByHalfHourRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of());

        // One real reading, two half-hours short of "now" - the resulting trailing gap spans two
        // slots; only the first has a Growatt estimate available (the second simulates Growatt
        // simply having no reading for that slot, e.g. before the plant's install date or a
        // failed call) - both lookups hit the same cached map, matching how fillMissingUsage
        // caches one call per date.
        LocalDateTime nowFloor = DataIntegrityService.nowFloorToHalfHour();
        LocalDateTime firstSlot = nowFloor.minusMinutes(60);
        LocalDateTime secondSlot = nowFloor.minusMinutes(30);
        when(usageRepository.findDistinctIntervalsByMpan(mpan)).thenReturn(List.of(
                new TestInterval(firstSlot.minusMinutes(30), firstSlot)
        ));

        GrowattService.GridEstimate estimate = new GrowattService.GridEstimate(BigDecimal.valueOf(0.2), BigDecimal.valueOf(0.567));
        when(growattService.getGridEstimateByHalfHour(firstSlot.toLocalDate()))
                .thenReturn(Map.of(firstSlot.toLocalTime(), estimate));

        dataIntegrityService.checkDataIntegrity();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Usage>> captor = ArgumentCaptor.forClass(List.class);
        verify(usageRepository).saveAll(captor.capture());
        List<Usage> placeholders = captor.getValue();

        Usage withEstimate = placeholders.get(0);
        assertThat(withEstimate.getIntervalFrom()).isEqualTo(firstSlot);
        assertThat(withEstimate.isMissing()).isTrue();
        assertThat(withEstimate.isEstimated()).isTrue();
        // Export meter -> exportKwh, not importKwh.
        assertThat(withEstimate.getConsumption()).isEqualByComparingTo("0.5670");

        Usage withoutEstimate = placeholders.get(1);
        assertThat(withoutEstimate.getIntervalFrom()).isEqualTo(secondSlot);
        assertThat(withoutEstimate.isMissing()).isTrue();
        assertThat(withoutEstimate.isEstimated()).isFalse();
        assertThat(withoutEstimate.getConsumption()).isEqualByComparingTo(BigDecimal.ZERO);

        // One mix_data call for the date, shared across both gap slots - not one per slot.
        verify(growattService, times(1)).getGridEstimateByHalfHour(firstSlot.toLocalDate());
    }
}
