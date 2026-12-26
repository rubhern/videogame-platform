package com.videogameplatform.catalogue.application.administration;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The catalogue operator's evidence about which Games are developed in Spain (UC-031): the studios
 * with the country the provider reports, the correction of a studio's country and the decision that
 * includes or excludes one Game. Editorial evidence prevails until the operator removes it, and
 * synchronization never writes it. Nothing here reads the provider. Countries are ISO 3166-1 numeric
 * codes.
 */
public interface SpanishOriginEvidence {

    int MAX_PAGE_SIZE = 100;

    Overview overview();

    /**
     * A page of the companies credited with developing at least one Game, the most anticipated first.
     *
     * @throws com.videogameplatform.catalogue.application.search.SearchQueryInvalidException when a
     *     given name has no letter or digit
     */
    Page<Studio> studios(Optional<String> name, StudioFilter filter, PageRequest page);

    /** Empty when no company with this identity develops a catalogued Game. */
    Optional<StudioGames> studio(String studioId, PageRequest page);

    /** Sets or replaces the studio's country; empty when the studio does not exist. */
    Optional<Studio> correctCountry(String studioId, int country, Justification why);

    /** Returns the studio to the provider's country; false when the studio does not exist. */
    boolean removeCorrection(String studioId);

    /** Empty when the Game is not catalogued. */
    Optional<GameOrigin> game(String gameId);

    /** Sets or replaces the decision about the Game; empty when it is not catalogued. */
    Optional<GameOrigin> decide(String gameId, OriginDecision decision, Justification why);

    /** Returns the Game to the automatic classification; false when it is not catalogued. */
    boolean removeDecision(String gameId);

    /** The Games with a decision, the latest first. */
    Page<DecidedGame> decisions(PageRequest page);

    enum StudioFilter {
        ALL,
        /** Neither the provider nor the operator states a country. */
        MISSING_COUNTRY,
        CORRECTED,
        /** The effective country is Spain. */
        SPANISH
    }

    record PageRequest(int number, int size) {
        public PageRequest {
            if (number < 1 || size < 1 || size > MAX_PAGE_SIZE) {
                throw new IllegalArgumentException("A page is one-based and bounded");
            }
        }

        public long offset() {
            return Math.multiplyExact((long) number - 1, size);
        }
    }

    record Page<T>(List<T> items, PageRequest request, long totalItems) {
        public Page {
            items = List.copyOf(items);
        }

        public long totalPages() {
            return Math.ceilDiv(totalItems, request.size());
        }
    }

    /** Why an editorial value holds and, optionally, the public https page that supports it. */
    record Justification(String text, Optional<URI> evidence) {
        private static final int MAX_TEXT = 1000;
        private static final int MAX_URL = 500;

        public Justification {
            text = Objects.requireNonNull(text, "text").strip();
            if (text.isEmpty() || text.length() > MAX_TEXT) {
                throw new IllegalArgumentException("A justification has 1 to 1000 characters");
            }
            if (evidence.filter(page -> !publicPage(page)).isPresent()) {
                throw new IllegalArgumentException("Evidence is a public https page");
            }
        }

        /** @throws IllegalArgumentException when the text or the page is not acceptable */
        public static Justification of(String text, String evidenceUrl) {
            try {
                return new Justification(
                        text,
                        evidenceUrl == null || evidenceUrl.isBlank()
                                ? Optional.empty()
                                : Optional.of(new URI(evidenceUrl.strip())));
            } catch (URISyntaxException malformed) {
                throw new IllegalArgumentException("Evidence is a public https page", malformed);
            }
        }

        private static boolean publicPage(URI page) {
            return "https".equals(page.getScheme())
                    && page.getHost() != null
                    && page.getRawUserInfo() == null
                    && page.toString().length() <= MAX_URL;
        }
    }

    record CountryCorrection(int country, Justification why, Instant correctedAt) {}

    /** A studio with its provider evidence and its editorial correction kept apart. */
    record Studio(
            String studioId,
            String name,
            Optional<Integer> providerCountry,
            Optional<Instant> providerObservedAt,
            Optional<CountryCorrection> correction,
            int developedGames) {

        public Optional<Integer> effectiveCountry() {
            return correction.map(CountryCorrection::country).or(() -> providerCountry);
        }
    }

    enum OriginDecision {
        INCLUDE,
        EXCLUDE
    }

    enum OriginStatus {
        SPANISH,
        NOT_SPANISH,
        /** No developer is Spanish and evidence about at least one is missing. */
        UNKNOWN
    }

    /** What decided the status, from the highest precedence to the lowest. */
    enum OriginBasis {
        GAME_EXCEPTION,
        STUDIO_CORRECTION,
        PROVIDER,
        INSUFFICIENT_EVIDENCE
    }

    record Decision(OriginDecision decision, Justification why, Instant decidedAt) {}

    record ClassifiedGame(
            String gameId,
            String slug,
            String title,
            Optional<Integer> firstReleaseYear,
            OriginStatus status,
            OriginBasis basis) {}

    record StudioGames(Studio studio, Page<ClassifiedGame> games) {}

    record GameOrigin(ClassifiedGame game, Optional<Decision> decision, List<Studio> developers) {
        public GameOrigin {
            developers = List.copyOf(developers);
        }
    }

    record DecidedGame(ClassifiedGame game, Decision decision) {}

    /** Current counts; a studio is a company credited with developing a Game. */
    record Overview(
            long spanishGames,
            long studios,
            long studiosWithoutCountry,
            long studiosPendingObservation,
            long correctedStudios,
            long decidedGames) {}
}
