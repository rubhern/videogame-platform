package com.videogameplatform.catalogue.application.wishlist.internal;

import com.videogameplatform.catalogue.application.cover.internal.CatalogueCoverPolicy;
import com.videogameplatform.catalogue.application.wishlist.WishlistNotifications;
import com.videogameplatform.catalogue.application.wishlist.port.WishlistNotificationStore;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

public final class WishlistNotificationService implements WishlistNotifications {
    private static final ZoneId EVALUATION_ZONE = ZoneId.of("Europe/Madrid");
    private static final long WINDOW_DAYS = 7;
    private static final int INBOX_LIMIT = 5;

    private final WishlistNotificationStore store;
    private final CatalogueCoverPolicy covers;
    private final Clock clock;

    public WishlistNotificationService(
            WishlistNotificationStore store, CatalogueCoverPolicy covers, Clock clock) {
        this.store = store;
        this.covers = covers;
        this.clock = clock.withZone(EVALUATION_ZONE);
    }

    @Override
    public List<ReleaseNotice> unread(String userId) {
        LocalDate today = LocalDate.now(clock);
        return store
                .unread(
                        UUID.fromString(userId),
                        firstDay(today),
                        today,
                        EVALUATION_ZONE,
                        INBOX_LIMIT)
                .stream()
                .map(
                        row ->
                                new ReleaseNotice(
                                        row.gameId(),
                                        row.slug(),
                                        row.title(),
                                        covers.resolve(row.cover()),
                                        row.releaseDay()))
                .toList();
    }

    @Override
    public void markRead(String userId, String gameId, LocalDate releaseDay) {
        LocalDate today = LocalDate.now(clock);
        UUID game = WishlistService.gameUuid(gameId);
        if (game == null || releaseDay.isBefore(firstDay(today)) || releaseDay.isAfter(today))
            return;
        store.markRead(UUID.fromString(userId), game, releaseDay, EVALUATION_ZONE);
    }

    private static LocalDate firstDay(LocalDate today) {
        return today.minusDays(WINDOW_DAYS - 1);
    }
}
