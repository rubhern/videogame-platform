package com.videogameplatform.catalogue.adapter.persistence.releases;

import com.videogameplatform.catalogue.adapter.persistence.CatalogueCoverReferenceRowMapper;
import com.videogameplatform.catalogue.adapter.persistence.CatalogueGenresReader;
import com.videogameplatform.catalogue.adapter.persistence.CatalogueReadTransaction;
import com.videogameplatform.catalogue.adapter.persistence.CatalogueSummaryRowMapper;
import com.videogameplatform.catalogue.adapter.persistence.CurrentPublicationReader;
import com.videogameplatform.catalogue.adapter.persistence.DiscoveryScopeSql;
import com.videogameplatform.catalogue.adapter.persistence.IndieGenreSql;
import com.videogameplatform.catalogue.application.CatalogueDataInvalidException;
import com.videogameplatform.catalogue.application.cover.port.CatalogueCoverReference;
import com.videogameplatform.catalogue.application.details.GameDetailsResult;
import com.videogameplatform.catalogue.application.releases.BrowseReleasesUseCase.Sort;
import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort;
import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort.MediaReference;
import com.videogameplatform.catalogue.application.releases.port.ReleaseBrowseReadPort.ReleaseRow;
import com.videogameplatform.catalogue.domain.FeaturedMediaPolicy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

/**
 * PostgreSQL read adapter for one calendar period's featured releases (UC-010): an ISO week,
 * calendar month or calendar year.
 *
 * <p>The selection uses the same range, platforms and order as the release explorer (FEAT-002).
 * {@link ReleaseRangeSql} decides which releases qualify and {@link ReleaseRangeGameSql} presents
 * their games. PostgreSQL does all the work. Only games with attention enter, ranked_game keeps the
 * bounded top, and only the ranked games read their stored featured hero/card images and card
 * logo, each by key. A year with an annual list reads the releases of its at most 25 games
 * (ATT-008). Any other read grows with the period's releases, never with the catalogue, the
 * evidence tables or the media table, and request memory stays O(limit x releaseGroupLimit).
 */
public final class JdbcFeaturedReleaseReadAdapter implements FeaturedReleaseReadPort {

    // The explorer's default range; only the wider date opt-in stays with the explorer.
    private static final String QUALIFYING_PREDICATE =
            ReleaseRangeSql.PUBLICATION_PREDICATE
                    + " AND "
                    + ReleaseRangeSql.DEFAULT_RANGE_PREDICATE;

    // A platform restriction narrows the qualifying releases themselves, so it applies before any
    // game is ranked, limited or presented: the ranking is that of the restricted candidates. The
    // identifiers were validated to exist before they reach the cast.
    private static final String PLATFORM_PREDICATE = " AND " + ReleaseRangeSql.PLATFORM_PREDICATE;

    private static final String NEXT_YEAR_PREDICATE =
            ReleaseRangeSql.PUBLICATION_PREDICATE + " AND " + AnnualUpcomingReleaseSql.PREDICATE;

    // Only a launch qualifies a period (ATT-007): a period holding early access alone has no
    // qualifying releases rather than releases without attention.
    private static String qualifyingExistsSql(String qualifyingPredicate) {
        return "SELECT EXISTS (SELECT 1 FROM catalogue.release_snapshot rs WHERE "
                + qualifyingPredicate
                + " AND rs.release_stage IN "
                + ReleaseAttentionSql.LAUNCH_STAGES
                + ")";
    }

    static final String ANNUAL_LIST_EXISTS =
            """
            SELECT EXISTS (
                SELECT 1 FROM catalogue.editorial_attention_list
                WHERE annual AND NOT spanish AND range_from = CAST(:attentionFrom AS date))
            """;

    // With an annual list only the games it scores can rank (ATT-008).
    private static final String LISTED_PREDICATE =
            """
             AND rs.game_id = ANY (ARRAY(
                SELECT entry.game_id
                FROM catalogue.editorial_attention_list list
                JOIN catalogue.editorial_attention_entry entry ON entry.list_id = list.list_id
                WHERE list.annual AND NOT list.spanish
                  AND list.range_from = CAST(:attentionFrom AS date)))
            """;

