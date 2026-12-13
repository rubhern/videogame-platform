package com.videogameplatform.catalogue.application.synchronization.port;

import com.videogameplatform.catalogue.application.administration.HistoricalSynchronization.CoveredMonths;
import com.videogameplatform.catalogue.application.administration.HistoricalSynchronization.State;
import com.videogameplatform.catalogue.application.administration.HistoricalSynchronization.Status;
import com.videogameplatform.catalogue.application.synchronization.CatalogueSynchronizationReport;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/** PostgreSQL target, checkpoint and cross-instance orchestration exclusion. */
public interface HistoricalBackfillStore {
    Optional<Lease> acquire();

    Optional<Lease> acquireScheduledTurn();

    boolean scheduledTurnPending();

    Status status(Instant now);

    boolean create(UUID id, LocalDate from, LocalDate to, CoveredMonths coveredMonths, Instant now);

    boolean resume(UUID id, Instant now);

    void stop(UUID id, Instant now);

    boolean requestCancellation(UUID id, Instant now);

    /** Requires lease ownership. Keeps the target while its linked run is still open. */
    void finishCancellation(UUID id);

    void state(UUID id, UUID executionId, State state, String reason, Instant now);

    void attach(UUID id, UUID executionId, UUID runId, LocalDate to, Instant now);

    void advance(
            UUID id,
            UUID executionId,
            LocalDate next,
            boolean skipped,
            CatalogueSynchronizationReport report,
            Instant now);

    /** Whether the whole period was scanned under the current {@link ImportPolicyRevision}. */
    boolean covered(LocalDate from, LocalDate to);

    void progress(UUID runId, CatalogueSynchronizationReport.Counters counters, Instant now);

    /** Session advisory lock released even on process death; no database transaction spans work. */
    interface Lease extends AutoCloseable {
        void check();

        @Override
        void close();
    }
}
