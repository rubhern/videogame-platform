package com.videogameplatform.catalogue.application.administration;

import com.videogameplatform.catalogue.application.awards.GameOfTheYearStatus;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The catalogue operator's Game of the Year editions (UC-029): the prompt that obtains and
 * documents an editions file, the preview of a file against the catalogue, and the loaded editions
 * the public section shows. One file holds several years; loading a year replaces its edition.
 * Nothing here reads the provider or the award's website.
 */
public interface GameOfTheYearEditions {

    /** The only file schema version this application reads. */
    int SCHEMA_VERSION = 1;

    /** The most editions one file may hold. */
    int MAX_EDITIONS = 20;

    /** The most nominees one edition may hold. */
    int MAX_NOMINEES = 10;

    /** The most editions one overview returns, newest first. */
    int OVERVIEW_LIMIT = 30;

    int MIN_YEAR = 2003;

    int MAX_YEAR = 2099;

    /** The image position of a nominee whose file names none: the centre. */
    int CENTRED = 50;

    /** The award's own site: the only official source an edition may name. */
    String AWARD_HOST = "thegameawards.com";

    Prompt prompt();

    /** The loaded editions, newest first, bounded by {@link #OVERVIEW_LIMIT}. */
    List<Summary> editions();

    /** How the file would load: each nominee's catalogue match and warnings. Nothing is stored. */
    Preview preview(EditionsFile file);

    /**
     * Loads every edition of the file in one transaction. {@code assignments} override the
     * automatic match of the nominees they name: a Game identity assigns it, an empty one stores
     * the nominee without a Game. A nominee without a Game stays an official nominee.
     *
     * @throws GameOfTheYearFileInvalidException when an assignment names an unknown nominee or Game
     */
    List<Summary> load(EditionsFile file, List<Assignment> assignments);

    Optional<Detail> edition(int year);

    /** Whether an edition was deleted. */
    boolean delete(int year);

    /** The prompt template; {@code {{YEARS}}} stands for the years it asks for. */
    record Prompt(String version, String template) {}

    /** The stored landscape image an edition prefers for a nominee; the other one stands in. */
    enum PreferredImage {
        HERO,
        CARD
    }

    /** A validated file. Its editions keep the file's order, which the pointers name. */
    record EditionsFile(List<FileEdition> editions) {
        private static final Pattern SLUG_CHARACTERS = Pattern.compile("[a-z0-9-]+");

        public EditionsFile {
            editions = List.copyOf(editions);
            if (editions.isEmpty() || editions.size() > MAX_EDITIONS) {
                throw invalid(
                        "/editions", "A file holds between 1 and " + MAX_EDITIONS + " editions.");
            }
            Set<Integer> years = new HashSet<>();
            for (int index = 0; index < editions.size(); index++) {
                FileEdition edition = editions.get(index);
                String pointer = "/editions/" + index;
                if (edition.year() < MIN_YEAR || edition.year() > MAX_YEAR) {
                    throw invalid(
                            pointer + "/year",
                            "Use a year from " + MIN_YEAR + " to " + MAX_YEAR + ".");
                }
                if (!years.add(edition.year())) {
                    throw invalid(pointer + "/year", "Each year appears once.");
                }
                if (!officialPage(edition.source())) {
                    throw invalid(
                            pointer + "/source", "The source is an https page of " + AWARD_HOST);
                }
                requireNominees(edition.games(), pointer + "/games");
            }
        }

        private static void requireNominees(List<FileNominee> games, String pointer) {
            if (games.size() > MAX_NOMINEES) {
                throw invalid(pointer, "An edition holds at most " + MAX_NOMINEES + " games.");
            }
            boolean winner = false;
            for (int index = 0; index < games.size(); index++) {
                FileNominee game = games.get(index);
                String member = pointer + "/" + index;
                if (game.title() == null || game.title().isBlank() || game.title().length() > 200) {
                    throw invalid(member + "/title", "Every game needs a title.");
                }
                if (game.igdbSlug().filter(slug -> !isSlug(slug)).isPresent()) {
                    throw invalid(member + "/igdbSlug", "Copy the slug from the IGDB page.");
                }
                if (game.imagePosition() < 0 || game.imagePosition() > 100) {
                    throw invalid(member + "/imagePosition", "Use an integer from 0 to 100.");
                }
                if (game.winner() && winner) {
                    throw invalid(member + "/winner", "An edition has one winner.");
                }
                winner |= game.winner();
            }
        }

        /** Lowercase letters, digits and inner hyphens; IGDB also uses a {@code --N} suffix. */
        private static boolean isSlug(String value) {
            return value.length() <= 200
                    && SLUG_CHARACTERS.matcher(value).matches()
                    && !value.startsWith("-")
                    && !value.endsWith("-");
        }
    }

    record FileEdition(int year, String source, List<FileNominee> games) {
        public FileEdition {
            games = List.copyOf(games);
        }

        public GameOfTheYearStatus status() {
            return GameOfTheYearStatus.of(
                    games.size(), games.stream().anyMatch(FileNominee::winner));
        }
    }

    record FileNominee(
            String title,
            Optional<String> igdbSlug,
            boolean winner,
            PreferredImage image,
            int imagePosition) {}

    /** The operator's choice for the nominee at a one-based position: a Game, or none. */
    record Assignment(int year, int position, Optional<String> gameId) {}

    /** The file's editions, newest first. */
    record Preview(List<PreviewEdition> editions) {
        public Preview {
            editions = List.copyOf(editions);
        }
    }

    record PreviewEdition(FileEdition edition, boolean replaces, List<PreviewNominee> nominees) {
        public PreviewEdition {
            nominees = List.copyOf(nominees);
        }
    }

    record PreviewNominee(
            int position, FileNominee nominee, Optional<GameMatch> match, List<Warning> warnings) {
        public PreviewNominee {
            warnings = List.copyOf(warnings);
        }
    }

    record GameMatch(CataloguedGame game, MatchKind matchedBy) {}

    record CataloguedGame(String gameId, String title, String slug) {}

    enum MatchKind {
        IGDB_SLUG,
        TITLE
    }

    enum Warning {
        /** No catalogued Game carries the slug or exactly the title. */
        UNMATCHED,
        /** Several catalogued Games carry exactly the title; the operator chooses. */
        AMBIGUOUS_TITLE,
        /** An earlier nominee of the edition already names the same Game. */
        DUPLICATE_GAME
    }

    record Summary(
            int year,
            GameOfTheYearStatus status,
            String sourceUrl,
            Optional<String> winnerTitle,
            int nomineeCount,
            int unmatchedCount,
            Instant loadedAt) {}

    record Detail(Summary edition, List<StoredNominee> nominees) {
        public Detail {
            nominees = List.copyOf(nominees);
        }
    }

    record StoredNominee(
            int position,
            String title,
            boolean winner,
            PreferredImage image,
            int imagePosition,
            Optional<CataloguedGame> game) {}

    private static boolean officialPage(String source) {
        if (source == null || source.length() > 500) {
            return false;
        }
        try {
            URI page = new URI(source);
            String host = page.getHost() == null ? "" : page.getHost().toLowerCase(Locale.ROOT);
            return "https".equals(page.getScheme())
                    && page.getRawUserInfo() == null
                    && (host.equals(AWARD_HOST) || host.endsWith("." + AWARD_HOST));
        } catch (URISyntaxException malformed) {
            return false;
        }
    }

    private static GameOfTheYearFileInvalidException invalid(String pointer, String reason) {
        return new GameOfTheYearFileInvalidException(pointer, reason);
    }
}
