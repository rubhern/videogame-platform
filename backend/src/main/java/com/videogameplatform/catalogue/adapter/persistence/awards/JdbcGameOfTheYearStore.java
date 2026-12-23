package com.videogameplatform.catalogue.adapter.persistence.awards;

import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.CataloguedGame;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.Detail;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.StoredNominee;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.Summary;
import com.videogameplatform.catalogue.application.awards.GameOfTheYearStatus;
import com.videogameplatform.catalogue.application.awards.port.GameOfTheYearStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

/**
 * PostgreSQL store of Game of the Year editions. Replacing an edition locks its row first, so two
 * loads of the same year run one after the other and never mix their nominees.
 */
public final class JdbcGameOfTheYearStore implements GameOfTheYearStore {

    /** A nominee whose Game left the current publication counts as unmatched, as visitors see. */
    private static final String SUMMARY =
            """
            SELECT e.edition_year, e.source_url, e.loaded_at,
                   (SELECT n.title FROM catalogue.game_of_the_year_nominee n
                    WHERE n.edition_year = e.edition_year AND n.winner) AS winner_title,
                   count(n.position) AS nominees,
                   count(n.position) FILTER (WHERE gs.game_id IS NULL) AS unmatched
            FROM catalogue.game_of_the_year_edition e
            LEFT JOIN catalogue.game_of_the_year_nominee n ON n.edition_year = e.edition_year
            LEFT JOIN catalogue.catalogue_publication publication ON publication.is_current
            LEFT JOIN catalogue.game_snapshot gs
              ON gs.publication_id = publication.publication_id AND gs.game_id = n.game_id
            """;

    private static final String SUMMARY_GROUP = " GROUP BY e.edition_year";

    private final NamedParameterJdbcOperations jdbc;
    private final TransactionOperations transaction;

    public JdbcGameOfTheYearStore(
            NamedParameterJdbcOperations jdbc, TransactionOperations transaction) {
        this.jdbc = jdbc;
        this.transaction = transaction;
    }

    @Override
    public List<Summary> editions(int limit) {
        return jdbc.query(
                SUMMARY + SUMMARY_GROUP + " ORDER BY e.edition_year DESC LIMIT :limit",
                Map.of("limit", limit),
                (rs, row) -> summary(rs));
    }

    @Override
    public Set<Integer> stored(Set<Integer> years) {
        if (years.isEmpty()) return Set.of();
        return new HashSet<>(
                jdbc.queryForList(
                        "SELECT edition_year FROM catalogue.game_of_the_year_edition"
                                + " WHERE edition_year IN (:years)",
                        Map.of("years", years),
                        Integer.class));
    }

    @Override
    public Optional<Detail> find(int year) {
        List<Summary> summaries =
                jdbc.query(
                        SUMMARY + " WHERE e.edition_year = :year" + SUMMARY_GROUP,
                        Map.of("year", year),
                        (rs, row) -> summary(rs));
        if (summaries.isEmpty()) return Optional.empty();
        List<StoredNominee> nominees =
                jdbc.query(
                        """
                        SELECT n.position, n.title, n.winner, n.image_role, n.image_position,
                               gs.game_id::text AS game_id, gs.canonical_title, gs.slug
                        FROM catalogue.game_of_the_year_nominee n
                        LEFT JOIN catalogue.catalogue_publication publication
                          ON publication.is_current
                        LEFT JOIN catalogue.game_snapshot gs
                          ON gs.publication_id = publication.publication_id
                         AND gs.game_id = n.game_id
                        WHERE n.edition_year = :year
                        ORDER BY n.position
                        """,
                        Map.of("year", year),
                        (rs, row) ->
                                new StoredNominee(
                                        rs.getInt("position"),
                                        rs.getString("title"),
                                        rs.getBoolean("winner"),
                                        ImageRole.of(rs.getString("image_role")),
                                        rs.getInt("image_position"),
                                        rs.getString("game_id") == null
                                                ? Optional.empty()
                                                : Optional.of(
                                                        new CataloguedGame(
                                                                rs.getString("game_id"),
                                                                rs.getString("canonical_title"),
                                                                rs.getString("slug")))));
        return Optional.of(new Detail(summaries.getFirst(), nominees));
    }

    @Override
    public void save(List<NewEdition> editions, Instant loadedAt) {
        transaction.executeWithoutResult(
                status -> editions.forEach(edition -> replace(edition, loadedAt)));
    }

    private void replace(NewEdition edition, Instant loadedAt) {
        jdbc.update(
                """
                INSERT INTO catalogue.game_of_the_year_edition (edition_year, source_url, loaded_at)
                VALUES (:year, :source, :loadedAt)
                ON CONFLICT (edition_year)
                DO UPDATE SET source_url = excluded.source_url, loaded_at = excluded.loaded_at
                """,
                new MapSqlParameterSource()
                        .addValue("year", edition.year())
                        .addValue("source", edition.sourceUrl())
                        .addValue("loadedAt", loadedAt.atOffset(ZoneOffset.UTC)));
        jdbc.update(
                "DELETE FROM catalogue.game_of_the_year_nominee WHERE edition_year = :year",
                Map.of("year", edition.year()));
        MapSqlParameterSource[] rows = new MapSqlParameterSource[edition.nominees().size()];
        for (int index = 0; index < rows.length; index++) {
            NewNominee nominee = edition.nominees().get(index);
            rows[index] =
                    new MapSqlParameterSource()
                            .addValue("year", edition.year())
                            .addValue("position", index + 1)
                            .addValue("title", nominee.title())
                            .addValue("game", nominee.gameId().orElse(null))
                            .addValue("winner", nominee.winner())
                            .addValue("role", ImageRole.name(nominee.image()))
                            .addValue("imagePosition", nominee.imagePosition());
        }
        if (rows.length > 0) {
            jdbc.batchUpdate(
                    """
                    INSERT INTO catalogue.game_of_the_year_nominee (
                        edition_year, position, title, game_id, winner, image_role, image_position)
                    VALUES (:year, :position, :title, CAST(:game AS uuid), :winner, :role,
                        :imagePosition)
                    """,
                    rows);
        }
    }

    @Override
    public boolean delete(int year) {
        return jdbc.update(
                        "DELETE FROM catalogue.game_of_the_year_edition WHERE edition_year = :year",
                        Map.of("year", year))
                == 1;
    }

    private static Summary summary(ResultSet rs) throws SQLException {
        Optional<String> winner = Optional.ofNullable(rs.getString("winner_title"));
        int nominees = rs.getInt("nominees");
        return new Summary(
                rs.getInt("edition_year"),
                GameOfTheYearStatus.of(nominees, winner.isPresent()),
                rs.getString("source_url"),
                winner,
                nominees,
                rs.getInt("unmatched"),
                rs.getObject("loaded_at", OffsetDateTime.class).toInstant());
    }
}
