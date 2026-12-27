package com.videogameplatform.catalogue.application.synchronization.port;

import com.videogameplatform.catalogue.domain.CountryCode;
import com.videogameplatform.catalogue.domain.ExternalScore;
import com.videogameplatform.catalogue.domain.FeaturedMediaPolicy;
import com.videogameplatform.catalogue.domain.ReleaseDate;
import com.videogameplatform.catalogue.domain.ReleaseStage;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Outbound port for the approved external catalogue provider.
 *
 * <p>Everything crossing this port is already product vocabulary: typed provider taxonomy
 * references with descriptive names, closed date variants, a closed work-type vocabulary, and an
 * opaque provider reference. Provider transport models and raw payloads stay inside the adapter
 * (EXT-001, EXT-002). The product taxonomy identity these references resolve to is owned by the
 * store, which reuses a known reference or creates the product entity as part of the accepted state.
 */
public interface CatalogueProviderPort {

    /** Provenance name recorded on everything this port produces. */
    String providerName();

    /** Whether provider access is configured; a run reports {@code SYNCHRONIZATION_DISABLED} otherwise. */
    boolean isConfigured();

    /** One bounded page of Games represented by release dates in the inclusive window. */
    ReleasePage releaseGames(LocalDate from, LocalDate to, long afterGameId, int limit);

    /**
     * Complete provider state for up to {@value #MAX_WORKS_PER_REQUEST} games, read with bounded
     * requests.
     *
     * <p>Every returned work is complete. A work asked for with others may also be missing because
     * its own state was not usable; asking for it alone is authoritative: it returns the work,
     * leaves it missing because the provider does not have it, or fails with that work's reason.
     */
    ProviderWorkBatch fetchWorks(List<String> providerIds);

    /**
     * The game logos of up to one provider page of Games, in the provider's stable order.
     *
     * <p>The answer is complete for every requested reference or the call fails as a whole with
     * {@link ProviderRequestException}; a Game without a usable logo is absent. Only metadata
     * crosses: never an image binary.
     */
    LogoBatch logos(List<String> providerIds);

    /**
     * The attention signals of up to one provider page of Games beyond the Hypes their work carries:
     * each Game's Want to Play and Visits shares and, for a derived product, its parent product's
     * Hypes, Want to Play and Visits (ATT-002, ATT-003).
     *
     * <p>The answer is complete for every requested reference or the call fails as a whole with
     * {@link ProviderRequestException}; a Game the provider no longer returns is absent, and a Game
     * without a signal carries it as absent, never as zero.
     */
    AttentionBatch attention(List<String> providerIds);

    /**
     * The country the provider reports for each of up to {@value #MAX_COMPANIES_PER_REQUEST}
     * companies, read with one bounded request.
     *
     * <p>A company the provider returns without a country is present and empty; one it no longer
     * returns is absent. An inconsistent answer fails the call as a whole with {@link
     * ProviderRequestException}.
     */
    CompanyOriginBatch companyOrigins(List<String> companyProviderIds);

    int MAX_WORKS_PER_REQUEST = 100;

    int MAX_COMPANIES_PER_REQUEST = 500;

    record ReleasePage(
            List<String> gameIds,
            int inspected,
            long nextGameId,
            boolean completed,
            ProviderCallStatistics statistics) {
        public ReleasePage {
            gameIds = List.copyOf(gameIds);
        }
    }

    record ProviderWorkBatch(List<ProviderWork> works, ProviderCallStatistics statistics) {

        public ProviderWorkBatch {
            works = List.copyOf(works);
        }
    }

