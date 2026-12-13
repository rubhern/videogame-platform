package com.videogameplatform.catalogue.application.wishlist.port;

import com.videogameplatform.catalogue.application.cover.port.CatalogueCoverReference;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

public interface WishlistNotificationStore {
    List<ReleaseRow> unread(UUID owner, LocalDate from, LocalDate to, ZoneId zone, int limit);

    void markRead(UUID owner, UUID game, LocalDate day, ZoneId zone);

    record ReleaseRow(
            String gameId,
            String slug,
            String title,
            CatalogueCoverReference cover,
            LocalDate releaseDay) {}
}
