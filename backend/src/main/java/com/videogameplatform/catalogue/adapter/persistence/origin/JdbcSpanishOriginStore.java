package com.videogameplatform.catalogue.adapter.persistence.origin;

import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.CountryCorrection;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Decision;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Justification;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.OriginDecision;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Overview;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.PageRequest;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Studio;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.StudioFilter;
import com.videogameplatform.catalogue.application.origin.port.SpanishOriginStore;
import com.videogameplatform.catalogue.domain.CatalogueSearchText;
import com.videogameplatform.catalogue.domain.CountryCode;
import com.videogameplatform.catalogue.domain.SpanishOriginPolicy.DeveloperOrigin;
import java.net.URI;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

/** PostgreSQL evidence about Spanish-developed Games (UC-031). */
public final class JdbcSpanishOriginStore implements SpanishOriginStore {

    private static final String STUDIO_COLUMNS =
            """
            company.company_id::text AS studio_id, company.display_name, company.provider_country,
            company.origin_observed_at, correction.country AS corrected_country,
            correction.justification, correction.evidence_url, correction.corrected_at,
            studio.games
            """;

    /** A company without a developer credit is not a studio, so the lateral count excludes it. */
    private static final String STUDIOS =
            """
            FROM catalogue.company company
            LEFT JOIN catalogue.company_country_correction correction USING (company_id)
            CROSS JOIN LATERAL (
                SELECT count(*) AS games, max(evidence.hypes) AS hypes
                FROM catalogue.game_company credit
                LEFT JOIN catalogue.game_featured_evidence evidence USING (game_id)
                WHERE credit.company_id = company.company_id AND credit.company_role = 'developer'
            ) studio
            WHERE studio.games > 0
            """;

    /** Provider and editorial countries pair up by position; zero stands for an absent one. */
    private static final String GAMES =
            """
            SELECT snapshot.game_id::text AS game_id, snapshot.slug, snapshot.canonical_title,
                   (SELECT extract(year FROM min(release.period_start))::integer
                    FROM catalogue.release_snapshot release
                    WHERE release.publication_id = snapshot.publication_id
                      AND release.game_id = snapshot.game_id
                      AND release.release_status <> 'cancelled') AS first_year,
                   exception.decision, exception.justification, exception.evidence_url,
                   exception.decided_at, developer.provider_countries, developer.corrected_countries
            FROM catalogue.catalogue_publication publication
            JOIN catalogue.game_snapshot snapshot
              ON snapshot.publication_id = publication.publication_id
            LEFT JOIN catalogue.game_spanish_origin_exception exception
              ON exception.game_id = snapshot.game_id
            CROSS JOIN LATERAL (
                SELECT array_agg(coalesce(company.provider_country, 0)::integer
                                 ORDER BY company.company_id) AS provider_countries,
                       array_agg(coalesce(correction.country, 0)::integer
                                 ORDER BY company.company_id) AS corrected_countries
                FROM catalogue.game_company credit
                JOIN catalogue.company company USING (company_id)
                LEFT JOIN catalogue.company_country_correction correction USING (company_id)
                WHERE credit.game_id = snapshot.game_id AND credit.company_role = 'developer'
            ) developer
            """;

    private final NamedParameterJdbcOperations jdbc;
    private final TransactionOperations transaction;

    public JdbcSpanishOriginStore(
            NamedParameterJdbcOperations jdbc, TransactionOperations transaction) {
        this.jdbc = jdbc;
        this.transaction = transaction;
    }

