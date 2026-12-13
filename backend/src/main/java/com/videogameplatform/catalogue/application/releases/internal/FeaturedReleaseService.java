package com.videogameplatform.catalogue.application.releases.internal;

import com.videogameplatform.catalogue.application.CatalogueNotReadyException;
import com.videogameplatform.catalogue.application.cover.internal.CatalogueCoverPolicy;
import com.videogameplatform.catalogue.application.cover.port.ProviderImageReferenceResolver;
import com.videogameplatform.catalogue.application.internal.CatalogueFreshnessPolicy;
import com.videogameplatform.catalogue.application.internal.CatalogueReadMapping;
import com.videogameplatform.catalogue.application.internal.CatalogueReleaseMapping;
import com.videogameplatform.catalogue.application.releases.BrowseFeaturedReleasesUseCase;
import com.videogameplatform.catalogue.application.releases.BrowseReleasesResult;
import com.videogameplatform.catalogue.application.releases.FeaturedPeriodOutOfRangeException;
import com.videogameplatform.catalogue.application.releases.FeaturedReleasesResult;
import com.videogameplatform.catalogue.application.releases.FeaturedReleasesResult.Selection;
import com.videogameplatform.catalogue.application.releases.NextYearHighlightsResult;
import com.videogameplatform.catalogue.application.releases.ReleaseQueryValidationException;
import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort;
import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort.Item;
import com.videogameplatform.catalogue.application.settings.CurrentProductSettings;
import com.videogameplatform.catalogue.application.settings.ProductSettings;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Framework-independent implementation of UC-010. */
public final class FeaturedReleaseService implements BrowseFeaturedReleasesUseCase {

    /** The period's featured release and up to five other featured releases. */
    static final int FEATURED_LIMIT = 6;

    static final int NEXT_YEAR_LIMIT = 15;

    private final FeaturedReleaseReadPort readPort;
    private final CatalogueCoverPolicy coverPolicy;
    private final FeaturedImageSelection images;
    private final Clock clock;
    private final ReleaseBrowsePolicy browsePolicy;
    private final CatalogueFreshnessPolicy freshnessPolicy;
    private final CurrentProductSettings settings;

    public FeaturedReleaseService(
            FeaturedReleaseReadPort readPort,
            CatalogueCoverPolicy coverPolicy,
            ProviderImageReferenceResolver imageResolver,
            Clock clock,
            ReleaseBrowsePolicy browsePolicy,
            CatalogueFreshnessPolicy freshnessPolicy,
            CurrentProductSettings settings) {
        this.readPort = readPort;
        this.coverPolicy = coverPolicy;
        this.images = new FeaturedImageSelection(imageResolver);
        this.clock = clock;
        this.browsePolicy = browsePolicy;
        this.freshnessPolicy = freshnessPolicy;
        this.settings = settings;
    }

    @Override
    public FeaturedReleasesResult browse(Query query) {
        // One settings snapshot serves the whole operation: periods, navigation and ranking.
        ProductSettings current = settings.current();
        FeaturedPeriodPolicy periodPolicy = FeaturedPeriodPolicy.of(current);
        Instant evaluatedAt = clock.instant();
        LocalDate evaluatedOn = LocalDate.ofInstant(evaluatedAt, clock.getZone());
        Granularity granularity = query.granularity();
        LocalDate start =
                query.periodStart().orElseGet(() -> periodPolicy.current(granularity, evaluatedOn));
        // Only a bounded range around the current period is browsed, never arbitrary history.
        if (!periodPolicy.presents(granularity, start, evaluatedOn)) {
            throw new FeaturedPeriodOutOfRangeException(granularity);
        }
        BrowseReleasesResult.Window window = periodPolicy.window(granularity, start);

        FeaturedReleaseReadPort.Result result =
                readPort.findFeaturedReleases(
                                new FeaturedReleaseReadPort.Criteria(
                                        window.from(),
                                        window.to(),
                                        evaluatedOn,
                                        FEATURED_LIMIT,
                                        browsePolicy.releaseGroupLimit(),
                                        normalize(query.platformIds()),
                                        current.attention(),
                                        query.indieOnly()
                                                ? FeaturedReleaseReadPort.Scope.INDIE_PERIOD
                                                : FeaturedReleaseReadPort.Scope.WEEK_OR_MONTH))
                        .orElseThrow(CatalogueNotReadyException::new);
        if (!result.platformsSupported()) {
            throw new ReleaseQueryValidationException(
                    ReleaseQueryValidationException.Code.PLATFORM_NOT_SUPPORTED);
        }

        List<FeaturedReleasesResult.Item> items = mapItems(result, evaluatedOn);
        return new FeaturedReleasesResult(
                granularity,
                evaluatedOn,
                window,
                new FeaturedReleasesResult.Navigation(
                        adjacent(periodPolicy, granularity, start, -1, evaluatedOn),
                        adjacent(periodPolicy, granularity, start, 1, evaluatedOn)),
                selection(result, evaluatedAt),
                items);
    }

