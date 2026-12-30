package com.videogameplatform.catalogue.configuration;

import com.videogameplatform.catalogue.adapter.provider.igdb.IgdbCoverReferenceResolver;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence;
import com.videogameplatform.catalogue.application.attention.port.EditorialAttentionStore;
import com.videogameplatform.catalogue.application.awards.GetGameOfTheYearUseCase;
import com.videogameplatform.catalogue.application.awards.internal.GameOfTheYearEditionService;
import com.videogameplatform.catalogue.application.awards.internal.GameOfTheYearService;
import com.videogameplatform.catalogue.application.awards.port.GameOfTheYearReadPort;
import com.videogameplatform.catalogue.application.awards.port.GameOfTheYearStore;
import com.videogameplatform.catalogue.application.cover.internal.CatalogueCoverPolicy;
import com.videogameplatform.catalogue.application.cover.port.ProviderCoverReferenceResolver;
import com.videogameplatform.catalogue.application.cover.port.ProviderImageReferenceResolver;
import com.videogameplatform.catalogue.application.details.GetGameDetailsUseCase;
import com.videogameplatform.catalogue.application.details.internal.GameDetailsService;
import com.videogameplatform.catalogue.application.details.port.GameDetailsReadPort;
import com.videogameplatform.catalogue.application.internal.CatalogueFreshnessPolicy;
import com.videogameplatform.catalogue.application.origin.internal.SpanishOriginService;
import com.videogameplatform.catalogue.application.origin.port.SpanishOriginStore;
import com.videogameplatform.catalogue.application.releases.BrowseFeaturedReleasesUseCase;
import com.videogameplatform.catalogue.application.releases.BrowseNextYearHighlightsUseCase;
import com.videogameplatform.catalogue.application.releases.BrowseReleaseCalendarUseCase;
import com.videogameplatform.catalogue.application.releases.BrowseReleasesUseCase;
import com.videogameplatform.catalogue.application.releases.BrowseUpcomingHighlightsUseCase;
import com.videogameplatform.catalogue.application.releases.internal.FeaturedReleaseService;
import com.videogameplatform.catalogue.application.releases.internal.ReleaseBrowsePolicy;
import com.videogameplatform.catalogue.application.releases.internal.ReleaseCalendarService;
import com.videogameplatform.catalogue.application.releases.internal.ReleaseCatalogueService;
import com.videogameplatform.catalogue.application.releases.internal.UpcomingHighlightsService;
import com.videogameplatform.catalogue.application.releases.port.FeaturedMediaReadPort;
import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort;
import com.videogameplatform.catalogue.application.releases.port.ReleaseBrowseReadPort;
import com.videogameplatform.catalogue.application.releases.port.ReleaseCalendarReadPort;
import com.videogameplatform.catalogue.application.releases.port.UpcomingHighlightsReadPort;
import com.videogameplatform.catalogue.application.search.SearchCatalogueUseCase;
import com.videogameplatform.catalogue.application.search.internal.CatalogueSearchPolicy;
import com.videogameplatform.catalogue.application.search.internal.CatalogueSearchService;
import com.videogameplatform.catalogue.application.search.port.GameSearchReadPort;
import com.videogameplatform.catalogue.application.settings.CurrentProductSettings;
import com.videogameplatform.catalogue.application.settings.ProductSetting;
import com.videogameplatform.catalogue.application.settings.internal.ProductSettingsService;
import com.videogameplatform.catalogue.application.settings.port.ProductSettingStore;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Composition root for the catalogue application module. */
@Configuration(proxyBeanMethods = false)
// Scheduling properties are bound even while scheduling stays off: their policy windows are the
// deployment defaults of the synchronization window settings and declare the acquisition horizon
// the product settings compare presentation with.
@EnableConfigurationProperties({
    CatalogueReleaseProperties.class,
    CatalogueSearchProperties.class,
    CatalogueSchedulingProperties.class
})
class CatalogueModuleConfiguration {
    @Bean
    com.videogameplatform.catalogue.application.details.GetGameListingUseCase gameListingUseCase(
            com.videogameplatform.catalogue.application.details.port.GameListingReadPort read,
            CatalogueCoverPolicy covers) {
        return new com.videogameplatform.catalogue.application.details.internal.GameListingService(
                read, covers);
    }