    @Override
    public Overview overview() {
        return jdbc.queryForObject(
                """
                SELECT count(*) AS studios,
                       count(*) FILTER (WHERE company.provider_country IS NULL
                                          AND correction.country IS NULL) AS without_country,
                       count(*) FILTER (WHERE company.origin_observed_at IS NULL) AS pending,
                       (SELECT count(*) FROM catalogue.spanish_game) AS spanish,
                       (SELECT count(*) FROM catalogue.company_country_correction) AS corrected,
                       (SELECT count(*) FROM catalogue.game_spanish_origin_exception) AS decided
                FROM catalogue.company company
                LEFT JOIN catalogue.company_country_correction correction USING (company_id)
                WHERE EXISTS (
                    SELECT 1 FROM catalogue.game_company credit
                    WHERE credit.company_id = company.company_id
                      AND credit.company_role = 'developer')
                """,
                Map.of(),
                (rs, row) ->
                        new Overview(
                                rs.getLong("spanish"),
                                rs.getLong("studios"),
                                rs.getLong("without_country"),
                                rs.getLong("pending"),
                                rs.getLong("corrected"),
                                rs.getLong("decided")));
    }

    @Override
    public Slice<Studio> studios(
            Optional<CatalogueSearchText> name, StudioFilter filter, PageRequest page) {
        MapSqlParameterSource parameters = page(page);
        String selection =
                STUDIOS
                        + switch (filter) {
                            case ALL -> "";
                            case MISSING_COUNTRY ->
                                    " AND company.provider_country IS NULL AND correction.country IS NULL\n";
                            case CORRECTED -> " AND correction.country IS NOT NULL\n";
                            case SPANISH ->
                                    " AND coalesce(correction.country, company.provider_country) = "
                                            + CountryCode.SPAIN.value()
                                            + "\n";
                        };
        if (name.isPresent()) {
            selection +=
                    " AND company.name_search_vector @@ to_tsquery('simple'::regconfig, :name)\n";
            parameters.addValue("name", prefixes(name.orElseThrow()));
        }
        List<Studio> items =
                jdbc.query(
                        "SELECT "
                                + STUDIO_COLUMNS
                                + selection
                                + """
                                ORDER BY studio.hypes DESC NULLS LAST, studio.games DESC,
                                         lower(company.display_name), company.company_id
                                LIMIT :size OFFSET :offset
                                """,
                        parameters,
                        (rs, row) -> studio(rs));
        return new Slice<>(items, count("SELECT count(*) " + selection, parameters));
    }

    @Override
    public Optional<Studio> studio(String studioId) {
        return jdbc
                .query(
                        "SELECT "
                                + STUDIO_COLUMNS
                                + STUDIOS
                                + " AND company.company_id = CAST(:studio AS uuid)",
                        Map.of("studio", studioId),
                        (rs, row) -> studio(rs))
                .stream()
                .findFirst();
    }

    @Override
    public Slice<GameEvidence> gamesOf(String studioId, PageRequest page) {
        MapSqlParameterSource parameters = page(page).addValue("studio", studioId);
        String developed =
                """
                WHERE publication.is_current AND snapshot.game_id IN (
                    SELECT credit.game_id FROM catalogue.game_company credit
                    WHERE credit.company_id = CAST(:studio AS uuid)
                      AND credit.company_role = 'developer')
                """;
        return new Slice<>(
                jdbc.query(
                        GAMES
                                + "LEFT JOIN catalogue.game_featured_evidence evidence"
                                + " ON evidence.game_id = snapshot.game_id\n"
                                + developed
                                + """
                                ORDER BY evidence.hypes DESC NULLS LAST,
                                         lower(snapshot.canonical_title), snapshot.game_id
                                LIMIT :size OFFSET :offset
                                """,
                        parameters,
                        (rs, row) -> game(rs)),
                count(
                        """
                        SELECT count(*) FROM catalogue.catalogue_publication publication
                        JOIN catalogue.game_snapshot snapshot
                          ON snapshot.publication_id = publication.publication_id
                        """
                                + developed,
                        parameters));
    }

    @Override
    public Optional<GameEvidence> game(String gameId) {
        return jdbc
                .query(
                        GAMES
                                + "WHERE publication.is_current"
                                + " AND snapshot.game_id = CAST(:game AS uuid)",
                        Map.of("game", gameId),
                        (rs, row) -> game(rs))
                .stream()
                .findFirst();
    }

