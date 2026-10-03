package com.carle7.energytracker.service;

import com.carle7.energytracker.dto.DataIntegrityGap;
import com.carle7.energytracker.dto.DataIntegrityReport;
import com.carle7.energytracker.dto.IntegrityCheckResult;
import com.carle7.energytracker.dto.MpanIntegrityReport;
import com.carle7.energytracker.model.Agreement;
import com.carle7.energytracker.model.MeterPoint;
import com.carle7.energytracker.model.Usage;
import com.carle7.energytracker.repository.AgreementRepository;
import com.carle7.energytracker.repository.IntervalProjection;
import com.carle7.energytracker.repository.MeterPointRepository;
import com.carle7.energytracker.repository.StandingChargeByDayRepository;
import com.carle7.energytracker.repository.UnitRateByHalfHourRepository;
import com.carle7.energytracker.repository.UsageRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@Service
public class DataIntegrityService {

    // Usage intervals are stored as naive local London time (matching how Octopus itself reports
    // them - see UsageRepositoryImpl), so "now" for the trailing-gap check below has to be worked
    // out in the same zone rather than the JVM default (forced to UTC - see
    // EnergyTrackerApplication), or the cutoff would be an hour off during BST.
    private static final ZoneId LONDON_ZONE = ZoneId.of("Europe/London");

    @Autowired
    private MeterPointRepository meterPointRepository;

    @Autowired
    private AgreementRepository agreementRepository;

    @Autowired
    private StandingChargeByDayRepository standingChargeByDayRepository;

    @Autowired
    private UnitRateByHalfHourRepository unitRateByHalfHourRepository;

    @Autowired
    private UsageRepository usageRepository;

    @Autowired
    private GrowattService growattService;

    public DataIntegrityReport checkDataIntegrity() {
        List<MpanIntegrityReport> reports = new ArrayList<>();

        // Wipe last run's placeholders before scanning, so gap detection sees real readings
        // only - any gap that's since been backfilled with real data doesn't get re-filled
        // with a stale placeholder, and any gap that's still open gets a fresh one below.
        usageRepository.deleteByMissingTrue();

        LocalDateTime nowFloor = nowFloorToHalfHour();
        // One mix_data call per distinct gap date for the whole run, shared across every
        // electricity meter point (import and export alike) rather than one per meter point -
        // see fillMissingUsage.
        Map<LocalDate, Map<LocalTime, GrowattService.GridEstimate>> growattEstimatesByDate = new HashMap<>();

        for (MeterPoint meterPoint : meterPointRepository.findAll()) {
            List<Agreement> agreements = agreementRepository.findByMeterPointIdOrderByValidFrom(meterPoint.getId());
            IntegrityCheckResult agreementsResult = checkContiguity(agreements.stream()
                    .map(a -> new Interval(a.getValidFrom(), a.getValidTo()))
                    .toList());

            IntegrityCheckResult standingChargeResult = checkContiguity(
                    standingChargeByDayRepository.findDistinctIntervalsByMpan(meterPoint.getMpan()).stream()
                            .map(Interval::from)
                            .toList());

            IntegrityCheckResult unitRateResult = checkContiguity(
                    unitRateByHalfHourRepository.findDistinctIntervalsByMpan(meterPoint.getMpan()).stream()
                            .map(Interval::from)
                            .toList());

            IntegrityCheckResult usageResultBase = checkContiguity(
                    normalizeUsageIntervals(
                            usageRepository.findDistinctIntervalsByMpan(meterPoint.getMpan()).stream()
                                    .map(Interval::from)
                                    .toList()));
            // Only the trailing span (latest real reading -> now) is ever Growatt-eligible - see
            // fillMissingUsage. An ordinary mid-stream gap can be arbitrarily old (a meter swap,
            // a tariff change, a pause from years ago), so estimating it from Growatt would be
            // both meaningless (it has nothing to do with Octopus's current lag) and expensive
            // (an API call per distinct historical date, every run) - confirmed live, this
            // tripped Growatt's rate limiter trying to "estimate" gaps over a year old.
            DataIntegrityGap trailingGap = trailingGap(usageResultBase, nowFloor);
            IntegrityCheckResult usageResult = withGap(usageResultBase, trailingGap);
            fillMissingUsage(meterPoint, usageResultBase.getGaps(), trailingGap, growattEstimatesByDate);

            reports.add(new MpanIntegrityReport(
                    meterPoint.getMpan(),
                    meterPoint.getMeterType(),
                    Boolean.TRUE.equals(meterPoint.getIsExport()),
                    agreementsResult,
                    standingChargeResult,
                    unitRateResult,
                    usageResult
            ));
        }

        return new DataIntegrityReport(reports);
    }

