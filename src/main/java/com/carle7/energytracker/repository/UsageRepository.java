package com.carle7.energytracker.repository;

import com.carle7.energytracker.model.Usage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface UsageRepository extends JpaRepository<Usage, Long>, UsageRepositoryCustom {

    // Called at the start of every data integrity check (see DataIntegrityService), so gap
    // detection runs against real readings only, and any placeholder rows it previously
    // inserted for a gap that's since been backfilled with real data don't linger forever.
    @Transactional
    void deleteByMissingTrue();

    // Called before re-saving a freshly re-fetched window (see OctopusService.loadUsageData) so
    // resuming from further back than the last stored reading overwrites the overlap instead of
    // duplicating it.
    @Transactional
    void deleteByMpanAndIntervalFromGreaterThanEqual(String mpan, LocalDateTime intervalFrom);

    // Excludes placeholder rows (missing = TRUE, whether a flat zero or a Growatt estimate) so
    // "latest" always means the latest real Octopus reading - two different callers both rely on
    // that: OctopusService.loadUsageData uses it as the resume point for how far back to
    // re-fetch, and UsageByDay's lag warning uses it to know when Octopus itself hasn't caught
    // up. Either one reading "latest" as the trailing placeholder's reach (which, now that
    // DataIntegrityService extends it to within the hour - see its trailing-gap handling - would
    // otherwise look like "fully caught up" even while the real data is still days behind) would
    // defeat its own purpose: the resume point would never look back far enough to actually
    // re-fetch an older backlog once Octopus publishes it, and the warning would stop firing
    // despite nothing real having arrived.
    @Query(value = """
            SELECT mpan AS mpan,
                   MIN(interval_from) AS earliest,
                   MAX(interval_to) AS latest
            FROM usage
            WHERE missing = FALSE
            GROUP BY mpan
            """, nativeQuery = true)
    List<UsageDateRangeProjection> findDateRangeByMpan();

    @Query(value = """
            SELECT interval_from AS validFrom, interval_to AS validTo
            FROM usage
            WHERE mpan = :mpan
            ORDER BY interval_from
            """, nativeQuery = true)
    List<IntervalProjection> findDistinctIntervalsByMpan(@Param("mpan") String mpan);
}