    @Override
    public List<Studio> developers(String gameId) {
        return jdbc.query(
                "SELECT "
                        + STUDIO_COLUMNS
                        + STUDIOS
                        + """
                        AND company.company_id IN (
                            SELECT credit.company_id FROM catalogue.game_company credit
                            WHERE credit.game_id = CAST(:game AS uuid)
                              AND credit.company_role = 'developer')
                        ORDER BY lower(company.display_name), company.company_id
                        """,
                Map.of("game", gameId),
                (rs, row) -> studio(rs));
    }

    @Override
    public Slice<GameEvidence> decidedGames(PageRequest page) {
        MapSqlParameterSource parameters = page(page);
        return new Slice<>(
                jdbc.query(
                        GAMES
                                + """
                                WHERE publication.is_current AND exception.game_id IS NOT NULL
                                ORDER BY exception.decided_at DESC, exception.game_id
                                LIMIT :size OFFSET :offset
                                """,
                        parameters,
                        (rs, row) -> game(rs)),
                count(
                        """
                        SELECT count(*) FROM catalogue.game_spanish_origin_exception exception
                        JOIN catalogue.game_snapshot snapshot USING (game_id)
                        JOIN catalogue.catalogue_publication publication USING (publication_id)
                        WHERE publication.is_current
                        """,
                        parameters));
    }

    @Override
    public boolean correct(String studioId, CountryCorrection correction) {
        return write(
                studioId,
                STUDIO_EXISTS,
                """
                INSERT INTO catalogue.company_country_correction (
                    company_id, country, justification, evidence_url, corrected_at)
                VALUES (:id, :country, :justification, :evidence, :at)
                ON CONFLICT (company_id) DO UPDATE SET country = excluded.country,
                    justification = excluded.justification, evidence_url = excluded.evidence_url,
                    corrected_at = excluded.corrected_at
                """,
                justified(correction.why(), correction.correctedAt())
                        .addValue("country", correction.country(), Types.SMALLINT));
    }

    @Override
    public boolean removeCorrection(String studioId) {
        return write(
                studioId,
                STUDIO_EXISTS,
                "DELETE FROM catalogue.company_country_correction WHERE company_id = :id",
                new MapSqlParameterSource());
    }

    @Override
    public boolean decide(String gameId, Decision decision) {
        return write(
                gameId,
                GAME_EXISTS,
                """
                INSERT INTO catalogue.game_spanish_origin_exception (
                    game_id, decision, justification, evidence_url, decided_at)
                VALUES (:id, :decision, :justification, :evidence, :at)
                ON CONFLICT (game_id) DO UPDATE SET decision = excluded.decision,
                    justification = excluded.justification, evidence_url = excluded.evidence_url,
                    decided_at = excluded.decided_at
                """,
                justified(decision.why(), decision.decidedAt())
                        .addValue("decision", decision.decision().name().toLowerCase(Locale.ROOT)));
    }

    @Override
    public boolean removeDecision(String gameId) {
        return write(
                gameId,
                GAME_EXISTS,
                "DELETE FROM catalogue.game_spanish_origin_exception WHERE game_id = :id",
                new MapSqlParameterSource());
    }

    private static final String STUDIO_EXISTS =
            """
            SELECT EXISTS (SELECT 1 FROM catalogue.game_company
                           WHERE company_id = :id AND company_role = 'developer')
            """;

    private static final String GAME_EXISTS =
            """
            SELECT EXISTS (SELECT 1 FROM catalogue.game_snapshot
                           JOIN catalogue.catalogue_publication USING (publication_id)
                           WHERE is_current AND game_id = :id)
            """;

