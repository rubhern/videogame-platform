package com.videogameplatform.catalogue.adapter.persistence;

import com.videogameplatform.catalogue.application.DiscoveryScope;
import com.videogameplatform.catalogue.application.releases.ReleaseQueryValidationException;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;

/**
 * SQL conditions of a {@link DiscoveryScope} over a statement's candidate Games. Each one probes a
 * primary key per candidate, so it costs nothing that grows with the scope or the catalogue.
 */
public final class DiscoveryScopeSql {
    private static final String GENRE_PARAMETER = "scopeGenreCode";

    private DiscoveryScopeSql() {}

    /** The candidate is classified as Spanish-developed (ORI-001). Only an alias is interpolated. */
    public static String spanish(String alias) {
        return " AND EXISTS (SELECT 1 FROM catalogue.spanish_game origin WHERE origin.game_id = "
                + alias
                + ".game_id)\n";
    }

    /** Every condition of the scope, each starting with {@code AND}; empty for the whole catalogue. */
    public static String conditions(DiscoveryScope scope, String alias) {
        return (scope.spanishOnly() ? spanish(alias) : "")
                + (scope.genreId().isPresent()
                        ? """
                         AND EXISTS (
                             SELECT 1 FROM catalogue.game_genre scope_genre
                             WHERE scope_genre.game_id = %s.game_id
                               AND scope_genre.genre_id =
                                   (SELECT genre_id FROM catalogue.genre WHERE code = :%s))
                        """
                                .formatted(alias, GENRE_PARAMETER)
                        : "");
    }

    /** The bindings of {@link #conditions}. */
    public static Map<String, Object> parameters(DiscoveryScope scope) {
        return scope.genreId()
                .<Map<String, Object>>map(genre -> Map.of(GENRE_PARAMETER, genre))
                .orElse(Map.of());
    }

    /**
     * Rejects a genre outside the product taxonomy, so an invented one never reads as an empty
     * selection.
     */
    public static void requireSupported(NamedParameterJdbcOperations jdbc, DiscoveryScope scope) {
        if (scope.genreId().isPresent()
                && !Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "SELECT EXISTS (SELECT 1 FROM catalogue.genre WHERE code = :code)",
                                Map.of("code", scope.genreId().orElseThrow()),
                                Boolean.class))) {
            throw new ReleaseQueryValidationException(
                    ReleaseQueryValidationException.Code.GENRE_NOT_SUPPORTED);
        }
    }
}
