package com.videogameplatform.catalogue.application.synchronization.internal;

import com.videogameplatform.catalogue.application.synchronization.CatalogueSynchronizationReport;
import com.videogameplatform.catalogue.application.synchronization.CatalogueSynchronizationReport.Counters;
import com.videogameplatform.catalogue.application.synchronization.CatalogueSynchronizationRequest;
import com.videogameplatform.catalogue.application.synchronization.OwnedRun;
import com.videogameplatform.catalogue.application.synchronization.SynchronizationOutcome;
import com.videogameplatform.catalogue.application.synchronization.SynchronizationStart;
import com.videogameplatform.catalogue.application.synchronization.SynchronizeCatalogueUseCase;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.AttentionBatch;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.CompanyOriginBatch;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.LogoBatch;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderAttention;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderImage;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderRelease;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderWork;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderWorkBatch;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ReleasePage;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.CoverSelection;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.DetailsWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.ExternalScoreWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.FeaturedEvidenceWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.FeaturedMediaWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.GameState;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.GameWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.MediaWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.PlannedRelease;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.PublishedRelease;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.ReleaseWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.WriteResult;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderCallStatistics;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderMappingFailure;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderRequestException;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizationProgress;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizationProgress.Failure;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizationProgress.GameResult;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizationProgress.Run;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizationProgress.Stage;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizationWriteException;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizedGameIdentity;
import com.videogameplatform.catalogue.domain.CatalogueSlug;
import com.videogameplatform.catalogue.domain.FeaturedMediaPolicy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Synchronizes the complete requested date interval with bounded, in-call provider paging.
 *
 * <p>Progress events report where the run is and why a Game failed; they never change counters,
 * outcomes or the durable report.
 */
public final class CatalogueSynchronizationService implements SynchronizeCatalogueUseCase {
    static final String WORK_NOT_RETURNED = "WORK_NOT_RETURNED";
    static final String TITLE_MISSING = "TITLE_MISSING";
    static final String RELEASE_LIMIT_EXCEEDED = "RELEASE_LIMIT_EXCEEDED";
    static final String DUPLICATE_RELEASE_REFERENCE = "DUPLICATE_RELEASE_REFERENCE";
    static final String RELEASE_TUPLE_CONFLICT = "RELEASE_TUPLE_CONFLICT";
    static final String RECORD_REJECTED = "RECORD_REJECTED";
    static final String UNEXPECTED_FAILURE = "UNEXPECTED_FAILURE";
    static final String STOPPED = "SYNCHRONIZATION_STOPPED";

    /**
     * The worker's own report after its run was abandoned. The store refuses every record of it,
     * so it is returned to the trigger and its telemetry only, never stored.
     */
    static final String OWNERSHIP_LOST = "SYNCHRONIZATION_OWNERSHIP_LOST";

    /** How long a provider answer about a company's country stands before it is read again. */
    static final Duration COMPANY_ORIGIN_VALIDITY = Duration.ofDays(30);

    /** With 500 companies per request, one run catches up a catalogue of 50,000 companies. */
    static final int MAX_COMPANY_REQUESTS_PER_RUN = 100;

    private static final Set<ProviderMappingFailure> BLOCKING_MAPPING_FAILURES =
            Set.of(
                    ProviderMappingFailure.RELEASE_DATE_INVALID,
                    ProviderMappingFailure.RECORD_UNREADABLE);

    private final CatalogueSynchronizationStore store;
    private final CatalogueProviderPort provider;
    private final Clock clock;
    private final SynchronizationPolicy policy;
    private final CoverSelectionPolicy covers;
    private final SynchronizationProgress progress;
    private final BiConsumer<UUID, Runnable> localization;

    public CatalogueSynchronizationService(
            CatalogueSynchronizationStore store,
            CatalogueProviderPort provider,
            Clock clock,
            SynchronizationPolicy policy,
            CoverSelectionPolicy covers,
            SynchronizationProgress progress) {
        this(store, provider, clock, policy, covers, progress, null);
    }

    public CatalogueSynchronizationService(
            CatalogueSynchronizationStore store,
            CatalogueProviderPort provider,
            Clock clock,
            SynchronizationPolicy policy,
            CoverSelectionPolicy covers,
            SynchronizationProgress progress,
            com.videogameplatform.catalogue.application.localization.LocalizeCatalogueUseCase
                    localization) {
        this.store = store;
        this.provider = provider;
        this.clock = clock;
        this.policy = policy;
        this.covers = covers;
        this.progress = progress;
        this.localization =
                localization == null ? (gameId, heartbeat) -> {} : localization::localizeGame;
    }

    @Override
    public CatalogueSynchronizationReport synchronize(CatalogueSynchronizationRequest request) {
        return switch (start(request)) {
            case SynchronizationStart.Started started -> started.run().execute();
            case SynchronizationStart.Skipped skipped -> skipped.report();
        };
    }