    /**
     * Takes the publication lock first, as every catalogue writer does, so the classification that
     * the write's triggers refresh never races a synchronized credit or country.
     */
    private boolean write(
            String id, String exists, String statement, MapSqlParameterSource parameters) {
        parameters.addValue("id", UUID.fromString(id));
        return Boolean.TRUE.equals(
                transaction.execute(
                        status -> {
                            jdbc.query(
                                    "SELECT publication_id FROM catalogue.catalogue_publication FOR UPDATE",
                                    Map.of(),
                                    (rs, row) -> rs.getString(1));
                            if (!Boolean.TRUE.equals(
                                    jdbc.queryForObject(exists, parameters, Boolean.class))) {
                                return false;
                            }
                            if (jdbc.update(statement, parameters) > 0) {
                                jdbc.update(
                                        "UPDATE catalogue.catalogue_publication"
                                                + " SET catalogue_version = :version",
                                        Map.of("version", UUID.randomUUID().toString()));
                            }
                            return true;
                        }));
    }

    private static MapSqlParameterSource justified(Justification why, Instant at) {
        return new MapSqlParameterSource()
                .addValue("justification", why.text())
                .addValue("evidence", why.evidence().map(URI::toString).orElse(null), Types.VARCHAR)
                .addValue("at", at.atOffset(ZoneOffset.UTC));
    }

    private static MapSqlParameterSource page(PageRequest page) {
        return new MapSqlParameterSource()
                .addValue("size", page.size())
                .addValue("offset", page.offset());
    }

    private long count(String sql, MapSqlParameterSource parameters) {
        Long total = jdbc.queryForObject(sql, parameters, Long.class);
        return total == null ? 0 : total;
    }

    /** Normalized tokens hold only letters and digits, so they are safe tsquery operands. */
    private static String prefixes(CatalogueSearchText name) {
        return name.tokens().stream().map(token -> token + ":*").collect(Collectors.joining(" & "));
    }

    private static Studio studio(ResultSet rs) throws SQLException {
        int corrected = rs.getInt("corrected_country");
        return new Studio(
                rs.getString("studio_id"),
                rs.getString("display_name"),
                country(rs.getInt("provider_country")).map(CountryCode::value),
                Optional.ofNullable(rs.getObject("origin_observed_at", OffsetDateTime.class))
                        .map(OffsetDateTime::toInstant),
                corrected == 0
                        ? Optional.empty()
                        : Optional.of(
                                new CountryCorrection(
                                        corrected, justification(rs), instant(rs, "corrected_at"))),
                rs.getInt("games"));
    }

    private static GameEvidence game(ResultSet rs) throws SQLException {
        String decision = rs.getString("decision");
        int year = rs.getInt("first_year");
        return new GameEvidence(
                rs.getString("game_id"),
                rs.getString("slug"),
                rs.getString("canonical_title"),
                year == 0 ? Optional.empty() : Optional.of(year),
                decision == null
                        ? Optional.empty()
                        : Optional.of(
                                new Decision(
                                        OriginDecision.valueOf(decision.toUpperCase(Locale.ROOT)),
                                        justification(rs),
                                        instant(rs, "decided_at"))),
                developerOrigins(rs));
    }

    private static List<DeveloperOrigin> developerOrigins(ResultSet rs) throws SQLException {
        if (rs.getArray("provider_countries") == null) {
            return List.of();
        }
        Integer[] provider = (Integer[]) rs.getArray("provider_countries").getArray();
        Integer[] corrected = (Integer[]) rs.getArray("corrected_countries").getArray();
        List<DeveloperOrigin> developers = new ArrayList<>(provider.length);
        for (int index = 0; index < provider.length; index++) {
            developers.add(
                    new DeveloperOrigin(country(provider[index]), country(corrected[index])));
        }
        return developers;
    }

    private static Optional<CountryCode> country(int value) {
        return value == 0 ? Optional.empty() : Optional.of(new CountryCode(value));
    }

    private static Justification justification(ResultSet rs) throws SQLException {
        return Justification.of(rs.getString("justification"), rs.getString("evidence_url"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }
}