    // The list judges the game's launch in the year, so its score holds for all of the year's
    // releases, whatever the platform filter; a launch before the year cancels it.
    private static final String LISTED_SCORES =
            """
            SELECT entry.game_id,
                   max(entry.score) + coalesce(max(stored.interest), 0) / 200 AS attention
            FROM catalogue.editorial_attention_list list
            JOIN catalogue.editorial_attention_entry entry ON entry.list_id = list.list_id
            JOIN filtered_release fr ON fr.game_id = entry.game_id
            LEFT JOIN catalogue.release_attention stored
              ON stored.publication_id = fr.publication_id AND stored.release_id = fr.release_id
            WHERE list.annual AND NOT list.spanish
              AND list.range_from = CAST(:attentionFrom AS date)
              AND fr.release_stage IN %1$s
              AND NOT EXISTS (
                  SELECT 1 FROM catalogue.release_snapshot launch
                  WHERE launch.publication_id = fr.publication_id
                    AND launch.game_id = fr.game_id
                    AND launch.period_end < CAST(:attentionFrom AS date)
                    AND launch.release_stage IN %1$s
                    AND launch.release_status NOT IN ('cancelled', 'delayed'))
            GROUP BY entry.game_id"""
                    .formatted(ReleaseAttentionSql.LAUNCH_STAGES);

    // A year without its list falls back to provider interest: scores of different periods never
    // compare across a year (ATT-008).
    private static final String INTEREST_SCORES =
            "SELECT game_id, interest AS attention FROM ("
                    + ReleaseAttentionSql.storedScores("filtered_release")
                    + ") score WHERE interest > 0";

    /**
     * The statements of one selection. Every condition is a trusted constant; the values stay
     * bound. A platform, genre or origin restriction narrows the qualifying releases themselves.
     *
     * @param listed whether the selected year has its general annual list
     */
    static String pageSql(Criteria criteria, boolean listed) {
        String where = " WHERE " + predicate(criteria);
        // Spanish games rank by their own order (ATT-009), and no list excludes one of them.
        if (criteria.discovery().spanishOnly()) {
            return pageSql(
                    ReleaseRangeGameSql.presentedGames(where)
                            + ",\n"
                            + ReleaseAttentionSql.spanishSignals("game_top"),
                    "rg.signal_observed_at");
        }
        String scores =
                !fullYear(criteria)
                        ? ReleaseAttentionSql.storedScores("filtered_release")
                        : listed ? LISTED_SCORES : INTEREST_SCORES;
        return pageSql(
                ReleaseRangeGameSql.gamesByAttention(
                        listed ? where + LISTED_PREDICATE : where, scores, ":limit", false),
                ReleaseAttentionSql.storedObservedAt("rg"));
    }

    static String existsSql(Criteria criteria) {
        return criteria.scope() == Scope.NEXT_YEAR
                ? "SELECT EXISTS (SELECT 1 FROM catalogue.release_snapshot rs WHERE "
                        + predicate(criteria)
                        + ")"
                : qualifyingExistsSql(predicate(criteria));
    }

    private static String predicate(Criteria criteria) {
        boolean nextYear =
                criteria.scope() == Scope.NEXT_YEAR || criteria.scope() == Scope.INDIE_NEXT_YEAR;
        boolean indie =
                criteria.scope() == Scope.INDIE_PERIOD || criteria.scope() == Scope.INDIE_NEXT_YEAR;
        return (nextYear ? NEXT_YEAR_PREDICATE : QUALIFYING_PREDICATE)
                + (indie ? IndieGenreSql.forGame("rs") : "")
                + DiscoveryScopeSql.conditions(criteria.discovery(), "rs")
                + (criteria.platformIds().isEmpty() ? "" : PLATFORM_PREDICATE);
    }

    private static boolean fullYear(Criteria criteria) {
        return criteria.periodStart().getDayOfYear() == 1
                && criteria.periodEnd().equals(criteria.periodStart().plusYears(1).minusDays(1));
    }

