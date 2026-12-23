package com.videogameplatform.catalogue.application.releases.port;

import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort.MediaReference;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Outbound query port for the stored featured media of one already bounded page of games. */
@FunctionalInterface
public interface FeaturedMediaReadPort {

    /** The largest page one read may enrich. */
    int MAX_GAMES = 100;

    /** Media by game id; a game without any stored selection is absent. */
    Map<String, Media> findFeaturedMedia(List<String> gameIds);

    /** A game's stored hero image, card image and logo. */
    record Media(
            Optional<MediaReference> image,
            Optional<MediaReference> cardImage,
            Optional<MediaReference> logo) {

        public static final Media NONE =
                new Media(Optional.empty(), Optional.empty(), Optional.empty());
    }
}
