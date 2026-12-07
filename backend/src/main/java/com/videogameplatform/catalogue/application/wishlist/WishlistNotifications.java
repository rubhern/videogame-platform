package com.videogameplatform.catalogue.application.wishlist;

import com.videogameplatform.catalogue.application.cover.CatalogueCover;
import java.time.LocalDate;
import java.util.List;

public interface WishlistNotifications {
    List<ReleaseNotice> unread(String userId);

    void markRead(String userId, String gameId, LocalDate releaseDay);

    record ReleaseNotice(
            String gameId, String slug, String title, CatalogueCover cover, LocalDate releaseDay) {}
}
