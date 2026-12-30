package com.videogameplatform.api.delivery.catalogue.release;

import com.videogameplatform.api.delivery.ApiRequestException;
import com.videogameplatform.api.delivery.ConditionalRequestSupport;
import com.videogameplatform.api.delivery.catalogue.CatalogueSummaryMapper;
import com.videogameplatform.api.delivery.catalogue.DiscoveryScoresReader;
import com.videogameplatform.api.generated.FeaturedReleasesApi;
import com.videogameplatform.api.generated.model.Attribution;
import com.videogameplatform.api.generated.model.CurrentYearFeaturedReleases;
import com.videogameplatform.api.generated.model.FallbackFeaturedImage;
import com.videogameplatform.api.generated.model.FeaturedGranularity;
import com.videogameplatform.api.generated.model.FeaturedImage;
import com.videogameplatform.api.generated.model.FeaturedLogo;
import com.videogameplatform.api.generated.model.FeaturedNavigation;
import com.videogameplatform.api.generated.model.FeaturedReleaseItem;
import com.videogameplatform.api.generated.model.FeaturedReleases;
import com.videogameplatform.api.generated.model.FeaturedSelection;
import com.videogameplatform.api.generated.model.Genre;
import com.videogameplatform.api.generated.model.NextYearHighlights;
import com.videogameplatform.api.generated.model.ProblemCode;
import com.videogameplatform.api.generated.model.ProviderFeaturedImage;
import com.videogameplatform.api.generated.model.ReleaseItem;
import com.videogameplatform.api.generated.model.ReleaseWindow;
import com.videogameplatform.catalogue.application.DiscoveryScope;
import com.videogameplatform.catalogue.application.cover.CatalogueCover;
import com.videogameplatform.catalogue.application.releases.BrowseFeaturedReleasesUseCase;
import com.videogameplatform.catalogue.application.releases.BrowseFeaturedReleasesUseCase.Granularity;
import com.videogameplatform.catalogue.application.releases.BrowseNextYearHighlightsUseCase;
import com.videogameplatform.catalogue.application.releases.FeaturedReleasesResult;
import com.videogameplatform.catalogue.application.releases.NextYearHighlightsResult;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public HTTP adapter for UC-010; it reads local state only and never calls a provider. */
@RestController
@RequestMapping("/api/v1")
public class FeaturedReleaseController implements FeaturedReleasesApi {

    private static final String FALLBACK_IMAGE_PATH = "/assets/featured/fallback.svg";
    private static final String WEEK_POINTER = "/query/week";
    private static final String MONTH_POINTER = "/query/month";

    private final BrowseFeaturedReleasesUseCase useCase;
    private final BrowseNextYearHighlightsUseCase nextYear;
    private final ReleaseApiMapper releases;
    private final ConditionalRequestSupport conditionalRequests;
    private final FeaturedReleaseApiMetrics metrics;
    private final ReleaseHttpProperties properties;
    private final DiscoveryScoresReader scores;

    public FeaturedReleaseController(
            BrowseFeaturedReleasesUseCase useCase,
            BrowseNextYearHighlightsUseCase nextYear,
            ReleaseApiMapper releases,
            ConditionalRequestSupport conditionalRequests,
            FeaturedReleaseApiMetrics metrics,
            ReleaseHttpProperties properties,
            DiscoveryScoresReader scores) {
        this.useCase = useCase;
        this.nextYear = nextYear;
        this.releases = releases;
        this.conditionalRequests = conditionalRequests;
        this.metrics = metrics;
        this.properties = properties;
        this.scores = scores;
    }

    @Override
    public ResponseEntity<FeaturedReleases> getFeaturedReleases(
            FeaturedGranularity granularity,
            String week,
            String month,
            Set<String> platformIds,
            Boolean indieOnly,
            String genreId,
            Boolean spanishOnly,
            String ifNoneMatch) {
        BrowseFeaturedReleasesUseCase.Query query =
                toQuery(
                        granularity,
                        week,
                        month,
                        platformIds,
                        Boolean.TRUE.equals(indieOnly),
                        scope(indieOnly, genreId, spanishOnly));
        FeaturedReleasesResult result = useCase.browse(query);
        FeaturedReleases body = toResponse(result);
        return respond(query, result, body, body.getItems(), ifNoneMatch);
    }

    @Override
    public ResponseEntity<CurrentYearFeaturedReleases> getCurrentYearFeaturedReleases(
            Set<String> platformIds,
            Boolean indieOnly,
            String genreId,
            Boolean spanishOnly,
            String ifNoneMatch) {
        var query =
                new BrowseFeaturedReleasesUseCase.Query(
                        Granularity.YEAR,
                        Optional.empty(),
                        platformIds == null ? List.of() : List.copyOf(platformIds),
                        Boolean.TRUE.equals(indieOnly),
                        scope(indieOnly, genreId, spanishOnly));
        var result = useCase.browse(query);
        var body =
                new CurrentYearFeaturedReleases(
                        result.evaluatedOn(),
                        new ReleaseWindow(result.window().from(), result.window().to()),
                        toSelection(result.selection()),
                        result.items().stream().map(this::toItem).toList());
        return respond(query, result, body, body.getItems(), ifNoneMatch);
    }

