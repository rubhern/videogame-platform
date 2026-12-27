package com.videogameplatform.ratings.configuration;

import com.videogameplatform.catalogue.application.details.GetGameDetailsUseCase;
import com.videogameplatform.catalogue.application.releases.RecordCommunityScoresUseCase;
import com.videogameplatform.catalogue.application.wishlist.RecordRatedGamesUseCase;
import com.videogameplatform.ratings.adapter.observability.RatingActivityMetrics;
import com.videogameplatform.ratings.adapter.persistence.CommunityScoreBackfill;
import com.videogameplatform.ratings.adapter.persistence.JdbcPersonalRatingStore;
import com.videogameplatform.ratings.adapter.persistence.JdbcRatingStatisticsReadAdapter;
import com.videogameplatform.ratings.adapter.persistence.JdbcRecentRatingCounts;
import com.videogameplatform.ratings.adapter.persistence.RatedGameBackfill;
import com.videogameplatform.ratings.application.GetRatingContextUseCase;
import com.videogameplatform.ratings.application.RecentRatingCounts;
import com.videogameplatform.ratings.application.internal.PersonalRatingService;
import com.videogameplatform.ratings.application.internal.RatingContextService;
import com.videogameplatform.ratings.application.port.PersonalRatingStore;
import com.videogameplatform.ratings.application.port.RatingStatisticsReadPort;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RatingJdbcProperties.class)
@EnableScheduling
class RatingsConfiguration {
    @Bean
    ActivationRetention activationRetention(RatingJdbcExecution execution) {
        return new ActivationRetention(execution.jdbc().getJdbcOperations());
    }

    record ActivationRetention(org.springframework.jdbc.core.JdbcOperations jdbc) {
        @Scheduled(fixedDelay = 60_000)
        public void purgeExpiredBatch() {
            jdbc.execute("SELECT ratings.prune_weekly_first_ratings()");
        }
    }

    @Bean
    com.videogameplatform.ratings.application.ExportPersonalRatings exportPersonalRatings(
            RatingJdbcExecution execution) {
        return new com.videogameplatform.ratings.adapter.persistence.JdbcRatingExport(
                execution.jdbc());
    }

    @Bean
    com.videogameplatform.ratings.adapter.persistence.JdbcGameListingProjection
            gameListingProjection(
                    RatingJdbcExecution execution,
                    com.videogameplatform.catalogue.application.details.GetGameListingUseCase
                            games) {
        return new com.videogameplatform.ratings.adapter.persistence.JdbcGameListingProjection(
                execution.jdbc(), execution.transaction(), games);
    }

    @Bean
    com.videogameplatform.ratings.application.ListPersonalRatingsUseCase listPersonalRatings(
            RatingJdbcExecution execution,
            PlatformTransactionManager manager,
            RatingJdbcProperties properties) {
        return new com.videogameplatform.ratings.application.internal.PersonalRatingsService(
                personalRatingsRead(execution, manager, properties));
    }

    @Bean
    com.videogameplatform.ratings.application.ListShareableRatings listShareableRatings(
            RatingJdbcExecution execution,
            PlatformTransactionManager manager,
            RatingJdbcProperties properties) {
        return personalRatingsRead(execution, manager, properties);
    }

    private static com.videogameplatform.ratings.adapter.persistence.JdbcPersonalRatingsReadAdapter
            personalRatingsRead(
                    RatingJdbcExecution execution,
                    PlatformTransactionManager manager,
                    RatingJdbcProperties properties) {
        var read = new TransactionTemplate(manager);
        read.setReadOnly(true);
        read.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read.setTimeout(properties.operationTimeoutSeconds());
        return new com.videogameplatform.ratings.adapter.persistence.JdbcPersonalRatingsReadAdapter(
                execution.jdbc(), read);
    }

    @Bean
    com.videogameplatform.ratings.application.GetPersonalRatingInsightsUseCase
            personalRatingInsights(
                    RatingJdbcExecution execution,
                    PlatformTransactionManager manager,
                    RatingJdbcProperties properties,
                    Clock clock) {
        var read = new TransactionTemplate(manager);
        read.setReadOnly(true);
        read.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read.setTimeout(properties.operationTimeoutSeconds());
        return new com.videogameplatform.ratings.application.internal.PersonalRatingInsightsService(
                new com.videogameplatform.ratings.adapter.persistence
                        .JdbcPersonalRatingInsightsReadAdapter(execution.jdbc(), read),
                clock);
    }

    @Bean
    RatingJdbcExecution ratingJdbcExecution(
            DataSource dataSource,
            PlatformTransactionManager transactionManager,
            RatingJdbcProperties properties) {
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(properties.operationTimeoutSeconds());
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setTimeout(properties.operationTimeoutSeconds());
        return new RatingJdbcExecution(new NamedParameterJdbcTemplate(jdbc), transaction);
    }

    @Bean
    com.videogameplatform.ratings.application.GetRatingSummariesUseCase ratingSummaries(
            RatingJdbcExecution execution) {
        return new com.videogameplatform.ratings.application.internal.RatingSummariesService(
                new com.videogameplatform.ratings.adapter.persistence
                        .JdbcRatingSummariesReadAdapter(execution.jdbc()));
    }

    @Bean
    RatingStatisticsReadPort ratingStatisticsReadPort(
            RatingJdbcExecution execution,
            PlatformTransactionManager manager,
            RatingJdbcProperties properties) {
        // The community and platform readings come from one snapshot.
        var read = new TransactionTemplate(manager);
        read.setReadOnly(true);
        read.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read.setTimeout(properties.operationTimeoutSeconds());
        return new JdbcRatingStatisticsReadAdapter(execution.jdbc(), read);
    }

    @Bean
    PersonalRatingStore personalRatingStore(
            RatingJdbcExecution execution,
            MeterRegistry registry,
            RecordCommunityScoresUseCase communityScores,
            RecordRatedGamesUseCase ratedGames) {
        return new JdbcPersonalRatingStore(
                execution.jdbc(),
                execution.transaction(),
                new RatingActivityMetrics(registry),
                communityScores,
                ratedGames);
    }

    @Bean
    RatedGameBackfill ratedGameBackfill(
            RatingJdbcExecution execution, RecordRatedGamesUseCase ratedGames) {
        return new RatedGameBackfill(execution.jdbc(), execution.transaction(), ratedGames);
    }

    @Bean
    CommunityScoreBackfill communityScoreBackfill(
            RatingJdbcExecution execution, RecordCommunityScoresUseCase communityScores) {
        return new CommunityScoreBackfill(
                execution.jdbc(), execution.transaction(), communityScores);
    }

    @Bean
    GetRatingContextUseCase getRatingContextUseCase(RatingStatisticsReadPort statistics) {
        return new RatingContextService(statistics);
    }

    @Bean
    PersonalRatingService personalRatingService(
            PersonalRatingStore ratings,
            GetGameDetailsUseCase games,
            Clock clock,
            com.videogameplatform.ratings.application.port.GameListingProjection listing) {
        return new PersonalRatingService(ratings, games, clock, listing);
    }

    @Bean
    RecentRatingCounts recentRatingCounts(RatingJdbcExecution execution) {
        return new JdbcRecentRatingCounts(execution.jdbc());
    }

    record RatingJdbcExecution(NamedParameterJdbcTemplate jdbc, TransactionTemplate transaction) {}
}
