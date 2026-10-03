package com.carle7.energytracker.service;

import com.carle7.energytracker.config.GrowattConfig;
import com.carle7.energytracker.model.GrowattCredentials;
import com.carle7.energytracker.repository.SolarGenerationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// GrowattService.getGridEstimateByHalfHour's job: turn a day's mix_data points (instantaneous
// power, and cumulative-since-midnight etoUserToday/etoGridToday) into one grid import/export
// kWh figure per half-hour, for DataIntegrityService.fillMissingUsage to back a lagging Octopus
// placeholder with. Validated by hand against the live account while building this feature's
// precursor (a one-off CSV export of a day's grid import/export) - this pins the same logic down.
@ExtendWith(MockitoExtension.class)
class GrowattServiceGridEstimateTest {

    @Mock
    private GrowattConfig growattConfig;

    @Mock
    private GrowattApiService growattApiService;

    @Mock
    private GrowattCredentialsService growattCredentialsService;

    @Mock
    private SolarGenerationRepository solarGenerationRepository;

    @InjectMocks
    private GrowattService growattService;

    private GrowattCredentials credentialsWithDevice(LocalDate installDate) {
        GrowattCredentials credentials = new GrowattCredentials("token");
        credentials.setDeviceSn("ABC123");
        credentials.setInstallDate(installDate);
        return credentials;
    }

    private GrowattApiService.MixDataPointDto point(String time, double etoUserToday, double etoGridToday) {
        GrowattApiService.MixDataPointDto dto = new GrowattApiService.MixDataPointDto();
        dto.time = time;
        dto.etoUserToday = etoUserToday;
        dto.etoGridToday = etoGridToday;
        return dto;
    }

    @Test
    void returnsEmptyWhenGrowattNotConfigured() {
        when(growattCredentialsService.hasCredentials()).thenReturn(false);

        Map<LocalTime, GrowattService.GridEstimate> result = growattService.getGridEstimateByHalfHour(LocalDate.of(2026, 9, 26));

        assertThat(result).isEmpty();
        verify(growattApiService, never()).fetchMixData(any(), any());
    }

    @Test
    void returnsEmptyWhenDatePredatesInstallDate() {
        when(growattCredentialsService.hasCredentials()).thenReturn(true);
        when(growattCredentialsService.getCredentials()).thenReturn(credentialsWithDevice(LocalDate.of(2026, 1, 1)));

        Map<LocalTime, GrowattService.GridEstimate> result = growattService.getGridEstimateByHalfHour(LocalDate.of(2025, 12, 31));

        assertThat(result).isEmpty();
        verify(growattApiService, never()).fetchMixData(any(), any());
    }

    @Test
    void bucketsHalfHourDeltasFromCumulativeFieldsAndClampsNegativeDeltasToZero() {
        LocalDate date = LocalDate.of(2026, 9, 26);
        when(growattCredentialsService.hasCredentials()).thenReturn(true);
        when(growattCredentialsService.getCredentials()).thenReturn(credentialsWithDevice(null));

        // Two readings in the 00:00 slot (first of the day - its own cumulative value, not a
        // delta), two more in the 00:30 slot - the second of which shows the cumulative counter
        // dropping (simulating a device restart mid-day), which must clamp to a zero delta rather
        // than go negative.
        List<GrowattApiService.MixDataPointDto> points = List.of(
                point("2026-09-26 00:05:00", 1.0, 0.5),
                point("2026-09-26 00:10:00", 1.5, 0.5),
                point("2026-09-26 00:35:00", 2.5, 0.5),
                point("2026-09-26 00:40:00", 2.0, 0.5) // counter reset - delta would be negative
        );
        when(growattApiService.fetchMixData(eq("ABC123"), eq(date)))
                .thenReturn(new GrowattApiService.MixDataResult(points, null));

        Map<LocalTime, GrowattService.GridEstimate> result = growattService.getGridEstimateByHalfHour(date);

        // 00:00 slot: first point contributes its own value (1.0), second contributes a delta of
        // 0.5 (1.5 - 1.0) -> 1.5 total import; export never moves, so 0 throughout.
        assertThat(result.get(LocalTime.of(0, 0)).importKwh()).isEqualByComparingTo("1.5");
        assertThat(result.get(LocalTime.of(0, 0)).exportKwh()).isEqualByComparingTo("0.5");

        // 00:30 slot: first point's delta is 1.0 (2.5 - 1.5), second point's raw delta would be
        // -0.5 (2.0 - 2.5) and must clamp to 0, not go negative or cancel out the first delta.
        assertThat(result.get(LocalTime.of(0, 30)).importKwh()).isEqualByComparingTo("1.0");
        assertThat(result.get(LocalTime.of(0, 30)).exportKwh()).isEqualByComparingTo("0");
    }

    @Test
    void returnsEmptyWhenMixDataHasNoPoints() {
        LocalDate date = LocalDate.of(2026, 9, 26);
        when(growattCredentialsService.hasCredentials()).thenReturn(true);
        when(growattCredentialsService.getCredentials()).thenReturn(credentialsWithDevice(null));
        when(growattApiService.fetchMixData(eq("ABC123"), eq(date)))
                .thenReturn(new GrowattApiService.MixDataResult(List.of(), null))
                .thenReturn(new GrowattApiService.MixDataResult(List.of(), null));

        Map<LocalTime, GrowattService.GridEstimate> result = growattService.getGridEstimateByHalfHour(date);

        assertThat(result).isEmpty();
    }
}
