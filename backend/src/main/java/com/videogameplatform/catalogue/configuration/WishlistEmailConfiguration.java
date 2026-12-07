package com.videogameplatform.catalogue.configuration;

import com.videogameplatform.catalogue.adapter.email.SmtpWishlistEmail;
import com.videogameplatform.catalogue.adapter.email.WishlistEmailScheduler;
import com.videogameplatform.catalogue.adapter.persistence.releases.JdbcWishlistEmailStore;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail;
import com.videogameplatform.identity.application.AccountDeletionStore;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.time.Clock;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class WishlistEmailConfiguration {
    @Bean
    WishlistEmail wishlistEmail(
            CataloguePersistenceConfiguration.CatalogueReadExecution reads,
            PlatformTransactionManager transactions,
            Clock clock,
            @Value("${wishlist-email.enabled}") boolean enabled) {
        var claims = new TransactionTemplate(transactions);
        claims.setTimeout(5);
        var sends = new TransactionTemplate(transactions);
        sends.setTimeout(20);
        return new WishlistEmail(
                new JdbcWishlistEmailStore(reads.jdbcOperations(), claims, sends), clock, enabled);
    }

    @Bean
    @ConditionalOnProperty(name = "wishlist-email.enabled", havingValue = "true")
    ThreadPoolTaskScheduler wishlistEmailTaskScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("wishlist-email-");
        return scheduler;
    }

    @Bean
    @ConditionalOnProperty(name = "wishlist-email.enabled", havingValue = "true")
    WishlistEmailScheduler wishlistEmailScheduler(
            WishlistEmail email,
            AccountDeletionStore erasure,
            JavaMailSender sender,
            MeterRegistry meters,
            @Value("${wishlist-email.origin}") String publicOrigin,
            @Value("${feedback.from}") String from) {
        var origin = URI.create(publicOrigin);
        if (!Set.of("http", "https").contains(origin.getScheme())
                || origin.getHost() == null
                || origin.getRawUserInfo() != null
                || origin.getRawQuery() != null
                || origin.getRawFragment() != null
                || !Set.of("", "/").contains(origin.getPath())
                || ("http".equals(origin.getScheme())
                        && !Set.of("localhost", "127.0.0.1").contains(origin.getHost()))
                || from.isBlank()) {
            throw new IllegalStateException(
                    "Wishlist email requires an HTTPS origin and configured relay sender");
        }
        String base = origin.getScheme() + "://" + origin.getRawAuthority();
        return new WishlistEmailScheduler(
                email, erasure, new SmtpWishlistEmail(sender, base, from), meters);
    }
}
