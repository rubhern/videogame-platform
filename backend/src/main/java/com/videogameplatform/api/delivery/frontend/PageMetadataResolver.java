package com.videogameplatform.api.delivery.frontend;

import com.videogameplatform.catalogue.application.CatalogueDataInvalidException;
import com.videogameplatform.catalogue.application.CatalogueReadException;
import com.videogameplatform.catalogue.application.awards.GameOfTheYearEditionNotFoundException;
import com.videogameplatform.catalogue.application.awards.GetGameOfTheYearUseCase;
import com.videogameplatform.catalogue.application.cover.CatalogueCover;
import com.videogameplatform.catalogue.application.sharing.GetSharePreviewUseCase;
import com.videogameplatform.identity.application.PlayerProfiles;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The single owner of per-route page metadata (ADR-0049): which routes describe themselves, with
 * what text, and their canonical paths, and which are indexable (#537). Every private route gets
 * {@link PageMetadata#unlisted()}: private account data stays out of the rendered head.
 */
final class PageMetadataResolver {
    private static final Logger LOGGER = LoggerFactory.getLogger(PageMetadataResolver.class);

    private final GetSharePreviewUseCase previews;

    private final PlayerProfiles profiles;

    private final FirstPaintImages firstPaint;

    private final GetGameOfTheYearUseCase gameOfTheYear;

    PageMetadataResolver(
            GetSharePreviewUseCase previews,
            PlayerProfiles profiles,
            FirstPaintImages firstPaint,
            GetGameOfTheYearUseCase gameOfTheYear) {
        this.gameOfTheYear = Objects.requireNonNull(gameOfTheYear, "gameOfTheYear");
        this.previews = Objects.requireNonNull(previews, "previews");
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.firstPaint = Objects.requireNonNull(firstPaint, "firstPaint");
    }

    PageMetadata playerProfile(String alias) {
        return profiles.published(alias)
                .map(
                        profile ->
                                new PageMetadata(
                                        "@" + profile.alias() + " · Gameómetro",
                                        "Perfil de jugador en Gameómetro.",
                                        "/u/" + profile.alias(),
                                        PageMetadata.DEFAULT_IMAGE,
                                        false,
                                        false))
                .orElseGet(PageMetadata::notFound);
    }

    /** The fixed public pages; their canonical path is the route itself. */
    enum PublicPage {
        HOME(
                "/",
                "Gameómetro – Lanzamientos y ranking de videojuegos",
                "Lanzamientos de videojuegos por plataforma y puntuaciones de la comunidad, en un"
                        + " solo sitio."),
        TOPOMETRO(
                "/topometro",
                "TOPómetro · Gameómetro",
                "Los juegos mejor puntuados por la comunidad de Gameómetro y por los jugadores de"
                        + " IGDB."),
        ANNUAL_RANKING(
                "/topometro/mejores-del-ano",
                "Mejores juegos del año · Gameómetro",
                "Los diez juegos del año mejor puntuados por la comunidad de Gameómetro o por los"
                        + " jugadores de IGDB."),
        GAME_OF_THE_YEAR(
                "/goty",
                "GOTY: el Juego del Año · Gameómetro",
                "El ganador y los nominados al Juego del Año de The Game Awards, edición a"
                        + " edición, con sus puntuaciones."),
        RELEASES(
                "/lanzamientos",
                "Lanzamientos · Gameómetro",
                "Explora los lanzamientos de videojuegos por fecha y plataforma."),
        FEATURED(
                "/lanzamientos/destacados",
                "Destacados · Gameómetro",
                "Descubre los lanzamientos que más interés despiertan esta semana, este mes y este año."),
        UPCOMING(
                "/lanzamientos/proximos",
                "Próximos destacados · Gameómetro",
                "Descubre los próximos juegos más esperados por plataforma y género."),
        CATALOGUE(
                "/lanzamientos/catalogo",
                "Explorar catálogo · Gameómetro",
                "Explora el catálogo de videojuegos de todas las plataformas."),
        NEXT_YEAR_HIGHLIGHTS(
                "/lanzamientos/destacados/mas-esperados",
                "Los juegos más esperados · Gameómetro",
                "Descubre los próximos videojuegos más esperados, sus fechas y plataformas."),
        CALENDAR(
                "/lanzamientos/calendario",
                "Calendario de lanzamientos · Gameómetro",
                "Los lanzamientos de videojuegos del mes, día a día."),
        PLATFORMS(
                "/plataformas",
                "Plataformas · Gameómetro",
                "El catálogo y los próximos destacados de cada plataforma."),
        SPANISH_GAMES(
                "/videojuegos-espanoles",
                "Videojuegos españoles del año · Gameómetro",
                "Los videojuegos españoles más destacados del año y de cada mes, con sus fechas,"
                        + " plataformas y puntuaciones."),
        SPANISH_UPCOMING(
                "/videojuegos-espanoles/proximos",
                "Próximos videojuegos españoles · Gameómetro",
                "Los videojuegos españoles más esperados de los próximos meses, con su fecha, sus"
                        + " plataformas y sus géneros."),
        SPANISH_RELEASES(
                "/videojuegos-espanoles/lanzamientos",
                "Lanzamientos de videojuegos españoles · Gameómetro",
                "Los videojuegos españoles que salen este mes y los de cualquier otro mes o año,"
                        + " por plataforma y género."),
        SPANISH_CATALOGUE(
                "/videojuegos-espanoles/catalogo",
                "Catálogo de videojuegos españoles · Gameómetro",
                "Todos los videojuegos españoles de Gameómetro, desde los clásicos hasta los que"
                        + " están por llegar. Búscalos por título, plataforma y género."),
        SPANISH_TOPOMETRO(
                "/videojuegos-espanoles/topometro",
                "Mejores videojuegos españoles · Gameómetro",
                "Los videojuegos españoles mejor puntuados por la comunidad de Gameómetro y por"
                        + " los jugadores de IGDB."),
        ABOUT(
                "/sobre-gameometro",
                "Sobre Gameómetro · Gameómetro",
                "Quién hace Gameómetro y por qué: un sitio en español para seguir lanzamientos y"
                        + " puntuar videojuegos."),
        CONTACT(
                "/contacto",
                "Contacto y sugerencias · Gameómetro",
                "Escribe a Gameómetro para enviar una sugerencia, avisar de un error o comentar"
                        + " lo que quieras."),
        PRIVACY(
                "/privacidad",
                "Política de privacidad · Gameómetro",
                "Qué datos personales trata Gameómetro, para qué, durante cuánto tiempo y cómo"
                        + " ejercer tus derechos."),
        TERMS(
                "/condiciones",
                "Condiciones de uso · Gameómetro",
                "Las condiciones para usar Gameómetro y tu cuenta, un proyecto personal y"
                        + " gratuito."),
        LEGAL_NOTICE(
                "/aviso-legal",
                "Aviso legal · Gameómetro",
                "Titular y datos legales de Gameómetro, un proyecto personal, gratuito y sin"
                        + " actividad económica."),
        COOKIES(
                "/cookies",
                "Cookies y almacenamiento del navegador · Gameómetro",
                "Qué cookies y almacenamiento del navegador usa Gameómetro y cómo aceptar o"
                        + " rechazar la analítica.");

        private final String path;
        private final String title;
        private final String description;

        PublicPage(String path, String title, String description) {
            this.path = path;
            this.title = title;
            this.description = description;
        }

        boolean indexable() {
            return switch (this) {
                case PRIVACY, TERMS, LEGAL_NOTICE, COOKIES -> false;
                default -> true;
            };
        }

        PageMetadata metadata() {
            return new PageMetadata(
                    title, description, path, PageMetadata.DEFAULT_IMAGE, false, indexable());
        }

        /** The route's path, which is also its canonical path. */
        String path() {
            return path;
        }

        static Optional<PublicPage> ofPath(String path) {
            for (PublicPage page : values()) {
                if (page.path.equals(path)) return Optional.of(page);
            }
            return Optional.empty();
        }
    }

    /**
     * A platform's own pages under {@code /plataformas/{key}/}. {@link #TOPOMETRO} is a legacy
     * link to the TOPómetro filtered by that platform (#625), never a page of its own.
     */
    enum PlatformPage {
        CATALOGUE("catalogo"),
        TOPOMETRO("topometro"),
        UPCOMING("proximos");

        private final String segment;

        PlatformPage(String segment) {
            this.segment = segment;
        }

        /** The page's canonical path for a platform's canonical key. */
        String path(String key) {
            return this == TOPOMETRO
                    ? PublicPage.TOPOMETRO.path()
                    : "/plataformas/" + key + "/" + segment;
        }

        static Optional<PlatformPage> of(String segment) {
            for (PlatformPage page : values()) {
                if (page.segment.equals(segment)) return Optional.of(page);
            }
            return Optional.empty();
        }
    }

    PageMetadata publicPage(PublicPage page) {
        return page.metadata();
    }

    /**
     * A public page as its plain path serves it: the home, TOPómetro and Lanzamientos also preload
     * the images their first view paints largest (#656). A query string selects another view, whose
     * images the head cannot know without reading the request's own filters, so it gets none.
     */
    PageMetadata publicPage(PublicPage page, boolean plainPath) {
        PageMetadata metadata = page.metadata();
        if (!plainPath) return metadata;
        return switch (page) {
            case HOME -> metadata.withPreloads(firstPaint.home());
            case TOPOMETRO -> metadata.withPreloads(firstPaint.topometro());
            case RELEASES -> metadata.withPreloads(firstPaint.releases());
            default -> metadata;
        };
    }

    /**
     * The Game of the Year section, or one edition of it: named after its year and winner, with the
     * winner's image as its largest paint. The newest edition is canonically the section itself,
     * and a year without an available edition is not found. A failed read keeps the section's own
     * description.
     */
    PageMetadata gameOfTheYear(Optional<Integer> year) {
        PageMetadata section = PublicPage.GAME_OF_THE_YEAR.metadata();
        GetGameOfTheYearUseCase.Result result;
        try {
            result = gameOfTheYear.get(year);
        } catch (GameOfTheYearEditionNotFoundException absent) {
            return PageMetadata.notFound();
        } catch (CatalogueReadException | CatalogueDataInvalidException exception) {
            LOGGER.warn(
                    "Game of the Year page metadata unavailable; serving the section's own: {}",
                    exception.getClass().getSimpleName());
            return section;
        }
        if (result.edition().isEmpty()) return section;
        var edition = result.edition().orElseThrow();
        var winner =
                edition.nominees().stream()
                        .filter(GetGameOfTheYearUseCase.Nominee::winner)
                        .findFirst();
        PageMetadata page =
                PageMetadata.page(
                        "GOTY " + edition.year() + " · Gameómetro",
                        winner.map(
                                        nominee ->
                                                nominee.title()
                                                        + " ganó el Juego del Año "
                                                        + edition.year()
                                                        + " de The Game Awards. Descubre a los"
                                                        + " nominados y sus puntuaciones.")
                                .orElse(
                                        "Los nominados al Juego del Año "
                                                + edition.year()
                                                + " de The Game Awards y sus puntuaciones."),
                        edition.year() == result.years().getFirst()
                                ? section.canonicalPath()
                                : section.canonicalPath() + "/" + edition.year());
        return winner.flatMap(GetGameOfTheYearUseCase.Nominee::game)
                .map(game -> page.withPreloads(FirstPaintImages.hero(game.image()).toList()))
                .orElse(page);
    }

    /**
     * A platform page, named after the platform when the key resolves. A key that names no
     * platform on offer is not found (#537, #695): the browser shows that state, and a 200 would
     * advertise it as content. A featured platform's own ID is canonically its key. A failed read
     * keeps the page with its unnamed title.
     */
    PageMetadata platform(PlatformPage page, String key) {
        String path = page.path(key);
        Optional<String> name;
        try {
            String platformId = OfferedPlatforms.platformId(key);
            name = previews.platformName(platformId);
            var canonicalKey = name.flatMap(n -> OfferedPlatforms.canonicalKey(platformId, n));
            if (canonicalKey.isEmpty()) return PageMetadata.notFound();
            path = page.path(canonicalKey.get());
        } catch (CatalogueReadException | CatalogueDataInvalidException exception) {
            LOGGER.warn(
                    "Platform page metadata unavailable; serving its unnamed title: {}",
                    exception.getClass().getSimpleName());
            name = Optional.empty();
        }
        return switch (page) {
            case CATALOGUE ->
                    PageMetadata.page(
                            name.map(n -> "Juegos de " + n + " · Explorar catálogo · Gameómetro")
                                    .orElse("Explorar catálogo · Gameómetro"),
                            "Explora los juegos"
                                    + name.map(n -> " de " + n).orElse("")
                                    + " ya lanzados y los próximos, con sus fechas de lanzamiento"
                                    + " y puntuaciones.",
                            path);
            case TOPOMETRO ->
                    PageMetadata.page(
                            name.map(n -> "TOPómetro de " + n + " · Gameómetro")
                                    .orElse("TOPómetro · Gameómetro"),
                            "Los juegos"
                                    + name.map(n -> " de " + n).orElse("")
                                    + " mejor puntuados por la comunidad de Gameómetro y por los"
                                    + " jugadores de IGDB.",
                            path);
            case UPCOMING ->
                    PageMetadata.page(
                            name.map(
                                            n ->
                                                    "Juegos más esperados de "
                                                            + n
                                                            + " · Próximos destacados · Gameómetro")
                                    .orElse("Próximos destacados · Gameómetro"),
                            "Los próximos lanzamientos más esperados"
                                    + name.map(n -> " de " + n).orElse("")
                                    + ", mes a mes y con sus fechas.",
                            path);
        };
    }

    /**
     * A game page: its title, summary, cover and canonical {@code /games/{gameId}/{slug}} path. A
     * game the catalogue does not hold is not found. A failed read keeps the page available with
     * generic tags, since previews are an enhancement of the page, not its content.
     */
    PageMetadata game(String gameId) {
        Optional<GetSharePreviewUseCase.GamePreview> preview;
        try {
            preview = previews.game(gameId);
        } catch (CatalogueReadException | CatalogueDataInvalidException exception) {
            LOGGER.warn(
                    "Game page metadata unavailable; serving generic tags: {}",
                    exception.getClass().getSimpleName());
            return PageMetadata.generic();
        }
        if (preview.isEmpty()) return PageMetadata.notFound();
        var game = preview.get();
        String description =
                game.summary() == null || game.summary().isBlank()
                        ? "Lanzamientos por plataforma de "
                                + game.canonicalTitle()
                                + " y puntuaciones de la comunidad de Gameómetro."
                        : game.summary();
        return new PageMetadata(
                game.canonicalTitle() + " · Gameómetro",
                description,
                "/games/" + game.gameId() + "/" + game.slug(),
                image(game.cover(), game.canonicalTitle()),
                false,
                true,
                // The page's cover is its largest paint (#656), in the rendition the page shows.
                game.pageCover() instanceof CatalogueCover.Provider provider
                        ? List.of(PageMetadata.ImagePreload.of(provider.url().toString()))
                        : List.of());
    }

    /**
     * Only an approved provider cover is a share image. A product-owned cover is the SVG fallback,
     * which preview clients do not render, so it and a missing cover use the default image.
     */
    private static PageMetadata.Image image(CatalogueCover cover, String title) {
        return cover instanceof CatalogueCover.Provider provider
                ? new PageMetadata.Image(
                        provider.url().toString(),
                        alternative(provider.alternativeText(), title),
                        null,
                        null)
                : PageMetadata.DEFAULT_IMAGE;
    }

    private static String alternative(String alternativeText, String title) {
        return alternativeText == null || alternativeText.isBlank()
                ? "Portada de " + title
                : alternativeText;
    }
}