    /**
     * One provider work normalized into product vocabulary.
     *
     * <p>{@code providerId} is a typed external reference, never the product identity of a game.
     */
    record ProviderWork(
            String providerId,
            String title,
            ProviderWorkType type,
            Instant providerUpdatedAt,
            Optional<ProviderCover> cover,
            List<ProviderImage> images,
            Optional<String> attributionUrl,
            List<ProviderRelease> releases,
            List<ProviderMappingFailure> mappingFailures,
            Optional<ProviderFeaturedEvidence> featuredEvidence,
            Optional<ProviderGameDetails> details,
            Optional<ProviderPlayerScore> playerScore) {

        /** A work whose player score was not usable; the Game keeps its last valid score. */
        public ProviderWork(
                String providerId,
                String title,
                ProviderWorkType type,
                Instant providerUpdatedAt,
                Optional<ProviderCover> cover,
                List<ProviderImage> images,
                Optional<String> attributionUrl,
                List<ProviderRelease> releases,
                List<ProviderMappingFailure> mappingFailures,
                Optional<ProviderFeaturedEvidence> featuredEvidence,
                Optional<ProviderGameDetails> details) {
            this(
                    providerId,
                    title,
                    type,
                    providerUpdatedAt,
                    cover,
                    images,
                    attributionUrl,
                    releases,
                    mappingFailures,
                    featuredEvidence,
                    details,
                    Optional.empty());
        }

        /** A work whose detail metadata was not usable; the Game keeps its last valid details. */
        public ProviderWork(
                String providerId,
                String title,
                ProviderWorkType type,
                Instant providerUpdatedAt,
                Optional<ProviderCover> cover,
                List<ProviderImage> images,
                Optional<String> attributionUrl,
                List<ProviderRelease> releases,
                List<ProviderMappingFailure> mappingFailures,
                Optional<ProviderFeaturedEvidence> featuredEvidence) {
            this(
                    providerId,
                    title,
                    type,
                    providerUpdatedAt,
                    cover,
                    images,
                    attributionUrl,
                    releases,
                    mappingFailures,
                    featuredEvidence,
                    Optional.empty());
        }

        public ProviderWork(
                String providerId,
                String title,
                ProviderWorkType type,
                Instant providerUpdatedAt,
                Optional<ProviderCover> cover,
                List<ProviderImage> images,
                Optional<String> attributionUrl,
                List<ProviderRelease> releases,
                List<ProviderMappingFailure> mappingFailures) {
            this(
                    providerId,
                    title,
                    type,
                    providerUpdatedAt,
                    cover,
                    images,
                    attributionUrl,
                    releases,
                    mappingFailures,
                    Optional.empty(),
                    Optional.empty());
        }

        public ProviderWork {
            featuredEvidence =
                    java.util.Objects.requireNonNull(featuredEvidence, "featuredEvidence");
            details = java.util.Objects.requireNonNull(details, "details");
            playerScore = java.util.Objects.requireNonNull(playerScore, "playerScore");
            images = List.copyOf(images);
            attributionUrl = java.util.Objects.requireNonNull(attributionUrl, "attributionUrl");
            releases = List.copyOf(releases);
            mappingFailures = List.copyOf(mappingFailures);
        }
    }

    /**
     * A normalized commercial Release.
     *
     * <p>Platform and region are typed provider taxonomy references the store resolves to product
     * identity, never provider labels used as identity. An absent region resolves to the product
     * 'unknown' sentinel rather than being guessed. Subscription or promotional availability is not
     * a release and never reaches this record (REL-006).
     */
    record ProviderRelease(
            String providerId,
            ProviderPlatform platform,
            Optional<ProviderRegion> region,
            ReleaseDate date,
            ProviderReleaseSignal signal,
            ReleaseStage stage) {
        public ProviderRelease {
            if (providerId == null || providerId.isBlank()) {
                throw new IllegalArgumentException("A release requires an external identity");
            }
            if (platform == null) {
                throw new IllegalArgumentException("A release requires a platform reference");
            }
            region = java.util.Objects.requireNonNull(region, "region");
            stage = java.util.Objects.requireNonNull(stage, "stage");
        }
    }

    /**
     * A typed provider platform reference. {@code providerId} is the stable identity; {@code name}
     * and {@code slug} are descriptive metadata that may seed a product display name or code but
     * never establish identity.
     */
    record ProviderPlatform(String providerId, String name, String slug) {
        public ProviderPlatform {
            if (providerId == null || providerId.isBlank()) {
                throw new IllegalArgumentException(
                        "A platform reference requires an external identity");
            }
        }
    }

