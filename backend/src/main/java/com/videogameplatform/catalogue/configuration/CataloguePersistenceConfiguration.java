package com.videogameplatform.catalogue.configuration;

import com.videogameplatform.catalogue.adapter.persistence.awards.JdbcGameOfTheYearReadAdapter;
import com.videogameplatform.catalogue.adapter.persistence.awards.JdbcGameOfTheYearStore;
import com.videogameplatform.catalogue.adapter.persistence.origin.JdbcSpanishOriginStore;
import com.videogameplatform.catalogue.adapter.persistence.releases.JdbcFeaturedMediaReadAdapter;
import com.videogameplatform.catalogue.adapter.persistence.releases.JdbcFeaturedReleaseReadAdapter;
import com.videogameplatform.catalogue.adapter.persistence.releases.JdbcReleaseBrowseReadAdapter;
import com.videogameplatform.catalogue.adapter.persistence.releases.JdbcReleaseCalendarReadAdapter;
import com.videogameplatform.catalogue.adapter.persistence.releases.JdbcUpcomingHighlightsReadAdapter;
import com.videogameplatform.catalogue.adapter.persistence.search.JdbcGameSearchReadAdapter;
import com.videogameplatform.catalogue.application.awards.port.GameOfTheYearReadPort;
import com.videogameplatform.catalogue.application.awards.port.GameOfTheYearStore;
import com.videogameplatform.catalogue.application.details.port.GameDetailsReadPort;
import com.videogameplatform.catalogue.application.origin.port.SpanishOriginStore;
import com.videogameplatform.catalogue.application.releases.port.FeaturedMediaReadPort;
import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort;
import com.videogameplatform.catalogue.application.releases.port.ReleaseBrowseReadPort;
import com.videogameplatform.catalogue.application.releases.port.ReleaseCalendarReadPort;
import com.videogameplatform.catalogue.application.releases.port.UpcomingHighlightsReadPort;
import com.videogameplatform.catalogue.application.search.port.GameSearchReadPort;
import javax.sql.DataSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Composition root for catalogue persistence adapters and their execution policy. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CatalogueJdbcProperties.class)
class CataloguePersistenceConfiguration {
    /**
     * The store of the operator's editorial anticipation lists (UC-023). Lookups and writes are
     * bounded by one file's fifty entries; a load commits as one transaction.
     */
    @Bean
    com.videogameplatform.catalogue.application.attention.port.EditorialAttentionStore
            editorialAttentionStore(
                    DataSource dataSource,
                    PlatformTransactionManager transactionManager,
                    CatalogueJdbcProperties properties) {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.setQueryTimeout(properties.readTimeoutSeconds());
        TransactionTemplate writeTransaction = new TransactionTemplate(transactionManager);
        writeTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        writeTransaction.setTimeout(properties.readTimeoutSeconds());
        return new com.videogameplatform.catalogue.adapter.persistence.attention
                .JdbcEditorialAttentionStore(
                new NamedParameterJdbcTemplate(jdbcTemplate), writeTransaction);
    }

    /** The operator's Game of the Year editions (UC-029); a load commits as one transaction. */
    @Bean
    GameOfTheYearStore gameOfTheYearStore(
            DataSource dataSource,
            PlatformTransactionManager transactionManager,
            CatalogueJdbcProperties properties) {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.setQueryTimeout(properties.readTimeoutSeconds());
        TransactionTemplate writeTransaction = new TransactionTemplate(transactionManager);
        writeTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        writeTransaction.setTimeout(properties.readTimeoutSeconds());
        return new JdbcGameOfTheYearStore(
                new NamedParameterJdbcTemplate(jdbcTemplate), writeTransaction);
    }

    /** The operator's evidence about Spanish-developed games (UC-031). */
    @Bean
    SpanishOriginStore spanishOriginStore(
            DataSource dataSource,
            PlatformTransactionManager transactionManager,
            CatalogueJdbcProperties properties) {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.setQueryTimeout(properties.readTimeoutSeconds());
        TransactionTemplate writeTransaction = new TransactionTemplate(transactionManager);
        writeTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        writeTransaction.setTimeout(properties.readTimeoutSeconds());
        return new JdbcSpanishOriginStore(
                new NamedParameterJdbcTemplate(jdbcTemplate), writeTransaction);
    }

