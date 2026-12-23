package com.videogameplatform.catalogue.application.awards.internal;

import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearFileInvalidException;
import com.videogameplatform.catalogue.application.attention.port.EditorialAttentionStore;
import com.videogameplatform.catalogue.application.attention.port.EditorialAttentionStore.GameCandidate;
import com.videogameplatform.catalogue.application.awards.port.GameOfTheYearStore;
import com.videogameplatform.catalogue.application.awards.port.GameOfTheYearStore.NewEdition;
import com.videogameplatform.catalogue.application.awards.port.GameOfTheYearStore.NewNominee;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Matches a file's nominees to catalogued Games and stores its editions (UC-029). A nominee is
 * matched by its IGDB slug, else by a title exactly one catalogued Game carries, through the same
 * keyed lookups as the editorial lists; the operator's assignments override both. A nominee
 * without a Game is stored with its title alone.
 */
public final class GameOfTheYearEditionService implements GameOfTheYearEditions {

    /** Title matches read per title: enough to tell one Game from several. */
    private static final int TITLE_MATCHES = 2;

    private final GameOfTheYearStore store;
    private final EditorialAttentionStore catalogue;
    private final Clock clock;

    public GameOfTheYearEditionService(
            GameOfTheYearStore store, EditorialAttentionStore catalogue, Clock clock) {
        this.store = store;
        this.catalogue = catalogue;
        this.clock = clock;
    }

    @Override
    public Prompt prompt() {
        return GameOfTheYearPrompt.prompt();
    }

    @Override
    public List<Summary> editions() {
        return store.editions(OVERVIEW_LIMIT);
    }

    @Override
    public Preview preview(EditionsFile file) {
        Matcher matcher = matcher(file);
        Set<Integer> stored = store.stored(years(file));
        return new Preview(
                file.editions().stream()
                        .sorted(Comparator.comparingInt(FileEdition::year).reversed())
                        .map(
                                edition ->
                                        new PreviewEdition(
                                                edition,
                                                stored.contains(edition.year()),
                                                nominees(edition, matcher)))
                        .toList());
    }

    private static List<PreviewNominee> nominees(FileEdition edition, Matcher matcher) {
        Set<String> named = new HashSet<>();
        List<PreviewNominee> nominees = new ArrayList<>();
        for (int index = 0; index < edition.games().size(); index++) {
            FileNominee nominee = edition.games().get(index);
            Match match = matcher.match(nominee);
            boolean duplicate = match.game().filter(game -> !named.add(game.gameId())).isPresent();
            nominees.add(
                    new PreviewNominee(
                            index + 1,
                            nominee,
                            duplicate
                                    ? Optional.empty()
                                    : match.game()
                                            .map(game -> new GameMatch(game, match.matchedBy())),
                            duplicate
                                    ? List.of(Warning.DUPLICATE_GAME)
                                    : match.warning().stream().toList()));
        }
        return nominees;
    }

    @Override
    public List<Summary> load(EditionsFile file, List<Assignment> assignments) {
        Map<Place, Optional<String>> chosen = chosen(file, assignments);
        Matcher matcher = matcher(file);
        List<NewEdition> editions =
                file.editions().stream()
                        .sorted(Comparator.comparingInt(FileEdition::year))
                        .map(
                                edition ->
                                        new NewEdition(
                                                edition.year(),
                                                edition.source(),
                                                assigned(edition, chosen, matcher)))
                        .toList();
        store.save(editions, clock.instant());
        Set<Integer> years = years(file);
        return years.stream()
                .sorted(Comparator.reverseOrder())
                .flatMap(year -> store.find(year).stream())
                .map(Detail::edition)
                .toList();
    }

    @Override
    public Optional<Detail> edition(int year) {
        return store.find(year);
    }

    @Override
    public boolean delete(int year) {
        return store.delete(year);
    }

