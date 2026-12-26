package com.videogameplatform.catalogue.application.origin.internal;

import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence;
import com.videogameplatform.catalogue.application.origin.port.SpanishOriginStore;
import com.videogameplatform.catalogue.application.origin.port.SpanishOriginStore.GameEvidence;
import com.videogameplatform.catalogue.application.origin.port.SpanishOriginStore.Slice;
import com.videogameplatform.catalogue.application.search.SearchQueryInvalidException;
import com.videogameplatform.catalogue.domain.CatalogueSearchText;
import com.videogameplatform.catalogue.domain.CountryCode;
import com.videogameplatform.catalogue.domain.SpanishOriginPolicy;
import com.videogameplatform.catalogue.domain.SpanishOriginPolicy.GameDecision;
import java.time.Clock;
import java.util.Optional;

/** Explains and corrects the origin of Games (UC-031); the policy alone decides what counts. */
public final class SpanishOriginService implements SpanishOriginEvidence {

    private final SpanishOriginStore store;
    private final Clock clock;

    public SpanishOriginService(SpanishOriginStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    public Overview overview() {
        return store.overview();
    }

    @Override
    public Page<Studio> studios(Optional<String> name, StudioFilter filter, PageRequest page) {
        Optional<CatalogueSearchText> search = name.map(CatalogueSearchText::of);
        if (search.filter(CatalogueSearchText::isEmpty).isPresent()) {
            throw new SearchQueryInvalidException();
        }
        Slice<Studio> studios = store.studios(search, filter, page);
        return new Page<>(studios.items(), page, studios.totalItems());
    }

    @Override
    public Optional<StudioGames> studio(String studioId, PageRequest page) {
        return store.studio(studioId)
                .map(
                        studio -> {
                            Slice<GameEvidence> games = store.gamesOf(studioId, page);
                            return new StudioGames(
                                    studio,
                                    new Page<>(
                                            games.items().stream()
                                                    .map(SpanishOriginService::classified)
                                                    .toList(),
                                            page,
                                            games.totalItems()));
                        });
    }

    @Override
    public Optional<Studio> correctCountry(String studioId, int country, Justification why) {
        int code = new CountryCode(country).value();
        return store.correct(studioId, new CountryCorrection(code, why, clock.instant()))
                ? store.studio(studioId)
                : Optional.empty();
    }

    @Override
    public boolean removeCorrection(String studioId) {
        return store.removeCorrection(studioId);
    }

    @Override
    public Optional<GameOrigin> game(String gameId) {
        return store.game(gameId)
                .map(
                        evidence ->
                                new GameOrigin(
                                        classified(evidence),
                                        evidence.decision(),
                                        store.developers(gameId)));
    }

    @Override
    public Optional<GameOrigin> decide(String gameId, OriginDecision decision, Justification why) {
        return store.decide(gameId, new Decision(decision, why, clock.instant()))
                ? game(gameId)
                : Optional.empty();
    }

    @Override
    public boolean removeDecision(String gameId) {
        return store.removeDecision(gameId);
    }

    @Override
    public Page<DecidedGame> decisions(PageRequest page) {
        Slice<GameEvidence> games = store.decidedGames(page);
        return new Page<>(
                games.items().stream()
                        .map(
                                evidence ->
                                        new DecidedGame(
                                                classified(evidence),
                                                evidence.decision().orElseThrow()))
                        .toList(),
                page,
                games.totalItems());
    }

    private static ClassifiedGame classified(GameEvidence evidence) {
        SpanishOriginPolicy.Classification classification =
                SpanishOriginPolicy.classify(
                        evidence.decision()
                                .map(decision -> GameDecision.valueOf(decision.decision().name())),
                        evidence.developers());
        return new ClassifiedGame(
                evidence.gameId(),
                evidence.slug(),
                evidence.title(),
                evidence.firstReleaseYear(),
                OriginStatus.valueOf(classification.origin().name()),
                OriginBasis.valueOf(classification.basis().name()));
    }
}