    @Bean
    GameOfTheYearReadPort gameOfTheYearReadPort(CatalogueReadExecution execution) {
        return new JdbcGameOfTheYearReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    com.videogameplatform.catalogue.application.preferences.ExportPlatformPreferences
            exportPlatformPreferences(
                    CatalogueReadExecution execution,
                    com.videogameplatform.catalogue.application.preferences.port
                                    .PlatformPreferenceStore
                            store) {
        return new com.videogameplatform.catalogue.adapter.persistence.preferences
                .JdbcPreferenceExport(execution.jdbcOperations(), store);
    }

    @Bean
    com.videogameplatform.catalogue.application.details.port.GameListingReadPort
            gameListingReadPort(CatalogueReadExecution execution) {
        return new com.videogameplatform.catalogue.adapter.persistence.details
                .JdbcGameListingReadAdapter(execution.jdbcOperations());
    }

    @Bean
    com.videogameplatform.catalogue.application.sharing.port.SharePreviewReadPort
            sharePreviewReadPort(CatalogueReadExecution execution) {
        return new com.videogameplatform.catalogue.adapter.persistence.sharing
                .JdbcSharePreviewReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    CatalogueReadExecution catalogueReadExecution(
            DataSource dataSource,
            PlatformTransactionManager transactionManager,
            CatalogueJdbcProperties properties) {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.setQueryTimeout(properties.readTimeoutSeconds());

        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        transaction.setTimeout(properties.readTimeoutSeconds());

        return new CatalogueReadExecution(
                new NamedParameterJdbcTemplate(jdbcTemplate), transaction);
    }

    @Bean
    com.videogameplatform.catalogue.application.releases.port.ExternalPlayerScoresReadPort
            externalPlayerScoresReadPort(CatalogueReadExecution execution) {
        return new com.videogameplatform.catalogue.adapter.persistence.releases
                .JdbcExternalPlayerScoresReadAdapter(execution.jdbcOperations());
    }

    /**
     * The projection writes inside the Ratings transaction that changes a score, so it takes the
     * caller's transaction rather than the read-only execution policy.
     */
    @Bean
    com.videogameplatform.catalogue.application.releases.port.CommunityScoreStore
            communityScoreStore(DataSource dataSource, CatalogueJdbcProperties properties) {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.setQueryTimeout(properties.readTimeoutSeconds());
        return new com.videogameplatform.catalogue.adapter.persistence.releases
                .JdbcCommunityScoreStore(new NamedParameterJdbcTemplate(jdbcTemplate));
    }

    /** Like the community scores, the rated-games projection joins the Ratings write. */
    @Bean
    com.videogameplatform.catalogue.application.wishlist.port.RatedGameStore ratedGameStore(
            DataSource dataSource, CatalogueJdbcProperties properties) {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.setQueryTimeout(properties.readTimeoutSeconds());
        return new com.videogameplatform.catalogue.adapter.persistence.wishlist.JdbcRatedGameStore(
                new NamedParameterJdbcTemplate(jdbcTemplate));
    }

    @Bean
    MonthlyReturnRetention monthlyReturnRetention(
            DataSource dataSource, CatalogueJdbcProperties properties) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(properties.readTimeoutSeconds());
        return new MonthlyReturnRetention(jdbc);
    }

    record MonthlyReturnRetention(JdbcTemplate jdbc) {
        @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60_000)
        public void purgeExpiredBatch() {
            jdbc.execute("SELECT catalogue.prune_monthly_return()");
        }
    }