    /**
     * @param games the common table expressions up to {@code game_signal}
     * @param observedAt when the evidence behind a ranked game {@code rg} was obtained
     */
    private static String pageSql(String games, String observedAt) {
        return games
                + """
                ,
                ranked_game AS MATERIALIZED (
                    SELECT * FROM game_signal gt
                    WHERE gt.attention IS NOT NULL
                    ORDER BY %1$s
                    LIMIT :limit
                )
                SELECT rg.game_id::text AS game_id, rg.slug, rg.canonical_title,
                       rg.cover_reference, rg.cover_source, rg.cover_usage_mode,
                       rg.cover_alternative_text, rg.cover_source_url,
                       %5$s AS popularity_observed_at,
                       image.media_kind AS image_kind, image.image_reference AS image_reference,
                       image.width AS image_width, image.height AS image_height,
                       image.transparent AS image_transparent, image.source_name AS image_source,
                       image.source_url AS image_source_url,
                       card_image.media_kind AS card_image_kind, card_image.image_reference AS card_image_reference,
                       card_image.width AS card_image_width, card_image.height AS card_image_height,
                       card_image.transparent AS card_image_transparent, card_image.source_name AS card_image_source,
                       card_image.source_url AS card_image_source_url,
                       logo.media_kind AS logo_kind, logo.image_reference AS logo_reference,
                       logo.width AS logo_width, logo.height AS logo_height,
                       logo.transparent AS logo_transparent, logo.source_name AS logo_source,
                       logo.source_url AS logo_source_url,
                       rel.release_id::text AS release_id,
                       rel.platform_id::text AS platform_id, rel.platform_name,
                       rel.region_id::text AS region_id, rel.region_name,
                       rel.date_precision, rel.exact_date, rel.release_year, rel.release_month,
                       rel.release_quarter, rel.release_stage, rel.release_status, rel.source_kind,
                       rel.source_name, rel.source_entity_type, rel.provider_updated_at,
                       rel.last_verified_at, rel.verification_level,
                       rel.review_status
                FROM ranked_game rg
                LEFT JOIN catalogue.game_featured_media image
                  ON image.game_id = rg.game_id AND image.media_role = 'image'
                LEFT JOIN catalogue.game_featured_media card_image
                  ON card_image.game_id = rg.game_id AND card_image.media_role = 'card_image'
                LEFT JOIN catalogue.game_featured_media logo
                  ON logo.game_id = rg.game_id AND logo.media_role = 'logo'
                JOIN LATERAL (
                    SELECT p.*, pl.display_name AS platform_name, r.display_name AS region_name
                    FROM presented_release p
                    JOIN catalogue.platform pl ON pl.platform_id = p.platform_id
                    JOIN catalogue.region r ON r.region_id = p.region_id
                    WHERE p.game_id = rg.game_id
                    ORDER BY %2$s
                    LIMIT :releaseGroupLimit
                ) rel ON true
                ORDER BY %3$s, %4$s
                """
                        .formatted(
                                ReleaseRangeGameSql.gameOrder(Sort.HYPE, "gt"),
                                ReleaseRangeGameSql.releaseOrder("p"),
                                ReleaseRangeGameSql.gameOrder(Sort.HYPE, "rg"),
                                ReleaseRangeGameSql.releaseOrder("rel"),
                                observedAt);
    }

    private static final String SUMMARY_SQL =
            """
                SELECT g.summary_kind, g.summary_text, g.summary_language,
                       g.summary_source_kind, g.summary_source_name, g.summary_source_entity_type,
                       c.translated_text,
                       l.fingerprint=catalogue.spanish_source_fingerprint(g.summary_text) AS translation_current
                FROM catalogue.game_snapshot g
                LEFT JOIN catalogue.game_summary_translation l ON l.game_id=g.game_id
                LEFT JOIN catalogue.content_translation c ON c.fingerprint=l.fingerprint
                  AND g.summary_kind='sourced' AND g.summary_language='en'
                  AND g.summary_source_kind='external_provider' AND g.summary_source_name='IGDB'
                WHERE g.publication_id = CAST(:publicationId AS uuid) AND g.game_id = CAST(:leadId AS uuid)
                """;

    private final NamedParameterJdbcOperations jdbcOperations;
    private final TransactionOperations readTransaction;

    public JdbcFeaturedReleaseReadAdapter(
            NamedParameterJdbcOperations jdbcOperations, TransactionOperations readTransaction) {
        this.jdbcOperations = jdbcOperations;
        this.readTransaction = readTransaction;
    }

    @Override
    public Optional<Result> findFeaturedReleases(Criteria criteria) {
        return CatalogueReadTransaction.execute(
                readTransaction, status -> findInTransaction(criteria));
    }

    private Optional<Result> findInTransaction(Criteria criteria) {
        Optional<CurrentPublicationReader.Publication> publication =
                CurrentPublicationReader.read(jdbcOperations);
        if (publication.isEmpty()) {
            return Optional.empty();
        }
        List<String> platformIds = criteria.platformIds();
        boolean restricted = !platformIds.isEmpty();
        if (restricted && !allPlatformsExist(platformIds)) {
            return Optional.of(
                    new Result(publication.orElseThrow().version(), false, List.of(), false));
        }
        DiscoveryScopeSql.requireSupported(jdbcOperations, criteria.discovery());
        Map<String, Object> parameters =
                new LinkedHashMap<>(DiscoveryScopeSql.parameters(criteria.discovery()));
        parameters.put("publicationId", publication.orElseThrow().id());
        if (restricted) {
            parameters.put("platformIds", "{" + String.join(",", platformIds) + "}");
        }
        parameters.putAll(
                ReleaseRangeSql.range(
                                criteria.periodStart(),
                                criteria.periodEnd(),
                                criteria.evaluatedOn(),
                                false)
                        .parameters());
        parameters.putAll(
                ReleaseAttentionSql.parameters(
                        criteria.periodStart(), criteria.periodEnd(), criteria.attention()));
        parameters.put("limit", criteria.limit());
        parameters.put("releaseGroupLimit", criteria.releaseGroupLimit());

        boolean listed =
                fullYear(criteria)
                        && !criteria.discovery().spanishOnly()
                        && Boolean.TRUE.equals(
                                jdbcOperations.queryForObject(
                                        ANNUAL_LIST_EXISTS, parameters, Boolean.class));
        List<Item> items =
                enrich(
                        jdbcOperations.query(pageSql(criteria, listed), parameters, this::mapPage),
                        parameters);
        // A ranked game proves the period qualifies; only an empty ranking needs the cheap probe
        // that tells an unranked period apart from a period without qualifying releases.
        boolean qualifying =
                !items.isEmpty()
                        || Boolean.TRUE.equals(
                                jdbcOperations.queryForObject(
                                        existsSql(criteria), parameters, Boolean.class));
        return Optional.of(new Result(publication.orElseThrow().version(), qualifying, items));
    }

