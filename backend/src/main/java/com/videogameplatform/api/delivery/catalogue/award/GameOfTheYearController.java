package com.videogameplatform.api.delivery.catalogue.award;

import com.videogameplatform.api.delivery.ConditionalRequestSupport;
import com.videogameplatform.api.delivery.catalogue.CatalogueCoverMapper;
import com.videogameplatform.api.delivery.catalogue.DiscoveryScoresReader;
import com.videogameplatform.api.delivery.catalogue.release.FeaturedReleaseController;
import com.videogameplatform.api.delivery.catalogue.release.ReleaseHttpProperties;
import com.videogameplatform.api.generated.GameOfTheYearApi;
import com.videogameplatform.api.generated.model.DiscoveryScores;
import com.videogameplatform.api.generated.model.GameOfTheYear;
import com.videogameplatform.api.generated.model.GameOfTheYearEdition;
import com.videogameplatform.api.generated.model.GameOfTheYearGame;
import com.videogameplatform.api.generated.model.GameOfTheYearNominee;
import com.videogameplatform.api.generated.model.GameOfTheYearStatus;
import com.videogameplatform.api.generated.model.RatingEligibility;
import com.videogameplatform.catalogue.application.awards.GetGameOfTheYearUseCase;
import com.videogameplatform.catalogue.application.awards.GetGameOfTheYearUseCase.Edition;
import com.videogameplatform.catalogue.application.awards.GetGameOfTheYearUseCase.Game;
import com.videogameplatform.catalogue.application.awards.GetGameOfTheYearUseCase.Nominee;
import com.videogameplatform.catalogue.application.details.GameNotFoundException;
import com.videogameplatform.catalogue.application.details.GetGameDetailsUseCase;
import com.videogameplatform.ratings.application.GetRatingContextUseCase;
import java.net.URI;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public HTTP adapter for the Game of the Year section (UC-029). It composes the edition with the
 * scores and the rating eligibility of its at most ten games; neither affects the award.
 */
@RestController
@RequestMapping("/api/v1")
public class GameOfTheYearController implements GameOfTheYearApi {

    private final GetGameOfTheYearUseCase award;
    private final DiscoveryScoresReader scores;
    private final GetGameDetailsUseCase details;
    private final GetRatingContextUseCase ratings;
    private final CatalogueCoverMapper covers;
    private final ReleaseHttpProperties properties;
    private final ConditionalRequestSupport conditionalRequests;

    GameOfTheYearController(
            GetGameOfTheYearUseCase award,
            DiscoveryScoresReader scores,
            GetGameDetailsUseCase details,
            GetRatingContextUseCase ratings,
            CatalogueCoverMapper covers,
            ReleaseHttpProperties properties,
            ConditionalRequestSupport conditionalRequests) {
        this.award = award;
        this.scores = scores;
        this.details = details;
        this.ratings = ratings;
        this.covers = covers;
        this.properties = properties;
        this.conditionalRequests = conditionalRequests;
    }

    @Override
    public ResponseEntity<GameOfTheYear> getGameOfTheYear(Integer year, String ifNoneMatch) {
        GetGameOfTheYearUseCase.Result result = award.get(Optional.ofNullable(year));
        GameOfTheYear body = new GameOfTheYear(result.years());
        result.edition().map(this::toEdition).ifPresent(body::setEdition);
        String entityTag = conditionalRequests.strongEntityTag(body);
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CACHE_CONTROL, properties.cacheControl());
        headers.setETag(entityTag);
        if (conditionalRequests.matches(ifNoneMatch, entityTag)) {
            return ResponseEntity.status(304).headers(headers).build();
        }
        return ResponseEntity.ok().headers(headers).body(body);
    }

    public static GameOfTheYearStatus toStatus(
            com.videogameplatform.catalogue.application.awards.GameOfTheYearStatus status) {
        return switch (status) {
            case NOMINEES_PENDING -> GameOfTheYearStatus.NOMINEES_PENDING;
            case WINNER_PENDING -> GameOfTheYearStatus.WINNER_PENDING;
            case AWARDED -> GameOfTheYearStatus.AWARDED;
        };
    }

    private GameOfTheYearEdition toEdition(Edition edition) {
        Map<String, DiscoveryScores> gameScores =
                scores.read(
                        edition.nominees().stream()
                                .flatMap(nominee -> nominee.game().stream())
                                .map(Game::gameId)
                                .collect(Collectors.toSet()));
        return new GameOfTheYearEdition(
                edition.year(),
                toStatus(edition.status()),
                URI.create(edition.sourceUrl()),
                edition.nominees().stream()
                        .map(nominee -> toNominee(nominee, gameScores))
                        .toList());
    }

    private GameOfTheYearNominee toNominee(
            Nominee nominee, Map<String, DiscoveryScores> gameScores) {
        GameOfTheYearNominee body = new GameOfTheYearNominee(nominee.winner(), nominee.title());
        nominee.game()
                .flatMap(game -> toGame(game, gameScores.get(game.gameId())))
                .ifPresent(body::setGame);
        return body;
    }

    /** A Game that left the catalogue between the reads is presented as an uncatalogued nominee. */
    private Optional<GameOfTheYearGame> toGame(Game game, DiscoveryScores gameScores) {
        try {
            var context = details.get(game.gameId());
            var eligibility = ratings.eligibility(context);
            return Optional.of(
                    new GameOfTheYearGame(
                            game.gameId(),
                            game.slug(),
                            covers.toResponse(game.cover()),
                            FeaturedReleaseController.toImage(game.image()),
                            game.imagePosition(),
                            gameScores,
                            new RatingEligibility(
                                    eligibility.eligible(),
                                    RatingEligibility.ReasonEnum.valueOf(eligibility.reason()),
                                    context.evaluatedOn())));
        } catch (GameNotFoundException absent) {
            return Optional.empty();
        }
    }
}