    @Override
    public SynchronizationStart start(CatalogueSynchronizationRequest request) {
        Instant started = clock.instant();
        if (!provider.isConfigured()) {
            return new SynchronizationStart.Skipped(
                    SynchronizationStart.Reason.DISABLED,
                    skipped(request, started, "SYNCHRONIZATION_DISABLED", new Counts()));
        }
        Optional<UUID> acquired =
                store.beginRun(provider.providerName(), request, started, policy.abandonRunAfter());
        if (acquired.isEmpty()) {
            return new SynchronizationStart.Skipped(
                    SynchronizationStart.Reason.ALREADY_RUNNING,
                    skipped(request, started, "SYNCHRONIZATION_ALREADY_RUNNING", new Counts()));
        }
        return new SynchronizationStart.Started(
                new AcquiredRun(acquired.orElseThrow(), request, started));
    }

    /** Ownership is held from {@link #start}; exactly one execute or cancel releases it. */
    private final class AcquiredRun implements OwnedRun {
        private final UUID runId;
        private final CatalogueSynchronizationRequest request;
        private final Instant startedAt;
        private final AtomicBoolean claimed = new AtomicBoolean();

        private AcquiredRun(
                UUID runId, CatalogueSynchronizationRequest request, Instant startedAt) {
            this.runId = runId;
            this.request = request;
            this.startedAt = startedAt;
        }

        @Override
        public UUID runId() {
            return runId;
        }

        @Override
        public CatalogueSynchronizationRequest request() {
            return request;
        }

        @Override
        public Instant startedAt() {
            return startedAt;
        }

        @Override
        public CatalogueSynchronizationReport execute() {
            claim();
            return synchronizeOwned(runId, request, startedAt);
        }

        @Override
        public CatalogueSynchronizationReport cancel() {
            claim();
            Counts counts = new Counts();
            counts.failed++;
            CatalogueSynchronizationReport result =
                    report(
                            runId,
                            request,
                            startedAt,
                            SynchronizationOutcome.FAILED,
                            "SYNCHRONIZATION_FAILED",
                            counts);
            // No progress events: the run never started its work, and its caller reports why.
            store.completeRun(result, policy.retainedRuns());
            return result;
        }

        private void claim() {
            if (!claimed.compareAndSet(false, true)) {
                throw new IllegalStateException("The synchronization run was already handled");
            }
        }
    }

    private CatalogueSynchronizationReport synchronizeOwned(
            UUID runId, CatalogueSynchronizationRequest request, Instant started) {
        Counts counts = new Counts();
        Run run = progress.started(runId, request, started, policy.providerPageSize());
        long afterGameId = 0;
        int pageNumber = 0;
        boolean intervalRead = false;
        boolean stopped = false;
        try {
            pages:
            while (true) {
                // Safe points come before each provider page and each Game: the provider call and
                // the Game write in progress always finish, and nothing later starts.
                if (stopRequested(runId)) {
                    stopped = true;
                    break;
                }
                pageNumber++;
                run.pageRequested(pageNumber, counters(counts));
                final ReleasePage page;
                try {
                    page =
                            provider.releaseGames(
                                    request.from(),
                                    request.to(),
                                    afterGameId,
                                    policy.providerPageSize());
                    counts.statistics = counts.statistics.plus(page.statistics());
                    counts.inspected += page.inspected();
                } catch (ProviderRequestException failure) {
                    counts.statistics = counts.statistics.plus(failure.statistics());
                    counts.failed++;
                    run.runFailed(
                            Failure.of(Stage.PROVIDER_PAGE, failure.code().name()),
                            counters(counts));
                    break;
                }
                run.pageFetched(pageNumber, page.gameIds().size(), counters(counts));
                PageEvidence evidence =
                        new PageEvidence(lookUpLogos(pageNumber, page.gameIds(), run, counts));
                Optional<Map<String, ProviderAttention>> attention =
                        lookUpAttention(pageNumber, page.gameIds(), run, counts);
                WorkReader works = new WorkReader(page.gameIds(), counts);
                int position = 0;
                for (String providerId : page.gameIds()) {
                    if (stopRequested(runId)) {
                        stopped = true;
                        break pages;
                    }
                    position++;
                    synchronizeGame(
                            runId,
                            new GameProgress(run, pageNumber, position),
                            providerId,
                            works,
                            started,
                            counts,
                            false,
                            evidence);
                }
                if (attention.isPresent()) {
                    saveAttention(
                            runId,
                            pageNumber,
                            page.gameIds(),
                            attention.orElseThrow(),
                            run,
                            counts);
                }
                store.heartbeat(runId);
                run.pageCompleted(pageNumber, counters(counts));
                afterGameId = page.nextGameId();
                if (page.completed()) {
                    intervalRead = true;
                    break;
                }
            }
            if (stopped) {
                // An operator's stop leaves the interval unread: committed Games stay, nothing
                // is covered, and the result says whether any Game was committed.
                CatalogueSynchronizationReport result =
                        report(runId, request, started, stoppedOutcome(counts), STOPPED, counts);
                store.completeRun(result, policy.retainedRuns());
                run.finished(result);
                return result;
            }
            if (intervalRead) {
                refreshCompanyOrigins(runId, run, counts);
            }
            SynchronizationOutcome outcome = outcome(counts);
            CatalogueSynchronizationReport result =
                    report(
                            runId,
                            request,
                            started,
                            outcome,
                            switch (outcome) {
                                case SUCCEEDED -> "SYNCHRONIZATION_COMPLETED";
                                case PARTIAL ->
                                        intervalRead
                                                ? "SYNCHRONIZATION_COMPLETED_WITH_FAILURES"
                                                : "SYNCHRONIZATION_INTERRUPTED";
                                default -> "SYNCHRONIZATION_FAILED";
                            },
                            counts);
            // A run that read every page covers its interval even when single Games failed: they
            // are counted with the coverage. Paging is by Game, not date, so an interrupted run
            // leaves no complete sub-interval, and a run in which no Game succeeded covers nothing.
            if (intervalRead && outcome != SynchronizationOutcome.FAILED) {
                store.completeCoveredRun(result, policy.retainedRuns());
            } else {
                store.completeRun(result, policy.retainedRuns());
            }
            run.finished(result);
            return result;
        } catch (RuntimeException failure) {
            counts.failed++;
            run.runFailed(runFailure(failure), counters(counts));
            boolean ownershipLost = ownershipLost(failure);
            CatalogueSynchronizationReport result =
                    report(
                            runId,
                            request,
                            started,
                            successfulGames(counts) > 0
                                    ? SynchronizationOutcome.PARTIAL
                                    : SynchronizationOutcome.FAILED,
                            ownershipLost ? OWNERSHIP_LOST : "SYNCHRONIZATION_FAILED",
                            counts);
            // An abandoned run is already finished; the store would refuse its completion.
            if (!ownershipLost) {
                store.completeRun(result, policy.retainedRuns());
            }
            run.finished(result);
            if (!(failure instanceof ProviderRequestException
                    || failure instanceof SynchronizationWriteException)) {
                throw failure;
            }
            return result;
        }
    }