    @Bean
    ReleaseBrowseReadPort releaseBrowseReadPort(CatalogueReadExecution execution) {
        return new JdbcReleaseBrowseReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    FeaturedMediaReadPort featuredMediaReadPort(CatalogueReadExecution execution) {
        return new JdbcFeaturedMediaReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    ReleaseCalendarReadPort releaseCalendarReadPort(CatalogueReadExecution execution) {
        return new JdbcReleaseCalendarReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    FeaturedReleaseReadPort featuredReleaseReadPort(CatalogueReadExecution execution) {
        return new JdbcFeaturedReleaseReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    UpcomingHighlightsReadPort upcomingHighlightsReadPort(CatalogueReadExecution execution) {
        return new JdbcUpcomingHighlightsReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    GameSearchReadPort gameSearchReadPort(CatalogueReadExecution execution) {
        return new JdbcGameSearchReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    com.videogameplatform.catalogue.application.rankings.port.GameRankingReadPort
            gameRankingReadPort(CatalogueReadExecution execution) {
        return new com.videogameplatform.catalogue.adapter.persistence.rankings
                .JdbcGameRankingReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    com.videogameplatform.catalogue.application.platformgames.port.PlatformGamesReadPort
            platformGamesReadPort(CatalogueReadExecution execution) {
        return new com.videogameplatform.catalogue.adapter.persistence.platformgames
                .JdbcPlatformGamesReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    com.videogameplatform.catalogue.application.details.port.IndexableGamesReadPort
            indexableGamesReadPort(CatalogueReadExecution execution) {
        return new com.videogameplatform.catalogue.adapter.persistence.details
                .JdbcIndexableGamesReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    GameDetailsReadPort gameDetailsReadPort(CatalogueReadExecution execution) {
        return new com.videogameplatform.catalogue.adapter.persistence.details
                .JdbcGameDetailsReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    com.videogameplatform.catalogue.application.preferences.port.SelectablePlatformsReadPort
            selectablePlatformsReadPort(CatalogueReadExecution execution) {
        return new com.videogameplatform.catalogue.adapter.persistence.preferences
                .JdbcSelectablePlatformsReadAdapter(
                execution.jdbcOperations(), execution.readTransaction());
    }

    /**
     * Personal preferred platforms read in the shared read-only policy and replace their whole set
     * in one bounded read-write transaction of their own.
     */
    @Bean
    com.videogameplatform.catalogue.application.preferences.port.PlatformPreferenceStore
            platformPreferenceStore(
                    CatalogueReadExecution execution,
                    PlatformTransactionManager transactionManager,
                    CatalogueJdbcProperties properties) {
        TransactionTemplate write = new TransactionTemplate(transactionManager);
        write.setTimeout(properties.readTimeoutSeconds());
        return new com.videogameplatform.catalogue.adapter.persistence.preferences
                .JdbcPlatformPreferenceStore(
                execution.jdbcOperations(), execution.readTransaction(), write);
    }

    /**
     * The operator's product settings (UC-024): reads share the read-only policy; an update is one
     * bounded read-committed transaction serialized by the revision row lock.
     */
    @Bean
    com.videogameplatform.catalogue.application.settings.port.ProductSettingStore
            productSettingStore(
                    CatalogueReadExecution execution,
                    PlatformTransactionManager transactionManager,
                    CatalogueJdbcProperties properties) {
        TransactionTemplate write = new TransactionTemplate(transactionManager);
        write.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        write.setTimeout(properties.readTimeoutSeconds());
        return new com.videogameplatform.catalogue.adapter.persistence.settings
                .JdbcProductSettingStore(
                execution.jdbcOperations(), execution.readTransaction(), write);
    }

    @Bean
    com.videogameplatform.catalogue.application.wishlist.port.WishlistNotificationStore
            wishlistNotificationStore(CatalogueReadExecution execution) {
        return new com.videogameplatform.catalogue.adapter.persistence.releases
                .JdbcWishlistNotificationStore(
                execution.jdbcOperations(), execution.readTransaction());
    }

    @Bean
    com.videogameplatform.catalogue.application.wishlist.port.WishlistStore wishlistStore(
            CatalogueReadExecution execution,
            PlatformTransactionManager transactionManager,
            CatalogueJdbcProperties properties) {
        TransactionTemplate writes = new TransactionTemplate(transactionManager);
        writes.setTimeout(properties.readTimeoutSeconds());
        return new com.videogameplatform.catalogue.adapter.persistence.wishlist.JdbcWishlistStore(
                execution.jdbcOperations(), execution.readTransaction(), writes);
    }

    @Bean
    com.videogameplatform.catalogue.application.wishlist.port.GameLibraryStore gameLibraryStore(
            CatalogueReadExecution execution,
            PlatformTransactionManager transactionManager,
            CatalogueJdbcProperties properties) {
        TransactionTemplate writes = new TransactionTemplate(transactionManager);
        writes.setTimeout(properties.readTimeoutSeconds());
        return new com.videogameplatform.catalogue.adapter.persistence.wishlist
                .JdbcGameLibraryStore(
                execution.jdbcOperations(), execution.readTransaction(), writes);
    }

    /** Shared read-only, bounded-timeout execution policy for every catalogue query. */
    record CatalogueReadExecution(
            NamedParameterJdbcTemplate jdbcOperations, TransactionTemplate readTransaction) {}
}