    // Package-private (not private) so DataIntegrityServiceTest can compute the same expected
    // cutoff a test scenario should resolve to, rather than hard-coding a value that would drift
    // out of sync with "now" - same reasoning as GrowattApiService.isTransientIoFailure.
    static LocalDateTime nowFloorToHalfHour() {
        LocalDateTime now = LocalDateTime.now(LONDON_ZONE);
        return now.withMinute(now.getMinute() < 30 ? 0 : 30).withSecond(0).withNano(0);
    }

    // checkContiguity only ever flags a gap BETWEEN two known intervals - there's no "next"
    // interval after the latest real usage reading to compare against, so the span from that
    // latest reading through now (the lag this whole feature exists to cover) was previously
    // invisible to both this report and fillMissingUsage. Returns null when there's nothing to
    // add - either a meter with no usage at all (latest == null), matching checkContiguity's own
    // "nothing to report" behaviour for an empty history, or one that's already caught up.
    private DataIntegrityGap trailingGap(IntegrityCheckResult result, LocalDateTime nowFloor) {
        if (result.getLatest() == null || !result.getLatest().isBefore(nowFloor)) {
            return null;
        }
        return new DataIntegrityGap(result.getLatest(), nowFloor);
    }

    // Folds the trailing gap into the reported gap list (so the integrity report shows it like
    // any other gap) without touching fillMissingUsage's separate, narrower handling of it - see
    // trailingGap and fillMissingUsage.
    private IntegrityCheckResult withGap(IntegrityCheckResult result, DataIntegrityGap extraGap) {
        if (extraGap == null) {
            return result;
        }
        List<DataIntegrityGap> gaps = new ArrayList<>(result.getGaps());
        gaps.add(extraGap);
        return new IntegrityCheckResult(result.getEarliest(), result.getLatest(), gaps);
    }

    private record Interval(LocalDateTime validFrom, LocalDateTime validTo) {
        static Interval from(IntervalProjection projection) {
            return new Interval(projection.getValidFrom(), projection.getValidTo());
        }
    }

    /**
     * Usage readings are always exactly 30 minutes long, but (unlike agreements/standing
     * charges/unit rates, which are keyed by true UTC instants) are stored as bare local time,
     * matching how Octopus itself reports them and how day/week/month aggregation joins against
     * them elsewhere. That's fine for 364 days a year, but on the UK's autumn clock-change day
     * the local hour 01:00-01:59 happens twice, which breaks naive local-time ordering two ways:
     * - the one real reading whose 30 minutes span the clock change itself ends up with a
     *   validTo that reads earlier than its validFrom (e.g. 01:30 -> 01:00), since that's the
     *   correct local-time label for the instant it ends at - not a data error;
     * - the two genuinely repeated half-hours (once before the clocks change, once after) are
     *   stored as identical (validFrom, validTo) pairs, which sort adjacent to each other and
     *   register as a spurious round-trip gap between "duplicate" entries that are actually two
     *   distinct, real readings.
     * Both are present data, not missing data, so they're straightened/collapsed here - for gap
     * detection only, never touching what's actually stored - before the generic scan below,
     * which would otherwise misreport real readings as gaps purely from this once-a-year local
     * time ambiguity.
     */
    private List<Interval> normalizeUsageIntervals(List<Interval> intervals) {
        List<Interval> normalized = new ArrayList<>();
        for (Interval interval : intervals) {
            Interval straightened = interval.validTo().isBefore(interval.validFrom())
                    ? new Interval(interval.validFrom(), interval.validFrom().plusMinutes(30))
                    : interval;
            if (normalized.isEmpty() || !normalized.get(normalized.size() - 1).equals(straightened)) {
                normalized.add(straightened);
            }
        }
        return normalized;
    }