    @Bean
    com.videogameplatform.catalogue.application.details.ListIndexableGamesUseCase
            indexableGamesUseCase(
                    com.videogameplatform.catalogue.application.details.port.IndexableGamesReadPort
                            read) {
        return new com.videogameplatform.catalogue.application.details.internal
                .IndexableGamesService(read);
    }

    @Bean
    com.videogameplatform.catalogue.application.releases.GetExternalPlayerScoresUseCase
            externalPlayerScores(
                    com.videogameplatform.catalogue.application.releases.port
                                    .ExternalPlayerScoresReadPort
                            read) {
        return new com.videogameplatform.catalogue.application.releases.internal
                .ExternalPlayerScoresService(read);
    }

    @Bean
    com.videogameplatform.catalogue.application.releases.RecordCommunityScoresUseCase
            recordCommunityScores(
                    com.videogameplatform.catalogue.application.releases.port.CommunityScoreStore
                            store) {
        return new com.videogameplatform.catalogue.application.releases.internal
                .CommunityScoreService(store);
    }

    @Bean
    com.videogameplatform.catalogue.application.wishlist.RecordRatedGamesUseCase recordRatedGames(
            com.videogameplatform.catalogue.application.wishlist.port.RatedGameStore store) {
        return new com.videogameplatform.catalogue.application.wishlist.internal.RatedGameService(
                store);
    }

    /**
     * The operator's product settings (UC-024): one service answers the public snapshot and the
     * administration contract. The synchronization windows default to the configured policies.
     */
    @Bean
    ProductSettingsService productSettingsService(
            ProductSettingStore store, Clock clock, CatalogueSchedulingProperties scheduling) {
        return new ProductSettingsService(
                store,
                clock,
                Map.of(
                        ProductSetting.SYNCHRONIZATION_NEAR_TERM_PAST_DAYS,
                        BigDecimal.valueOf(scheduling.nearTerm().pastDays()),
                        ProductSetting.SYNCHRONIZATION_NEAR_TERM_FUTURE_DAYS,
                        BigDecimal.valueOf(scheduling.nearTerm().futureDays()),
                        ProductSetting.SYNCHRONIZATION_UPCOMING_PAST_DAYS,
                        BigDecimal.valueOf(scheduling.upcoming().pastDays()),
                        ProductSetting.SYNCHRONIZATION_UPCOMING_FUTURE_DAYS,
                        BigDecimal.valueOf(scheduling.upcoming().futureDays())),
                new ProductSettingsService.ScheduledAcquisition(
                        scheduling.enabled(),
                        scheduling.nearTermScheduled(),
                        scheduling.upcomingScheduled()));
    }

    @Bean
    ReleaseBrowsePolicy releaseBrowsePolicy(CatalogueReleaseProperties properties) {
        return new ReleaseBrowsePolicy(properties.releaseGroupLimit());
    }

    @Bean
    CatalogueFreshnessPolicy catalogueFreshnessPolicy(CatalogueReleaseProperties properties) {
        return new CatalogueFreshnessPolicy(properties.freshnessThreshold());
    }

    @Bean
    CatalogueSearchPolicy catalogueSearchPolicy(CatalogueSearchProperties properties) {
        return new CatalogueSearchPolicy(properties.releaseContextLimit());
    }

    /** One IGDB resolver applies ADR-0001 to covers and to featured images alike. */
    @Bean
    IgdbCoverReferenceResolver providerCoverReferenceResolver() {
        return new IgdbCoverReferenceResolver();
    }

    @Bean
    CatalogueCoverPolicy catalogueCoverPolicy(ProviderCoverReferenceResolver coverResolver) {
        return new CatalogueCoverPolicy(coverResolver);
    }

    /** The operator's editorial anticipation lists (UC-023). */
    @Bean
    com.videogameplatform.catalogue.application.administration.EditorialAttentionLists
            editorialAttentionLists(
                    com.videogameplatform.catalogue.application.attention.port
                                    .EditorialAttentionStore
                            store,
                    Clock clock) {
        return new com.videogameplatform.catalogue.application.attention.internal
                .EditorialAttentionService(store, clock);
    }

