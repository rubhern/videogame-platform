package com.videogameplatform.catalogue.adapter.provider.igdb;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.regex.Pattern;

/** Bounded IGDB queries. Game IDs provide page-key order within a fixed release-date window. */
final class IgdbQueries {

    static final String GAMES_ENDPOINT = "games";
    static final String RELEASE_DATES_ENDPOINT = "release_dates";
    static final String LOGOS_ENDPOINT = "logos";
    static final String COMPANIES_ENDPOINT = "companies";
    static final String POPULARITY_PRIMITIVES_ENDPOINT = "popularity_primitives";

    /** IGDB popularity type 1: Visits to the game's provider page. */
    static final long POPULARITY_VISITS = 1;

    /** IGDB popularity type 2: Want to Play additions. */
    static final long POPULARITY_WANT_TO_PLAY = 2;

    private static final Pattern PROVIDER_ID = Pattern.compile("[0-9]{1,19}");

    /** Only the image metadata the featured-media policy reads; never the binary. */
    private static final String IMAGE_FIELDS = "image_id,width,height,alpha_channel,animated";

    /** Genre and game-mode identity plus the descriptive fields that seed a product entity. */
    private static final String TERM_FIELDS = "id,name,slug";

    /**
     * Everything one Game request reads. Of the provider's scores only the player pair
     * ({@code rating}, {@code rating_count}) is requested; critic and combined scores are not
     * adopted, so they are never read.
     */
    private static final String WORK_FIELDS =
            "fields id,name,url,created_at,updated_at,hypes,first_release_date,version_parent,rating,rating_count,game_type.type,game_status.status,"
                    + "cover.image_id,"
                    + nested("artworks", IMAGE_FIELDS + ",image_type.name")
                    + ","
                    + nested("screenshots", IMAGE_FIELDS)
                    + ",summary,"
                    + nested(
                            "involved_companies",
                            "developer,publisher,company.id,company.name,company.country")
                    + ","
                    + nested("genres", TERM_FIELDS)
                    + ","
                    + nested("game_modes", TERM_FIELDS)
                    + ";";

    private static final String RELEASE_DATE_FIELDS =
            "fields game,id,date,y,m,d,date_format.format,"
                    + "release_region.id,release_region.region,status.name,"
                    + "platform.id,platform.slug,platform.name;";

    private IgdbQueries() {}

    static String releaseGames(LocalDate fromDate, LocalDate toDate, long afterGameId, int limit) {
        long from = fromDate.atStartOfDay(ZoneOffset.UTC).toEpochSecond();
        long to = toDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toEpochSecond();
        return "fields id,game; where date >= "
                + from
                + " & date < "
                + to
                + " & game > "
                + afterGameId
                + "; sort game asc; limit "
                + limit
                + ";";
    }

    static String worksById(List<String> providerIds) {
        return WORK_FIELDS
                + " where id = ("
                + identifierList(providerIds)
                + ");"
                + " sort id asc; limit "
                + providerIds.size()
                + ";";
    }

    static String releaseDatesForGames(List<String> providerIds, int limit) {
        return RELEASE_DATE_FIELDS
                + " where game = ("
                + identifierList(providerIds)
                + ");"
                + " sort id asc; limit "
                + limit
                + ";";
    }

    /** The release dates of the given games after {@code afterReleaseDateId}, in identity order. */
    static String releaseDatesForGames(
            List<String> providerIds, long afterReleaseDateId, int limit) {
        return RELEASE_DATE_FIELDS
                + " where game = ("
                + identifierList(providerIds)
                + ") & id > "
                + afterReleaseDateId
                + "; sort id asc; limit "
                + limit
                + ";";
    }

    /**
     * The logos of the given games after {@code afterLogoId}, in logo order. Logos are not a field of
     * a game, so they are read by game; a full page means more may follow.
     */
    static String logosForGames(List<String> providerIds, long afterLogoId, int limit) {
        return "fields game,"
                + IMAGE_FIELDS
                + ";"
                + " where game = ("
                + identifierList(providerIds)
                + ") & id > "
                + afterLogoId
                + ";"
                + " sort id asc; limit "
                + limit
                + ";";
    }

    /**
     * The game type and the related version or parent game, each with its Hypes, of the given
     * games; one row per game.
     */
    static String attentionGames(List<String> providerIds) {
        return "fields id,game_type.type,version_parent.hypes,parent_game.hypes;"
                + " where id = ("
                + identifierList(providerIds)
                + ");"
                + " sort id asc; limit "
                + providerIds.size()
                + ";";
    }

    /** The Want to Play and Visits primitives of the given games, in primitive order. */
    static String attentionPrimitives(List<String> providerIds, int limit) {
        return "fields game_id,popularity_type,value,calculated_at;"
                + " where game_id = ("
                + identifierList(providerIds)
                + ") & popularity_type = ("
                + POPULARITY_VISITS
                + ","
                + POPULARITY_WANT_TO_PLAY
                + ");"
                + " sort id asc; limit "
                + limit
                + ";";
    }

    /** The country of the given companies; one row per company. */
    static String companyCountries(List<String> providerIds) {
        return "fields id,country;"
                + " where id = ("
                + identifierList(providerIds)
                + ");"
                + " sort id asc; limit "
                + providerIds.size()
                + ";";
    }

    private static String nested(String field, String fields) {
        return String.join(
                ",", java.util.Arrays.stream(fields.split(",")).map(f -> field + "." + f).toList());
    }

    private static String identifierList(List<String> providerIds) {
        if (providerIds.isEmpty()) {
            throw new IllegalArgumentException("An IGDB identifier list cannot be empty");
        }
        return String.join(",", providerIds.stream().map(IgdbQueries::numeric).toList());
    }

    /** A provider identifier is always numeric; anything else never reaches a query. */
    private static String numeric(String providerId) {
        if (providerId == null || !PROVIDER_ID.matcher(providerId).matches()) {
            throw new IllegalArgumentException("Unsupported IGDB identifier");
        }
        return providerId;
    }
}
