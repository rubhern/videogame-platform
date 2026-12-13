package com.videogameplatform.catalogue.adapter.persistence.releases;

import com.videogameplatform.catalogue.adapter.persistence.CatalogueCoverReferenceRowMapper;
import com.videogameplatform.catalogue.adapter.persistence.CatalogueGenresReader;
import com.videogameplatform.catalogue.adapter.persistence.CatalogueReadTransaction;
import com.videogameplatform.catalogue.adapter.persistence.CatalogueSummaryRowMapper;
import com.videogameplatform.catalogue.adapter.persistence.CurrentPublicationReader;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

/**
 * PostgreSQL read adapter for one calendar period's featured releases (UC-010): an ISO week or a
 * calendar month.
 *
 * <p>The selection uses the same range and platforms as the release explorer. Period picks put
 * editorial scores first (FEAT-002). {@link ReleaseRangeSql} decides which releases qualify and {@link
 * ReleaseRangeGameSql} presents their games. PostgreSQL
 * does all the work. Only games with attention enter, ranked_game keeps the bounded top, and
 * only the ranked games read their stored featured hero/card images and card logo, each by key.
 * Work grows with the period's releases, never with the catalogue, the evidence tables or the
 * media table, and request memory stays O(limit x releaseGroupLimit).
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

    private static final String INDIE_PREDICATE =
            QUALIFYING_PREDICATE + IndieGenreSql.forGame("rs");

    private static final String NEXT_YEAR_PREDICATE =
            ReleaseRangeSql.PUBLICATION_PREDICATE + " AND " + AnnualUpcomingReleaseSql.PREDICATE;

    private static final String QUALIFYING_EXISTS_SQL = qualifyingExistsSql(QUALIFYING_PREDICATE);
    private static final String RESTRICTED_QUALIFYING_EXISTS_SQL =
            qualifyingExistsSql(QUALIFYING_PREDICATE + PLATFORM_PREDICATE);

    private static final String INDIE_EXISTS_SQL = qualifyingExistsSql(INDIE_PREDICATE);
    private static final String RESTRICTED_INDIE_EXISTS_SQL =
            qualifyingExistsSql(INDIE_PREDICATE + PLATFORM_PREDICATE);

    // Only a launch qualifies a period (ATT-007): a period holding early access alone has no
    // qualifying releases rather than releases without attention.
    private static String qualifyingExistsSql(String qualifyingPredicate) {
        return "SELECT EXISTS (SELECT 1 FROM catalogue.release_snapshot rs WHERE "
                + qualifyingPredicate
                + " AND rs.release_stage IN "
                + ReleaseAttentionSql.LAUNCH_STAGES
                + ")";
    }

    // Once the operator has loaded the annual editorial list overlapping the edition, the annual
    // view ranks only the games that list scores (ATT-008), so no period list can lift an unlisted
    // game above a listed one. Without an annual list every candidate with attention still ranks.
    private static final String ANNUAL_LIST_PREDICATE =
            """
            AND (gt.editorial_annual OR NOT EXISTS (
                SELECT 1 FROM catalogue.editorial_attention_list annual_list
                WHERE annual_list.annual
                  AND daterange(annual_list.range_from, annual_list.range_to, '[]')
                      && daterange(CAST(:attentionFrom AS date), CAST(:attentionTo AS date), '[]')))\
            """;

    private static final String PAGE_SQL = pageSql(QUALIFYING_PREDICATE, "", true);
    private static final String RESTRICTED_PAGE_SQL =
            pageSql(QUALIFYING_PREDICATE + PLATFORM_PREDICATE, "", true);
    private static final String INDIE_PAGE_SQL = pageSql(INDIE_PREDICATE, "", true);
    private static final String RESTRICTED_INDIE_PAGE_SQL =
            pageSql(INDIE_PREDICATE + PLATFORM_PREDICATE, "", true);
    private static final String INDIE_ANNUAL_PREDICATE =
            NEXT_YEAR_PREDICATE + IndieGenreSql.forGame("rs");
    private static final String INDIE_NEXT_YEAR_PAGE_SQL =
            pageSql(INDIE_ANNUAL_PREDICATE, ANNUAL_LIST_PREDICATE, false);
    private static final String INDIE_NEXT_YEAR_EXISTS_SQL =
            qualifyingExistsSql(INDIE_ANNUAL_PREDICATE);
    private static final String NEXT_YEAR_PAGE_SQL =
            pageSql(NEXT_YEAR_PREDICATE, ANNUAL_LIST_PREDICATE, false);
    private static final String NEXT_YEAR_EXISTS_SQL =
            "SELECT EXISTS (SELECT 1 FROM catalogue.release_snapshot rs WHERE "
                    + NEXT_YEAR_PREDICATE
                    + ")";

    private static String featuredOrder(String alias, boolean editorialPriority) {
        if (!editorialPriority) {
            return ReleaseRangeGameSql.gameOrder(Sort.HYPE, alias);
        }
        return alias
                + ".editorial_score DESC NULLS LAST, CASE WHEN "
                + alias
                + ".editorial_score IS NULL THEN "
                + alias
                + ".attention END DESC NULLS LAST, "
                + ReleaseRangeGameSql.gameOrder(Sort.RELEASE_DATE, alias);
    }

    // Each candidate reads its signals through LATERAL key probes (ReleaseAttentionSql): the LIMIT
    // keeps the planner from hashing a whole evidence table, so the work follows the period's
    // games.
    private static String pageSql(
            String qualifyingPredicate, String rankedPredicate, boolean editorialPriority) {
        return ReleaseRangeGameSql.presentedGames(" WHERE " + qualifyingPredicate)
                + """
                ,
                %5$s,
                ranked_game AS MATERIALIZED (
                    SELECT * FROM game_signal gt
                    WHERE gt.attention IS NOT NULL %6$s
                    ORDER BY %1$s
                    LIMIT :limit
                )
                SELECT rg.game_id::text AS game_id, rg.slug, rg.canonical_title,
                       rg.cover_reference, rg.cover_source, rg.cover_usage_mode,
                       rg.cover_alternative_text, rg.cover_source_url,
                       rg.signal_observed_at AS popularity_observed_at,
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
                                featuredOrder("gt", editorialPriority),
                                ReleaseRangeGameSql.releaseOrder("p"),
                                featuredOrder("rg", editorialPriority),
                                ReleaseRangeGameSql.releaseOrder("rel"),
                                (editorialPriority
                                        ? ReleaseAttentionSql.periodSignals("game_top")
                                        : ReleaseAttentionSql.signals("game_top")),
                                rankedPredicate);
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
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("publicationId", publication.orElseThrow().id());
        if (restricted) {
            parameters.put("platformIds", "{" + String.join(",", platformIds) + "}");
        }
        // The annual edition's releases qualify across its whole year; once the year has begun,
        // only its attention range starts tomorrow, so a month or year date still qualifies.
        LocalDate qualifyingFrom =
                (criteria.scope() == Scope.NEXT_YEAR || criteria.scope() == Scope.INDIE_NEXT_YEAR)
                        ? criteria.periodStart().withDayOfYear(1)
                        : criteria.periodStart();
        parameters.putAll(
                ReleaseRangeSql.range(
                                qualifyingFrom, criteria.periodEnd(), criteria.evaluatedOn(), false)
                        .parameters());
        parameters.putAll(
                ReleaseAttentionSql.parameters(
                        criteria.periodStart(), criteria.periodEnd(), criteria.attention()));
        parameters.put("limit", criteria.limit());
        parameters.put("releaseGroupLimit", criteria.releaseGroupLimit());

        String pageSql;
        String existsSql;
        if (criteria.scope() == Scope.NEXT_YEAR) {
            pageSql = NEXT_YEAR_PAGE_SQL;
            existsSql = NEXT_YEAR_EXISTS_SQL;
        } else if (criteria.scope() == Scope.INDIE_NEXT_YEAR) {
            pageSql = INDIE_NEXT_YEAR_PAGE_SQL;
            existsSql = INDIE_NEXT_YEAR_EXISTS_SQL;
        } else if (criteria.scope() == Scope.INDIE_PERIOD) {
            pageSql = restricted ? RESTRICTED_INDIE_PAGE_SQL : INDIE_PAGE_SQL;
            existsSql = restricted ? RESTRICTED_INDIE_EXISTS_SQL : INDIE_EXISTS_SQL;
        } else {
            pageSql = restricted ? RESTRICTED_PAGE_SQL : PAGE_SQL;
            existsSql = restricted ? RESTRICTED_QUALIFYING_EXISTS_SQL : QUALIFYING_EXISTS_SQL;
        }
        List<Item> items =
                enrich(jdbcOperations.query(pageSql, parameters, this::mapPage), parameters);
        // A ranked game proves the period qualifies; only an empty ranking needs the cheap probe
        // that tells an unranked period apart from a period without qualifying releases.
        boolean qualifying =
                !items.isEmpty()
                        || Boolean.TRUE.equals(
                                jdbcOperations.queryForObject(
                                        existsSql, parameters, Boolean.class));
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
