package com.videogameplatform.api.delivery.catalogue.administration;

import com.videogameplatform.api.delivery.ApiRequestException;
import com.videogameplatform.api.generated.SpanishOriginApi;
import com.videogameplatform.api.generated.model.GameSpanishOrigin;
import com.videogameplatform.api.generated.model.GameSpanishOriginDecision;
import com.videogameplatform.api.generated.model.GameSpanishOriginDecisionKind;
import com.videogameplatform.api.generated.model.GameSpanishOriginDecisionWrite;
import com.videogameplatform.api.generated.model.OriginBasis;
import com.videogameplatform.api.generated.model.OriginClassification;
import com.videogameplatform.api.generated.model.OriginGame;
import com.videogameplatform.api.generated.model.OriginStatus;
import com.videogameplatform.api.generated.model.PageMetadata;
import com.videogameplatform.api.generated.model.ProblemCode;
import com.videogameplatform.api.generated.model.SpanishOriginDecisionItem;
import com.videogameplatform.api.generated.model.SpanishOriginDecisionPage;
import com.videogameplatform.api.generated.model.SpanishOriginOverview;
import com.videogameplatform.api.generated.model.Studio;
import com.videogameplatform.api.generated.model.StudioCountryCorrection;
import com.videogameplatform.api.generated.model.StudioCountryCorrectionWrite;
import com.videogameplatform.api.generated.model.StudioDetail;
import com.videogameplatform.api.generated.model.StudioFilter;
import com.videogameplatform.api.generated.model.StudioPage;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.ClassifiedGame;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.CountryCorrection;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Decision;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.GameOrigin;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Justification;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.OriginDecision;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.PageRequest;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Evidence about Spanish-developed games for the catalogue operator (UC-031). The security boundary
 * has already required the operator authority, and CSRF proof for every command. Responses are
 * never stored.
 */
@RestController
@RequestMapping("/api/v1")
public class SpanishOriginController implements SpanishOriginApi {

    private final SpanishOriginEvidence evidence;

    SpanishOriginController(SpanishOriginEvidence evidence) {
        this.evidence = evidence;
    }

    @Override
    public ResponseEntity<SpanishOriginOverview> getSpanishOriginOverview() {
        SpanishOriginEvidence.Overview overview = evidence.overview();
        return ok(
                new SpanishOriginOverview(
                        overview.spanishGames(),
                        overview.studios(),
                        overview.studiosWithoutCountry(),
                        overview.studiosPendingObservation(),
                        overview.correctedStudios(),
                        overview.decidedGames()));
    }

    @Override
    public ResponseEntity<SpanishOriginDecisionPage> listSpanishOriginDecisions(
            Integer page, Integer pageSize) {
        var decisions = evidence.decisions(new PageRequest(page, pageSize));
        return ok(
                new SpanishOriginDecisionPage(
                        decisions.items().stream()
                                .map(
                                        item ->
                                                new SpanishOriginDecisionItem(
                                                        game(item.game()),
                                                        decision(item.decision())))
                                .toList(),
                        metadata(decisions)));
    }

    @Override
    public ResponseEntity<StudioPage> listStudios(
            String q, StudioFilter filter, Integer page, Integer pageSize) {
        var studios =
                evidence.studios(
                        Optional.ofNullable(q),
                        filter == null
                                ? SpanishOriginEvidence.StudioFilter.ALL
                                : SpanishOriginEvidence.StudioFilter.valueOf(
                                        filter.getValue().toUpperCase(Locale.ROOT)),
                        new PageRequest(page, pageSize));
        return ok(
                new StudioPage(
                        studios.items().stream().map(SpanishOriginController::studio).toList(),
                        metadata(studios)));
    }

    @Override
    public ResponseEntity<StudioDetail> getStudio(UUID studioId, Integer page, Integer pageSize) {
        var detail =
                evidence.studio(studioId.toString(), new PageRequest(page, pageSize))
                        .orElseThrow(SpanishOriginController::studioNotFound);
        return ok(
                new StudioDetail(
                        studio(detail.studio()),
                        detail.games().items().stream().map(SpanishOriginController::game).toList(),
                        metadata(detail.games())));
    }

    @Override
    public ResponseEntity<Studio> correctStudioCountry(
            String xCsrfToken, UUID studioId, StudioCountryCorrectionWrite write) {
        return ok(
                evidence.correctCountry(
                                studioId.toString(),
                                write.getCountry(),
                                justification(write.getJustification(), write.getEvidenceUrl()))
                        .map(SpanishOriginController::studio)
                        .orElseThrow(SpanishOriginController::studioNotFound));
    }

