package com.videogameplatform.catalogue.adapter.persistence.platformgames;

import com.videogameplatform.catalogue.adapter.persistence.DiscoveryScopeSql;
import com.videogameplatform.catalogue.adapter.persistence.releases.ReleaseAttentionSql;
import com.videogameplatform.catalogue.application.platformgames.BrowsePlatformGamesUseCase.ReleaseState;
import com.videogameplatform.catalogue.application.platformgames.BrowsePlatformGamesUseCase.Sort;
import com.videogameplatform.catalogue.application.platformgames.port.PlatformGamesReadPort.Criteria;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Production SQL and bound parameters of UC-019, also used by its query-plan evidence. */
final class PlatformGamesSql {

    private PlatformGamesSql() {}

    private static final Pattern SAFE_TOKEN = Pattern.compile("[\\p{IsAlphabetic}\\p{IsDigit}]+");
    private static final String PLATFORMS_ARRAY = "CAST(:platformIds AS uuid[])";
    private static final String GENRES_ARRAY = "CAST(:genreIds AS uuid[])";
    private static final String PLATFORM_PRESENTATION = "catalogue.platform_game_presentation";
    private static final String CATALOGUE_PRESENTATION = "catalogue.catalogue_game_presentation";

    /** What any order compares, all of it held by the filter index. */
    private static final String ORDER_KEYS =
            """
            p.game_id, p.attention, p.period_end, p.precision_rank, p.normalized_title,
                   p.community_mean, p.community_rating_count, p.player_score, p.player_score_count
            """;

    /**
     * What the interest order of Spanish-developed games scores and compares. The stored attention
     * stays out: it is the general interest, and this order has its own (ATT-009).
     */
    private static final String SPANISH_INTEREST_KEYS =
            """
            p.publication_id, p.platform_id, p.release_id,
                   p.game_id, p.period_end, p.precision_rank, p.normalized_title
            """;

    static final String PLATFORMS =
            """
            SELECT p.platform_id::text AS platform_id, p.display_name
            FROM catalogue.platform p
            WHERE p.platform_id::text IN (:platformIds)
            ORDER BY lower(p.display_name), p.platform_id
            """;

    static final String GENRES =
            """
            SELECT g.genre_id::text AS genre_id, g.code
            FROM catalogue.genre g
            WHERE g.code IN (:genreCodes)
            ORDER BY g.code
            """;

    private static final String MATCHING_GAME_IDS =
            """
            SELECT gs.game_id
            FROM catalogue.game_snapshot gs
            WHERE gs.publication_id = CAST(:publicationId AS uuid)
              AND gs.title_search_vector @@ to_tsquery('simple'::regconfig, :searchQuery)
            UNION
            SELECT ga.game_id
            FROM catalogue.game_alias ga
            WHERE ga.publication_id = CAST(:publicationId AS uuid)
              AND ga.approval_status = 'approved'
              AND ga.alias_search_vector @@ to_tsquery('simple'::regconfig, :searchQuery)
            """;

    /**
     * The minimum over the union of platforms is the minimum of their individual winners.
     * Compare that winner before applying any visitor filters, including the year.
     */
    private static final String FAMILY_WINNER =
            """
             AND NOT EXISTS (
                SELECT 1
                FROM catalogue.platform_game_presentation other
                WHERE other.publication_id = p.publication_id
                  AND other.game_id = p.game_id
                  AND other.platform_id <> p.platform_id
                  AND other.platform_id = ANY(CAST(:platformIds AS uuid[]))
                  AND other.valid_from <= CAST(:evaluatedOn AS date)
                  AND other.valid_until > CAST(:evaluatedOn AS date)
                  AND (other.occurrence, other.precedence,
                       coalesce(other.period_end, 'infinity'::date), other.region_code, other.release_id)
                      < (p.occurrence, p.precedence,
                         coalesce(p.period_end, 'infinity'::date), p.region_code, p.release_id)
            )
            """;