    @Override
    public CatalogueSynchronizationReport repairGames(List<String> providerIds, boolean dryRun) {
        if (providerIds.size() > 100
                || providerIds.stream().distinct().count() != providerIds.size()) {
            throw new IllegalArgumentException(
                    "Repair requires at most 100 unique Game references");
        }
        Instant started = clock.instant();
        var day = started.atZone(java.time.ZoneOffset.UTC).toLocalDate();
        var request = new CatalogueSynchronizationRequest(day, day);
        Counts counts = new Counts();
        if (!provider.isConfigured()) {
            return skipped(request, started, "SYNCHRONIZATION_DISABLED", counts);
        }
        UUID runId = null;
        if (!dryRun) {
            var acquired =
                    store.beginRun(
                            provider.providerName(), request, started, policy.abandonRunAfter());
            if (acquired.isEmpty()) {
                return skipped(request, started, "SYNCHRONIZATION_ALREADY_RUNNING", counts);
            }
            runId = acquired.orElseThrow();
        }
        Run run =
                dryRun
                        ? SynchronizationProgress.NONE.started(
                                null, request, started, providerIds.size())
                        : progress.started(runId, request, started, providerIds.size());
        boolean stopped = false;
        boolean ownershipLost = false;
        try {
            WorkReader works = new WorkReader(providerIds, counts);
            int position = 0;
            for (String id : providerIds) {
                if (!dryRun && stopRequested(runId)) {
                    stopped = true;
                    break;
                }
                // Repair never discovers/imports an unknown Game reference.
                try {
                    if (store.loadGame(id, policy.maxReleasesPerGame()).isEmpty()) {
                        counts.failed++;
                        continue;
                    }
                } catch (SynchronizationWriteException failure) {
                    rethrowIfOwnershipLost(failure);
                    fail(
                            new GameProgress(run, 1, ++position),
                            Failure.of(Stage.PERSISTENCE, failure.reason().name()),
                            failure.game(),
                            counts);
                    continue;
                }
                // Repair has no logo lookup; featured evidence and images arrive with the work.
                synchronizeGame(
                        runId,
                        new GameProgress(run, 1, ++position),
                        id,
                        works,
                        started,
                        counts,
                        dryRun,
                        PageEvidence.NOT_REQUESTED);
            }
        } catch (RuntimeException failure) {
            counts.failed++;
            ownershipLost = ownershipLost(failure);
            run.runFailed(runFailure(failure), counters(counts));
        }
        var result =
                report(
                        runId,
                        request,
                        started,
                        stopped ? stoppedOutcome(counts) : outcome(counts),
                        dryRun
                                ? "CATALOGUE_REPAIR_PREVIEW"
                                : stopped
                                        ? STOPPED
                                        : ownershipLost
                                                ? OWNERSHIP_LOST
                                                : "CATALOGUE_REPAIR_COMPLETED",
                        counts);
        if (!dryRun) {
            if (!ownershipLost) {
                store.completeRun(result, policy.retainedRuns());
            }
            run.finished(result);
        }
        return result;
    }

