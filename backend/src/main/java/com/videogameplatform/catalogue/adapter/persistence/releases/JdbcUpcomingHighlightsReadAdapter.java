package com.videogameplatform.catalogue.adapter.persistence.releases;

import com.videogameplatform.catalogue.adapter.persistence.CatalogueCoverReferenceRowMapper;
import com.videogameplatform.catalogue.adapter.persistence.CatalogueGenresReader;
import com.videogameplatform.catalogue.adapter.persistence.CatalogueReadTransaction;
import com.videogameplatform.catalogue.adapter.persistence.CurrentPublicationReader;
import com.videogameplatform.catalogue.adapter.persistence.DiscoveryScopeSql;
import com.videogameplatform.catalogue.adapter.persistence.ReleaseDateRowMapper;
import com.videogameplatform.catalogue.adapter.persistence.ReleasePresentationOrder;
import com.videogameplatform.catalogue.application.CatalogueDataInvalidException;
import com.videogameplatform.catalogue.application.releases.BrowseReleasesResult.Taxonomy;
import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort.MediaReference;
import com.videogameplatform.catalogue.application.releases.port.UpcomingHighlightsReadPort;
import com.videogameplatform.catalogue.domain.FeaturedMediaPolicy;
import com.videogameplatform.catalogue.domain.ReleaseStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

/**
 * PostgreSQL read adapter for a platform's upcoming highlights (UC-020).
 *
 * <p>PostgreSQL does all the work in one statement: qualifying_release holds the scope's qualifying
 * releases inside the horizon through the shared period index, candidate keeps the distinct games
 * without a scope release that has already occurred and not known to be editions, ranked_game ranks
 * the distinct products among them by attention (ATT-006) and keeps the bounded top, and presented_release keeps
 * one release per ranked game. Work grows with the releases of the horizon, never with the
 * catalogue's history, and request memory stays O(limit).
 */
public final class JdbcUpcomingHighlightsReadAdapter implements UpcomingHighlightsReadPort {

    private static final int GENRE_LIMIT = 2;

    static final String PLATFORMS =
            """
            SELECT p.platform_id::text AS platform_id, p.display_name
            FROM catalogue.platform p
            WHERE p.platform_id::text IN (:platformIds)
            ORDER BY lower(p.display_name), p.platform_id
            """;

    /**
     * A qualifying release is a launch (a full release, or one whose stage is unknown; ATT-007) on a
     * scope platform, neither cancelled, delayed nor
     * pending review, whose known date can only fall after the evaluation date and inside the
     * horizon: an exact day after today, or a month or quarter that has not ended, ending by the
     * horizon's last day. A year or unknown date is never placed inside the horizon. The overlap
     * condition is implied by the others and lets the shared period index find the horizon.
     *
     * <p>A candidate has no scope release that has already effectively occurred (the occurrence
     * rule of Explorar catálogo, REL-012: delayed evidence never occurs, an unknown date only with
     * explicit released evidence), so a game already out on the platform is never "upcoming" there,
     * while one released elsewhere still is. A game whose stored evidence says it is an edition
     * rather than a distinct product is never a candidate; a game without evidence stays one, so it
     * reads as unranked rather than absent.
     */
    static final String READ = read(false);

    /** Each eligible candidate with the attention its qualifying releases store (ATT-010). */
    private static String storedSignal() {
        return """
            game_signal AS (
                SELECT c.game_id, score.attention
                FROM eligible_candidate c
                LEFT JOIN (%s) score ON score.game_id = c.game_id
            )"""
                .formatted(ReleaseAttentionSql.storedScores("qualifying_release"));
    }

