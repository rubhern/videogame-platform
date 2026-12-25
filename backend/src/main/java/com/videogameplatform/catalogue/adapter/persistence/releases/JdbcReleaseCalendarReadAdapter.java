package com.videogameplatform.catalogue.adapter.persistence.releases;

import com.videogameplatform.catalogue.adapter.persistence.CatalogueReadTransaction;
import com.videogameplatform.catalogue.adapter.persistence.CurrentPublicationReader;
import com.videogameplatform.catalogue.adapter.persistence.DiscoveryScopeSql;
import com.videogameplatform.catalogue.application.releases.port.ReleaseBrowseReadPort.Taxonomy;
import com.videogameplatform.catalogue.application.releases.port.ReleaseCalendarReadPort;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

/**
 * PostgreSQL read adapter for the release calendar: per-day game counts of a month's remaining
 * days, classified by the release explorer's own range rules without approximate dates.
 * PostgreSQL groups once per exact game/day and applies shared attention per day. Only the month's
 * daily aggregates cross the application boundary.
 */
public final class JdbcReleaseCalendarReadAdapter implements ReleaseCalendarReadPort {

    private static final String DAY_COUNTS =
            """
            WITH day_game AS (
                SELECT rs.exact_date, rs.game_id, bool_or(rs.release_stage IN %s) AS full_launch
                FROM catalogue.release_snapshot rs
                WHERE %s
                GROUP BY rs.exact_date, rs.game_id
            ), %s
            SELECT exact_date, count(*) AS game_count,
                   coalesce(sum(local_hypes) FILTER (WHERE full_launch AND local_hypes >= :minimumHypes), 0) AS total_hype,
                   coalesce(sum(attention), 0) AS total_attention
            FROM game_signal
            GROUP BY exact_date
            ORDER BY exact_date
            """;

    private final NamedParameterJdbcOperations jdbcOperations;
    private final TransactionOperations readTransaction;

    public JdbcReleaseCalendarReadAdapter(
            NamedParameterJdbcOperations jdbcOperations, TransactionOperations readTransaction) {
        this.jdbcOperations = jdbcOperations;
        this.readTransaction = readTransaction;
    }

    @Override
    public Optional<Result> countPublishedReleases(Criteria criteria) {
        return CatalogueReadTransaction.execute(
                readTransaction, status -> countInTransaction(criteria));
    }

    private Optional<Result> countInTransaction(Criteria criteria) {
        Optional<CurrentPublicationReader.Publication> currentPublication =
                CurrentPublicationReader.read(jdbcOperations);
        if (currentPublication.isEmpty()) {
            return Optional.empty();
        }
        String publicationId = currentPublication.orElseThrow().id();
        DiscoveryScopeSql.requireSupported(jdbcOperations, criteria.scope());

        List<String> validPlatformIds =
                ReleaseRangeSql.existing(
                        jdbcOperations, criteria.platformIds(), "platform", "platform_id");
        List<String> validRegionIds =
                ReleaseRangeSql.existing(
                        jdbcOperations, criteria.regionIds(), "region", "region_id");

        // Exact days only, as the explorer reads a single day without approximate dates; the range
        // starts no earlier than the evaluation date, so no ended period can overlap it.
        ReleaseRangeSql.RangePredicate explorerRange =
                ReleaseRangeSql.range(
                        criteria.from(), criteria.to(), criteria.evaluatedOn(), false);
        ReleaseRangeSql.RangePredicate range =
                ReleaseRangeSql.within(
                        new ReleaseRangeSql.RangePredicate(
                                        "("
                                                + explorerRange.predicate()
                                                + ") AND rs.date_precision = 'day'",
                                        explorerRange.parameters())
                                .forWishlist(criteria.wishlistOwner()),
                        criteria.scope());
        List<Taxonomy> platforms =
                ReleaseRangeSql.facet(
                        jdbcOperations,
                        "platform",
                        ReleaseRangeSql.PLATFORM_ID_COLUMN,
                        ReleaseRangeSql.REGION_ID_COLUMN,
                        publicationId,
                        range,
                        validRegionIds,
                        validPlatformIds);
        List<Taxonomy> regions =
                ReleaseRangeSql.facet(
                        jdbcOperations,
                        "region",
                        ReleaseRangeSql.REGION_ID_COLUMN,
                        ReleaseRangeSql.PLATFORM_ID_COLUMN,
                        publicationId,
                        range,
                        validPlatformIds,
                        validRegionIds);

        if (validPlatformIds.size() != criteria.platformIds().size()
                || validRegionIds.size() != criteria.regionIds().size()) {
            // The application rejects the unknown id by finding it absent from the facets.
            return Optional.of(new Result(platforms, regions, List.of()));
        }

        List<String> predicates = new ArrayList<>();
        Map<String, Object> parameters = new LinkedHashMap<>(range.parameters());
        predicates.add(ReleaseRangeSql.PUBLICATION_PREDICATE);
        parameters.put("publicationId", publicationId);
        predicates.add(range.predicate());
        parameters.put("minimumHypes", criteria.minimumHypes());
        parameters.putAll(
                ReleaseAttentionSql.parameters(
                        criteria.from(), criteria.to(), criteria.attention()));
        if (!validPlatformIds.isEmpty()) {
            predicates.add(ReleaseRangeSql.PLATFORM_PREDICATE);
            parameters.put("platformIds", ReleaseRangeSql.arrayLiteral(validPlatformIds));
        }
        if (!validRegionIds.isEmpty()) {
            predicates.add(ReleaseRangeSql.REGION_PREDICATE);
            parameters.put("regionIds", ReleaseRangeSql.arrayLiteral(validRegionIds));
        }
        String where = String.join(" AND ", predicates);

        List<DayCount> days =
                jdbcOperations.query(
                        DAY_COUNTS.formatted(
                                ReleaseAttentionSql.LAUNCH_STAGES,
                                where,
                                ReleaseAttentionSql.dailySignals(
                                        "day_game", criteria.scope().spanishOnly())),
                        parameters,
                        (resultSet, rowNumber) ->
                                new DayCount(
                                        resultSet.getObject("exact_date", LocalDate.class),
                                        resultSet.getLong("game_count"),
                                        resultSet.getLong("total_hype"),
                                        resultSet.getDouble("total_attention")));
        return Optional.of(new Result(platforms, regions, days));
    }
}