    /**
     * Reads the logos of one provider page's Games with bounded requests. A failure never fails a
     * Game: every Game of the page keeps its last valid logo and the run goes on.
     */
    private LogoLookup lookUpLogos(int page, List<String> providerIds, Run run, Counts counts) {
        if (providerIds.isEmpty()) {
            return LogoLookup.complete(Map.of());
        }
        return lookUp(
                        page,
                        providerIds,
                        run,
                        counts,
                        Stage.PROVIDER_LOGOS,
                        () -> {
                            LogoBatch batch = provider.logos(providerIds);
                            return new Answer<>(
                                    LogoLookup.complete(batch.logos()), batch.statistics());
                        })
                .orElse(LogoLookup.UNAVAILABLE);
    }

    /**
     * Reads the attention signals of one provider page's Games with bounded requests. A failure
     * never fails a Game: every Game of the page keeps its last valid signals and the run goes on.
     */
    private Optional<Map<String, ProviderAttention>> lookUpAttention(
            int page, List<String> providerIds, Run run, Counts counts) {
        if (providerIds.isEmpty()) {
            return Optional.empty();
        }
        return lookUp(
                page,
                providerIds,
                run,
                counts,
                Stage.PROVIDER_ATTENTION,
                () -> {
                    AttentionBatch batch = provider.attention(providerIds);
                    return new Answer<>(batch.attention(), batch.statistics());
                });
    }

    /**
     * Records the page's attention signals once its Games are committed, so a Game created by the
     * page receives them too. A write failure keeps every last valid signal and the run goes on,
     * unless the run lost its ownership.
     */
    private void saveAttention(
            UUID runId,
            int page,
            List<String> providerIds,
            Map<String, ProviderAttention> attention,
            Run run,
            Counts counts) {
        try {
            store.saveAttention(runId, attention, clock.instant());
        } catch (SynchronizationWriteException failure) {
            rethrowIfOwnershipLost(failure);
            run.pageLookupUnavailable(
                    page,
                    providerIds.size(),
                    Failure.of(Stage.PERSISTENCE, failure.reason().name()),
                    counters(counts));
        }
    }

    /**
     * Reads the country of companies no Game of the window brought up to date, so older Games are
     * classified too. It is bounded per run and resumes from the stored observations: the first run
     * catches the existing catalogue up, later ones only revisit answers older than {@link
     * #COMPANY_ORIGIN_VALIDITY}. The window is already read, so a failure or an operator's stop ends
     * the catch-up alone and never changes the run's outcome.
     */
    private void refreshCompanyOrigins(UUID runId, Run run, Counts counts) {
        Instant now = clock.instant();
        int companies = 0;
        int changed = 0;
        Optional<Failure> failure = Optional.empty();
        try {
            for (int request = 0; request < MAX_COMPANY_REQUESTS_PER_RUN; request++) {
                List<String> pending =
                        store.companiesPendingOrigin(
                                now.minus(COMPANY_ORIGIN_VALIDITY),
                                CatalogueProviderPort.MAX_COMPANIES_PER_REQUEST);
                if (pending.isEmpty() || stopRequested(runId)) {
                    break;
                }
                CompanyOriginBatch batch = provider.companyOrigins(pending);
                counts.statistics = counts.statistics.plus(batch.statistics());
                changed += store.saveCompanyOrigins(runId, pending, batch.origins(), now);
                companies += pending.size();
            }
        } catch (ProviderRequestException unavailable) {
            counts.statistics = counts.statistics.plus(unavailable.statistics());
            failure = Optional.of(Failure.of(Stage.PROVIDER_COMPANIES, unavailable.code().name()));
        } catch (SynchronizationWriteException unwritten) {
            rethrowIfOwnershipLost(unwritten);
            failure = Optional.of(Failure.of(Stage.PERSISTENCE, unwritten.reason().name()));
        }
        if (companies > 0 || failure.isPresent()) {
            run.companyOriginsRefreshed(companies, changed, failure);
        }
    }

    /** Runs one page-level lookup, accounting its provider calls whether or not it succeeds. */
    private <T> Optional<T> lookUp(
            int page,
            List<String> providerIds,
            Run run,
            Counts counts,
            Stage stage,
            Supplier<Answer<T>> request) {
        try {
            Answer<T> answer = request.get();
            counts.statistics = counts.statistics.plus(answer.statistics());
            return Optional.of(answer.value());
        } catch (ProviderRequestException failure) {
            counts.statistics = counts.statistics.plus(failure.statistics());
            run.pageLookupUnavailable(
                    page,
                    providerIds.size(),
                    Failure.of(stage, failure.code().name()),
                    counters(counts));
            return Optional.empty();
        }
    }

    private record Answer<T>(T value, ProviderCallStatistics statistics) {}