    /**
     * Backfills every half-hour usage gap just found with a placeholder row, so charts and
     * aggregations elsewhere in the app see a complete, contiguous series instead of
     * silently-absent intervals. Wiped and recomputed fresh on every check (see
     * checkDataIntegrity) rather than being a one-off fix, so a gap that gets backfilled with real
     * data later (e.g. via Refresh Usage Data, or Octopus simply catching up) naturally stops
     * being recreated once it's no longer a real gap.
     * <p>
     * {@code midStreamGaps} (anything checkContiguity found between two known intervals) always
     * gets the original zero-consumption placeholder, regardless of meter type - never Growatt-
     * estimated. Such a gap can be arbitrarily old (a meter swap, a tariff change, a pause from
     * years ago) and has nothing to do with Octopus's current lag, so estimating it would be both
     * meaningless and - confirmed live - expensive enough to trip Growatt's rate limiter trying
     * to backfill a year-plus of history on every run.
     * <p>
     * {@code trailingGap} (latest real reading -> now, or null when there isn't one - see
     * trailingGap) is the one span this feature actually targets: for an electricity
     * import/export meter point, each of its half-hour slots gets a Growatt-derived grid estimate
     * (missing=true, estimated=true) when one's available - {@code growattEstimatesByDate} is
     * populated lazily, one mix_data call per distinct date, shared across every electricity
     * meter point in this run (import and export alike) rather than fetched once per meter point.
     * Gas meters, and any slot Growatt has no estimate for (not configured, predates the plant's
     * install date, or the call failed), fall back to the same zero-consumption placeholder as a
     * mid-stream gap.
     */
    private void fillMissingUsage(MeterPoint meterPoint, List<DataIntegrityGap> midStreamGaps, DataIntegrityGap trailingGap,
                                   Map<LocalDate, Map<LocalTime, GrowattService.GridEstimate>> growattEstimatesByDate) {
        String mpan = meterPoint.getMpan();
        boolean isElectricity = "ELEC".equals(meterPoint.getMeterType());
        boolean isExport = Boolean.TRUE.equals(meterPoint.getIsExport());

        List<Usage> placeholders = new ArrayList<>();
        for (DataIntegrityGap gap : midStreamGaps) {
            forEachSlot(gap, (slotStart) ->
                    placeholders.add(new Usage(slotStart, slotStart.plusMinutes(30), BigDecimal.ZERO, mpan, true, false)));
        }
        if (trailingGap != null) {
            forEachSlot(trailingGap, (slotStart) -> {
                GrowattService.GridEstimate estimate = isElectricity
                        ? growattEstimatesByDate.computeIfAbsent(slotStart.toLocalDate(), growattService::getGridEstimateByHalfHour)
                                .get(slotStart.toLocalTime())
                        : null;
                if (estimate != null) {
                    BigDecimal kwh = (isExport ? estimate.exportKwh() : estimate.importKwh())
                            .setScale(4, RoundingMode.HALF_UP);
                    placeholders.add(new Usage(slotStart, slotStart.plusMinutes(30), kwh, mpan, true, true));
                } else {
                    placeholders.add(new Usage(slotStart, slotStart.plusMinutes(30), BigDecimal.ZERO, mpan, true, false));
                }
            });
        }
        if (!placeholders.isEmpty()) {
            usageRepository.saveAll(placeholders);
        }
    }

    private void forEachSlot(DataIntegrityGap gap, Consumer<LocalDateTime> action) {
        if (gap.getFrom() == null || gap.getTo() == null) {
            return;
        }
        for (LocalDateTime slotStart = gap.getFrom(); slotStart.isBefore(gap.getTo()); slotStart = slotStart.plusMinutes(30)) {
            action.accept(slotStart);
        }
    }

    /**
     * Sorted, contiguous data has each record's valid_to equal to the next record's valid_from.
     * Any place that isn't true - a gap, an overlap, or a null valid_to before the last record -
     * gets reported.
     */
    private IntegrityCheckResult checkContiguity(List<Interval> intervals) {
        if (intervals.isEmpty()) {
            return new IntegrityCheckResult(null, null, List.of());
        }

        LocalDateTime earliest = intervals.get(0).validFrom();
        LocalDateTime latest = intervals.get(intervals.size() - 1).validTo();

        List<DataIntegrityGap> gaps = new ArrayList<>();
        for (int i = 0; i < intervals.size() - 1; i++) {
            LocalDateTime endOfCurrent = intervals.get(i).validTo();
            LocalDateTime startOfNext = intervals.get(i + 1).validFrom();
            if (endOfCurrent == null || !endOfCurrent.equals(startOfNext)) {
                gaps.add(new DataIntegrityGap(endOfCurrent, startOfNext));
            }
        }

        return new IntegrityCheckResult(earliest, latest, gaps);
    }
}