    /** The operator's Game of the Year editions (UC-029). */
    @Bean
    GameOfTheYearEditions gameOfTheYearEditions(
            GameOfTheYearStore store, EditorialAttentionStore catalogue, Clock clock) {
        return new GameOfTheYearEditionService(store, catalogue, clock);
    }

    /** The operator's evidence about Spanish-developed games (UC-031). */
    @Bean
    SpanishOriginEvidence spanishOriginEvidence(SpanishOriginStore store, Clock clock) {
        return new SpanishOriginService(store, clock);
    }

    /** The public Game of the Year section (UC-029). */
    @Bean
    GetGameOfTheYearUseCase getGameOfTheYearUseCase(
            GameOfTheYearReadPort readPort,
            FeaturedMediaReadPort mediaPort,
            CatalogueCoverPolicy coverPolicy,
            ProviderImageReferenceResolver imageResolver) {
        return new GameOfTheYearService(readPort, mediaPort, coverPolicy, imageResolver);
    }

    @Bean
    BrowseReleasesUseCase browseReleasesUseCase(
            ReleaseBrowseReadPort readPort,
            FeaturedMediaReadPort mediaPort,
            CatalogueCoverPolicy coverPolicy,
            ProviderImageReferenceResolver imageResolver,
            Clock clock,
            ReleaseBrowsePolicy browsePolicy,
            CurrentProductSettings settings) {
        return new ReleaseCatalogueService(
                readPort, mediaPort, coverPolicy, imageResolver, clock, browsePolicy, settings);
    }

    @Bean
    BrowseFeaturedReleasesUseCase browseFeaturedReleasesUseCase(
            FeaturedReleaseReadPort readPort,
            CatalogueCoverPolicy coverPolicy,
            ProviderImageReferenceResolver imageResolver,
            Clock clock,
            ReleaseBrowsePolicy browsePolicy,
            CatalogueFreshnessPolicy freshnessPolicy,
            CurrentProductSettings settings) {
        return new FeaturedReleaseService(
                readPort,
                coverPolicy,
                imageResolver,
                clock,
                browsePolicy,
                freshnessPolicy,
                settings);
    }

    @Bean
    BrowseNextYearHighlightsUseCase browseNextYearHighlightsUseCase(
            FeaturedReleaseReadPort readPort,
            CatalogueCoverPolicy coverPolicy,
            ProviderImageReferenceResolver imageResolver,
            Clock clock,
            ReleaseBrowsePolicy browsePolicy,
            CatalogueFreshnessPolicy freshnessPolicy,
            CurrentProductSettings settings) {
        var featured =
                new FeaturedReleaseService(
                        readPort,
                        coverPolicy,
                        imageResolver,
                        clock,
                        browsePolicy,
                        freshnessPolicy,
                        settings);
        return featured::browseNextYear;
    }

    @Bean
    BrowseUpcomingHighlightsUseCase browseUpcomingHighlightsUseCase(
            UpcomingHighlightsReadPort readPort,
            CatalogueCoverPolicy coverPolicy,
            ProviderImageReferenceResolver imageResolver,
            Clock clock,
            CatalogueFreshnessPolicy freshnessPolicy,
            CurrentProductSettings settings) {
        return new UpcomingHighlightsService(
                readPort, coverPolicy, imageResolver, clock, freshnessPolicy, settings);
    }

    /** The calendar reaches the same future as featured months: one months-forward setting. */
    @Bean
    BrowseReleaseCalendarUseCase browseReleaseCalendarUseCase(
            ReleaseCalendarReadPort readPort, Clock clock, CurrentProductSettings settings) {
        return new ReleaseCalendarService(readPort, clock, settings);
    }

    @Bean
    SearchCatalogueUseCase searchCatalogueUseCase(
            GameSearchReadPort readPort,
            CatalogueCoverPolicy coverPolicy,
            Clock clock,
            CatalogueSearchPolicy searchPolicy) {
        return new CatalogueSearchService(readPort, coverPolicy, clock, searchPolicy);
    }

