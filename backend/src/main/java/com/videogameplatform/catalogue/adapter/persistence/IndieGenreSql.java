package com.videogameplatform.catalogue.adapter.persistence;

/** Probe the (game_id, genre_id) key for each candidate, without expanding the whole genre. */
public final class IndieGenreSql {
    private IndieGenreSql() {}

    /** Only SQL aliases from the calling statement are interpolated. */
    public static String forGame(String alias) {
        return """
                 AND EXISTS (
                     SELECT 1 FROM catalogue.game_genre link
                     WHERE link.game_id = %s.game_id
                       AND link.genre_id = (SELECT genre_id FROM catalogue.genre WHERE code = 'indie')
                     OFFSET 0
                 )
                """
                .formatted(alias);
    }
}