    private <T> ResponseEntity<T> respond(
            BrowseFeaturedReleasesUseCase.Query query,
            FeaturedReleasesResult result,
            T body,
            List<FeaturedReleaseItem> items,
            String ifNoneMatch) {
        var scoreBatch =
                scores.read(
                        items.stream()
                                .map(FeaturedReleaseItem::getGameId)
                                .collect(Collectors.toSet()));
        items.forEach(item -> item.setScores(scoreBatch.get(item.getGameId())));
        String entityTag = conditionalRequests.strongEntityTag(body);

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CACHE_CONTROL, properties.cacheControl());
        headers.setETag(entityTag);
        if (conditionalRequests.matches(ifNoneMatch, entityTag)) {
            return ResponseEntity.status(304).headers(headers).build();
        }

        if (!query.indieOnly() && DiscoveryScope.ALL.equals(query.scope())) {
            metrics.recordSelection(
                    result.granularity(),
                    result.selection(),
                    query.periodStart().isPresent(),
                    result.items());
        }
        return ResponseEntity.ok().headers(headers).body(body);
    }

    @Override
    public ResponseEntity<NextYearHighlights> getNextYearHighlights(
            Boolean indieOnly, String ifNoneMatch) {
        NextYearHighlightsResult result = nextYear.browseNextYear(Boolean.TRUE.equals(indieOnly));
        NextYearHighlights body =
                new NextYearHighlights(
                        result.evaluatedOn(),
                        new ReleaseWindow(result.window().from(), result.window().to()),
                        toSelection(result.selection()),
                        result.items().stream().map(this::toItem).toList());
        String entityTag = conditionalRequests.strongEntityTag(body);
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CACHE_CONTROL, properties.cacheControl());
        headers.setETag(entityTag);
        if (conditionalRequests.matches(ifNoneMatch, entityTag)) {
            return ResponseEntity.status(304).headers(headers).build();
        }
        return ResponseEntity.ok().headers(headers).body(body);
    }

    /**
     * The contract patterns have already rejected a malformed week or month. A request names one
     * granularity: its own period parameter, or none for the current period. Omitted, the
     * granularity follows the period parameter and otherwise stays the month, as before weeks.
     */
    private static BrowseFeaturedReleasesUseCase.Query toQuery(
            FeaturedGranularity granularity,
            String week,
            String month,
            Set<String> platformIds,
            boolean indieOnly,
            DiscoveryScope scope) {
        if (week != null && month != null) {
            throw new ApiRequestException(ProblemCode.FILTER_INVALID, WEEK_POINTER);
        }
        boolean weekly =
                granularity == null ? week != null : granularity == FeaturedGranularity.week;
        if (weekly && month != null) {
            throw new ApiRequestException(ProblemCode.FILTER_INVALID, MONTH_POINTER);
        }
        if (!weekly && week != null) {
            throw new ApiRequestException(ProblemCode.FILTER_INVALID, WEEK_POINTER);
        }
        Granularity selected = weekly ? Granularity.WEEK : Granularity.MONTH;
        Optional<LocalDate> start =
                weekly
                        ? Optional.ofNullable(week).map(FeaturedReleaseController::monday)
                        : Optional.ofNullable(month).map(value -> YearMonth.parse(value).atDay(1));
        return new BrowseFeaturedReleasesUseCase.Query(
                selected,
                start,
                platformIds == null ? List.of() : List.copyOf(platformIds),
                indieOnly,
                scope);
    }

    /** One genre at a time: the Indie selection is itself a genre. */
    private static DiscoveryScope scope(Boolean indieOnly, String genreId, Boolean spanishOnly) {
        if (genreId != null && Boolean.TRUE.equals(indieOnly)) {
            throw new ApiRequestException(ProblemCode.FILTER_INVALID, "/query/genreId");
        }
        return DiscoveryScope.of(Boolean.TRUE.equals(spanishOnly), genreId);
    }

    private static LocalDate monday(String week) {
        return IsoWeekParameter.monday(week)
                .orElseThrow(
                        () -> new ApiRequestException(ProblemCode.FILTER_INVALID, WEEK_POINTER));
    }

    private static String period(FeaturedGranularity granularity, LocalDate start) {
        return switch (granularity) {
            case week -> IsoWeekParameter.format(start);
            case month -> YearMonth.from(start).toString();
        };
    }

    private FeaturedReleases toResponse(FeaturedReleasesResult result) {
        FeaturedGranularity granularity =
                switch (result.granularity()) {
                    case WEEK -> FeaturedGranularity.week;
                    case MONTH -> FeaturedGranularity.month;
                    case YEAR ->
                            throw new IllegalArgumentException("Use the current-year response");
                };
        FeaturedNavigation navigation = new FeaturedNavigation();
        result.navigation()
                .previous()
                .ifPresent(start -> navigation.setPrevious(period(granularity, start)));
        result.navigation()
                .next()
                .ifPresent(start -> navigation.setNext(period(granularity, start)));
        FeaturedReleases response =
                new FeaturedReleases(
                        granularity,
                        result.evaluatedOn(),
                        new ReleaseWindow(result.window().from(), result.window().to()),
                        navigation,
                        toSelection(result.selection()),
                        result.items().stream().map(this::toItem).toList());
        String current = period(granularity, result.window().from());
        switch (granularity) {
            case week -> response.setWeek(current);
            case month -> response.setMonth(current);
        }
        return response;
    }

    private FeaturedReleaseItem toItem(FeaturedReleasesResult.Item item) {
        ReleaseItem release = releases.toItem(item.release());
        FeaturedReleaseItem response =
                new FeaturedReleaseItem(
                        release.getGameId(),
                        release.getSlug(),
                        release.getCanonicalTitle(),
                        release.getPrimaryCover(),
                        toImage(item.image()),
                        release.getReleases());
        item.logo().map(FeaturedReleaseController::toLogo).ifPresent(response::setLogo);
        response.setGenres(
                item.release().genres().stream()
                        .map(term -> new Genre(term.code(), term.name()))
                        .collect(Collectors.toCollection(LinkedHashSet::new)));
        item.summary().map(CatalogueSummaryMapper::toResponse).ifPresent(response::setSummary);
        return response;
    }

    public static FeaturedImage toImage(FeaturedReleasesResult.FeaturedImage source) {
        return switch (source) {
            case FeaturedReleasesResult.FeaturedImage.Provider provider ->
                    toProviderImage(provider);
            case FeaturedReleasesResult.FeaturedImage.Product product ->
                    new FallbackFeaturedImage(
                            FallbackFeaturedImage.KindEnum.FALLBACK,
                            FallbackFeaturedImage.PresentationEnum.FILL,
                            FALLBACK_IMAGE_PATH,
                            FALLBACK_IMAGE_PATH,
                            product.alternativeText(),
                            null);
        };
    }

    public static ProviderFeaturedImage toProviderImage(
            FeaturedReleasesResult.FeaturedImage.Provider provider) {
        return new ProviderFeaturedImage(
                switch (provider.kind()) {
                    case ARTWORK -> ProviderFeaturedImage.KindEnum.ARTWORK;
                    case SCREENSHOT -> ProviderFeaturedImage.KindEnum.SCREENSHOT;
                    case COVER -> ProviderFeaturedImage.KindEnum.COVER;
                },
                switch (provider.presentation()) {
                    case FILL -> ProviderFeaturedImage.PresentationEnum.FILL;
                    case CONTAIN -> ProviderFeaturedImage.PresentationEnum.CONTAIN;
                },
                provider.url(),
                provider.compactUrl(),
                provider.alternativeText(),
                toAttribution(provider.attribution()));
    }

    static FeaturedLogo toLogo(FeaturedReleasesResult.FeaturedLogo source) {
        return new FeaturedLogo(
                source.url(), source.alternativeText(), toAttribution(source.attribution()));
    }

    private static Attribution toAttribution(CatalogueCover.Attribution source) {
        return new Attribution(source.label(), source.sourceUrl());
    }

    static FeaturedSelection toSelection(FeaturedReleasesResult.Selection source) {
        return switch (source) {
            case FeaturedReleasesResult.Selection.Ranked ranked ->
                    new FeaturedSelection(FeaturedSelection.StatusEnum.RANKED)
                            .popularityFreshness(
                                    switch (ranked.popularityFreshness()) {
                                        case FRESH ->
                                                FeaturedSelection.PopularityFreshnessEnum.FRESH;
                                        case STALE ->
                                                FeaturedSelection.PopularityFreshnessEnum.STALE;
                                    })
                            .popularityObservedAt(
                                    ranked.popularityObservedAt().atOffset(ZoneOffset.UTC));
            case FeaturedReleasesResult.Selection.PopularityUnavailable _ ->
                    new FeaturedSelection(FeaturedSelection.StatusEnum.POPULARITY_UNAVAILABLE);
            case FeaturedReleasesResult.Selection.NoQualifyingReleases _ ->
                    new FeaturedSelection(FeaturedSelection.StatusEnum.NO_QUALIFYING_RELEASES);
        };
    }
}