    private void synchronizeGame(
            UUID runId,
            GameProgress game,
            String providerId,
            WorkReader works,
            Instant started,
            Counts counts,
            boolean dryRun,
            PageEvidence evidence) {
        try {
            Optional<ProviderWork> batched = works.take(providerId);
            if (batched.isPresent()) {
                reconcile(runId, game, batched.orElseThrow(), started, counts, dryRun, evidence);
                return;
            }
            // Asking for the Game alone gives the authoritative answer, or its own failure.
            ProviderWorkBatch workBatch = provider.fetchWorks(List.of(providerId));
            counts.statistics = counts.statistics.plus(workBatch.statistics());
            if (workBatch.works().size() != 1
                    || !providerId.equals(workBatch.works().getFirst().providerId())) {
                fail(
                        game,
                        Failure.of(Stage.PROVIDER_GAME, WORK_NOT_RETURNED),
                        Optional.empty(),
                        counts);
                return;
            }
            reconcile(runId, game, workBatch.works().getFirst(), started, counts, dryRun, evidence);
        } catch (ProviderRequestException failure) {
            counts.statistics = counts.statistics.plus(failure.statistics());
            fail(
                    game,
                    Failure.of(Stage.PROVIDER_GAME, failure.code().name()),
                    Optional.empty(),
                    counts);
        } catch (SynchronizationWriteException failure) {
            rethrowIfOwnershipLost(failure);
            // Loading the published Game failed; the store names it when it already knew it.
            fail(
                    game,
                    Failure.of(Stage.PERSISTENCE, failure.reason().name()),
                    failure.game(),
                    counts);
        } catch (IllegalArgumentException _) {
            fail(game, Failure.of(Stage.RECONCILIATION, RECORD_REJECTED), Optional.empty(), counts);
        }
    }

    /**
     * Reads the works of a list of Games a batch ahead of their reconciliation, so a Game does not
     * cost its own provider requests. It holds at most one batch. A Game the batch did not deliver,
     * because the request failed or that Game's state was unusable, is simply not offered: the
     * caller then asks for it alone, so one Game never costs the others theirs.
     */
    private final class WorkReader {
        private final List<String> providerIds;
        private final Counts counts;
        private final Set<String> requested = new HashSet<>();
        private final Map<String, ProviderWork> works = new HashMap<>();

        private WorkReader(List<String> providerIds, Counts counts) {
            this.providerIds = providerIds;
            this.counts = counts;
        }

        private Optional<ProviderWork> take(String providerId) {
            if (!requested.contains(providerId)) {
                readBatchFrom(providerIds.indexOf(providerId));
            }
            return Optional.ofNullable(works.remove(providerId));
        }

        private void readBatchFrom(int index) {
            List<String> batch =
                    providerIds.subList(
                            index,
                            Math.min(
                                    index + CatalogueProviderPort.MAX_WORKS_PER_REQUEST,
                                    providerIds.size()));
            requested.clear();
            requested.addAll(batch);
            works.clear();
            if (batch.size() == 1) {
                return;
            }
            try {
                ProviderWorkBatch answer = provider.fetchWorks(List.copyOf(batch));
                counts.statistics = counts.statistics.plus(answer.statistics());
                for (ProviderWork work : answer.works()) {
                    if (requested.contains(work.providerId())) {
                        works.put(work.providerId(), work);
                    }
                }
            } catch (ProviderRequestException failure) {
                counts.statistics = counts.statistics.plus(failure.statistics());
            }
        }
    }

    /** A safe point; a run that lost ownership fails at once instead of reading on. */
    private boolean stopRequested(UUID runId) {
        return store.checkpoint(runId) == CatalogueSynchronizationStore.RunControl.STOP_REQUESTED;
    }

    /**
     * A lost lease is never one Game's failure: no later write of the run can commit, so the run
     * ends instead of calling the provider for Games it can no longer publish.
     */
    private static void rethrowIfOwnershipLost(SynchronizationWriteException failure) {
        if (failure.reason() == SynchronizationWriteException.Reason.OWNERSHIP_LOST) {
            throw failure;
        }
    }

    private static boolean ownershipLost(RuntimeException failure) {
        return failure instanceof SynchronizationWriteException write
                && write.reason() == SynchronizationWriteException.Reason.OWNERSHIP_LOST;
    }

    private static SynchronizationOutcome stoppedOutcome(Counts counts) {
        return successfulGames(counts) > 0
                ? SynchronizationOutcome.PARTIAL
                : SynchronizationOutcome.FAILED;
    }

    private void fail(
            GameProgress game,
            Failure failure,
            Optional<SynchronizedGameIdentity> identity,
            Counts counts) {
        counts.failed++;
        if (failure.dataQuality()) {
            counts.dataQualityFailed++;
        }
        game.run().gameFailed(game.page(), game.position(), failure, identity, counters(counts));
    }

    private void succeed(GameProgress game, GameResult result, Counts counts) {
        game.run().gameSucceeded(game.page(), game.position(), result, counters(counts));
    }

    private static Failure runFailure(RuntimeException failure) {
        if (failure instanceof SynchronizationWriteException write) {
            return Failure.of(Stage.PERSISTENCE, write.reason().name());
        }
        if (failure instanceof ProviderRequestException providerFailure) {
            return Failure.of(Stage.PROVIDER_PAGE, providerFailure.code().name());
        }
        return new Failure(
                Stage.RUN, UNEXPECTED_FAILURE, Optional.of(failure.getClass().getName()));
    }

