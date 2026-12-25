package com.videogameplatform.catalogue.application.releases.port;

import com.videogameplatform.catalogue.application.DiscoveryScope;
import com.videogameplatform.catalogue.application.releases.port.ReleaseBrowseReadPort.Taxonomy;
import com.videogameplatform.catalogue.domain.AttentionWeights;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Outbound query port for one month's release counts from the current catalogue publication. */
public interface ReleaseCalendarReadPort {

    /** The approved local Hype a launch needs to contribute to the daily interest (#250). */
    long DEFAULT_MINIMUM_HYPES =
            com.videogameplatform.catalogue.application.releases.ReleaseHighlightsPolicy
                    .MINIMUM_HYPES;

    /** Empty when the catalogue has never been published. */
    Optional<Result> countPublishedReleases(Criteria criteria);

    /**
     * The inclusive days to count, from the evaluation date or the month's first day to the month's
     * last day, classified exactly as {@link ReleaseBrowseReadPort.Criteria} classifies a range
     * without approximate dates. Every qualifying game counts. Launches contribute shared
     * attention, and {@code minimumHypes} applies to the legacy Hypes aggregate.
     */
    record Criteria(
            LocalDate from,
            LocalDate to,
            LocalDate evaluatedOn,
            List<String> platformIds,
            List<String> regionIds,
            long minimumHypes,
            AttentionWeights attention,
            String wishlistOwner,
            DiscoveryScope scope) {

        public Criteria(
                LocalDate from,
                LocalDate to,
                LocalDate evaluatedOn,
                List<String> platformIds,
                List<String> regionIds,
                long minimumHypes,
                AttentionWeights attention,
                String wishlistOwner) {
            this(
                    from,
                    to,
                    evaluatedOn,
                    platformIds,
                    regionIds,
                    minimumHypes,
                    attention,
                    wishlistOwner,
                    DiscoveryScope.ALL);
        }

        public Criteria(
                LocalDate from,
                LocalDate to,
                LocalDate evaluatedOn,
                List<String> platformIds,
                List<String> regionIds,
                long minimumHypes) {
            this(
                    from,
                    to,
                    evaluatedOn,
                    platformIds,
                    regionIds,
                    minimumHypes,
                    AttentionWeights.DEFAULT,
                    null);
        }

        /** The approved minimum of {@value DEFAULT_MINIMUM_HYPES} Hypes. */
        public Criteria(
                LocalDate from,
                LocalDate to,
                LocalDate evaluatedOn,
                List<String> platformIds,
                List<String> regionIds) {
            this(from, to, evaluatedOn, platformIds, regionIds, DEFAULT_MINIMUM_HYPES);
        }

        public Criteria {
            scope = scope == null ? DiscoveryScope.ALL : scope;
            if (minimumHypes < 1) {
                throw new IllegalArgumentException("A highlight needs at least one Hype");
            }
            if (from == null || to == null || evaluatedOn == null || to.isBefore(from)) {
                throw new IllegalArgumentException("A month and an evaluation date are required");
            }
            platformIds = platformIds == null ? List.of() : List.copyOf(platformIds);
            regionIds = regionIds == null ? List.of() : List.copyOf(regionIds);
        }
    }

    /**
     * The contextual facets of every counted release and the days with exact-day releases in
     * ascending order; an unknown selected filter value is absent from the facets and leaves the
     * counts empty.
     */
    record Result(List<Taxonomy> platforms, List<Taxonomy> regions, List<DayCount> days) {

        public Result {
            platforms = List.copyOf(platforms);
            regions = List.copyOf(regions);
            days = List.copyOf(days);
        }
    }

    record DayCount(LocalDate date, long gameCount, long totalHype, double totalAttention) {}
}
