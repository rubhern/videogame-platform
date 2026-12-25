package com.videogameplatform.catalogue.configuration;

import com.videogameplatform.catalogue.adapter.persistence.attention.JdbcStoredAttentionStore;
import com.videogameplatform.catalogue.application.attention.ReconcileStoredAttentionUseCase;
import com.videogameplatform.catalogue.application.attention.internal.StoredAttentionService;
import com.videogameplatform.catalogue.application.settings.CurrentProductSettings;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Keeps the stored attention of Explorar catálogo current in the background (ATT-010). */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class StoredAttentionConfiguration {

    /** No visitor waits for a batch, so it may outlast the read timeout under load. */
    private static final int STATEMENT_TIMEOUT_SECONDS = 30;

    @Bean
    ReconcileStoredAttentionUseCase reconcileStoredAttentionUseCase(
            DataSource dataSource, CurrentProductSettings settings, Clock clock) {
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(STATEMENT_TIMEOUT_SECONDS);
        return new StoredAttentionService(
                new JdbcStoredAttentionStore(new NamedParameterJdbcTemplate(jdbc)),
                settings,
                clock);
    }

    @Bean
    StoredAttentionSchedule storedAttentionSchedule(ReconcileStoredAttentionUseCase attention) {
        return new StoredAttentionSchedule(attention);
    }

    record StoredAttentionSchedule(ReconcileStoredAttentionUseCase attention) {
        @Scheduled(initialDelay = 10_000, fixedDelay = 10_000)
        public void reconcile() {
            attention.reconcile();
        }
    }
}