    private static Optional<String> validationFailure(ProviderWork work, int maxReleases) {
        if (work.title() == null || work.title().isBlank()) {
            return Optional.of(TITLE_MISSING);
        }
        if (work.releases().size() > maxReleases) {
            return Optional.of(RELEASE_LIMIT_EXCEEDED);
        }
        return work.mappingFailures().stream()
                .filter(BLOCKING_MAPPING_FAILURES::contains)
                .findFirst()
                .map(Enum::name);
    }

    private static SynchronizationOutcome outcome(Counts counts) {
        if (counts.failed == 0) {
            return SynchronizationOutcome.SUCCEEDED;
        }
        return successfulGames(counts) == 0
                ? SynchronizationOutcome.FAILED
                : SynchronizationOutcome.PARTIAL;
    }

    private static long successfulGames(Counts counts) {
        return counts.created + counts.updated + counts.unchanged + counts.deferred;
    }

    private void reconcile(
            UUID runId,
            GameProgress game,
            ProviderWork work,
            Instant synchronizedAt,
            Counts counts,
            boolean dryRun,
            PageEvidence evidence) {
        Optional<GameState> existing =
                store.loadGame(work.providerId(), policy.maxReleasesPerGame());
        Optional<SynchronizedGameIdentity> published =
                existing.map(
                        state -> SynchronizedGameIdentity.published(state.gameId(), state.slug()));
        if (existing.isEmpty() && !GameImportPolicy.evaluate(work).accepted()) {
            counts.deferred++;
            succeed(game, GameResult.DEFERRED, counts);
            return;
        }
        Optional<String> invalid = validationFailure(work, policy.maxReleasesPerGame());
        if (invalid.isPresent()) {
            // A new Game has no identity yet: validation precedes assignment.
            fail(game, Failure.of(Stage.VALIDATION, invalid.orElseThrow()), published, counts);
            return;
        }
        final SynchronizedGameIdentity identity;
        try {
            identity = published.orElseGet(() -> assignIdentity(work));
        } catch (IllegalArgumentException _) {
            // The title yields no navigable slug, so no identity could be assigned.
            fail(game, Failure.of(Stage.RECONCILIATION, RECORD_REJECTED), published, counts);
            return;
        }
        try {
            publish(
                    runId,
                    game,
                    work,
                    existing,
                    identity,
                    synchronizedAt,
                    counts,
                    dryRun,
                    evidence);
        } catch (DuplicateReleaseReference _) {
            fail(
                    game,
                    Failure.of(Stage.RECONCILIATION, DUPLICATE_RELEASE_REFERENCE),
                    Optional.of(identity),
                    counts);
        } catch (RedundantReleasePolicy.ConflictingReleaseEvidence _) {
            fail(
                    game,
                    Failure.of(Stage.RECONCILIATION, RELEASE_TUPLE_CONFLICT),
                    Optional.of(identity),
                    counts);
        } catch (SynchronizationWriteException failure) {
            rethrowIfOwnershipLost(failure);
            fail(
                    game,
                    Failure.of(Stage.PERSISTENCE, failure.reason().name()),
                    Optional.of(identity),
                    counts);
        } catch (IllegalArgumentException _) {
            fail(
                    game,
                    Failure.of(Stage.RECONCILIATION, RECORD_REJECTED),
                    Optional.of(identity),
                    counts);
        }
    }

    /** A new Game's identity; it becomes published only if its write commits. */
    private static SynchronizedGameIdentity assignIdentity(ProviderWork work) {
        UUID gameId = UUID.randomUUID();
        String slug =
                CatalogueSlug.fromTitle(work.title()).distinguishedBy(gameId.toString()).value();
        return SynchronizedGameIdentity.unpublished(gameId, slug);
    }

