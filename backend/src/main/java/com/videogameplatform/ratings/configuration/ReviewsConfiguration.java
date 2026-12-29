package com.videogameplatform.ratings.configuration;

import com.videogameplatform.catalogue.application.details.GetGameDetailsUseCase;
import com.videogameplatform.ratings.adapter.email.SmtpReviewNotice;
import com.videogameplatform.ratings.adapter.observability.ReviewActivityMetrics;
import com.videogameplatform.ratings.adapter.persistence.JdbcReviewNoticeStore;
import com.videogameplatform.ratings.adapter.persistence.JdbcReviewStore;
import com.videogameplatform.ratings.application.GetRatingContextUseCase;
import com.videogameplatform.ratings.application.port.GameListingProjection;
import com.videogameplatform.ratings.application.reviews.ReviewNotices;
import com.videogameplatform.ratings.application.reviews.internal.PlayerReviewsService;
import com.videogameplatform.ratings.configuration.RatingsConfiguration.RatingJdbcExecution;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.time.Clock;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class ReviewsConfiguration {

    @Bean
    PlayerReviewsService playerReviewsService(
            RatingJdbcExecution execution,
            PlatformTransactionManager manager,
            RatingJdbcProperties properties,
            MeterRegistry registry,
            GetGameDetailsUseCase games,
            GetRatingContextUseCase ratingContext,
            GameListingProjection listing,
            Clock clock) {
        var read = new TransactionTemplate(manager);
        read.setReadOnly(true);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read.setTimeout(properties.operationTimeoutSeconds());
        return new PlayerReviewsService(
                new JdbcReviewStore(
                        execution.jdbc(),
                        execution.transaction(),
                        read,
                        new ReviewActivityMetrics(registry)),
                games,
                ratingContext,
                listing,
                clock);
    }

    @Bean
    ReviewModerationRetention reviewModerationRetention(RatingJdbcExecution execution) {
        return new ReviewModerationRetention(execution.jdbc().getJdbcOperations());
    }

    record ReviewModerationRetention(JdbcOperations jdbc) {
        @Scheduled(initialDelay = 60_000, fixedDelay = 3_600_000)
        public void purgeExpiredBatch() {
            jdbc.execute("SELECT ratings.prune_review_moderation()");
        }
    }

    /** SMTP waits never delay the other scheduled work. */
    @Bean
    @ConditionalOnProperty(name = "feedback.enabled", havingValue = "true")
    ThreadPoolTaskScheduler reviewNoticeTaskScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("review-notice-");
        return scheduler;
    }

    /** The owner's notices reuse the mailbox and relay that already receive visitor feedback. */
    @Bean
    @ConditionalOnProperty(name = "feedback.enabled", havingValue = "true")
    ReviewNoticeScheduler reviewNoticeScheduler(
            RatingJdbcExecution execution,
            JavaMailSender mail,
            MeterRegistry registry,
            Clock clock,
            @Value("${feedback.from}") String from,
            @Value("${feedback.inbox}") String inbox,
            @Value("${wishlist-email.origin}") String publicOrigin) {
        var origin = URI.create(publicOrigin);
        return new ReviewNoticeScheduler(
                new ReviewNotices(
                        new JdbcReviewNoticeStore(execution.jdbc(), execution.transaction()),
                        new SmtpReviewNotice(
                                mail,
                                from,
                                inbox,
                                origin.getScheme() + "://" + origin.getRawAuthority()),
                        clock),
                registry);
    }

    static final class ReviewNoticeScheduler {
        private final ReviewNotices notices;
        private final MeterRegistry registry;

        ReviewNoticeScheduler(ReviewNotices notices, MeterRegistry registry) {
            this.notices = notices;
            this.registry = registry;
            count(ReviewNotices.Outcome.SENT, 0);
            count(ReviewNotices.Outcome.FAILED, 0);
        }

        @Scheduled(
                initialDelay = 30_000,
                fixedDelay = 30_000,
                scheduler = "reviewNoticeTaskScheduler")
        public void send() {
            var outcome = notices.sendDue();
            if (outcome != ReviewNotices.Outcome.IDLE) {
                count(outcome, 1);
            }
        }

        private void count(ReviewNotices.Outcome outcome, int amount) {
            registry.counter(
                            "ratings.review.notice",
                            "outcome",
                            outcome.name().toLowerCase(Locale.ROOT))
                    .increment(amount);
        }
    }
}