    /** Limits the ordered projection before joining the display payload. */
    static String read(Criteria criteria) {
        boolean searching = criteria.search() != null;
        boolean global = criteria.platformIds().isEmpty();
        boolean family = criteria.platformIds().size() > 1;
        boolean spanishInterest = spanishInterest(criteria);
        String presentation = global ? CATALOGUE_PRESENTATION : PLATFORM_PRESENTATION;
        String yearMatch = yearMatch(criteria);
        String genreMatch =
                criteria.genreIds().isEmpty() ? "true" : "p.genre_ids && " + GENRES_ARRAY;
        String platformMatch =
                global
                        ? "true"
                        : family
                                ? "p.platform_id = ANY(" + PLATFORMS_ARRAY + ")"
                                : singlePlatform("p");
        // Joined, not probed with IN: the planner then knows how many games matched.
        String games =
                "FROM "
                        + presentation
                        + " p\n"
                        + (searching ? "JOIN matching_games USING (game_id)\n" : "")
                        + "WHERE "
                        + platformMatch
                        + " AND "
                        + evaluated("p")
                        + releaseState(criteria)
                        + (criteria.spanishOnly() ? DiscoveryScopeSql.spanish("p") : "")
                        + (family ? FAMILY_WINNER : "");
        // A search or a family must resolve its games first, and few games are still to come or
        // Spanish-developed, so one pass answers their facets and page. Any other scope is a
        // prefix of the year index, which would cross the catalogue before it found those few.
        boolean scanned =
                searching
                        || family
                        || criteria.releaseState() == ReleaseState.UPCOMING
                        || criteria.spanishOnly();
        return "WITH "
                + (searching
                        ? "matching_games AS MATERIALIZED (\n" + MATCHING_GAME_IDS + "),\n"
                        : "")
                + (scanned
                        ? scannedFacets(
                                games,
                                spanishInterest
                                        ? SPANISH_INTEREST_KEYS
                                        : (family ? "p.platform_id, " : "") + ORDER_KEYS,
                                yearMatch,
                                genreMatch)
                        : probedFacets(games, yearMatch, genreMatch))
                + (spanishInterest ? spanishSignals(yearMatch, genreMatch) : "")
                + "page AS MATERIALIZED (\n"
                + (spanishInterest
                        ? "SELECT p.* FROM game_signal p\nORDER BY "
                                + order(criteria.sort(), "p")
                                + "\nLIMIT :pageSize OFFSET :offset\n"
                        : page(
                                criteria,
                                presentation,
                                scanned
                                        ? "SELECT * FROM scope_games p WHERE "
                                                + yearMatch
                                                + " AND "
                                                + genreMatch
                                        : candidates(criteria, games, yearMatch, genreMatch)))
                + """
                )
                SELECT summary.total_items, summary.earliest_year, summary.latest_year,
                       genre_facet.genre_codes, genre_facet.genre_names,
                       page.game_id::text AS game_id, gs.slug, gs.canonical_title,
                       gs.cover_reference, gs.cover_source, gs.cover_usage_mode,
                       gs.cover_alternative_text, gs.cover_source_url,
                       page.platform_id::text AS platform_id, platform.display_name AS platform_name,
                       rs.region_id::text AS region_id, region.display_name AS region_name,
                       rs.date_precision, rs.exact_date, rs.release_year, rs.release_month,
                       rs.release_quarter, rs.release_status,
                """
                + (searching
                        ? "       alias.alias AS matched_alias\n"
                        : "       NULL AS matched_alias\n")
                + """
                FROM summary
                CROSS JOIN genre_facet
                LEFT JOIN page ON true
                LEFT JOIN catalogue.game_snapshot gs USING (publication_id, game_id)
                LEFT JOIN catalogue.release_snapshot rs
                    ON rs.publication_id = page.publication_id AND rs.release_id = page.release_id
                LEFT JOIN catalogue.platform platform ON platform.platform_id = page.platform_id
                LEFT JOIN catalogue.region region ON region.region_id = rs.region_id
                """
                + (searching ? MATCHED_ALIAS : "")
                + "ORDER BY "
                + order(criteria.sort(), "page");
    }

    /** Only the order by interest of Spanish-developed games is scored on request (ATT-009). */
    private static boolean spanishInterest(Criteria criteria) {
        return criteria.spanishOnly() && criteria.sort() == Sort.INTEREST;
    }

    /** Scores the Spanish-developed games left by every filter, each on its presented release. */
    private static String spanishSignals(String years, String genres) {
        return """
                spanish_candidates AS (
                    SELECT p.*, rs.period_start AS attention_from, rs.period_end AS attention_to,
                           rs.release_stage IN %s AS full_launch
                    FROM scope_games p
                    JOIN catalogue.release_snapshot rs USING (publication_id, release_id)
                    WHERE %s AND %s
                ),
                """
                        .formatted(ReleaseAttentionSql.LAUNCH_STAGES, years, genres)
                + ReleaseAttentionSql.spanishPlatformSignals("spanish_candidates")
                + ",\n";
    }

