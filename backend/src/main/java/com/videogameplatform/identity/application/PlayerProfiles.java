package com.videogameplatform.identity.application;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Owns the public alias and consent. Scope owner IDs are for internal application use only. */
public interface PlayerProfiles {
    Optional<Settings> settings(String userId);

    Settings save(String userId, Change change);

    Optional<Published> published(String alias);

    /** The account's own avatar, which needs no alias. */
    Optional<ChosenAvatar> avatar(String userId);

    /** A first avatar starts unshared; replacing one keeps its sharing choice. */
    void chooseAvatar(String userId, Avatar avatar);

    /** Also withdraws the sharing choice. Removing an absent avatar does nothing. */
    void removeAvatar(String userId);

    /**
     * How the given accounts sign what they publish, in one bounded read. An account whose deletion
     * was requested is absent, so its content must not be shown.
     */
    Map<String, Author> authors(Set<String> userIds);

    /**
     * @param alias the current alias, or null when the account has none
     * @param published whether the alias opens a public profile
     */
    record Author(String alias, boolean published) {}

    record Settings(
            String alias,
            Instant chosenAt,
            UUID revision,
            boolean published,
            boolean shareRatings,
            boolean shareWishlist) {}

    record Change(
            String alias,
            UUID revision,
            boolean published,
            boolean shareRatings,
            boolean shareWishlist,
            boolean shareAvatar) {
        public Change {
            if (!published) {
                shareRatings = false;
                shareWishlist = false;
                shareAvatar = false;
            } else if (!shareRatings && !shareWishlist) {
                throw new Rejected(Rejected.Reason.SECTION_REQUIRED);
            }
        }
    }

    /**
     * @param avatar the shared avatar, or null when there is none to show
     */
    record Published(
            String userId,
            String alias,
            boolean shareRatings,
            boolean shareWishlist,
            Avatar avatar) {
        /** Whether both reads belong to one account that still shares the same sections. */
        public boolean sharesTheSameAs(Published other) {
            return userId.equals(other.userId)
                    && shareRatings == other.shareRatings
                    && shareWishlist == other.shareWishlist;
        }
    }

    /** One of Gameómetro's own illustrations on one of its backgrounds. */
    record Avatar(Motif motif, Ground ground) {
        public Avatar {
            Objects.requireNonNull(motif);
            Objects.requireNonNull(ground);
        }

        public enum Motif {
            CONTROLLER,
            DPAD,
            JOYSTICK,
            CARTRIDGE,
            SWORD,
            SHIELD,
            POTION,
            DIE,
            SPACESHIP,
            ROBOT,
            GEM,
            KEY
        }

        public enum Ground {
            NIGHT,
            ICE,
            MINT,
            SAND,
            CORAL,
            MIST
        }
    }

    /**
     * @param shared the choice as visitors see it: false without a published profile
     */
    record ChosenAvatar(Avatar avatar, boolean shared) {}

    final class Rejected extends RuntimeException {
        private final Reason reason;

        public Rejected(Reason reason) {
            super(reason.name());
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }

        public enum Reason {
            INVALID_ALIAS,
            SECTION_REQUIRED,
            ALIAS_UNAVAILABLE,
            CHANGE_TOO_SOON,
            STALE_REVISION,
            NOT_FOUND
        }
    }
}