    /**
     * A typed provider release-region reference. {@code providerId} is the stable identity;
     * {@code name} is descriptive metadata only.
     */
    record ProviderRegion(String providerId, String name) {
        public ProviderRegion {
            if (providerId == null || providerId.isBlank()) {
                throw new IllegalArgumentException(
                        "A region reference requires an external identity");
            }
        }
    }

    /** A provider cover reference that already satisfies the approved ADR-0001 shape. */
    record ProviderCover(String reference, String sourceUrl) {}

    /**
     * One provider artwork, screenshot or logo as metadata only: an opaque image reference that
     * already satisfies the approved ADR-0001 shape, its pixel dimensions, and whether it is
     * transparent or animated. The featured-media policy chooses among them; the binary is never
     * fetched.
     */
    record ProviderImage(
            FeaturedMediaPolicy.ImageKind kind,
            String reference,
            int width,
            int height,
            boolean transparent,
            boolean animated,
            boolean titleArtwork)
            implements FeaturedMediaPolicy.Image {
        public ProviderImage(
                FeaturedMediaPolicy.ImageKind kind,
                String reference,
                int width,
                int height,
                boolean transparent,
                boolean animated) {
            this(kind, reference, width, height, transparent, animated, false);
        }

        public ProviderImage {
            java.util.Objects.requireNonNull(kind, "kind");
            if (reference == null || reference.isBlank()) {
                throw new IllegalArgumentException("A provider image requires a reference");
            }
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("A provider image requires its dimensions");
            }
        }
    }

    /** Attention signals keyed by the requested provider Game reference. */
    record AttentionBatch(
            Map<String, ProviderAttention> attention, ProviderCallStatistics statistics) {
        public AttentionBatch {
            attention = Map.copyOf(attention);
        }
    }

    /**
     * A Game's provider shares of Want to Play and Visits, each in (0, 1], and the signals of the
     * product it derives from when it is a remake, remaster, port or expanded game.
     */
    record ProviderAttention(
            Optional<Double> wantToPlay,
            Optional<Double> visits,
            Optional<ParentAttention> parent) {
        public ProviderAttention {
            wantToPlay = share(wantToPlay, "wantToPlay");
            visits = share(visits, "visits");
            parent = java.util.Objects.requireNonNull(parent, "parent");
        }
    }

    /** The signals of a derived Game's parent product; it may hold none of them. */
    record ParentAttention(
            Optional<Long> hypes, Optional<Double> wantToPlay, Optional<Double> visits) {
        public ParentAttention {
            hypes = java.util.Objects.requireNonNull(hypes, "hypes");
            if (hypes.isPresent() && hypes.orElseThrow() <= 0) {
                throw new IllegalArgumentException("Parent Hypes must be positive");
            }
            wantToPlay = share(wantToPlay, "wantToPlay");
            visits = share(visits, "visits");
        }

        /** Whether the parent product has any signal at all. */
        public boolean isEmpty() {
            return hypes.isEmpty() && wantToPlay.isEmpty() && visits.isEmpty();
        }
    }

    private static Optional<Double> share(Optional<Double> value, String name) {
        java.util.Objects.requireNonNull(value, name);
        if (value.isPresent() && !(value.orElseThrow() > 0 && value.orElseThrow() <= 1)) {
            throw new IllegalArgumentException("A provider share must lie in (0, 1]: " + name);
        }
        return value;
    }

    /** Logos keyed by the requested provider Game reference; absent means none is usable. */
    record CompanyOriginBatch(
            Map<String, Optional<CountryCode>> origins, ProviderCallStatistics statistics) {
        public CompanyOriginBatch {
            origins = Map.copyOf(origins);
        }
    }

    record LogoBatch(Map<String, List<ProviderImage>> logos, ProviderCallStatistics statistics) {
        public LogoBatch {
            logos = Map.copyOf(logos);
        }
    }

    /**
     * The complete detail metadata of one valid provider answer: the summary, the companies credited
     * as developer or publisher, and the genres and game modes. Empty values are the provider stating
     * none, never a failure; nothing is invented to fill them. Provider company-credit records, their
     * other roles and provider enumerations never cross this port.
     */
    record ProviderGameDetails(
            Optional<ProviderSummary> summary,
            List<ProviderCompany> developers,
            List<ProviderCompany> publishers,
            List<ProviderTerm> genres,
            List<ProviderTerm> gameModes) {

        /** Bound per list; a larger answer is not plausible metadata and is rejected upstream. */
        public static final int MAX_ENTRIES = 50;

        public ProviderGameDetails {
            java.util.Objects.requireNonNull(summary, "summary");
            developers = distinctBounded(developers, ProviderCompany::providerId);
            publishers = distinctBounded(publishers, ProviderCompany::providerId);
            genres = distinctBounded(genres, ProviderTerm::providerId);
            gameModes = distinctBounded(gameModes, ProviderTerm::providerId);
        }

        private static <T> List<T> distinctBounded(
                List<T> values, java.util.function.Function<T, String> identity) {
            List<T> copy = List.copyOf(values);
            if (copy.size() > MAX_ENTRIES) {
                throw new IllegalArgumentException("Too many detail entries");
            }
            if (copy.stream().map(identity).distinct().count() != copy.size()) {
                throw new IllegalArgumentException("A detail entry must not repeat its reference");
            }
            return copy;
        }
    }

    /** Provider-authored summary text with the language the provider writes it in. */
    record ProviderSummary(String text, String language) {
        /** The product's summary storage bound. */
        public static final int MAX_LENGTH = 10_000;

        public ProviderSummary {
            if (text == null || text.isBlank() || text.length() > MAX_LENGTH) {
                throw new IllegalArgumentException("A summary requires bounded, non-blank text");
            }
            if (language == null || language.isBlank()) {
                throw new IllegalArgumentException("A summary requires its language");
            }
        }
    }

    /**
     * A typed provider company reference. {@code providerId} is the stable identity; {@code name} is
     * the provider's current company name, descriptive only. {@code country} is empty when the
     * provider states none, which says nothing about where the company is from.
     */
    record ProviderCompany(String providerId, String name, Optional<CountryCode> country) {
        public ProviderCompany(String providerId, String name) {
            this(providerId, name, Optional.empty());
        }

        public ProviderCompany {
            java.util.Objects.requireNonNull(country, "country");
            if (providerId == null || providerId.isBlank()) {
                throw new IllegalArgumentException(
                        "A company reference requires an external identity");
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("A company reference requires a name");
            }
        }
    }

    /**
     * A typed provider genre or game-mode reference. {@code providerId} is the stable identity;
     * {@code name} and {@code slug} only seed the product display name and code when the product
     * entity is first acquired.
     */
    record ProviderTerm(String providerId, String name, String slug) {
        public ProviderTerm {
            if (providerId == null || providerId.isBlank()) {
                throw new IllegalArgumentException(
                        "A term reference requires an external identity");
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("A term reference requires a name");
            }
        }
    }

    /**
     * The work's player score in one valid provider answer: a usable score, or none when the
     * provider states no score or zero ratings. Only the source's own player population crosses;
     * critic and combined scores never do.
     */
    record ProviderPlayerScore(Optional<ExternalScore> score) {

        /** The provider states no usable player score for the work. */
        public static final ProviderPlayerScore NONE = new ProviderPlayerScore(Optional.empty());

        public ProviderPlayerScore {
            java.util.Objects.requireNonNull(score, "score");
        }
    }

    /** Normalized evidence for monthly featured eligibility; no provider parent identity escapes. */
    record ProviderFeaturedEvidence(
            Optional<LocalDate> firstReleaseDate, boolean edition, Optional<Long> hypes) {
        public ProviderFeaturedEvidence {
            java.util.Objects.requireNonNull(firstReleaseDate, "firstReleaseDate");
            java.util.Objects.requireNonNull(hypes, "hypes");
            if (hypes.isPresent() && hypes.orElseThrow() <= 0) {
                throw new IllegalArgumentException("An attention count must be positive");
            }
        }
    }
}
