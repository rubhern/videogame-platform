package com.videogameplatform.api.delivery.catalogue.administration;

import com.videogameplatform.api.delivery.ApiRequestException;
import com.videogameplatform.api.delivery.catalogue.award.GameOfTheYearController;
import com.videogameplatform.api.generated.GameOfTheYearAdministrationApi;
import com.videogameplatform.api.generated.model.GameOfTheYearEditionDetail;
import com.videogameplatform.api.generated.model.GameOfTheYearEditionSummary;
import com.videogameplatform.api.generated.model.GameOfTheYearGameMatch;
import com.videogameplatform.api.generated.model.GameOfTheYearLoad;
import com.videogameplatform.api.generated.model.GameOfTheYearLoadResult;
import com.videogameplatform.api.generated.model.GameOfTheYearOverview;
import com.videogameplatform.api.generated.model.GameOfTheYearPreview;
import com.videogameplatform.api.generated.model.GameOfTheYearPreviewEdition;
import com.videogameplatform.api.generated.model.GameOfTheYearPreviewNominee;
import com.videogameplatform.api.generated.model.GameOfTheYearPrompt;
import com.videogameplatform.api.generated.model.GameOfTheYearStoredNominee;
import com.videogameplatform.api.generated.model.GameOfTheYearStoredNomineeGame;
import com.videogameplatform.api.generated.model.GameOfTheYearUpload;
import com.videogameplatform.api.generated.model.GameOfTheYearWarning;
import com.videogameplatform.api.generated.model.ProblemCode;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.Assignment;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.CataloguedGame;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.PreviewEdition;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.PreviewNominee;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.StoredNominee;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.Summary;
import java.net.URI;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Game of the Year editions for the catalogue operator (UC-029). The security boundary has already
 * required the operator authority, and CSRF proof for every command. Responses are never stored.
 */
@RestController
@RequestMapping("/api/v1")
public class GameOfTheYearAdministrationController implements GameOfTheYearAdministrationApi {

    private final GameOfTheYearEditions editions;

    GameOfTheYearAdministrationController(GameOfTheYearEditions editions) {
        this.editions = editions;
    }

    @Override
    public ResponseEntity<GameOfTheYearOverview> getGameOfTheYearAdministration() {
        GameOfTheYearEditions.Prompt prompt = editions.prompt();
        return ok(
                new GameOfTheYearOverview(
                        new GameOfTheYearPrompt(prompt.version(), prompt.template()),
                        summaries(editions.editions())));
    }

    @Override
    public ResponseEntity<GameOfTheYearPreview> previewGameOfTheYearFile(
            String xCsrfToken, GameOfTheYearUpload upload) {
        return ok(
                new GameOfTheYearPreview(
                        editions
                                .preview(GameOfTheYearFileReader.read(upload.getContent()))
                                .editions()
                                .stream()
                                .map(GameOfTheYearAdministrationController::preview)
                                .toList()));
    }

    @Override
    public ResponseEntity<GameOfTheYearLoadResult> loadGameOfTheYearEditions(
            String xCsrfToken, GameOfTheYearLoad load) {
        List<Assignment> assignments =
                load.getAssignments().stream()
                        .map(
                                assignment ->
                                        new Assignment(
                                                assignment.getYear(),
                                                assignment.getPosition(),
                                                Optional.ofNullable(assignment.getGameId())
                                                        .map(UUID::toString)))
                        .toList();
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(
                        new GameOfTheYearLoadResult(
                                summaries(
                                        editions.load(
                                                GameOfTheYearFileReader.read(load.getContent()),
                                                assignments))));
    }

    @Override
    public ResponseEntity<GameOfTheYearEditionDetail> getGameOfTheYearEdition(Integer year) {
        GameOfTheYearEditions.Detail detail =
                editions.edition(year).orElseThrow(GameOfTheYearAdministrationController::notFound);
        return ok(
                new GameOfTheYearEditionDetail(
                        summary(detail.edition()),
                        detail.nominees().stream()
                                .map(GameOfTheYearAdministrationController::stored)
                                .toList()));
    }

    @Override
    public ResponseEntity<Void> deleteGameOfTheYearEdition(String xCsrfToken, Integer year) {
        if (!editions.delete(year)) {
            throw notFound();
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static GameOfTheYearPreviewEdition preview(PreviewEdition preview) {
        return new GameOfTheYearPreviewEdition(
                preview.edition().year(),
                GameOfTheYearController.toStatus(preview.edition().status()),
                URI.create(preview.edition().source()),
                preview.replaces(),
                preview.nominees().stream()
                        .map(GameOfTheYearAdministrationController::nominee)
                        .toList());
    }

    private static GameOfTheYearPreviewNominee nominee(PreviewNominee preview) {
        GameOfTheYearPreviewNominee body =
                new GameOfTheYearPreviewNominee(
                        preview.position(),
                        preview.nominee().title(),
                        preview.nominee().winner(),
                        preview.warnings().stream()
                                .map(
                                        warning ->
                                                GameOfTheYearWarning.fromValue(
                                                        warning.name().toLowerCase(Locale.ROOT)))
                                .toList());
        preview.nominee().igdbSlug().ifPresent(body::setIgdbSlug);
        preview.match()
                .map(
                        match ->
                                new GameOfTheYearGameMatch(
                                        UUID.fromString(match.game().gameId()),
                                        match.game().title(),
                                        match.game().slug(),
                                        GameOfTheYearGameMatch.MatchedByEnum.fromValue(
                                                match.matchedBy().name().toLowerCase(Locale.ROOT))))
                .ifPresent(body::setMatch);
        return body;
    }

    private static GameOfTheYearStoredNominee stored(StoredNominee nominee) {
        GameOfTheYearStoredNominee body =
                new GameOfTheYearStoredNominee(
                        nominee.position(),
                        nominee.title(),
                        nominee.winner(),
                        switch (nominee.image()) {
                            case HERO -> GameOfTheYearStoredNominee.ImageEnum.HERO;
                            case CARD -> GameOfTheYearStoredNominee.ImageEnum.CARD;
                        },
                        nominee.imagePosition());
        nominee.game().map(GameOfTheYearAdministrationController::game).ifPresent(body::setGame);
        return body;
    }

    private static GameOfTheYearStoredNomineeGame game(CataloguedGame game) {
        return new GameOfTheYearStoredNomineeGame(
                UUID.fromString(game.gameId()), game.title(), game.slug());
    }

    private static List<GameOfTheYearEditionSummary> summaries(List<Summary> summaries) {
        return summaries.stream().map(GameOfTheYearAdministrationController::summary).toList();
    }

    private static GameOfTheYearEditionSummary summary(Summary edition) {
        GameOfTheYearEditionSummary body =
                new GameOfTheYearEditionSummary(
                        edition.year(),
                        GameOfTheYearController.toStatus(edition.status()),
                        URI.create(edition.sourceUrl()),
                        edition.nomineeCount(),
                        edition.unmatchedCount(),
                        edition.loadedAt().atOffset(ZoneOffset.UTC));
        edition.winnerTitle().ifPresent(body::setWinnerTitle);
        return body;
    }

    private static ApiRequestException notFound() {
        return new ApiRequestException(
                ProblemCode.GAME_OF_THE_YEAR_EDITION_NOT_FOUND, "/path/year");
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