    /**
     * Counts from the year index and stops at the first year and at one game per genre.
     * {@code ANY} keeps each probe off the inverted index, which would first collect every game of
     * the genre.
     */
    private static String probedFacets(String games, String years, String genres) {
        return """
                summary AS (
                    SELECT (SELECT count(*) %1$s AND %2$s AND %3$s) AS total_items,
                           (SELECT p.known_year %1$s AND %3$s AND p.known_year IS NOT NULL
                            ORDER BY p.known_year LIMIT 1) AS earliest_year,
                           (SELECT p.known_year %1$s AND %3$s AND p.known_year IS NOT NULL
                            ORDER BY p.known_year DESC LIMIT 1) AS latest_year
                ),
                genre_facet AS (
                    SELECT array_agg(g.code ORDER BY lower(g.display_name), g.code) AS genre_codes,
                           array_agg(g.display_name ORDER BY lower(g.display_name), g.code) AS genre_names
                    FROM catalogue.genre g
                    WHERE g.genre_id = ANY(%4$s)
                       OR (SELECT true %1$s AND %2$s AND g.genre_id = ANY(p.genre_ids)
                           ORDER BY p.known_year LIMIT 1)
                ),
                """
                .formatted(games, years, genres, GENRES_ARRAY);
    }

    private static String scannedFacets(String games, String keys, String years, String genres) {
        return """
                scope_games AS MATERIALIZED (
                    SELECT p.known_year, p.genre_ids, %5$s %1$s
                ),
                summary AS (
                    SELECT count(*) FILTER (WHERE %2$s AND %3$s) AS total_items,
                           min(p.known_year) FILTER (WHERE %3$s) AS earliest_year,
                           max(p.known_year) FILTER (WHERE %3$s) AS latest_year
                    FROM scope_games p
                ),
                genre_facet AS (
                    SELECT array_agg(g.code ORDER BY lower(g.display_name), g.code) AS genre_codes,
                           array_agg(g.display_name ORDER BY lower(g.display_name), g.code) AS genre_names
                    FROM (
                        SELECT unnest(p.genre_ids) AS genre_id FROM scope_games p WHERE %2$s
                        UNION
                        SELECT unnest(%4$s)
                    ) facet
                    JOIN catalogue.genre g USING (genre_id)
                ),
                """
                .formatted(games, years, genres, GENRES_ARRAY, keys);
    }

    /**
     * Without filters the page is a prefix of its order's own index. With one, that prefix could
     * hold almost the whole scope before it fills a page: the best scored games of an early year
     * come after every later one. {@code OFFSET 0} makes the filters resolve first, on the index
     * the count also reads.
     */
    private static String candidates(Criteria criteria, String games, String years, String genres) {
        boolean filtered =
                criteria.releaseState() != null
                        || criteria.fromYear() != null
                        || criteria.toYear() != null
                        || !criteria.genreIds().isEmpty();
        return "SELECT "
                + ORDER_KEYS
                + games
                + " AND "
                + years
                + " AND "
                + genres
                + (filtered ? "\nOFFSET 0" : "");
    }

    /** Orders the candidates by their keys alone and reads the table for the page's games. */
    private static String page(Criteria criteria, String presentation, String candidates) {
        String platformMatch =
                switch (criteria.platformIds().size()) {
                    case 0 -> "true";
                    case 1 -> singlePlatform("presented");
                    default -> "presented.platform_id = chosen.platform_id";
                };
        return "SELECT presented.*\nFROM (\nSELECT p.*\nFROM (\n"
                + candidates
                + "\n) p\nORDER BY "
                + order(criteria.sort(), "p")
                + "\nLIMIT :pageSize OFFSET :offset\n) chosen\nJOIN "
                + presentation
                + " presented ON presented.game_id = chosen.game_id AND "
                + platformMatch
                + " AND "
                + evaluated("presented");
    }

    /** The presentation in effect on the evaluation date: one per game, or per game and platform. */
    private static String evaluated(String alias) {
        return """
                %1$s.publication_id = CAST(:publicationId AS uuid)
                  AND %1$s.valid_from <= CAST(:evaluatedOn AS date)
                  AND %1$s.valid_until > CAST(:evaluatedOn AS date)
                """
                .formatted(alias);
    }

    private static String singlePlatform(String alias) {
        return alias + ".platform_id = (" + PLATFORMS_ARRAY + ")[1]";
    }