    static String read(boolean spanishOnly) {
        return """
            WITH qualifying_release AS MATERIALIZED (
                SELECT rs.*
                FROM catalogue.release_snapshot rs
                WHERE rs.publication_id = CAST(:publicationId AS uuid)
                  AND (:global OR rs.platform_id = ANY(CAST(:platformIds AS uuid[])))
                  %4$s
                  AND rs.release_status NOT IN ('cancelled', 'delayed')
                  AND rs.review_status <> 'required'
                  AND rs.release_stage IN %3$s
                  AND rs.date_precision IN ('day', 'month', 'quarter')
                  AND rs.period_start IS NOT NULL
                  AND daterange(rs.period_start, rs.period_end, '[]')
                      && daterange(CAST(:evaluatedOn AS date), CAST(:horizonEnd AS date), '[]')
                  AND rs.period_end <= CAST(:horizonEnd AS date)
                  AND (rs.period_end > CAST(:evaluatedOn AS date)
                       OR (rs.date_precision <> 'day'
                           AND rs.period_end = CAST(:evaluatedOn AS date)))
            ),
            candidate AS MATERIALIZED (
                SELECT DISTINCT qr.game_id
                FROM qualifying_release qr
                WHERE NOT EXISTS (
                        SELECT 1
                        FROM catalogue.release_snapshot occurred
                        WHERE occurred.publication_id = qr.publication_id
                          AND occurred.game_id = qr.game_id
                          AND (:global OR occurred.platform_id = ANY(CAST(:platformIds AS uuid[])))
                          AND occurred.release_status NOT IN ('cancelled', 'delayed')
                          AND ((occurred.date_precision = 'day'
                                  AND occurred.exact_date <= CAST(:evaluatedOn AS date))
                               OR (occurred.date_precision IN ('month', 'quarter', 'year')
                                  AND occurred.period_end < CAST(:evaluatedOn AS date))
                               OR (occurred.date_precision = 'unknown'
                                  AND occurred.release_status = 'released')))
                  AND NOT EXISTS (
                        SELECT 1
                        FROM catalogue.game_featured_evidence edition
                        WHERE edition.game_id = qr.game_id AND NOT edition.eligible_product)
            ),
            eligible_candidate AS MATERIALIZED (
                SELECT c.game_id, true AS full_launch
                FROM candidate c
                WHERE EXISTS (
                        SELECT 1
                        FROM catalogue.game_featured_evidence eligible
                        WHERE eligible.game_id = c.game_id AND eligible.eligible_product)
            ),
            %2$s,
            suggested AS (
                SELECT g.code, g.display_name, count(*) AS games
                FROM game_signal s
                JOIN catalogue.game_genre link ON link.game_id = s.game_id
                JOIN catalogue.genre g ON g.genre_id = link.genre_id
                WHERE s.attention IS NOT NULL
                GROUP BY g.genre_id, g.code, g.display_name
                ORDER BY games DESC, g.code
                LIMIT 5
            ),
            matching AS MATERIALIZED (
                SELECT c.game_id
                FROM candidate c
                WHERE :allGenres OR EXISTS (
                    SELECT 1 FROM catalogue.game_genre link
                    JOIN catalogue.genre g ON g.genre_id = link.genre_id
                    WHERE link.game_id = c.game_id AND g.code IN (:genreCodes))
            ),
            ranked_game AS MATERIALIZED (
                SELECT signal.*
                FROM game_signal signal
                JOIN matching m ON m.game_id = signal.game_id
                WHERE signal.attention IS NOT NULL
                ORDER BY signal.attention DESC, signal.game_id
                LIMIT :limit
            ),
            presented_release AS MATERIALIZED (
                SELECT DISTINCT ON (qr.game_id) qr.*
                FROM qualifying_release qr
                JOIN ranked_game rg ON rg.game_id = qr.game_id
                JOIN catalogue.region release_region ON release_region.region_id = qr.region_id
                ORDER BY qr.game_id, %1$s
            ),
            summary AS (
                SELECT EXISTS (SELECT 1 FROM matching) AS has_candidates,
                       ARRAY(SELECT code FROM suggested ORDER BY games DESC, code) AS codes,
                       ARRAY(SELECT display_name FROM suggested ORDER BY games DESC, code) AS names
            ),
            page AS (
                SELECT rg.game_id, rg.attention, %5$s AS observed_at,
                       snapshot.slug, snapshot.canonical_title,
                       snapshot.cover_reference, snapshot.cover_source, snapshot.cover_usage_mode,
                       snapshot.cover_alternative_text, snapshot.cover_source_url,
                       image.media_kind AS image_kind, image.image_reference AS image_reference,
                       image.width AS image_width, image.height AS image_height,
                       image.transparent AS image_transparent, image.source_name AS image_source,
                       image.source_url AS image_source_url,
                       card_image.media_kind AS card_image_kind,
                       card_image.image_reference AS card_image_reference,
                       card_image.width AS card_image_width, card_image.height AS card_image_height,
                       card_image.transparent AS card_image_transparent,
                       card_image.source_name AS card_image_source,
                       card_image.source_url AS card_image_source_url,
                       pr.platform_id, platform.display_name AS platform_name,
                       pr.region_id, region.display_name AS region_name,
                       pr.date_precision, pr.exact_date, pr.release_year, pr.release_month,
                       pr.release_quarter, pr.release_status
                FROM ranked_game rg
                JOIN catalogue.game_snapshot snapshot
                  ON snapshot.publication_id = CAST(:publicationId AS uuid)
                 AND snapshot.game_id = rg.game_id
                JOIN presented_release pr ON pr.game_id = rg.game_id
                JOIN catalogue.platform platform ON platform.platform_id = pr.platform_id
                JOIN catalogue.region region ON region.region_id = pr.region_id
                LEFT JOIN catalogue.game_featured_media image
                  ON image.game_id = rg.game_id AND image.media_role = 'image'
                LEFT JOIN catalogue.game_featured_media card_image
                  ON card_image.game_id = rg.game_id AND card_image.media_role = 'card_image'
            )
            SELECT summary.*, page.*, page.game_id::text AS ranked_game_id,
                   page.platform_id::text AS presented_platform_id,
                   page.region_id::text AS presented_region_id
            FROM summary
            LEFT JOIN page ON true
            ORDER BY page.attention DESC, page.game_id
            """
                .formatted(
                        ReleasePresentationOrder.of("qr", "release_region", "qr.period_end ASC"),
                        spanishOnly
                                ? ReleaseAttentionSql.spanishSignals("eligible_candidate")
                                : storedSignal(),
                        ReleaseAttentionSql.LAUNCH_STAGES,
                        spanishOnly ? DiscoveryScopeSql.spanish("rs") : "",
                        spanishOnly
                                ? "rg.signal_observed_at"
                                : ReleaseAttentionSql.storedObservedAt("rg"));
    }

