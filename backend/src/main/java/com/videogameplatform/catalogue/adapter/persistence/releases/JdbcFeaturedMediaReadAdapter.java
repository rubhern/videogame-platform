package com.videogameplatform.catalogue.adapter.persistence.releases;

import com.videogameplatform.catalogue.adapter.persistence.CatalogueReadTransaction;
import com.videogameplatform.catalogue.application.CatalogueDataInvalidException;
import com.videogameplatform.catalogue.application.releases.port.FeaturedMediaReadPort;
import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort.MediaReference;
import com.videogameplatform.catalogue.domain.FeaturedMediaPolicy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

/**
 * PostgreSQL read adapter for a page's featured media: at most three rows per requested game, each
 * found through the primary key {@code (game_id, media_role)}.
 */
public final class JdbcFeaturedMediaReadAdapter implements FeaturedMediaReadPort {

    private static final String SQL =
            """
            SELECT media.game_id::text AS game_id, media.media_role, media.media_kind,
                   media.image_reference, media.width, media.height, media.transparent,
                   media.source_name, media.source_url
            FROM catalogue.game_featured_media media
            WHERE media.game_id IN (:gameIds)
            """;

    private final NamedParameterJdbcOperations jdbcOperations;
    private final TransactionOperations readTransaction;

    public JdbcFeaturedMediaReadAdapter(
            NamedParameterJdbcOperations jdbcOperations, TransactionOperations readTransaction) {
        this.jdbcOperations = jdbcOperations;
        this.readTransaction = readTransaction;
    }

    @Override
    public Map<String, Media> findFeaturedMedia(List<String> gameIds) {
        if (gameIds.size() > MAX_GAMES) {
            throw new IllegalArgumentException("Featured media read exceeds its bound");
        }
        if (gameIds.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> parameters =
                Map.of("gameIds", gameIds.stream().map(UUID::fromString).toList());
        return CatalogueReadTransaction.execute(
                readTransaction,
                status ->
                        jdbcOperations.query(
                                SQL, parameters, JdbcFeaturedMediaReadAdapter::mapMedia));
    }

    private static Map<String, Media> mapMedia(ResultSet resultSet) throws SQLException {
        Map<String, Map<String, MediaReference>> byGame = new HashMap<>();
        try {
            while (resultSet.next()) {
                byGame.computeIfAbsent(resultSet.getString("game_id"), _ -> new HashMap<>())
                        .put(resultSet.getString("media_role"), reference(resultSet));
            }
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new CatalogueDataInvalidException(exception);
        }
        Map<String, Media> media = new HashMap<>();
        byGame.forEach(
                (gameId, roles) ->
                        media.put(
                                gameId,
                                new Media(
                                        Optional.ofNullable(roles.get("image")),
                                        Optional.ofNullable(roles.get("card_image")),
                                        Optional.ofNullable(roles.get("logo")))));
        return media;
    }

    private static MediaReference reference(ResultSet resultSet) throws SQLException {
        return new MediaReference(
                FeaturedMediaPolicy.ImageKind.valueOf(
                        resultSet.getString("media_kind").toUpperCase(Locale.ROOT)),
                resultSet.getString("source_name"),
                resultSet.getString("image_reference"),
                resultSet.getInt("width"),
                resultSet.getInt("height"),
                resultSet.getBoolean("transparent"),
                resultSet.getString("source_url"));
    }
}