    /** The approved alias explaining a match the canonical title does not. */
    private static final String MATCHED_ALIAS =
            """
            LEFT JOIN LATERAL (
                SELECT ga.alias
                FROM catalogue.game_alias ga
                WHERE NOT (gs.title_search_vector @@ to_tsquery('simple'::regconfig, :searchQuery))
                  AND ga.publication_id = page.publication_id
                  AND ga.game_id = page.game_id
                  AND ga.approval_status = 'approved'
                  AND ga.alias_search_vector @@ to_tsquery('simple'::regconfig, :searchQuery)
                ORDER BY CASE
                             WHEN ga.normalized_alias = :normalizedQuery THEN 0
                             WHEN starts_with(ga.normalized_alias, :normalizedQuery) THEN 1
                             ELSE 2
                         END, ga.normalized_alias, ga.alias
                LIMIT 1
            ) alias ON true
            """;

    private static String releaseState(Criteria criteria) {
        if (criteria.releaseState() == null) {
            return "";
        }
        return switch (criteria.releaseState()) {
            case RELEASED -> " AND p.occurrence = 0\n";
            case UPCOMING -> " AND p.occurrence > 0\n";
        };
    }

    private static String yearMatch(Criteria criteria) {
        List<String> predicates = new ArrayList<>(2);
        if (criteria.fromYear() != null) {
            predicates.add("p.known_year >= :fromYear");
        }
        if (criteria.toYear() != null) {
            predicates.add("p.known_year <= :toYear");
        }
        return predicates.isEmpty() ? "true" : String.join(" AND ", predicates);
    }

    private static String datesFirst(String alias, String direction) {
        return alias
                + ".period_end "
                + direction
                + " NULLS LAST, "
                + alias
                + ".precision_rank, "
                + alias
                + ".normalized_title, "
                + alias
                + ".game_id";
    }

    /**
     * Orders end in the unique game. Attention is stored on one catalogue-wide scale (ATT-010),
     * except for Spanish-developed games (ATT-009).
     */
    static String order(Sort sort, String alias) {
        return switch (sort) {
            case INTEREST -> alias + ".attention DESC NULLS LAST, " + datesFirst(alias, "DESC");
            case RELEASE_DATE_DESC -> datesFirst(alias, "DESC");
            case RELEASE_DATE_ASC -> datesFirst(alias, "ASC");
            case TITLE_ASC -> alias + ".normalized_title ASC, " + alias + ".game_id";
            case TITLE_DESC -> alias + ".normalized_title DESC, " + alias + ".game_id";
            case COMMUNITY_SCORE ->
                    alias
                            + ".community_mean DESC NULLS LAST, "
                            + alias
                            + ".community_rating_count DESC NULLS LAST, "
                            + datesFirst(alias, "DESC");
            case EXTERNAL_PLAYER_SCORE ->
                    alias
                            + ".player_score DESC NULLS LAST, "
                            + alias
                            + ".player_score_count DESC NULLS LAST, "
                            + datesFirst(alias, "DESC");
        };
    }

    /**
     * @param platformIds the requested platforms, already validated to exist
     * @param genreIds the internal identifiers of the requested genres, already validated
     */
    static Map<String, Object> parameters(
            String publicationId,
            Criteria criteria,
            List<String> platformIds,
            List<String> genreIds) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("publicationId", publicationId);
        parameters.put("platformIds", arrayLiteral(platformIds));
        parameters.put("genreIds", arrayLiteral(genreIds));
        parameters.put("evaluatedOn", criteria.evaluatedOn());
        if (criteria.fromYear() != null) {
            parameters.put("fromYear", criteria.fromYear());
        }
        if (criteria.toYear() != null) {
            parameters.put("toYear", criteria.toYear());
        }
        if (criteria.search() != null) {
            parameters.put("normalizedQuery", criteria.search().normalizedQuery());
            parameters.put("searchQuery", searchQuery(criteria.search().tokens()));
        }
        parameters.put("pageSize", criteria.pagination().pageSize());
        parameters.put("offset", criteria.pagination().offset());
        if (spanishInterest(criteria)) {
            parameters.putAll(ReleaseAttentionSql.weightParameters(criteria.attention()));
        }
        return parameters;
    }

    /** A PostgreSQL array literal of identifiers that exist in the taxonomy, so they are uuids. */
    private static String arrayLiteral(List<String> ids) {
        return ids.stream().collect(Collectors.joining(",", "{", "}"));
    }

    /**
     * The all-token, prefix-matching {@code tsquery} text of the search rule. Normalization
     * removed every non-alphanumeric character; the guard keeps any operator out.
     */
    private static String searchQuery(List<String> tokens) {
        for (String token : tokens) {
            if (!SAFE_TOKEN.matcher(token).matches()) {
                throw new IllegalArgumentException("Catalogue query token is not normalized");
            }
        }
        return tokens.stream().map(token -> token + ":*").collect(Collectors.joining(" & "));
    }
}