    private static final String SPANISH_READ = read(true);

    private final NamedParameterJdbcOperations jdbcOperations;
    private final TransactionOperations readTransaction;

    public JdbcUpcomingHighlightsReadAdapter(
            NamedParameterJdbcOperations jdbcOperations, TransactionOperations readTransaction) {
        this.jdbcOperations = jdbcOperations;
        this.readTransaction = readTransaction;
    }

    @Override
    public Optional<Result> findUpcomingHighlights(Criteria criteria) {
        return CatalogueReadTransaction.execute(
                readTransaction, status -> findInTransaction(criteria));
    }

    private Optional<Result> findInTransaction(Criteria criteria) {
        Optional<CurrentPublicationReader.Publication> current =
                CurrentPublicationReader.read(jdbcOperations);
        if (current.isEmpty()) {
            return Optional.empty();
        }
        String publicationId = current.orElseThrow().id();

        // Only identifiers the taxonomy holds reach a uuid cast; an unknown one stops the read and
        // the application rejects the request by finding it missing.
        List<Taxonomy> platforms =
                criteria.platformIds().isEmpty()
                        ? List.of()
                        : jdbcOperations.query(
                                PLATFORMS,
                                Map.of("platformIds", criteria.platformIds()),
                                (resultSet, row) ->
                                        new Taxonomy(
                                                resultSet.getString("platform_id"),
                                                resultSet.getString("display_name")));
        if (platforms.size() != criteria.platformIds().size()) {
            return Optional.of(new Result(platforms, false, List.of()));
        }

        if (!criteria.genreIds().isEmpty()
                && criteria.genreIds().size()
                        != jdbcOperations.queryForObject(
                                "SELECT count(*) FROM catalogue.genre WHERE code IN (:codes)",
                                Map.of("codes", criteria.genreIds()),
                                Integer.class)) {
            return Optional.of(new Result(platforms, false, List.of(), List.of(), false));
        }
        Page page =
                jdbcOperations.query(
                        criteria.spanishOnly() ? SPANISH_READ : READ,
                        parameters(publicationId, criteria, platforms),
                        (ResultSetExtractor<Page>) JdbcUpcomingHighlightsReadAdapter::page);
        var genres =
                CatalogueGenresReader.read(
                        jdbcOperations,
                        publicationId,
                        page.items().stream().map(Item::gameId).toList(),
                        GENRE_LIMIT);
        List<Item> items =
                page.items().stream()
                        .map(
                                item ->
                                        new Item(
                                                item.gameId(),
                                                item.slug(),
                                                item.canonicalTitle(),
                                                item.cover(),
                                                item.popularityObservedAt(),
                                                item.image(),
                                                item.cardImage(),
                                                genres.getOrDefault(item.gameId(), List.of()),
                                                item.platform(),
                                                item.region(),
                                                item.releaseDate(),
                                                item.status()))
                        .toList();
        return Optional.of(
                new Result(platforms, page.candidates(), items, page.suggestions(), true));
    }

