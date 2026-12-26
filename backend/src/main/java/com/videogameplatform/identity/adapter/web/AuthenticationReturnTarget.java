package com.videogameplatform.identity.adapter.web;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Bounded allowlist of product destinations; authentication and server routes are excluded. */
public final class AuthenticationReturnTarget {
    private static final int MAX_LENGTH = 2048;
    private static final Pattern GAME_PATH =
            Pattern.compile("/games/[a-z0-9-]{1,100}(?:/[a-z0-9-]{1,200})?");
    // Home selection and the former release links the SPA still redirects.
    private static final Set<String> LANDING_QUERY =
            Set.of(
                    "inicio",
                    "fecha",
                    "plataforma",
                    "granularity",
                    "week",
                    "month",
                    "view",
                    "weeks",
                    "platformIds",
                    "regionIds",
                    "page",
                    "pageSize");
    private static final Set<String> RELEASES_QUERY =
            Set.of(
                    "from",
                    "to",
                    "sort",
                    "includeApproximateDates",
                    "platformIds",
                    "regionIds",
                    "page",
                    "pageSize",
                    "wishedOnly");
    private static final Set<String> CALENDAR_QUERY =
            Set.of("month", "day", "platformIds", "regionIds", "page", "wishedOnly");
    // The views of Videojuegos españoles (#614), each with the filters its address carries.
    private static final Map<String, Set<String>> SPANISH_GAMES_QUERIES =
            Map.of(
                    "/videojuegos-espanoles",
                    Set.of("granularity", "month", "plataforma", "genreId"),
                    "/videojuegos-espanoles/proximos",
                    Set.of("plataforma", "genreId"),
                    "/videojuegos-espanoles/lanzamientos",
                    Set.of(
                            "month",
                            "year",
                            "sort",
                            "includeApproximateDates",
                            "platformIds",
                            "regionIds",
                            "genreId",
                            "page",
                            "pageSize",
                            "wishedOnly"),
                    "/videojuegos-espanoles/catalogo",
                    Set.of(
                            "q",
                            "releaseState",
                            "sort",
                            "fromYear",
                            "toYear",
                            "genreIds",
                            "plataforma",
                            "page"),
                    "/videojuegos-espanoles/topometro",
                    Set.of("source", "plataforma", "year", "genreId"));
    private static final Set<String> SEARCH_QUERY = Set.of("q", "page", "pageSize");
    private static final Set<String> GAME_QUERY = Set.of("platformId", "regionId");
    private static final Set<String> ADMINISTRATION_QUERY = Set.of("tab", "year", "month");

    private AuthenticationReturnTarget() {}

    public static String safePath(String candidate) {
        if (candidate == null || candidate.length() > MAX_LENGTH || !candidate.startsWith("/")) {
            return "/";
        }
        try {
            URI uri = URI.create(candidate);
            String path = uri.getRawPath();
            if (uri.isAbsolute() || uri.getRawAuthority() != null || uri.getRawFragment() != null) {
                return "/";
            }
            Set<String> allowed;
            if ("/".equals(path)) {
                allowed = LANDING_QUERY;
            } else if ("/lanzamientos/destacados".equals(path)) {
                allowed = Set.of("granularity", "week", "month", "plataforma");
            } else if ("/lanzamientos".equals(path)) {
                allowed = RELEASES_QUERY;
            } else if ("/lanzamientos/calendario".equals(path)) {
                allowed = CALENDAR_QUERY;
            } else if ("/topometro/mejores-del-ano".equals(path)) {
                allowed = Set.of("source", "plataforma");
            } else if ("/topometro".equals(path)
                    || (path != null && path.matches("/plataformas/[a-z0-9-]{1,100}/topometro"))) {
                allowed = Set.of("source");
            } else if (path != null && SPANISH_GAMES_QUERIES.containsKey(path)) {
                allowed = SPANISH_GAMES_QUERIES.get(path);
            } else if ("/mis-deseados".equals(path)) {
                allowed = Set.of("page");
            } else if ("/mis-juegos".equals(path)) {
                allowed = Set.of("estado", "page");
            } else if ("/search".equals(path)) {
                allowed = SEARCH_QUERY;
            } else if ("/mis-puntuaciones".equals(path)
                    || "/lanzamientos/destacados/mas-esperados".equals(path)
                    || (path != null && path.matches("/goty(?:/20[0-9]{2})?"))
                    || "/mi-perfil".equals(path)
                    || "/mis-plataformas".equals(path)
                    || "/mis-puntuaciones/estadisticas".equals(path)) {
                allowed = Set.of();
            } else if ("/administracion/catalogo".equals(path)) {
                allowed = ADMINISTRATION_QUERY;
            } else if (path != null && GAME_PATH.matcher(path).matches()) {
                allowed = GAME_QUERY;
            } else {
                return "/";
            }
            if (uri.getRawQuery() != null) {
                for (String part : uri.getRawQuery().split("&", -1)) {
                    String[] pair = part.split("=", 2);
                    String key = URLDecoder.decode(pair[0], StandardCharsets.UTF_8);
                    String value =
                            URLDecoder.decode(
                                    pair.length == 2 ? pair[1] : "", StandardCharsets.UTF_8);
                    if (!allowed.contains(key)
                            || value.codePoints().anyMatch(Character::isISOControl)
                            || value.contains("\\")
                            || value.contains("%")) {
                        return "/";
                    }
                }
            }
            String target = uri.toASCIIString();
            return target.length() <= MAX_LENGTH ? target : "/";
        } catch (IllegalArgumentException invalidUri) {
            return "/";
        }
    }
}
