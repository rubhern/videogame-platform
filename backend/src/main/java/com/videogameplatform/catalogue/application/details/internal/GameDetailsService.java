package com.videogameplatform.catalogue.application.details.internal;

import com.videogameplatform.catalogue.application.cover.internal.CatalogueCoverPolicy;
import com.videogameplatform.catalogue.application.cover.port.ProviderImageReferenceResolver;
import com.videogameplatform.catalogue.application.details.GameDetailsResult;
import com.videogameplatform.catalogue.application.details.GameNotFoundException;
import com.videogameplatform.catalogue.application.details.GetGameDetailsUseCase;
import com.videogameplatform.catalogue.application.details.port.GameDetailsReadPort;
import com.videogameplatform.catalogue.application.internal.CatalogueReleaseMapping;
import com.videogameplatform.catalogue.application.releases.internal.FeaturedImageSelection;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/** Framework-independent UC-003 catalogue read with one application evaluation instant. */
public final class GameDetailsService implements GetGameDetailsUseCase {
    private final GameDetailsReadPort readPort;
    private final CatalogueCoverPolicy covers;
    private final Clock clock;
    private final FeaturedImageSelection images;

    public GameDetailsService(
            GameDetailsReadPort readPort,
            CatalogueCoverPolicy covers,
            ProviderImageReferenceResolver resolver,
            Clock clock) {
        this.readPort = readPort;
        this.covers = covers;
        this.clock = clock;
        this.images = new FeaturedImageSelection(resolver);
    }

    @Override
    public GameDetailsResult get(String gameId) {
        var now = clock.instant();
        var evaluatedOn = LocalDate.ofInstant(now, ZoneId.of("Europe/Madrid"));
        var game = readPort.find(gameId).orElseThrow(GameNotFoundException::new);
        return new GameDetailsResult(
                game.gameId(),
                game.slug(),
                game.canonicalTitle(),
                game.aliases(),
                game.summary(),
                game.developers(),
                game.publishers(),
                game.spanishOrigin(),
                game.genres(),
                game.gameModes(),
                covers.resolve(game.cover()),
                images.backdrops(
                        game.image(), game.cardImage(), game.cover(), game.canonicalTitle()),
                game.releases().stream()
                        .map(r -> CatalogueReleaseMapping.map(r, evaluatedOn))
                        .toList(),
                evaluatedOn);
    }
}