    static Map<String, Object> parameters(
            String publicationId, Criteria criteria, List<Taxonomy> platforms) {
        Map<String, Object> parameters = new java.util.LinkedHashMap<>();
        parameters.put("publicationId", publicationId);
        // A PostgreSQL array literal of identifiers the taxonomy holds, so they are uuids.
        parameters.put(
                "platformIds",
                platforms.stream().map(Taxonomy::id).collect(Collectors.joining(",", "{", "}")));
        parameters.put("global", platforms.isEmpty());
        parameters.put("allGenres", criteria.genreIds().isEmpty());
        parameters.put(
                "genreCodes", criteria.genreIds().isEmpty() ? List.of("") : criteria.genreIds());
        parameters.put("evaluatedOn", criteria.evaluatedOn());
        parameters.put("horizonEnd", criteria.horizonEnd());
        // Attention covers the horizon; a game first released before today is a re-release.
        parameters.putAll(
                ReleaseAttentionSql.parameters(
                        criteria.evaluatedOn(), criteria.horizonEnd(), criteria.attention()));
        parameters.put("limit", criteria.limit());
        return parameters;
    }

    /** One row per ranked game; with no ranked game, one row carries the summary alone. */
    private static Page page(ResultSet resultSet) throws SQLException {
        if (!resultSet.next()) {
            throw new CatalogueDataInvalidException(
                    new IllegalStateException("The upcoming highlights read returned no summary"));
        }
        String[] codes = (String[]) resultSet.getArray("codes").getArray();
        String[] names = (String[]) resultSet.getArray("names").getArray();
        List<Taxonomy> suggestions = new ArrayList<>();
        for (int i = 0; i < codes.length; i++) suggestions.add(new Taxonomy(codes[i], names[i]));
        boolean candidates = resultSet.getBoolean("has_candidates");
        List<Item> items = new ArrayList<>();
        try {
            do {
                if (resultSet.getString("ranked_game_id") != null) {
                    items.add(item(resultSet));
                }
            } while (resultSet.next());
        } catch (IllegalArgumentException
                | IllegalStateException
                | NullPointerException exception) {
            throw new CatalogueDataInvalidException(exception);
        }
        return new Page(candidates, items, suggestions);
    }

    private static Item item(ResultSet resultSet) throws SQLException {
        return new Item(
                resultSet.getString("ranked_game_id"),
                resultSet.getString("slug"),
                resultSet.getString("canonical_title"),
                CatalogueCoverReferenceRowMapper.map(resultSet),
                ReleaseGroupPageMapper.instant(resultSet, "observed_at"),
                media(resultSet, "image"),
                media(resultSet, "card_image"),
                List.of(),
                new Taxonomy(
                        resultSet.getString("presented_platform_id"),
                        resultSet.getString("platform_name")),
                new Taxonomy(
                        resultSet.getString("presented_region_id"),
                        resultSet.getString("region_name")),
                ReleaseDateRowMapper.map(resultSet),
                ReleaseStatus.fromValue(resultSet.getString("release_status")));
    }

    /** A stored selection of one role, or empty when the Game has none. */
    private static Optional<MediaReference> media(ResultSet resultSet, String role)
            throws SQLException {
        String reference = resultSet.getString(role + "_reference");
        if (reference == null) {
            return Optional.empty();
        }
        return Optional.of(
                new MediaReference(
                        FeaturedMediaPolicy.ImageKind.valueOf(
                                resultSet.getString(role + "_kind").toUpperCase(Locale.ROOT)),
                        resultSet.getString(role + "_source"),
                        reference,
                        resultSet.getInt(role + "_width"),
                        resultSet.getInt(role + "_height"),
                        resultSet.getBoolean(role + "_transparent"),
                        resultSet.getString(role + "_source_url")));
    }

    private record Page(boolean candidates, List<Item> items, List<Taxonomy> suggestions) {}
}