    /** The operator's choices by nominee, each naming one place of the file and a known Game. */
    private Map<Place, Optional<String>> chosen(EditionsFile file, List<Assignment> assignments) {
        Map<Integer, Integer> sizes =
                file.editions().stream()
                        .collect(
                                Collectors.toMap(
                                        FileEdition::year, edition -> edition.games().size()));
        Set<String> assigned =
                assignments.stream()
                        .flatMap(assignment -> assignment.gameId().stream())
                        .collect(Collectors.toSet());
        Set<String> known = assigned.isEmpty() ? Set.of() : catalogue.findByIds(assigned).keySet();
        Map<Place, Optional<String>> chosen = new HashMap<>();
        Set<String> perEdition = new HashSet<>();
        for (int index = 0; index < assignments.size(); index++) {
            Assignment assignment = assignments.get(index);
            Place place = new Place(assignment.year(), assignment.position());
            if (assignment.position() < 1
                    || assignment.position() > sizes.getOrDefault(assignment.year(), 0)
                    || chosen.containsKey(place)) {
                throw invalid(index, "position", "An assignment names a nominee of the file once.");
            }
            if (assignment.gameId().filter(game -> !known.contains(game)).isPresent()) {
                throw invalid(index, "gameId", "The assigned Game is not in the catalogue.");
            }
            if (assignment
                    .gameId()
                    .filter(game -> !perEdition.add(assignment.year() + ":" + game))
                    .isPresent()) {
                throw invalid(index, "gameId", "An edition names each Game once.");
            }
            chosen.put(place, assignment.gameId());
        }
        return chosen;
    }

    /** The edition's nominees; a Game the operator assigned is never matched to another one. */
    private static List<NewNominee> assigned(
            FileEdition edition, Map<Place, Optional<String>> chosen, Matcher matcher) {
        Set<String> named = new HashSet<>();
        chosen.forEach(
                (place, game) -> {
                    if (place.year() == edition.year()) game.ifPresent(named::add);
                });
        List<NewNominee> nominees = new ArrayList<>();
        for (int index = 0; index < edition.games().size(); index++) {
            FileNominee nominee = edition.games().get(index);
            Place place = new Place(edition.year(), index + 1);
            Optional<String> game =
                    chosen.containsKey(place)
                            ? chosen.get(place)
                            : matcher.match(nominee)
                                    .game()
                                    .map(CataloguedGame::gameId)
                                    .filter(named::add);
            nominees.add(
                    new NewNominee(
                            nominee.title(),
                            game,
                            nominee.winner(),
                            nominee.image(),
                            nominee.imagePosition()));
        }
        return nominees;
    }

    private static Set<Integer> years(EditionsFile file) {
        return file.editions().stream().map(FileEdition::year).collect(Collectors.toSet());
    }

    /** Reads every catalogue candidate of the file with at most two keyed lookups. */
    private Matcher matcher(EditionsFile file) {
        List<FileNominee> nominees =
                file.editions().stream().flatMap(edition -> edition.games().stream()).toList();
        Set<String> slugs =
                nominees.stream()
                        .flatMap(nominee -> nominee.igdbSlug().stream())
                        .collect(Collectors.toSet());
        Map<String, GameCandidate> bySlug =
                slugs.isEmpty() ? Map.of() : catalogue.findByProviderSlug(slugs);
        Set<String> titles =
                nominees.stream()
                        .filter(nominee -> nominee.igdbSlug().map(bySlug::get).isEmpty())
                        .map(FileNominee::title)
                        .collect(Collectors.toSet());
        return new Matcher(
                bySlug, titles.isEmpty() ? Map.of() : catalogue.findByTitle(titles, TITLE_MATCHES));
    }

    private static GameOfTheYearFileInvalidException invalid(
            int assignment, String member, String reason) {
        return new GameOfTheYearFileInvalidException(
                "/assignments/" + assignment + "/" + member, reason);
    }

    private record Place(int year, int position) {}

    private record Match(
            Optional<CataloguedGame> game, MatchKind matchedBy, Optional<Warning> warning) {}

    private record Matcher(
            Map<String, GameCandidate> bySlug, Map<String, List<GameCandidate>> byTitle) {

        Match match(FileNominee nominee) {
            Optional<GameCandidate> slug = nominee.igdbSlug().map(bySlug::get);
            if (slug.isPresent()) {
                return new Match(slug.map(Matcher::game), MatchKind.IGDB_SLUG, Optional.empty());
            }
            List<GameCandidate> titled = byTitle.getOrDefault(nominee.title(), List.of());
            return titled.size() == 1
                    ? new Match(
                            Optional.of(game(titled.getFirst())), MatchKind.TITLE, Optional.empty())
                    : new Match(
                            Optional.empty(),
                            MatchKind.TITLE,
                            Optional.of(
                                    titled.isEmpty()
                                            ? Warning.UNMATCHED
                                            : Warning.AMBIGUOUS_TITLE));
        }

        private static CataloguedGame game(GameCandidate candidate) {
            return new CataloguedGame(candidate.gameId(), candidate.title(), candidate.slug());
        }
    }
}