    public NextYearHighlightsResult browseNextYear() {
        return browseNextYear(day -> Year.from(day).plusYears(1));
    }

    public NextYearHighlightsResult browseNextYear(
            java.util.function.Function<LocalDate, Year> chooseYear) {
        return browseNextYear(chooseYear, false);
    }

    public NextYearHighlightsResult browseNextYear(
            java.util.function.Function<LocalDate, Year> chooseYear, boolean indieOnly) {
        Instant evaluatedAt = clock.instant();
        LocalDate evaluatedOn = LocalDate.ofInstant(evaluatedAt, clock.getZone());
        var window = annualWindow(evaluatedOn, chooseYear.apply(evaluatedOn));
        return annualSelection(evaluatedOn, evaluatedAt, window, indieOnly);
    }

    private static BrowseReleasesResult.Window annualWindow(LocalDate evaluatedOn, Year year) {
        // Interest is ranked over what is still to come: the whole year before it begins, then
        // from tomorrow to its end.
        LocalDate tomorrow = evaluatedOn.plusDays(1);
        LocalDate to = year.atMonth(12).atEndOfMonth();
        LocalDate from =
                year.atDay(1).isBefore(tomorrow)
                        ? (tomorrow.isAfter(to) ? to : tomorrow)
                        : year.atDay(1);
        return new BrowseReleasesResult.Window(from, to);
    }

    private NextYearHighlightsResult annualSelection(
            LocalDate evaluatedOn,
            Instant evaluatedAt,
            BrowseReleasesResult.Window window,
            boolean indieOnly) {
        FeaturedReleaseReadPort.Result result =
                readPort.findFeaturedReleases(
                                new FeaturedReleaseReadPort.Criteria(
                                        window.from(),
                                        window.to(),
                                        evaluatedOn,
                                        NEXT_YEAR_LIMIT,
                                        browsePolicy.releaseGroupLimit(),
                                        List.of(),
                                        settings.current().attention(),
                                        indieOnly
                                                ? FeaturedReleaseReadPort.Scope.INDIE_NEXT_YEAR
                                                : FeaturedReleaseReadPort.Scope.NEXT_YEAR))
                        .orElseThrow(CatalogueNotReadyException::new);
        return new NextYearHighlightsResult(
                evaluatedOn, window, selection(result, evaluatedAt), mapItems(result, evaluatedOn));
    }

    private List<FeaturedReleasesResult.Item> mapItems(
            FeaturedReleaseReadPort.Result result, LocalDate evaluatedOn) {
        return java.util.stream.IntStream.range(0, result.items().size())
                .mapToObj(index -> toItem(result.items().get(index), index == 0, evaluatedOn))
                .toList();
    }

    /** The same deterministic normalization as release exploration: trimmed, distinct, sorted. */
    private static List<String> normalize(List<String> values) {
        return values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .distinct()
                .sorted()
                .toList();
    }

    private static Optional<LocalDate> adjacent(
            FeaturedPeriodPolicy periodPolicy,
            Granularity granularity,
            LocalDate start,
            int offset,
            LocalDate evaluatedOn) {
        return Optional.of(periodPolicy.step(granularity, start, offset))
                .filter(target -> periodPolicy.presents(granularity, target, evaluatedOn));
    }

    /**
     * The oldest signal among the ranked games bounds how current the whole ranking is, so it alone
     * decides the selection's freshness.
     */
    private Selection selection(FeaturedReleaseReadPort.Result result, Instant evaluatedAt) {
        if (result.items().isEmpty()) {
            return result.qualifyingReleases()
                    ? new Selection.PopularityUnavailable()
                    : new Selection.NoQualifyingReleases();
        }
        Instant oldest =
                result.items().stream()
                        .map(Item::popularityObservedAt)
                        .min(Comparator.naturalOrder())
                        .orElseThrow();
        return new Selection.Ranked(
                CatalogueReadMapping.toFreshness(freshnessPolicy.status(oldest, evaluatedAt)),
                oldest);
    }

    private FeaturedReleasesResult.Item toItem(Item item, boolean hero, LocalDate evaluatedOn) {
        BrowseReleasesResult.Item release =
                new BrowseReleasesResult.Item(
                        item.gameId(),
                        item.slug(),
                        item.canonicalTitle(),
                        coverPolicy.resolve(item.cover()),
                        item.releases().stream()
                                .map(row -> CatalogueReleaseMapping.map(row, evaluatedOn))
                                .toList(),
                        item.genres());
        return new FeaturedReleasesResult.Item(
                release,
                images.select(
                        hero,
                        item.image(),
                        item.cardImage(),
                        release.primaryCover(),
                        item.canonicalTitle()),
                item.logo().map(logo -> images.logo(logo, item.canonicalTitle())),
                hero ? item.summary() : java.util.Optional.empty());
    }
}
