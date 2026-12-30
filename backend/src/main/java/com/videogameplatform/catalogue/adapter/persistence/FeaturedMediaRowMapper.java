package com.videogameplatform.catalogue.adapter.persistence;

import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort.MediaReference;
import com.videogameplatform.catalogue.domain.FeaturedMediaPolicy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Optional;

public final class FeaturedMediaRowMapper {
    private FeaturedMediaRowMapper() {}

    /** A stored selection of one role, or empty when the Game has none. */
    public static Optional<MediaReference> media(ResultSet resultSet, String role)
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
}
