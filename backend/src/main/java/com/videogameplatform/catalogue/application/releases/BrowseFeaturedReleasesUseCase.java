package com.videogameplatform.catalogue.application.releases;

import com.videogameplatform.catalogue.application.DiscoveryScope;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Public application contract for UC-010: the automatic featured releases of a calendar week,
 * month or current year.
 */
public interface BrowseFeaturedReleasesUseCase {

    /**
     * @throws FeaturedPeriodOutOfRangeException when the period lies outside the navigation bounds
     *     at the trusted evaluation date
     * @throws ReleaseQueryValidationException with {@code PLATFORM_NOT_SUPPORTED} when a platform
     *     is not part of the local taxonomy
     */
    FeaturedReleasesResult browse(Query query);

    /** The calendar period a selection represents: an ISO week, a month or the current year. */
    enum Granularity {
        WEEK,
        MONTH,
        YEAR
    }

    /**
     * The period to feature, named by its first day: a Monday for a week, the first of the month
     * for a month. The year is always current. Empty means the current period at the trusted
     * evaluation date. A visitor never supplies the evaluation date itself. {@code platformIds} restricts the
     * candidates before ranking, combining its values with OR; empty means every platform.
     * {@code indieOnly} restricts the period selection to the local Indie genre before ranking, and
     * {@code scope} to Spanish-developed games or any other genre.
     */
    record Query(
            Granularity granularity,
            Optional<LocalDate> periodStart,
            List<String> platformIds,
            boolean indieOnly,
            DiscoveryScope scope) {
        public Query {
            scope = scope == null ? DiscoveryScope.ALL : scope;
            Objects.requireNonNull(granularity, "granularity");
            Objects.requireNonNull(periodStart, "periodStart");
            platformIds = platformIds == null ? List.of() : List.copyOf(platformIds);
            periodStart.ifPresent(
                    start -> {
                        if (start.getYear() < 1 || start.getYear() > 9999) {
                            throw new IllegalArgumentException(
                                    "A featured period must start in years 1 through 9999");
                        }
                        if (granularity == Granularity.YEAR) {
                            throw new IllegalArgumentException(
                                    "Only the current year is selectable");
                        }
                        boolean aligned =
                                Granularity.WEEK.equals(granularity)
                                        ? DayOfWeek.MONDAY.equals(start.getDayOfWeek())
                                        : start.getDayOfMonth() == 1;
                        if (!aligned) {
                            throw new IllegalArgumentException(
                                    "A featured period starts on a Monday or a first of month");
                        }
                    });
        }

        public Query(
                Granularity granularity,
                Optional<LocalDate> periodStart,
                List<String> platformIds,
                boolean indieOnly) {
            this(granularity, periodStart, platformIds, indieOnly, DiscoveryScope.ALL);
        }

        public Query(
                Granularity granularity,
                Optional<LocalDate> periodStart,
                List<String> platformIds) {
            this(granularity, periodStart, platformIds, false);
        }

        /** One period across every platform, as before platform restrictions. */
        public Query(Granularity granularity, Optional<LocalDate> periodStart) {
            this(granularity, periodStart, List.of());
        }

        /** The current period of the granularity. */
        public static Query current(Granularity granularity) {
            return new Query(granularity, Optional.empty());
        }
    }
}
