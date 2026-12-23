package com.videogameplatform.catalogue.application.awards.internal;

import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.PreferredImage;
import com.videogameplatform.catalogue.application.awards.GameOfTheYearEditionNotFoundException;
import com.videogameplatform.catalogue.application.awards.GameOfTheYearStatus;
import com.videogameplatform.catalogue.application.awards.GetGameOfTheYearUseCase;
import com.videogameplatform.catalogue.application.awards.port.GameOfTheYearReadPort;
import com.videogameplatform.catalogue.application.cover.internal.CatalogueCoverPolicy;
import com.videogameplatform.catalogue.application.cover.port.ProviderImageReferenceResolver;
import com.videogameplatform.catalogue.application.releases.internal.FeaturedImageSelection;
import com.videogameplatform.catalogue.application.releases.port.FeaturedMediaReadPort;
import com.videogameplatform.catalogue.application.releases.port.FeaturedMediaReadPort.Media;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Composes one edition from at most three keyed reads, each bounded by its ten nominees. */
public final class GameOfTheYearService implements GetGameOfTheYearUseCase {

    private final GameOfTheYearReadPort editions;
    private final FeaturedMediaReadPort media;
    private final CatalogueCoverPolicy covers;
    private final FeaturedImageSelection images;

    public GameOfTheYearService(
            GameOfTheYearReadPort editions,
            FeaturedMediaReadPort media,
            CatalogueCoverPolicy covers,
            ProviderImageReferenceResolver imageResolver) {
        this.editions = editions;
        this.media = media;
        this.covers = covers;
        this.images = new FeaturedImageSelection(imageResolver);
    }

    @Override
    public Result get(Optional<Integer> year) {
        List<Integer> years = editions.years(VISIBLE_EDITIONS);
        if (year.isPresent() && !years.contains(year.orElseThrow())) {
            throw new GameOfTheYearEditionNotFoundException();
        }
        // An edition deleted between the two reads leaves nothing to show for its year.
        Optional<GameOfTheYearReadPort.Edition> edition =
                year.or(() -> years.stream().findFirst()).flatMap(editions::edition);
        if (year.isPresent() && edition.isEmpty()) {
            throw new GameOfTheYearEditionNotFoundException();
        }
        return new Result(years, edition.map(this::present));
    }

    private Edition present(GameOfTheYearReadPort.Edition edition) {
        Map<String, Media> stored =
                media.findFeaturedMedia(
                        edition.nominees().stream()
                                .flatMap(nominee -> nominee.game().stream())
                                .map(GameOfTheYearReadPort.Game::gameId)
                                .toList());
        List<Nominee> nominees =
                edition.nominees().stream()
                        .map(
                                nominee ->
                                        new Nominee(
                                                nominee.title(),
                                                nominee.winner(),
                                                nominee.game()
                                                        .map(game -> game(nominee, game, stored))))
                        .toList();
        return new Edition(
                edition.year(),
                GameOfTheYearStatus.of(
                        nominees.size(), nominees.stream().anyMatch(Nominee::winner)),
                edition.sourceUrl(),
                nominees);
    }

    private Game game(
            GameOfTheYearReadPort.Nominee nominee,
            GameOfTheYearReadPort.Game game,
            Map<String, Media> stored) {
        var cover = covers.resolve(game.cover());
        Media media = stored.getOrDefault(game.gameId(), Media.NONE);
        return new Game(
                game.gameId(),
                game.slug(),
                cover,
                nominee.image() == PreferredImage.HERO
                        ? images.landscape(media.image(), media.cardImage(), cover, game.title())
                        : images.landscape(media.cardImage(), media.image(), cover, game.title()),
                nominee.imagePosition());
    }
}