    /** Text comparison, so an identifier that is not a uuid is simply unknown. */
    private boolean allPlatformsExist(List<String> platformIds) {
        Integer known =
                jdbcOperations.queryForObject(
                        "SELECT count(*) FROM catalogue.platform WHERE platform_id::text IN (:ids)",
                        Map.of("ids", platformIds),
                        Integer.class);
        return known != null && known == platformIds.size();
    }

    /** Indexed reads enrich only the ranked games, and only the hero needs a summary. */
    private List<Item> enrich(List<Item> items, Map<String, Object> parameters) {
        if (items.isEmpty()) return items;
        var genres =
                CatalogueGenresReader.read(
                        jdbcOperations,
                        parameters.get("publicationId").toString(),
                        items.stream().map(Item::gameId).toList(),
                        2);
        GameDetailsResult.Summary summary =
                jdbcOperations.queryForObject(
                        SUMMARY_SQL,
                        Map.of(
                                "publicationId",
                                parameters.get("publicationId"),
                                "leadId",
                                items.getFirst().gameId()),
                        (rs, row) -> CatalogueSummaryRowMapper.map(rs));
        return items.stream()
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
                                        item.logo(),
                                        item.releases(),
                                        genres.getOrDefault(item.gameId(), List.of()),
                                        item == items.getFirst()
                                                ? Optional.ofNullable(summary)
                                                : Optional.empty()))
                .toList();
    }

    /** Folds the bounded join rows back into one ranked item per game, keeping SQL order. */
    private List<Item> mapPage(ResultSet resultSet) throws SQLException {
        Map<String, MutableItem> items = new LinkedHashMap<>();
        try {
            while (resultSet.next()) {
                String gameId = resultSet.getString("game_id");
                MutableItem item = items.get(gameId);
                if (item == null) {
                    item =
                            new MutableItem(
                                    gameId,
                                    resultSet.getString("slug"),
                                    resultSet.getString("canonical_title"),
                                    CatalogueCoverReferenceRowMapper.map(resultSet),
                                    ReleaseGroupPageMapper.instant(
                                            resultSet, "popularity_observed_at"),
                                    media(resultSet, "image"),
                                    media(resultSet, "card_image"),
                                    media(resultSet, "logo"));
                    items.put(gameId, item);
                }
                item.releases.add(ReleaseGroupPageMapper.releaseRow(resultSet, gameId));
            }
        } catch (IllegalArgumentException
                | IllegalStateException
                | NullPointerException exception) {
            throw new CatalogueDataInvalidException(exception);
        }
        return items.values().stream().map(MutableItem::toItem).toList();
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

    private static final class MutableItem {

        private final String gameId;
        private final String slug;
        private final String canonicalTitle;
        private final CatalogueCoverReference cover;
        private final Instant popularityObservedAt;
        private final Optional<MediaReference> image;
        private final Optional<MediaReference> cardImage;
        private final Optional<MediaReference> logo;
        private final List<ReleaseRow> releases = new ArrayList<>();

        private MutableItem(
                String gameId,
                String slug,
                String canonicalTitle,
                CatalogueCoverReference cover,
                Instant popularityObservedAt,
                Optional<MediaReference> image,
                Optional<MediaReference> cardImage,
                Optional<MediaReference> logo) {
            this.gameId = gameId;
            this.slug = slug;
            this.canonicalTitle = canonicalTitle;
            this.cover = cover;
            this.popularityObservedAt = popularityObservedAt;
            this.image = image;
            this.cardImage = cardImage;
            this.logo = logo;
        }

        private Item toItem() {
            return new Item(
                    gameId,
                    slug,
                    canonicalTitle,
                    cover,
                    popularityObservedAt,
                    image,
                    cardImage,
                    logo,
                    releases,
                    List.of(),
                    Optional.empty());
        }
    }
}
