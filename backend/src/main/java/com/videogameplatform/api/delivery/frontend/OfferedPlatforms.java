package com.videogameplatform.api.delivery.frontend;

import com.videogameplatform.catalogue.application.preferences.PlatformOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The platforms the Plataformas section offers and the key each one's pages live under, as the
 * server serves and lists them (#695). It mirrors the owner's curation in {@code
 * frontend/src/features/platforms/platform-context.ts}; change both together.
 */
final class OfferedPlatforms {

    /**
     * A featured platform family: its URL key and the product ID seeded in every environment. The
     * order is the owner's.
     */
    private enum Featured {
        NINTENDO_SWITCH_2("nintendo-switch-2", "10000000-0000-4000-8000-000000000002"),
        PLAYSTATION_5("playstation-5", "10000000-0000-4000-8000-000000000001"),
        XBOX_SERIES("xbox-series-x-s", "10000000-0000-4000-8000-000000000004"),
        WINDOWS_PC("windows-pc", "10000000-0000-4000-8000-000000000003");

        private final String key;
        private final String platformId;

        Featured(String key, String platformId) {
            this.key = key;
            this.platformId = platformId;
        }
    }

    private static final Map<String, String> FEATURED_IDS_BY_KEY =
            Stream.of(Featured.values())
                    .collect(Collectors.toUnmodifiableMap(f -> f.key, f -> f.platformId));

    private static final Map<String, String> FEATURED_KEYS_BY_ID =
            Stream.of(Featured.values())
                    .collect(Collectors.toUnmodifiableMap(f -> f.platformId, f -> f.key));

    /**
     * The other platforms on offer, by catalogue name in lower case: their identity is created per
     * environment, so only the name recognizes them. Their key is their own ID.
     */
    private static final Set<String> OTHER_NAMES =
            Set.of(
                    "android",
                    "ios",
                    "linux",
                    "mac",
                    "macos",
                    "mac os",
                    "playstation 4",
                    "meta quest 3",
                    "nintendo switch",
                    "xbox one");

    private OfferedPlatforms() {}

    /** The product ID a URL key names; a key of no featured family is itself the ID. */
    static String platformId(String key) {
        return FEATURED_IDS_BY_KEY.getOrDefault(key, key);
    }

    /**
     * The one key a platform's pages are canonical under, or empty when the platform is not on
     * offer and its pages say so.
     */
    static Optional<String> canonicalKey(String platformId, String name) {
        String featured = FEATURED_KEYS_BY_ID.get(platformId);
        if (featured != null) return Optional.of(featured);
        return OTHER_NAMES.contains(name.toLowerCase(Locale.ROOT))
                ? Optional.of(platformId)
                : Optional.empty();
    }

    /** The canonical keys of the platforms on offer among those the catalogue holds games for. */
    static List<String> canonicalKeys(List<PlatformOption> withGames) {
        return withGames.stream()
                .flatMap(option -> canonicalKey(option.platformId(), option.name()).stream())
                .toList();
    }
}