    @Bean
    com.videogameplatform.catalogue.application.rankings.RankGamesUseCase rankGamesUseCase(
            com.videogameplatform.catalogue.application.rankings.port.GameRankingReadPort readPort,
            CatalogueCoverPolicy coverPolicy,
            Clock clock,
            CurrentProductSettings settings) {
        return new com.videogameplatform.catalogue.application.rankings.internal.GameRankingService(
                readPort, coverPolicy, clock, settings);
    }

    @Bean
    com.videogameplatform.catalogue.application.platformgames.BrowsePlatformGamesUseCase
            browsePlatformGamesUseCase(
                    com.videogameplatform.catalogue.application.platformgames.port
                                    .PlatformGamesReadPort
                            readPort,
                    CatalogueCoverPolicy coverPolicy,
                    Clock clock,
                    CurrentProductSettings settings) {
        return new com.videogameplatform.catalogue.application.platformgames.internal
                .PlatformGamesService(readPort, coverPolicy, clock, settings);
    }

    @Bean
    com.videogameplatform.catalogue.application.preferences.ListPlatformsUseCase
            listPlatformsUseCase(
                    com.videogameplatform.catalogue.application.preferences.port
                                    .SelectablePlatformsReadPort
                            read) {
        return new com.videogameplatform.catalogue.application.preferences.internal
                .PlatformListService(read);
    }

    /** One service answers both preferred-platform contracts for the session's own user. */
    @Bean
    com.videogameplatform.catalogue.application.preferences.internal.PlatformPreferencesService
            platformPreferencesService(
                    com.videogameplatform.catalogue.application.preferences.port
                                    .PlatformPreferenceStore
                            store,
                    Clock clock) {
        return new com.videogameplatform.catalogue.application.preferences.internal
                .PlatformPreferencesService(store, clock);
    }

    @Bean
    com.videogameplatform.catalogue.application.sharing.GetSharePreviewUseCase sharePreviewUseCase(
            com.videogameplatform.catalogue.application.sharing.port.SharePreviewReadPort read,
            com.videogameplatform.catalogue.application.sharing.port.ProviderShareCoverResolver
                    covers,
            com.videogameplatform.catalogue.application.cover.port.ProviderCoverReferenceResolver
                    pageCovers) {
        return new com.videogameplatform.catalogue.application.sharing.internal.SharePreviewService(
                read, covers, pageCovers);
    }

    @Bean
    GetGameDetailsUseCase getGameDetailsUseCase(
            GameDetailsReadPort readPort,
            CatalogueCoverPolicy coverPolicy,
            ProviderImageReferenceResolver imageResolver,
            Clock clock) {
        return new GameDetailsService(readPort, coverPolicy, imageResolver, clock);
    }

    @Bean
    com.videogameplatform.catalogue.application.wishlist.Wishlist wishlist(
            com.videogameplatform.catalogue.application.wishlist.port.WishlistStore store,
            CatalogueCoverPolicy coverPolicy,
            Clock clock) {
        return new com.videogameplatform.catalogue.application.wishlist.internal.WishlistService(
                store, coverPolicy, clock);
    }

    @Bean
    com.videogameplatform.catalogue.application.wishlist.WishlistNotifications
            wishlistNotifications(
                    com.videogameplatform.catalogue.application.wishlist.port
                                    .WishlistNotificationStore
                            store,
                    CatalogueCoverPolicy coverPolicy,
                    Clock clock) {
        return new com.videogameplatform.catalogue.application.wishlist.internal
                .WishlistNotificationService(store, coverPolicy, clock);
    }

    @Bean
    com.videogameplatform.catalogue.application.wishlist.GameLibrary gameLibrary(
            com.videogameplatform.catalogue.application.wishlist.port.GameLibraryStore store,
            com.videogameplatform.catalogue.application.wishlist.Wishlist wishlist,
            CatalogueCoverPolicy coverPolicy,
            Clock clock) {
        return new com.videogameplatform.catalogue.application.wishlist.internal.GameLibraryService(
                store, wishlist, coverPolicy, clock);
    }
}
