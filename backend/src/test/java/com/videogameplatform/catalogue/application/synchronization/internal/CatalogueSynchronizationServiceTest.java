package com.videogameplatform.catalogue.application.synchronization.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.videogameplatform.catalogue.application.synchronization.CatalogueSynchronizationReport;
import com.videogameplatform.catalogue.application.synchronization.CatalogueSynchronizationReport.Counters;
import com.videogameplatform.catalogue.application.synchronization.CatalogueSynchronizationRequest;
import com.videogameplatform.catalogue.application.synchronization.OwnedRun;
import com.videogameplatform.catalogue.application.synchronization.SynchronizationAssessment;
import com.videogameplatform.catalogue.application.synchronization.SynchronizationOutcome;
import com.videogameplatform.catalogue.application.synchronization.SynchronizationStart;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.LogoBatch;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderImage;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderPlatform;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderPlayerScore;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderRelease;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderWork;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ProviderWorkBatch;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort.ReleasePage;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.CoverSelection;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.ExternalScoreChange;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.ExternalScoreWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.FeaturedEvidenceWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.FeaturedMediaWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.GameState;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.GameWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.MediaWrite;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.RunControl;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueSynchronizationStore.WriteResult;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderCallStatistics;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderFailureCode;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderMappingFailure;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderReleaseSignal;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderRequestException;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderWorkType;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizationProgress;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizationWriteException;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizationWriteException.Reason;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizedGameIdentity;
import com.videogameplatform.catalogue.domain.ExternalScore;
import com.videogameplatform.catalogue.domain.FeaturedMediaPolicy.ImageKind;
import com.videogameplatform.catalogue.domain.ReleaseDate;
import com.videogameplatform.catalogue.domain.ReleaseStage;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CatalogueSynchronizationServiceTest {

    private static final CatalogueSynchronizationRequest REQUEST =
            new CatalogueSynchronizationRequest(
                    LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31"));
    private static final UUID RUN = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID KNOWN_GAME = UUID.fromString("20000000-0000-4000-8000-000000000002");
    private static final UUID WRITTEN_GAME =
            UUID.fromString("20000000-0000-4000-8000-000000000005");
    private static final UUID BOUNDED_GAME =
            UUID.fromString("20000000-0000-4000-8000-000000000008");
    private static final ProviderCallStatistics ONE_REQUEST = new ProviderCallStatistics(1, 0, 5L);
    private static final String SOURCE = "https://www.igdb.com/games/featured-game";

    private final CatalogueSynchronizationStore store = mock(CatalogueSynchronizationStore.class);
    private final CatalogueProviderPort provider = mock(CatalogueProviderPort.class);
    private final RecordingProgress progress = new RecordingProgress();
    private final CatalogueSynchronizationService service =
            new CatalogueSynchronizationService(
                    store,
                    provider,
                    Clock.systemUTC(),
                    new SynchronizationPolicy(500, 25, 50, Duration.ofMinutes(30)),
                    new CoverSelectionPolicy("/fallback.svg", "Product"),
                    progress);

    @Test
    void disabledProviderDoesNotTouchPersistenceAndReportsADistinctSkip() {
        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.SKIPPED);
        verifyNoInteractions(store);
        assertThat(progress.events).containsExactly("skipped:SYNCHRONIZATION_DISABLED");
    }

    @Test
    void anAlreadyRunningRunIsASkipThatNeverStarts() {
        when(provider.isConfigured()).thenReturn(true);
        when(store.beginRun(any(), any(), any(), any())).thenReturn(Optional.empty());

        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.SKIPPED);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_ALREADY_RUNNING");
        assertThat(progress.events).containsExactly("skipped:SYNCHRONIZATION_ALREADY_RUNNING");
        verify(provider, never()).releaseGames(any(), any(), anyLong(), anyInt());
    }

    @Test
    void reportsEachGameWithABoundedStageReasonAndHonestIdentityWithoutChangingTheReport() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(
                        new ReleasePage(
                                List.of("1", "2", "3", "4", "5", "6", "7", "8"),
                                9,
                                8L,
                                true,
                                ONE_REQUEST));
        work("1", ProviderWorkType.MAIN_GAME, "Created game", List.of());
        when(provider.fetchWorks(List.of("2")))
                .thenThrow(
                        new ProviderRequestException(
                                ProviderFailureCode.PROVIDER_UNAVAILABLE, ONE_REQUEST));
        work("3", ProviderWorkType.MAIN_GAME, " ", List.of());
        known("3", KNOWN_GAME);
        work("4", ProviderWorkType.BUNDLE, "Deferred bundle", List.of());
        work("5", ProviderWorkType.MAIN_GAME, "Unwritable game", List.of());
        known("5", WRITTEN_GAME);
        work(
                "6",
                ProviderWorkType.MAIN_GAME,
                "Unreadable game",
                List.of(ProviderMappingFailure.RECORD_UNREADABLE));
        work("7", ProviderWorkType.MAIN_GAME, "Rejected New Game", List.of());
        work("8", ProviderWorkType.MAIN_GAME, "Bounded game", List.of());
        when(store.loadGame(eq("8"), anyInt()))
                .thenThrow(
                        new SynchronizationWriteException(
                                Reason.RELEASE_BOUND_EXCEEDED,
                                SynchronizedGameIdentity.published(BOUNDED_GAME, "bounded-game")));
        when(store.saveGame(eq(RUN), any()))
                .thenAnswer(
                        invocation -> {
                            CatalogueSynchronizationStore.GameWrite write =
                                    invocation.getArgument(1);
                            if (write.gameId().equals(WRITTEN_GAME)) {
                                throw new SynchronizationWriteException(
                                        Reason.PERSISTENCE_TIMEOUT,
                                        new IllegalStateException("driver text SELECT 1"));
                            }
                            if (write.title().equals("Rejected New Game")) {
                                throw new SynchronizationWriteException(
                                        Reason.PERSISTENCE_CONSTRAINT_VIOLATION,
                                        new IllegalStateException("duplicate key private"));
                            }
                            return new WriteResult(true, false, 0, 0, 0, 0);
                        });

        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.PARTIAL);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_COMPLETED_WITH_FAILURES");
        // Every page was read, so failed Games are counted with the coverage instead of hiding it.
        verify(store).completeCoveredRun(report, 50);
        verify(store, never()).completeRun(any(), anyInt());
        assertThat(report.counters().createdGames()).isEqualTo(1);
        assertThat(report.counters().deferredGames()).isEqualTo(1);
        assertThat(report.counters().failedGames()).isEqualTo(6);
        // Only the missing title is a known data-quality failure; the rest need an operator.
        assertThat(report.counters().dataQualityFailedGames()).isEqualTo(1);
        assertThat(SynchronizationAssessment.of(report))
                .isEqualTo(SynchronizationAssessment.ATTENTION);
        assertThat(progress.events)
                .containsExactly(
                        "started:" + RUN,
                        "pageRequested:1",
                        "pageFetched:1:8",
                        "gameSucceeded:1/1:CREATED",
                        // Before the Game is loaded nothing product-owned exists to name.
                        "gameFailed:1/2:PROVIDER_GAME:PROVIDER_UNAVAILABLE:none",
                        "gameFailed:1/3:VALIDATION:TITLE_MISSING:published:"
                                + KNOWN_GAME
                                + ":published-title",
                        "gameSucceeded:1/4:DEFERRED",
                        "gameFailed:1/5:PERSISTENCE:PERSISTENCE_TIMEOUT:published:"
                                + WRITTEN_GAME
                                + ":published-title",
                        // A new Game fails validation before any identity is assigned.
                        "gameFailed:1/6:VALIDATION:RECORD_UNREADABLE:none",
                        "gameFailed:1/7:PERSISTENCE:PERSISTENCE_CONSTRAINT_VIOLATION:unpublished",
                        "gameFailed:1/8:PERSISTENCE:RELEASE_BOUND_EXCEEDED:published:"
                                + BOUNDED_GAME
                                + ":bounded-game",
                        "pageCompleted:1",
                        "finished:PARTIAL");
        // The identity assigned to a new Game is reported as unpublished, with its own slug.
        SynchronizedGameIdentity assigned = progress.identities.get(7);
        assertThat(assigned.published()).isFalse();
        assertThat(assigned.slug()).isEqualTo("rejected-new-game-" + assigned.gameId());
        assertThat(String.join(" ", progress.events))
                .doesNotContain("driver text", "SELECT", "duplicate key", "Rejected New Game");
        // Progress counters are the same accounting the durable report records.
        assertThat(progress.lastCounters).isEqualTo(report.counters());
        assertThat(progress.finished).isSameAs(report);
    }

    @Test
    void isolatedDataQualityFailuresKeepACoveredPartialRunThatNeedsNoOperator() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2", "3"), 4, 3L, true, ONE_REQUEST));
        work("1", ProviderWorkType.MAIN_GAME, "Created game", List.of());
        when(provider.fetchWorks(List.of("2")))
                .thenReturn(new ProviderWorkBatch(List.of(), ONE_REQUEST));
        conflictingReleases("3");
        when(store.saveGame(eq(RUN), any())).thenReturn(new WriteResult(true, false, 0, 0, 0, 0));

        var report = service.synchronize(REQUEST);

        // The failures stay failures: counted, reported, and the run stays PARTIAL.
        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.PARTIAL);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_COMPLETED_WITH_FAILURES");
        assertThat(report.counters().createdGames()).isEqualTo(1);
        assertThat(report.counters().failedGames()).isEqualTo(2);
        assertThat(report.counters().dataQualityFailedGames()).isEqualTo(2);
        assertThat(progress.events)
                .contains(
                        "gameFailed:1/2:PROVIDER_GAME:WORK_NOT_RETURNED:none",
                        "gameFailed:1/3:RECONCILIATION:RELEASE_TUPLE_CONFLICT:unpublished");
        // The whole interval was read, so its coverage is recorded as before.
        verify(store).completeCoveredRun(report, 50);
        verify(store, never()).completeRun(any(), anyInt());
        assertThat(SynchronizationAssessment.of(report))
                .isEqualTo(SynchronizationAssessment.DATA_QUALITY);
    }

    @Test
    void aProviderPageFailureAfterCommittedGamesInterruptsTheIntervalAndNeedsAttention() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1"), 1, 1L, false, ONE_REQUEST))
                .thenThrow(
                        new ProviderRequestException(
                                ProviderFailureCode.PROVIDER_UNAVAILABLE, ONE_REQUEST));
        work("1", ProviderWorkType.MAIN_GAME, "Created game", List.of());
        when(store.saveGame(eq(RUN), any())).thenReturn(new WriteResult(true, false, 0, 0, 0, 0));

        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.PARTIAL);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_INTERRUPTED");
        assertThat(report.counters().failedGames()).isEqualTo(1);
        assertThat(report.counters().dataQualityFailedGames()).isZero();
        verify(store).completeRun(report, 50);
        verify(store, never()).completeCoveredRun(any(), anyInt());
        assertThat(SynchronizationAssessment.of(report))
                .isEqualTo(SynchronizationAssessment.ATTENTION);
    }

    @Test
    void aSystemicPersistenceFailureNeedsAttentionEvenAmongDataQualityFailures() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2", "3"), 4, 3L, true, ONE_REQUEST));
        work("1", ProviderWorkType.MAIN_GAME, "Created game", List.of());
        when(provider.fetchWorks(List.of("2")))
                .thenReturn(new ProviderWorkBatch(List.of(), ONE_REQUEST));
        work("3", ProviderWorkType.MAIN_GAME, "Unwritable game", List.of());
        when(store.saveGame(eq(RUN), any()))
                .thenAnswer(
                        invocation -> {
                            GameWrite write = invocation.getArgument(1);
                            if (write.title().equals("Unwritable game")) {
                                throw new SynchronizationWriteException(
                                        Reason.PERSISTENCE_CONNECTION_FAILED,
                                        new IllegalStateException("connection refused"));
                            }
                            return new WriteResult(true, false, 0, 0, 0, 0);
                        });

        var report = service.synchronize(REQUEST);

        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_COMPLETED_WITH_FAILURES");
        assertThat(report.counters().failedGames()).isEqualTo(2);
        assertThat(report.counters().dataQualityFailedGames()).isEqualTo(1);
        verify(store).completeCoveredRun(report, 50);
        assertThat(SynchronizationAssessment.of(report))
                .isEqualTo(SynchronizationAssessment.ATTENTION);
    }

    @Test
    void aProviderPageFailureIsARunFailureWithItsProviderCode() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenThrow(
                        new ProviderRequestException(
                                ProviderFailureCode.PROVIDER_RATE_LIMITED, ONE_REQUEST));

        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.FAILED);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_FAILED");
        verify(store).completeRun(report, 50);
        verify(store, never()).completeCoveredRun(any(), anyInt());
        assertThat(progress.events)
                .containsExactly(
                        "started:" + RUN,
                        "pageRequested:1",
                        "runFailed:PROVIDER_PAGE:PROVIDER_RATE_LIMITED:-",
                        "finished:FAILED");
        assertThat(SynchronizationAssessment.of(report))
                .isEqualTo(SynchronizationAssessment.ATTENTION);
    }

    @Test
    void startTakesOwnershipBeforeAnyProviderWorkAndExecuteRunsTheOrdinaryReconciliationOnce() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of(), 0, 0L, true, ONE_REQUEST));

        var start = service.start(REQUEST);

        assertThat(start).isInstanceOf(SynchronizationStart.Started.class);
        OwnedRun run = ((SynchronizationStart.Started) start).run();
        assertThat(run.runId()).isEqualTo(RUN);
        assertThat(run.request()).isEqualTo(REQUEST);
        verify(store).beginRun(eq("IGDB"), eq(REQUEST), eq(run.startedAt()), any());
        verify(provider, never()).releaseGames(any(), any(), anyLong(), anyInt());
        assertThat(progress.events).isEmpty();

        var report = run.execute();

        assertThat(report.runId()).isEqualTo(RUN);
        assertThat(report.startedAt()).isEqualTo(run.startedAt());
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_COMPLETED");
        verify(store).completeCoveredRun(report, 50);
        assertThatThrownBy(run::execute).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(run::cancel).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void startReportsWhyNothingStartedWithTheSameSkipAsSynchronize() {
        var disabled = service.start(REQUEST);
        when(provider.isConfigured()).thenReturn(true);
        when(store.beginRun(any(), any(), any(), any())).thenReturn(Optional.empty());
        var running = service.start(REQUEST);

        assertThat(((SynchronizationStart.Skipped) disabled).reason())
                .isEqualTo(SynchronizationStart.Reason.DISABLED);
        assertThat(((SynchronizationStart.Skipped) disabled).report().outcomeCode())
                .isEqualTo("SYNCHRONIZATION_DISABLED");
        assertThat(((SynchronizationStart.Skipped) running).reason())
                .isEqualTo(SynchronizationStart.Reason.ALREADY_RUNNING);
        assertThat(((SynchronizationStart.Skipped) running).report().outcome())
                .isEqualTo(SynchronizationOutcome.SKIPPED);
        verify(provider, never()).releaseGames(any(), any(), anyLong(), anyInt());
    }

    @Test
    void aCancelledRunReleasesOwnershipAsFailedWithoutProviderWork() {
        startRun();
        OwnedRun run = ((SynchronizationStart.Started) service.start(REQUEST)).run();

        var report = run.cancel();

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.FAILED);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_FAILED");
        assertThat(report.runId()).isEqualTo(RUN);
        verify(store).completeRun(report, 50);
        verify(store, never()).completeCoveredRun(any(), anyInt());
        verify(provider, never()).releaseGames(any(), any(), anyLong(), anyInt());
        assertThatThrownBy(run::execute).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aLostLeaseIsAPersistenceRunFailure() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of(), 0, 0L, true, ONE_REQUEST));
        doThrow(new SynchronizationWriteException(Reason.OWNERSHIP_LOST))
                .when(store)
                .heartbeat(RUN);

        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.FAILED);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_OWNERSHIP_LOST");
        assertThat(progress.events)
                .contains("runFailed:PERSISTENCE:OWNERSHIP_LOST:-", "finished:FAILED");
        // The run is already finished by whoever abandoned it; the store would refuse both.
        verify(store, never()).completeRun(any(), anyInt());
        verify(store, never()).completeCoveredRun(any(), anyInt());
    }

    @Test
    void readsTheWorksOfAPageInOneBatchInsteadOfOneRequestPerGame() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2", "3"), 3, 3L, true, ONE_REQUEST));
        // The provider owes no order: each Game takes its own work.
        batch(
                List.of(plainWork("3"), plainWork("1"), plainWork("2")),
                new ProviderCallStatistics(2, 0, 40L));
        List<GameWrite> writes = recordWrites();

        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.SUCCEEDED);
        assertThat(writes).extracting(GameWrite::providerId).containsExactly("1", "2", "3");
        assertThat(writes)
                .extracting(GameWrite::title)
                .containsExactly("Game 1", "Game 2", "Game 3");
        verify(provider, times(1)).fetchWorks(any());
        // One page request and the batch's two; none per Game.
        assertThat(report.counters().providerRequests()).isEqualTo(3);
    }

    @Test
    void aGameTheBatchDidNotDeliverIsAskedForAloneWithoutCostingTheOthers() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2", "3"), 3, 3L, true, ONE_REQUEST));
        batch(List.of(plainWork("1"), plainWork("3")), ONE_REQUEST);
        when(provider.fetchWorks(List.of("2")))
                .thenThrow(
                        new ProviderRequestException(
                                ProviderFailureCode.PROVIDER_RESPONSE_INVALID, ONE_REQUEST));
        List<GameWrite> writes = recordWrites();

        var report = service.synchronize(REQUEST);

        assertThat(writes).extracting(GameWrite::providerId).containsExactly("1", "3");
        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.PARTIAL);
        assertThat(report.counters().failedGames()).isEqualTo(1);
        assertThat(progress.events)
                .contains("gameFailed:1/2:PROVIDER_GAME:PROVIDER_RESPONSE_INVALID:none");
        verify(provider, never()).fetchWorks(List.of("1"));
        verify(provider, never()).fetchWorks(List.of("3"));
    }

    @Test
    void aFailedBatchFallsBackToEveryGameAloneAndIsNoFailureOfItsOwn() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2"), 2, 2L, true, ONE_REQUEST));
        when(provider.fetchWorks(List.of("1", "2")))
                .thenThrow(
                        new ProviderRequestException(
                                ProviderFailureCode.PROVIDER_UNAVAILABLE,
                                new ProviderCallStatistics(3, 2, 9L)));
        work("1", ProviderWorkType.MAIN_GAME, "First", List.of());
        work("2", ProviderWorkType.MAIN_GAME, "Second", List.of());
        recordWrites();

        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.SUCCEEDED);
        assertThat(report.counters().createdGames()).isEqualTo(2);
        // The page, the three batch attempts and one request per Game are all accounted.
        assertThat(report.counters().providerRequests()).isEqualTo(6);
        assertThat(report.counters().providerRetries()).isEqualTo(2);
    }

    @Test
    void readsALongPageInBoundedBatches() {
        startRun();
        List<String> ids =
                java.util.stream.IntStream.rangeClosed(1, 201).mapToObj(Integer::toString).toList();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(ids, 201, 201L, true, ONE_REQUEST));
        when(provider.fetchWorks(any()))
                .thenAnswer(
                        invocation -> {
                            List<String> asked = invocation.getArgument(0);
                            return new ProviderWorkBatch(
                                    asked.stream()
                                            .map(CatalogueSynchronizationServiceTest::plainWork)
                                            .toList(),
                                    ONE_REQUEST);
                        });
        List<GameWrite> writes = recordWrites();

        service.synchronize(REQUEST);

        assertThat(writes).extracting(GameWrite::providerId).containsExactlyElementsOf(ids);
        verify(provider).fetchWorks(ids.subList(0, 100));
        verify(provider).fetchWorks(ids.subList(100, 200));
        verify(provider).fetchWorks(List.of("201"));
        verify(provider, times(3)).fetchWorks(any());
    }

    @Test
    void aStopRequestedBeforeTheNextGameEndsTheRunThereKeepingCommittedGamesWithoutCoverage() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2", "3"), 4, 3L, true, ONE_REQUEST));
        work("1", ProviderWorkType.MAIN_GAME, "Committed game", List.of());
        List<GameWrite> writes = recordWrites();
        // Safe points: before the page, before Game 1, then before Game 2 the stop is seen.
        when(store.checkpoint(RUN))
                .thenReturn(RunControl.CONTINUE, RunControl.CONTINUE, RunControl.STOP_REQUESTED);

        var report = service.synchronize(REQUEST);

        assertThat(writes).extracting(GameWrite::providerId).containsExactly("1");
        verify(provider, never()).fetchWorks(List.of("2"));
        verify(provider, never()).fetchWorks(List.of("3"));
        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.PARTIAL);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_STOPPED");
        assertThat(report.counters().createdGames()).isEqualTo(1);
        assertThat(report.counters().failedGames()).isZero();
        verify(store).completeRun(report, 50);
        verify(store, never()).completeCoveredRun(any(), anyInt());
        assertThat(progress.events).last().isEqualTo("finished:PARTIAL");
        assertThat(SynchronizationAssessment.of(report))
                .isEqualTo(SynchronizationAssessment.STOPPED);
    }

    @Test
    void aStopSeenBeforeTheFirstPageNeverCallsTheProviderAndPublishesNothing() {
        startRun();
        when(store.checkpoint(RUN)).thenReturn(RunControl.STOP_REQUESTED);

        var report = service.synchronize(REQUEST);

        verify(provider, never()).releaseGames(any(), any(), anyLong(), anyInt());
        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.FAILED);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_STOPPED");
        assertThat(report.counters().failedGames()).isZero();
        verify(store).completeRun(report, 50);
        verify(store, never()).completeCoveredRun(any(), anyInt());
    }

    @Test
    void aStopBetweenPagesNeverRequestsTheNextPage() {
        startRun();
        when(provider.releaseGames(any(), any(), eq(0L), anyInt()))
                .thenReturn(new ReleasePage(List.of("1"), 1, 1L, false, ONE_REQUEST));
        work("1", ProviderWorkType.MAIN_GAME, "First page game", List.of());
        recordWrites();
        when(store.checkpoint(RUN))
                .thenReturn(RunControl.CONTINUE, RunControl.CONTINUE, RunControl.STOP_REQUESTED);

        var report = service.synchronize(REQUEST);

        verify(provider).releaseGames(any(), any(), eq(0L), anyInt());
        verify(provider, never()).releaseGames(any(), any(), eq(1L), anyInt());
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_STOPPED");
        verify(store, never()).completeCoveredRun(any(), anyInt());
    }

    @Test
    void aRunAbandonedMeanwhileStopsAtItsNextSafePointAndRecordsNothing() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2"), 3, 2L, true, ONE_REQUEST));
        work("1", ProviderWorkType.MAIN_GAME, "Committed game", List.of());
        recordWrites();
        when(store.checkpoint(RUN))
                .thenReturn(RunControl.CONTINUE, RunControl.CONTINUE)
                .thenThrow(new SynchronizationWriteException(Reason.OWNERSHIP_LOST));

        var report = service.synchronize(REQUEST);

        verify(provider, never()).fetchWorks(List.of("2"));
        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.PARTIAL);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_OWNERSHIP_LOST");
        verify(store, never()).completeRun(any(), anyInt());
        verify(store, never()).completeCoveredRun(any(), anyInt());
    }

    @Test
    void aGameWriteRefusedForLostOwnershipEndsTheRunInsteadOfFailingOneGame() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2"), 3, 2L, true, ONE_REQUEST));
        work("1", ProviderWorkType.MAIN_GAME, "Fenced game", List.of());
        when(store.saveGame(eq(RUN), any()))
                .thenThrow(new SynchronizationWriteException(Reason.OWNERSHIP_LOST));

        var report = service.synchronize(REQUEST);

        verify(provider, never()).fetchWorks(List.of("2"));
        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.FAILED);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_OWNERSHIP_LOST");
        assertThat(progress.events).doesNotContain("gameFailed:1/1:PERSISTENCE:OWNERSHIP_LOST");
        verify(store, never()).completeRun(any(), anyInt());
    }

    @Test
    void aRepairBatchStopsBeforeItsNextGameReference() {
        startRun();
        work("2", ProviderWorkType.MAIN_GAME, "Repaired game", List.of());
        known("2", KNOWN_GAME);
        recordWrites();
        when(store.checkpoint(RUN)).thenReturn(RunControl.CONTINUE, RunControl.STOP_REQUESTED);

        var report = service.repairGames(List.of("2", "3"), false);

        verify(provider, never()).fetchWorks(List.of("3"));
        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.PARTIAL);
        assertThat(report.outcomeCode()).isEqualTo("SYNCHRONIZATION_STOPPED");
        verify(store).completeRun(report, 50);
    }

    @Test
    void aRepairPreviewHasNoRunAndNoSafePoints() {
        when(provider.isConfigured()).thenReturn(true);
        when(provider.providerName()).thenReturn("IGDB");
        work("2", ProviderWorkType.MAIN_GAME, "Previewed game", List.of());
        known("2", KNOWN_GAME);
        when(store.previewGame(any())).thenReturn(new WriteResult(false, false, 0, 0, 0, 0));

        var report = service.repairGames(List.of("2"), true);

        assertThat(report.outcomeCode()).isEqualTo("CATALOGUE_REPAIR_PREVIEW");
        verify(store, never()).checkpoint(any());
    }

    @Test
    void anUnexpectedFailureNamesOnlyItsTypeAndStillFinishesTheRunBeforePropagating() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1"), 1, 1L, true, ONE_REQUEST));
        work("1", ProviderWorkType.MAIN_GAME, "Game", List.of());
        when(store.loadGame(eq("1"), anyInt()))
                .thenThrow(new IllegalStateException("connection refused to private-host"));

        assertThatThrownBy(() -> service.synchronize(REQUEST))
                .isInstanceOf(IllegalStateException.class);

        assertThat(progress.events)
                .contains(
                        "runFailed:RUN:UNEXPECTED_FAILURE:java.lang.IllegalStateException",
                        "finished:FAILED");
        assertThat(String.join(" ", progress.events)).doesNotContain("private-host");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "MAIN_GAME,false,true,true",
        "REMAKE,false,true,true",
        "REMASTER,false,true,false",
        "STANDALONE_EXPANSION,false,true,true",
        "MAIN_GAME,true,false,false",
        "REMAKE,true,false,true",
        "PORT,false,true,false",
        "EXPANDED_GAME,false,true,false",
        "ADD_ON,false,false,false"
    })
    void featuredEvidenceUsesExistingImportTypesAndExcludesEditionsOnlyFromFeatured(
            ProviderWorkType type, boolean edition, boolean eligible, boolean originalWork) {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("2"), 1, 2L, true, ONE_REQUEST));
        known("2", KNOWN_GAME);
        var work =
                new ProviderWork(
                        "2",
                        "Existing game",
                        type,
                        Instant.parse("2026-10-03T00:00:00Z"),
                        Optional.empty(),
                        List.of(),
                        Optional.empty(),
                        List.of(),
                        List.of(),
                        Optional.of(
                                new CatalogueProviderPort.ProviderFeaturedEvidence(
                                        Optional.of(java.time.LocalDate.of(2026, 10, 1)),
                                        edition,
                                        Optional.of(292L))));
        when(provider.fetchWorks(List.of("2")))
                .thenReturn(new ProviderWorkBatch(List.of(work), ONE_REQUEST));
        List<GameWrite> writes = recordWrites();
        service.synchronize(REQUEST);
        assertThat(writes)
                .singleElement()
                .satisfies(
                        w ->
                                assertThat(w.featuredEvidence())
                                        .isEqualTo(
                                                new FeaturedEvidenceWrite.Observe(
                                                        Optional.of(
                                                                java.time.LocalDate.of(
                                                                        2026, 10, 1)),
                                                        eligible,
                                                        originalWork,
                                                        Optional.of(292L))));
    }

    @Test
    void selectsTheFeaturedImageAndTheLogoInsideEachGameWrite() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1"), 1, 1L, true, ONE_REQUEST));
        workWithMedia(
                "1",
                List.of(
                        image(ImageKind.SCREENSHOT, "shot", 1920, 1080, false),
                        image(ImageKind.ARTWORK, "portrait", 1000, 1500, false),
                        image(ImageKind.ARTWORK, "keyart", 2560, 1440, false)),
                Optional.of(SOURCE));
        when(provider.logos(List.of("1")))
                .thenReturn(
                        new LogoBatch(
                                Map.of(
                                        "1",
                                        List.of(
                                                image(ImageKind.LOGO, "boxed", 800, 300, false),
                                                image(ImageKind.LOGO, "clear", 900, 320, true))),
                                ONE_REQUEST));
        List<GameWrite> writes = recordWrites();

        var report = service.synchronize(REQUEST);

        // The wide artwork wins over the earlier wide screenshot; only a transparent logo can
        // stand over artwork without a box around it.
        assertThat(writes.getFirst().media())
                .isEqualTo(
                        new FeaturedMediaWrite(
                                new MediaWrite.Observe(
                                        ImageKind.ARTWORK, "keyart", 2560, 1440, false, SOURCE),
                                new MediaWrite.Observe(
                                        ImageKind.SCREENSHOT, "shot", 1920, 1080, false, SOURCE),
                                new MediaWrite.Observe(
                                        ImageKind.LOGO, "clear", 900, 320, true, SOURCE)));
        assertThat(report.counters().featuredImageObservedGames()).isEqualTo(1);
        assertThat(report.counters().logoObservedGames()).isEqualTo(1);
        assertThat(report.counters().logoUnavailableGames()).isZero();
    }

    @Test
    void missingUnusableOrUnattributedMediaKeepTheLastValidSelection() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2", "3"), 3, 3L, true, ONE_REQUEST));
        workWithMedia("1", List.of(), Optional.of(SOURCE));
        workWithMedia(
                "2",
                List.of(image(ImageKind.ARTWORK, "animated", 1920, 1080, false, true)),
                Optional.of(SOURCE));
        workWithMedia(
                "3",
                List.of(image(ImageKind.ARTWORK, "unattributed", 1920, 1080, false)),
                Optional.empty());
        when(provider.logos(any()))
                .thenReturn(
                        new LogoBatch(
                                Map.of(
                                        "3",
                                        List.of(image(ImageKind.LOGO, "clear", 900, 320, true))),
                                ONE_REQUEST));
        List<GameWrite> writes = recordWrites();

        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.SUCCEEDED);
        assertThat(writes).extracting(GameWrite::media).containsOnly(FeaturedMediaWrite.KEEP);
        assertThat(report.counters().featuredImageObservedGames()).isZero();
        assertThat(report.counters().logoObservedGames()).isZero();
        assertThat(report.counters().logoUnavailableGames()).isZero();
    }

    @Test
    void anUnavailableLogoAnswerKeepsEveryLogoAndNeverFailsAGame() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2"), 2, 2L, true, ONE_REQUEST));
        workWithMedia(
                "1",
                List.of(image(ImageKind.ARTWORK, "keyart", 2560, 1440, false)),
                Optional.of(SOURCE));
        workWithMedia("2", List.of(), Optional.of(SOURCE));
        when(provider.logos(any()))
                .thenThrow(
                        new ProviderRequestException(
                                ProviderFailureCode.PROVIDER_UNAVAILABLE, ONE_REQUEST));
        List<GameWrite> writes = recordWrites();

        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.SUCCEEDED);
        assertThat(report.counters().createdGames()).isEqualTo(2);
        assertThat(writes).extracting(write -> write.media().logo()).containsOnly(MediaWrite.KEEP);
        // The image comes with the work itself, so a failed logo lookup never holds it back.
        assertThat(writes.getFirst().media().image()).isInstanceOf(MediaWrite.Observe.class);
        assertThat(report.counters().featuredImageObservedGames()).isEqualTo(1);
        assertThat(report.counters().logoUnavailableGames()).isEqualTo(2);
        assertThat(progress.events)
                .containsSubsequence(
                        "pageFetched:1:2",
                        "pageLookupUnavailable:1:2:PROVIDER_LOGOS:PROVIDER_UNAVAILABLE",
                        "gameSucceeded:1/1:CREATED",
                        "gameSucceeded:1/2:CREATED");
    }

    @Test
    void repairNeverAsksForPageLookupsAndKeepsUnavailableEvidenceAndLogo() {
        startRun();
        work("2", ProviderWorkType.MAIN_GAME, "Repaired game", List.of());
        known("2", KNOWN_GAME);
        List<GameWrite> writes = recordWrites();

        var report = service.repairGames(List.of("2"), false);

        assertThat(writes)
                .extracting(GameWrite::featuredEvidence)
                .containsExactly(FeaturedEvidenceWrite.KEEP);
        assertThat(writes).extracting(GameWrite::media).containsExactly(FeaturedMediaWrite.KEEP);
        assertThat(report.counters().popularityUnavailableGames()).isEqualTo(1);
        assertThat(report.counters().logoUnavailableGames()).isZero();
        verify(provider, never()).logos(any());
    }

    @Test
    void recordsTheObservedPlayerScoreAbsenceOrKeepsTheLastValidOneInsideEachGameWrite() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1", "2", "3", "4"), 4, 4L, true, ONE_REQUEST));
        var score = new ExternalScore(new BigDecimal("87.4"), 1434);
        workWithScore("1", Optional.of(new ProviderPlayerScore(Optional.of(score))), SOURCE);
        workWithScore("2", Optional.of(ProviderPlayerScore.NONE), SOURCE);
        workWithScore("3", Optional.empty(), SOURCE);
        // A score that cannot be attributed to its own work is incomplete evidence.
        workWithScore("4", Optional.of(new ProviderPlayerScore(Optional.of(score))), null);
        List<GameWrite> writes = recordWrites();

        var report = service.synchronize(REQUEST);

        assertThat(report.outcome()).isEqualTo(SynchronizationOutcome.SUCCEEDED);
        assertThat(writes)
                .extracting(GameWrite::playerScore)
                .containsExactly(
                        new ExternalScoreWrite.Observe(
                                Optional.of(score), Optional.of(SOURCE), Optional.of(UPDATED)),
                        new ExternalScoreWrite.Observe(
                                Optional.empty(), Optional.of(SOURCE), Optional.of(UPDATED)),
                        ExternalScoreWrite.KEEP,
                        ExternalScoreWrite.KEEP);
        assertThat(report.counters().playerScoreObservedGames()).isEqualTo(1);
        assertThat(report.counters().playerScoreAbsentGames()).isEqualTo(1);
        assertThat(report.counters().playerScoreUnavailableGames()).isEqualTo(2);
    }

    @Test
    void anAbsenceNeedsNoAttributionAndAnUnknownRecordUpdateTimeIsNeverInvented() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1"), 1, 1L, true, ONE_REQUEST));
        when(provider.fetchWorks(List.of("1")))
                .thenReturn(
                        new ProviderWorkBatch(
                                List.of(
                                        new ProviderWork(
                                                "1",
                                                "Game 1",
                                                ProviderWorkType.MAIN_GAME,
                                                null,
                                                Optional.empty(),
                                                List.of(),
                                                Optional.empty(),
                                                List.of(),
                                                List.of(),
                                                Optional.empty(),
                                                Optional.empty(),
                                                Optional.of(ProviderPlayerScore.NONE))),
                                ONE_REQUEST));
        List<GameWrite> writes = recordWrites();

        service.synchronize(REQUEST);

        assertThat(writes)
                .extracting(GameWrite::playerScore)
                .containsExactly(
                        new ExternalScoreWrite.Observe(
                                Optional.empty(), Optional.empty(), Optional.empty()));
    }

    @Test
    void repairRefreshesThePlayerScoreBecauseItArrivesWithTheWork() {
        startRun();
        var score = new ExternalScore(new BigDecimal("83.67"), 604);
        workWithScore("2", Optional.of(new ProviderPlayerScore(Optional.of(score))), SOURCE);
        known("2", KNOWN_GAME);
        List<GameWrite> writes = recordWrites();

        var report = service.repairGames(List.of("2"), false);

        assertThat(writes)
                .extracting(GameWrite::playerScore)
                .containsExactly(
                        new ExternalScoreWrite.Observe(
                                Optional.of(score), Optional.of(SOURCE), Optional.of(UPDATED)));
        assertThat(report.counters().playerScoreObservedGames()).isEqualTo(1);
    }

    @Test
    void aFailedGameWriteNeverCountsItsPlayerScore() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(new ReleasePage(List.of("1"), 1, 1L, true, ONE_REQUEST));
        workWithScore(
                "1",
                Optional.of(
                        new ProviderPlayerScore(
                                Optional.of(new ExternalScore(new BigDecimal("70"), 9)))),
                SOURCE);
        when(store.saveGame(eq(RUN), any()))
                .thenThrow(new SynchronizationWriteException(Reason.PERSISTENCE_WRITE_FAILED));

        var report = service.synchronize(REQUEST);

        assertThat(report.counters().failedGames()).isEqualTo(1);
        assertThat(report.counters().playerScoreObservedGames()).isZero();
        assertThat(report.counters().playerScoreUnavailableGames()).isZero();
    }

    @Test
    void countsTheStoredScoreChangeEachCommittedWriteReports() {
        startRun();
        when(provider.releaseGames(any(), any(), anyLong(), anyInt()))
                .thenReturn(
                        new ReleasePage(
                                List.of("1", "2", "3", "4", "5"), 5, 5L, true, ONE_REQUEST));
        var score =
                Optional.of(
                        new ProviderPlayerScore(Optional.of(new ExternalScore(BigDecimal.TEN, 1))));
        for (String id : List.of("1", "2", "3", "4", "5")) {
            workWithScore(id, score, SOURCE);
        }
        var changes =
                List.of(
                        ExternalScoreChange.CREATED,
                        ExternalScoreChange.UPDATED,
                        ExternalScoreChange.REMOVED,
                        ExternalScoreChange.UNCHANGED,
                        ExternalScoreChange.NONE);
        var next = new java.util.concurrent.atomic.AtomicInteger();
        when(store.saveGame(eq(RUN), any()))
                .thenAnswer(
                        invocation ->
                                new WriteResult(
                                        false,
                                        false,
                                        0,
                                        0,
                                        0,
                                        0,
                                        changes.get(next.getAndIncrement())));

        var counters = service.synchronize(REQUEST).counters();

        assertThat(
                        List.of(
                                counters.playerScoreCreatedGames(),
                                counters.playerScoreUpdatedGames(),
                                counters.playerScoreRemovedGames(),
                                counters.playerScoreUnchangedGames()))
                .containsExactly(1L, 1L, 1L, 1L);
        assertThat(counters.playerScoreObservedGames()).isEqualTo(5);
    }

    private static final Instant UPDATED = Instant.parse("2026-05-01T00:00:00Z");

    private void workWithScore(
            String providerId, Optional<ProviderPlayerScore> score, String attributionUrl) {
        when(provider.fetchWorks(List.of(providerId)))
                .thenReturn(
                        new ProviderWorkBatch(
                                List.of(
                                        new ProviderWork(
                                                providerId,
                                                "Game " + providerId,
                                                ProviderWorkType.MAIN_GAME,
                                                UPDATED,
                                                Optional.empty(),
                                                List.of(),
                                                Optional.ofNullable(attributionUrl),
                                                List.of(),
                                                List.of(),
                                                Optional.empty(),
                                                Optional.empty(),
                                                score)),
                                ONE_REQUEST));
    }

    private List<GameWrite> recordWrites() {
        List<GameWrite> writes = new ArrayList<>();
        when(store.saveGame(eq(RUN), any()))
                .thenAnswer(
                        invocation -> {
                            GameWrite write = invocation.getArgument(1);
                            writes.add(write);
                            return new WriteResult(write.creating(), false, 0, 0, 0, 0);
                        });
        return writes;
    }

    private void startRun() {
        when(provider.isConfigured()).thenReturn(true);
        when(provider.providerName()).thenReturn("IGDB");
        when(store.beginRun(any(), any(), any(), any())).thenReturn(Optional.of(RUN));
        when(store.checkpoint(RUN)).thenReturn(RunControl.CONTINUE);
        // A batch that delivers no work: each Game is then asked for alone, as the tests stub it.
        batch(List.of(), ProviderCallStatistics.none());
        when(provider.logos(any()))
                .thenReturn(new LogoBatch(Map.of(), ProviderCallStatistics.none()));
        when(provider.attention(any()))
                .thenReturn(
                        new CatalogueProviderPort.AttentionBatch(
                                Map.of(), ProviderCallStatistics.none()));
    }

    private void batch(List<ProviderWork> works, ProviderCallStatistics statistics) {
        when(provider.fetchWorks(argThat(ids -> ids != null && ids.size() > 1)))
                .thenReturn(new ProviderWorkBatch(works, statistics));
    }

    private static ProviderWork plainWork(String providerId) {
        return new ProviderWork(
                providerId,
                "Game " + providerId,
                ProviderWorkType.MAIN_GAME,
                UPDATED,
                Optional.empty(),
                List.of(),
                Optional.empty(),
                List.of(),
                List.of());
    }

    private void workWithMedia(
            String providerId, List<ProviderImage> images, Optional<String> attributionUrl) {
        when(provider.fetchWorks(List.of(providerId)))
                .thenReturn(
                        new ProviderWorkBatch(
                                List.of(
                                        new ProviderWork(
                                                providerId,
                                                "Game " + providerId,
                                                ProviderWorkType.MAIN_GAME,
                                                Instant.parse("2026-05-01T00:00:00Z"),
                                                Optional.empty(),
                                                images,
                                                attributionUrl,
                                                List.of(),
                                                List.of())),
                                ONE_REQUEST));
    }

    private static ProviderImage image(
            ImageKind kind, String reference, int width, int height, boolean transparent) {
        return image(kind, reference, width, height, transparent, false);
    }

    private static ProviderImage image(
            ImageKind kind,
            String reference,
            int width,
            int height,
            boolean transparent,
            boolean animated) {
        return new ProviderImage(kind, reference, width, height, transparent, animated);
    }

    /** Two staged references sharing one release tuple, which no reference stands for. */
    private void conflictingReleases(String providerId) {
        var platform = new ProviderPlatform("508", "Nintendo Switch 2", "switch-2");
        var day = new ReleaseDate.Day(LocalDate.parse("2026-05-01"));
        when(provider.fetchWorks(List.of(providerId)))
                .thenReturn(
                        new ProviderWorkBatch(
                                List.of(
                                        new ProviderWork(
                                                providerId,
                                                "Conflicting game",
                                                ProviderWorkType.MAIN_GAME,
                                                Instant.parse("2026-05-01T00:00:00Z"),
                                                Optional.empty(),
                                                List.of(),
                                                Optional.empty(),
                                                List.of(
                                                        new ProviderRelease(
                                                                "r1",
                                                                platform,
                                                                Optional.empty(),
                                                                day,
                                                                ProviderReleaseSignal.NONE,
                                                                ReleaseStage.FULL_RELEASE),
                                                        new ProviderRelease(
                                                                "r2",
                                                                platform,
                                                                Optional.empty(),
                                                                day,
                                                                ProviderReleaseSignal.NONE,
                                                                ReleaseStage.FULL_RELEASE)),
                                                List.of())),
                                ONE_REQUEST));
    }

    private void work(
            String providerId,
            ProviderWorkType type,
            String title,
            List<ProviderMappingFailure> failures) {
        when(provider.fetchWorks(List.of(providerId)))
                .thenReturn(
                        new ProviderWorkBatch(
                                List.of(
                                        new ProviderWork(
                                                providerId,
                                                title,
                                                type,
                                                Instant.parse("2026-05-01T00:00:00Z"),
                                                Optional.empty(),
                                                List.of(),
                                                Optional.empty(),
                                                List.of(),
                                                failures)),
                                ONE_REQUEST));
    }

    private void known(String providerId, UUID gameId) {
        when(store.loadGame(eq(providerId), anyInt()))
                .thenReturn(
                        Optional.of(
                                new GameState(
                                        gameId,
                                        "Published title",
                                        "published-title",
                                        new CoverSelection.ProductFallback(
                                                "/fallback.svg", "Product", "Published title"),
                                        Map.of())));
    }

    /** Records the event sequence in a compact, bounded vocabulary. */
    private static final class RecordingProgress implements SynchronizationProgress {
        private final List<String> events = new ArrayList<>();
        private final Map<Integer, SynchronizedGameIdentity> identities = new HashMap<>();
        private Counters lastCounters;
        private CatalogueSynchronizationReport finished;

        @Override
        public Run started(
                UUID runId,
                CatalogueSynchronizationRequest request,
                Instant startedAt,
                int providerPageSize) {
            events.add("started:" + runId);
            return new Run() {
                @Override
                public void pageRequested(int page, Counters counters) {
                    observe("pageRequested:" + page, counters);
                }

                @Override
                public void pageFetched(int page, int games, Counters counters) {
                    observe("pageFetched:" + page + ":" + games, counters);
                }

                @Override
                public void pageLookupUnavailable(
                        int page, int games, Failure failure, Counters counters) {
                    observe(
                            "pageLookupUnavailable:"
                                    + page
                                    + ":"
                                    + games
                                    + ":"
                                    + failure.stage()
                                    + ":"
                                    + failure.reason(),
                            counters);
                }

                @Override
                public void gameSucceeded(
                        int page, int position, GameResult result, Counters counters) {
                    observe("gameSucceeded:" + page + "/" + position + ":" + result, counters);
                }

                @Override
                public void gameFailed(
                        int page,
                        int position,
                        Failure failure,
                        Optional<SynchronizedGameIdentity> game,
                        Counters counters) {
                    game.ifPresent(identity -> identities.put(position, identity));
                    observe(
                            "gameFailed:"
                                    + page
                                    + "/"
                                    + position
                                    + ":"
                                    + failure.stage()
                                    + ":"
                                    + failure.reason()
                                    + ":"
                                    + game.map(RecordingProgress::identity).orElse("none"),
                            counters);
                }

                @Override
                public void pageCompleted(int page, Counters counters) {
                    observe("pageCompleted:" + page, counters);
                }

                @Override
                public void runFailed(Failure failure, Counters counters) {
                    observe(
                            "runFailed:"
                                    + failure.stage()
                                    + ":"
                                    + failure.reason()
                                    + ":"
                                    + failure.failureType().orElse("-"),
                            counters);
                }

                @Override
                public void finished(CatalogueSynchronizationReport report) {
                    events.add("finished:" + report.outcome());
                    finished = report;
                }
            };
        }

        @Override
        public void skipped(CatalogueSynchronizationReport report) {
            events.add("skipped:" + report.outcomeCode());
        }

        /** Unpublished identities are random, so only their state is part of the sequence. */
        private static String identity(SynchronizedGameIdentity identity) {
            return identity.published()
                    ? "published:" + identity.gameId() + ":" + identity.slug()
                    : "unpublished";
        }

        private void observe(String event, Counters counters) {
            events.add(event);
            lastCounters = counters;
        }
    }
}
