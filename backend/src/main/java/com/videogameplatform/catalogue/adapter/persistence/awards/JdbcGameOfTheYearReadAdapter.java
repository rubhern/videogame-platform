package com.videogameplatform.catalogue.adapter.persistence.awards;

import com.videogameplatform.catalogue.adapter.persistence.CatalogueCoverReferenceRowMapper;
import com.videogameplatform.catalogue.adapter.persistence.CatalogueReadTransaction;
import com.videogameplatform.catalogue.application.awards.port.GameOfTheYearReadPort;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

/** Reads the public section by primary key: a few years, then one edition's nominees. */
public final class JdbcGameOfTheYearReadAdapter implements GameOfTheYearReadPort {

    private static final String NOMINEES =
            """
            SELECT n.title, n.winner, n.image_role, n.image_position,
                   gs.game_id::text AS game_id, gs.canonical_title, gs.slug, gs.cover_reference,
                   gs.cover_source, gs.cover_usage_mode, gs.cover_alternative_text,
                   gs.cover_source_url
            FROM catalogue.game_of_the_year_nominee n
            LEFT JOIN catalogue.catalogue_publication publication ON publication.is_current
            LEFT JOIN catalogue.game_snapshot gs
              ON gs.publication_id = publication.publication_id AND gs.game_id = n.game_id
            WHERE n.edition_year = :year
            ORDER BY n.winner DESC, n.position
            """;

    private final NamedParameterJdbcOperations jdbc;
    private final TransactionOperations transaction;

    public JdbcGameOfTheYearReadAdapter(
            NamedParameterJdbcOperations jdbc, TransactionOperations transaction) {
        this.jdbc = jdbc;
        this.transaction = transaction;
    }

    @Override
    public List<Integer> years(int limit) {
        return CatalogueReadTransaction.execute(
                transaction,
                status ->
                        jdbc.queryForList(
                                "SELECT edition_year FROM catalogue.game_of_the_year_edition"
                                        + " ORDER BY edition_year DESC LIMIT :limit",
                                Map.of("limit", limit),
                                Integer.class));
    }

    @Override
    public Optional<Edition> edition(int year) {
        Map<String, Integer> parameters = Map.of("year", year);
        return CatalogueReadTransaction.execute(
                transaction,
                status ->
                        jdbc
                                .queryForList(
                                        "SELECT source_url FROM catalogue.game_of_the_year_edition"
                                                + " WHERE edition_year = :year",
                                        parameters,
                                        String.class)
                                .stream()
                                .findFirst()
                                .map(source -> new Edition(year, source, nominees(parameters))));
    }

    private List<Nominee> nominees(Map<String, Integer> parameters) {
        return jdbc.query(
                NOMINEES,
                parameters,
                (rs, row) ->
                        new Nominee(
                                rs.getString("title"),
                                rs.getBoolean("winner"),
                                ImageRole.of(rs.getString("image_role")),
                                rs.getInt("image_position"),
                                rs.getString("game_id") == null
                                        ? Optional.empty()
                                        : Optional.of(
                                                new Game(
                                                        rs.getString("game_id"),
                                                        rs.getString("canonical_title"),
                                                        rs.getString("slug"),
                                                        CatalogueCoverReferenceRowMapper.map(
                                                                rs)))));
    }
}