    @Override
    public ResponseEntity<Void> removeStudioCountryCorrection(String xCsrfToken, UUID studioId) {
        if (!evidence.removeCorrection(studioId.toString())) {
            throw studioNotFound();
        }
        return noContent();
    }

    @Override
    public ResponseEntity<GameSpanishOrigin> getGameSpanishOrigin(UUID gameId) {
        return ok(origin(evidence.game(gameId.toString())));
    }

    @Override
    public ResponseEntity<GameSpanishOrigin> decideGameSpanishOrigin(
            String xCsrfToken, UUID gameId, GameSpanishOriginDecisionWrite write) {
        return ok(
                origin(
                        evidence.decide(
                                gameId.toString(),
                                OriginDecision.valueOf(
                                        write.getDecision().getValue().toUpperCase(Locale.ROOT)),
                                justification(write.getJustification(), write.getEvidenceUrl()))));
    }

    @Override
    public ResponseEntity<Void> removeGameSpanishOriginDecision(String xCsrfToken, UUID gameId) {
        if (!evidence.removeDecision(gameId.toString())) {
            throw gameNotFound();
        }
        return noContent();
    }

    /** The contract bounds both texts; only a page that is not a real https address remains. */
    private static Justification justification(String text, String evidenceUrl) {
        try {
            return Justification.of(text, evidenceUrl);
        } catch (IllegalArgumentException invalid) {
            throw new ApiRequestException(
                    ProblemCode.SPANISH_ORIGIN_EVIDENCE_INVALID, "/evidenceUrl");
        }
    }

    private static GameSpanishOrigin origin(Optional<GameOrigin> found) {
        GameOrigin origin = found.orElseThrow(SpanishOriginController::gameNotFound);
        GameSpanishOrigin body =
                new GameSpanishOrigin(
                        game(origin.game()),
                        origin.developers().stream().map(SpanishOriginController::studio).toList());
        origin.decision().map(SpanishOriginController::decision).ifPresent(body::setDecision);
        return body;
    }

    private static OriginGame game(ClassifiedGame game) {
        OriginGame body =
                new OriginGame(
                        UUID.fromString(game.gameId()),
                        game.slug(),
                        game.title(),
                        new OriginClassification(
                                OriginStatus.fromValue(
                                        game.status().name().toLowerCase(Locale.ROOT)),
                                OriginBasis.fromValue(
                                        game.basis().name().toLowerCase(Locale.ROOT))));
        game.firstReleaseYear().ifPresent(body::setFirstReleaseYear);
        return body;
    }

    private static Studio studio(SpanishOriginEvidence.Studio studio) {
        Studio body =
                new Studio(
                        UUID.fromString(studio.studioId()), studio.name(), studio.developedGames());
        studio.providerCountry().ifPresent(body::setProviderCountry);
        studio.providerObservedAt()
                .map(instant -> instant.atOffset(ZoneOffset.UTC))
                .ifPresent(body::setProviderObservedAt);
        studio.effectiveCountry().ifPresent(body::setEffectiveCountry);
        studio.correction().map(SpanishOriginController::correction).ifPresent(body::setCorrection);
        return body;
    }

    private static StudioCountryCorrection correction(CountryCorrection correction) {
        StudioCountryCorrection body =
                new StudioCountryCorrection(
                        correction.country(),
                        correction.why().text(),
                        correction.correctedAt().atOffset(ZoneOffset.UTC));
        correction.why().evidence().ifPresent(body::setEvidenceUrl);
        return body;
    }

    private static GameSpanishOriginDecision decision(Decision decision) {
        GameSpanishOriginDecision body =
                new GameSpanishOriginDecision(
                        GameSpanishOriginDecisionKind.fromValue(
                                decision.decision().name().toLowerCase(Locale.ROOT)),
                        decision.why().text(),
                        decision.decidedAt().atOffset(ZoneOffset.UTC));
        decision.why().evidence().ifPresent(body::setEvidenceUrl);
        return body;
    }

    private static PageMetadata metadata(SpanishOriginEvidence.Page<?> page) {
        return new PageMetadata(
                page.request().number(),
                page.request().size(),
                page.totalItems(),
                page.totalPages());
    }

    private static ApiRequestException studioNotFound() {
        return new ApiRequestException(ProblemCode.STUDIO_NOT_FOUND, "/path/studioId");
    }

    private static ApiRequestException gameNotFound() {
        return new ApiRequestException(ProblemCode.GAME_NOT_FOUND, "/path/gameId");
    }

    private static ResponseEntity<Void> noContent() {
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