    private void publish(
            UUID runId,
            GameProgress game,
            ProviderWork work,
            Optional<GameState> existing,
            SynchronizedGameIdentity identity,
            Instant synchronizedAt,
            Counts counts,
            boolean dryRun,
            PageEvidence evidence) {
        UUID gameId = identity.gameId();
        String slug = identity.slug();
        CoverSelection cover =
                existing.map(
                                published ->
                                        covers.forReconciliation(work.title(), work.cover())
                                                .orElse(published.cover()))
                        .orElseGet(() -> covers.forImport(work.title(), work.cover()));
        List<ReleaseWrite> releases = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ProviderRelease providerRelease : work.releases()) {
            if (!seen.add(providerRelease.providerId())) {
                throw new DuplicateReleaseReference();
            }
        }
        Map<String, PublishedRelease> published =
                existing.map(GameState::releases).orElse(Map.of());
        RedundantReleasePolicy.Normalized normalized =
                RedundantReleasePolicy.normalize(work.releases(), published);
        int withheld = 0;
        for (ProviderRelease providerRelease : normalized.releases()) {
            PublishedRelease previous = published.get(providerRelease.providerId());
            Optional<PlannedRelease> release =
                    ReleaseReconciliationPolicy.reconcile(
                            providerRelease,
                            previous,
                            synchronizedAt,
                            work.providerUpdatedAt(),
                            provider.providerName());
            release.ifPresent(
                    value -> releases.add(new ReleaseWrite(providerRelease.providerId(), value)));
            if (release.isEmpty()) {
                withheld++;
            }
        }
        GameWrite write =
                new GameWrite(
                        work.providerId(),
                        gameId,
                        existing.isEmpty(),
                        work.title(),
                        slug,
                        cover,
                        releases,
                        synchronizedAt,
                        normalized.references(),
                        policy.maxReleasesPerGame(),
                        featuredEvidence(work),
                        new FeaturedMediaWrite(
                                featuredImage(work),
                                cardImage(work),
                                evidence.logos().forGame(work.providerId(), work.attributionUrl())),
                        work.details()
                                .<DetailsWrite>map(DetailsWrite.Observe::new)
                                .orElse(DetailsWrite.KEEP),
                        playerScore(work));
        WriteResult result = dryRun ? store.previewGame(write) : store.saveGame(runId, write);
        if (!dryRun) {
            localization.accept(gameId, () -> store.heartbeat(runId));
            store.heartbeat(runId);
        }
        evidence.count(write, counts);
        switch (write.featuredEvidence()) {
            case FeaturedEvidenceWrite.Observe observed -> {
                if (observed.hypes().isPresent()) counts.popularityObserved++;
                else counts.popularityCleared++;
            }
            case FeaturedEvidenceWrite.Keep _ -> counts.popularityUnavailable++;
        }
        if (write.details() instanceof DetailsWrite.Keep) {
            counts.detailsUnavailable++;
        }
        switch (write.playerScore()) {
            case ExternalScoreWrite.Observe observed -> {
                if (observed.score().isPresent()) counts.playerScoreObserved++;
                else counts.playerScoreAbsent++;
            }
            case ExternalScoreWrite.Keep _ -> counts.playerScoreUnavailable++;
        }
        switch (result.playerScoreChange()) {
            case CREATED -> counts.playerScoreCreated++;
            case UPDATED -> counts.playerScoreUpdated++;
            case REMOVED -> counts.playerScoreRemoved++;
            case UNCHANGED -> counts.playerScoreUnchanged++;
            case NONE -> {}
        }
        GameResult gameResult;
        if (result.createdGame()) {
            counts.created++;
            gameResult = GameResult.CREATED;
        } else if (result.updatedGame()) {
            counts.updated++;
            gameResult = GameResult.UPDATED;
        } else {
            counts.unchanged++;
            gameResult = GameResult.UNCHANGED;
        }
        counts.unchangedReleases += withheld;
        counts.redundantReleases += normalized.redundant();
        counts.deletedReleases += result.deletedReleases();
        counts.createdReleases += result.createdReleases();
        counts.updatedReleases += result.updatedReleases();
        counts.unchangedReleases += result.unchangedReleases();
        succeed(game, gameResult, counts);
    }

    @Override
    public Optional<CatalogueSynchronizationReport> lastRun() {
        return store.lastRun();
    }

    private CatalogueSynchronizationReport skipped(
            CatalogueSynchronizationRequest request, Instant started, String code, Counts counts) {
        CatalogueSynchronizationReport result =
                report(null, request, started, SynchronizationOutcome.SKIPPED, code, counts);
        progress.skipped(result);
        return result;
    }

    private CatalogueSynchronizationReport report(
            UUID id,
            CatalogueSynchronizationRequest request,
            Instant started,
            SynchronizationOutcome outcome,
            String code,
            Counts c) {
        return new CatalogueSynchronizationReport(
                id,
                request.from(),
                request.to(),
                started,
                clock.instant(),
                outcome,
                code,
                counters(c));
    }

    private static Counters counters(Counts c) {
        return new Counters(
                c.inspected,
                c.created,
                c.updated,
                c.unchanged,
                c.createdReleases,
                c.updatedReleases,
                c.unchangedReleases,
                c.deferred,
                c.failed,
                c.statistics.requests(),
                c.statistics.retries(),
                c.statistics.latencyMillis(),
                c.deletedReleases,
                c.popularityObserved,
                c.popularityCleared,
                c.popularityUnavailable,
                c.featuredImageObserved,
                c.logoObserved,
                c.logoUnavailable,
                c.detailsUnavailable,
                c.playerScoreObserved,
                c.playerScoreAbsent,
                c.playerScoreUnavailable,
                c.playerScoreCreated,
                c.playerScoreUpdated,
                c.playerScoreRemoved,
                c.playerScoreUnchanged,
                c.redundantReleases,
                c.dataQualityFailed);
    }

    /**
     * The work's featured image under the featured-media policy. Without a usable image or an
     * attribution page, the Game keeps its last valid image: provider silence never degrades it.
     */
    private static MediaWrite featuredImage(ProviderWork work) {
        return work.attributionUrl()
                .flatMap(
                        sourceUrl ->
                                FeaturedMediaPolicy.featuredImage(work.images())
                                        .map(image -> observe(image, sourceUrl)))
                .orElse(MediaWrite.KEEP);
    }

    private static MediaWrite cardImage(ProviderWork work) {
        return work.attributionUrl()
                .flatMap(
                        sourceUrl ->
                                FeaturedMediaPolicy.cardImage(work.images())
                                        .map(image -> observe(image, sourceUrl)))
                .orElse(MediaWrite.KEEP);
    }

    private static MediaWrite observe(ProviderImage image, String sourceUrl) {
        return new MediaWrite.Observe(
                image.kind(),
                image.reference(),
                image.width(),
                image.height(),
                image.transparent(),
                sourceUrl);
    }

    /** Where one Game sits in the run, for progress events only. */
    private record GameProgress(Run run, int page, int position) {}

    /** The page-level lookups one Game write uses. */
    private record PageEvidence(LogoLookup logos) {

        static final PageEvidence NOT_REQUESTED = new PageEvidence(LogoLookup.NOT_REQUESTED);

        /** Counts a committed Game by what happened to its signal, featured image and logo. */
        void count(GameWrite write, Counts counts) {
            if (write.media().image() instanceof MediaWrite.Observe) {
                counts.featuredImageObserved++;
            }
            logos.count(write.media().logo(), counts);
        }
    }

    private static FeaturedEvidenceWrite featuredEvidence(ProviderWork work) {
        return work.featuredEvidence()
                .<FeaturedEvidenceWrite>map(
                        evidence ->
                                new FeaturedEvidenceWrite.Observe(
                                        evidence.firstReleaseDate(),
                                        GameImportPolicy.importableTypes().contains(work.type())
                                                && !evidence.edition(),
                                        switch (work.type()) {
                                            case MAIN_GAME, STANDALONE_EXPANSION ->
                                                    !evidence.edition();
                                            case REMAKE -> true;
                                            default -> false;
                                        },
                                        evidence.hypes()))
                .orElse(FeaturedEvidenceWrite.KEEP);
    }

    /**
     * The work's external player score. A valid answer records its usable score or that the provider
     * states none; an invalid answer, or a score that cannot be attributed to the provider page of
     * its own work, keeps the Game's last valid score. The provider's Game-record update time is
     * recorded as such, never as the score's own update time.
     */
    private static ExternalScoreWrite playerScore(ProviderWork work) {
        return work.playerScore()
                .filter(evidence -> evidence.score().isEmpty() || work.attributionUrl().isPresent())
                .<ExternalScoreWrite>map(
                        evidence ->
                                new ExternalScoreWrite.Observe(
                                        evidence.score(),
                                        work.attributionUrl(),
                                        Optional.ofNullable(work.providerUpdatedAt())))
                .orElse(ExternalScoreWrite.KEEP);
    }

    /**
     * One provider page's logo answer. A complete answer offers each Game's logos to the
     * featured-media policy; a Game without a suitable one, an unavailable answer, or an operation
     * that never asked, keeps its last valid logo.
     */
    private record LogoLookup(
            Map<String, List<ProviderImage>> logos, boolean complete, boolean requested) {

        static final LogoLookup UNAVAILABLE = new LogoLookup(Map.of(), false, true);
        static final LogoLookup NOT_REQUESTED = new LogoLookup(Map.of(), false, false);

        static LogoLookup complete(Map<String, List<ProviderImage>> logos) {
            return new LogoLookup(Map.copyOf(logos), true, true);
        }

        MediaWrite forGame(String providerId, Optional<String> attributionUrl) {
            if (!complete) {
                return MediaWrite.KEEP;
            }
            return attributionUrl
                    .flatMap(
                            sourceUrl ->
                                    FeaturedMediaPolicy.logo(
                                                    logos.getOrDefault(providerId, List.of()))
                                            .map(logo -> observe(logo, sourceUrl)))
                    .orElse(MediaWrite.KEEP);
        }

        /** Counts a committed Game by what happened to its logo. */
        void count(MediaWrite logo, Counts counts) {
            if (logo instanceof MediaWrite.Observe) {
                counts.logoObserved++;
            } else if (requested && !complete) {
                counts.logoUnavailable++;
            }
        }
    }

    /** Two provider releases claimed one external reference; the Game is isolated. */
    private static final class DuplicateReleaseReference extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        private DuplicateReleaseReference() {
            super("A release needs a unique provider reference");
        }
    }

    private static final class Counts {
        long inspected;
        long created;
        long updated;
        long unchanged;
        long createdReleases;
        long updatedReleases;
        long unchangedReleases;
        long deletedReleases;
        long redundantReleases;
        long dataQualityFailed;
        long deferred;
        long failed;
        long popularityObserved;
        long popularityCleared;
        long popularityUnavailable;
        long featuredImageObserved;
        long logoObserved;
        long logoUnavailable;
        long detailsUnavailable;
        long playerScoreObserved;
        long playerScoreAbsent;
        long playerScoreUnavailable;
        long playerScoreCreated;
        long playerScoreUpdated;
        long playerScoreRemoved;
        long playerScoreUnchanged;
        ProviderCallStatistics statistics = ProviderCallStatistics.none();
    }
}
