package com.videogameplatform.catalogue.adapter.provider.igdb;

import com.videogameplatform.catalogue.adapter.observability.CatalogueSynchronizationMetrics;
import com.videogameplatform.catalogue.adapter.provider.igdb.model.IgdbAttentionGamePayload;
import com.videogameplatform.catalogue.adapter.provider.igdb.model.IgdbCompanyPayload;
import com.videogameplatform.catalogue.adapter.provider.igdb.model.IgdbGamePayload;
import com.videogameplatform.catalogue.adapter.provider.igdb.model.IgdbImagePayload;
import com.videogameplatform.catalogue.adapter.provider.igdb.model.IgdbPopularityPrimitivePayload;
import com.videogameplatform.catalogue.adapter.provider.igdb.model.IgdbReleaseDatePayload;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderCallStatistics;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderFailureCode;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderMappingFailure;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderRequestException;
import com.videogameplatform.catalogue.domain.CountryCode;
import com.videogameplatform.catalogue.domain.ExternalScore;
import com.videogameplatform.catalogue.domain.FeaturedMediaPolicy.ImageKind;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * The IGDB anti-corruption layer.
 *
 * <p>Everything provider-shaped stops here: transport records, IGDB category names, IGDB
 * identifiers beyond the typed external reference, and the raw payload itself. What leaves is
 * product vocabulary and bounded failure reasons, so no other layer can accidentally depend on the
 * provider.
 */
public final class IgdbCatalogueProviderAdapter implements CatalogueProviderPort {

    /** Provenance recorded on everything this adapter produces. */
    public static final String PROVIDER_NAME = "IGDB";

    /** The provider's own ceiling for one response. */
    private static final int MAX_ROWS_PER_REQUEST = 500;

    /**
     * Release-date pages of one batch of games. A full batch at the default release bound fits in
     * six; past them the batch is not trusted and its games are read alone.
     */
    private static final int MAX_RELEASE_DATE_PAGES_PER_BATCH = 6;

    /** Half the ceiling, so a request's overflow sentinel row always fits under it. */
    private static final int LOGO_GAMES_PER_REQUEST = 250;

    /**
     * Logos are read by game in pages of the provider's row ceiling. A page's Games rarely hold more
     * than one or two logos each; past this many full pages the answer is not trusted.
     */
    private static final int MAX_LOGO_PAGES_PER_REQUEST_GROUP = 4;

    /**
     * Games per primitive request. Each Game has at most one current value of each of the two
     * requested types, so a full answer stays below the provider's row ceiling and a ceiling-sized
     * answer means the provider returned more than asked.
     */
    private static final int ATTENTION_GAMES_PER_PRIMITIVE_REQUEST = 200;

    /** Provider game types whose attention may borrow from the product they derive from. */
    private static final java.util.Set<String> DERIVED_GAME_TYPES =
            java.util.Set.of("remake", "remaster", "port", "expanded game");

    /** Larger than any real image; a bigger stated dimension is not plausible metadata. */
    private static final int MAX_IMAGE_DIMENSION = 30_000;

    private static final Pattern COVER_REFERENCE = Pattern.compile("[A-Za-z0-9_-]+");
    private static final String ATTRIBUTION_PREFIX = "https://www.igdb.com/games/";
    private static final TypeReference<List<IgdbGamePayload>> GAME_LIST = new TypeReference<>() {};
    private static final TypeReference<List<IgdbReleaseDatePayload>> RELEASE_LIST =
            new TypeReference<>() {};
    private static final TypeReference<List<IgdbImagePayload>> IMAGE_LIST =
            new TypeReference<>() {};
    private static final TypeReference<List<IgdbAttentionGamePayload>> ATTENTION_GAME_LIST =
            new TypeReference<>() {};
    private static final TypeReference<List<IgdbCompanyPayload>> COMPANY_LIST =
            new TypeReference<>() {};
    private static final TypeReference<List<IgdbPopularityPrimitivePayload>> PRIMITIVE_LIST =
            new TypeReference<>() {};

    private final IgdbApiClient apiClient;
    private final ObjectMapper objectMapper;
    private final IgdbApiSettings settings;
    private final CatalogueSynchronizationMetrics metrics;

    public IgdbCatalogueProviderAdapter(
            IgdbApiClient apiClient,
            ObjectMapper objectMapper,
            IgdbApiSettings settings,
            CatalogueSynchronizationMetrics metrics) {
        this.apiClient = apiClient;
        this.objectMapper = objectMapper;
        this.settings = settings;
        this.metrics = metrics;
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public boolean isConfigured() {
        return settings.isConfigured();
    }

    @Override
    public ReleasePage releaseGames(LocalDate from, LocalDate to, long afterGameId, int limit) {
        if (limit < 1 || limit > MAX_ROWS_PER_REQUEST) {
            throw new IllegalArgumentException("Invalid provider page size");
        }
        IgdbApiClient.ApiResponse response =
                query(
                        CatalogueSynchronizationMetrics.OPERATION_WINDOW,
                        IgdbQueries.RELEASE_DATES_ENDPOINT,
                        IgdbQueries.releaseGames(from, to, afterGameId, limit));
        List<IgdbReleaseDatePayload> rows =
                read(response.body(), RELEASE_LIST, response.statistics());
        long nextGameId = afterGameId;
        java.util.Set<String> games = new java.util.LinkedHashSet<>();
        java.util.Set<Long> releaseDates = new java.util.HashSet<>();
        if (rows.size() > limit) {
            throw new ProviderRequestException(
                    ProviderFailureCode.PROVIDER_RESPONSE_INVALID, response.statistics());
        }
        for (IgdbReleaseDatePayload row : rows) {
            if (row == null
                    || row.id() == null
                    || row.id() <= 0
                    || !releaseDates.add(row.id())
                    || row.game() == null
                    || row.game() <= afterGameId
                    || row.game() < nextGameId) {
                throw new ProviderRequestException(
                        ProviderFailureCode.PROVIDER_RESPONSE_INVALID, response.statistics());
            }
            nextGameId = row.game();
            games.add(Long.toString(row.game()));
        }
        return new ReleasePage(
                List.copyOf(games),
                rows.size(),
                nextGameId,
                rows.size() < limit,
                response.statistics());
    }

    @Override
    public ProviderWorkBatch fetchWorks(List<String> providerIds) {
        if (providerIds.size() > MAX_WORKS_PER_REQUEST) {
            throw new IllegalArgumentException("Too many provider Game IDs");
        }
        List<String> ids = providerIds.stream().distinct().toList();
        if (ids.isEmpty()) {
            return new ProviderWorkBatch(List.of(), ProviderCallStatistics.none());
        }
        return ids.size() == 1 ? fetchWork(ids.getFirst()) : fetchWorkBatch(ids);
    }

    /** One game on its own: any unusable answer fails with that game's reason. */
    private ProviderWorkBatch fetchWork(String id) {
        IgdbApiClient.ApiResponse gameResponse =
                query(
                        CatalogueSynchronizationMetrics.OPERATION_WORKS,
                        IgdbQueries.GAMES_ENDPOINT,
                        IgdbQueries.worksById(List.of(id)));
        ProviderCallStatistics statistics = gameResponse.statistics();
        List<IgdbGamePayload> games =
                requestedGames(
                        read(gameResponse.body(), GAME_LIST, statistics), List.of(id), statistics);
        if (games.isEmpty()) {
            return new ProviderWorkBatch(List.of(), statistics);
        }
        // A sentinel row detects overflow; partial release responses are never published.
        IgdbApiClient.ApiResponse releaseResponse =
                queryAfter(
                        statistics,
                        IgdbQueries.releaseDatesForGames(
                                List.of(id), settings.maxReleasesPerGame() + 1));
        statistics = statistics.plus(releaseResponse.statistics());
        List<IgdbReleaseDatePayload> rows = read(releaseResponse.body(), RELEASE_LIST, statistics);
        if (rows.size() > settings.maxReleasesPerGame()) {
            throw new ProviderRequestException(
                    ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
        }
        requireReleaseDatesOf(rows, List.of(id), 0, statistics);
        return new ProviderWorkBatch(List.of(toWork(games.getFirst(), rows)), statistics);
    }

    /**
     * Several games in one games request and, almost always, one release-date request. An answer
     * that cannot be attributed fails the batch as a whole. A game whose own state is unusable is
     * left out, so the caller asks for it alone and learns why.
     */
    private ProviderWorkBatch fetchWorkBatch(List<String> ids) {
        IgdbApiClient.ApiResponse gameResponse =
                query(
                        CatalogueSynchronizationMetrics.OPERATION_WORKS,
                        IgdbQueries.GAMES_ENDPOINT,
                        IgdbQueries.worksById(ids));
        ProviderCallStatistics statistics = gameResponse.statistics();
        List<IgdbGamePayload> games =
                requestedGames(read(gameResponse.body(), GAME_LIST, statistics), ids, statistics);
        if (games.isEmpty()) {
            return new ProviderWorkBatch(List.of(), statistics);
        }
        List<String> found = games.stream().map(game -> Long.toString(game.id())).toList();
        Map<Long, List<IgdbReleaseDatePayload>> releaseDates = new java.util.HashMap<>();
        long afterReleaseDateId = 0;
        for (int page = 1; ; page++) {
            if (page > MAX_RELEASE_DATE_PAGES_PER_BATCH) {
                throw new ProviderRequestException(
                        ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
            }
            IgdbApiClient.ApiResponse response =
                    queryAfter(
                            statistics,
                            IgdbQueries.releaseDatesForGames(
                                    found, afterReleaseDateId, MAX_ROWS_PER_REQUEST));
            statistics = statistics.plus(response.statistics());
            List<IgdbReleaseDatePayload> rows = read(response.body(), RELEASE_LIST, statistics);
            requireReleaseDatesOf(rows, found, afterReleaseDateId, statistics);
            for (IgdbReleaseDatePayload row : rows) {
                releaseDates.computeIfAbsent(row.game(), _ -> new ArrayList<>()).add(row);
                afterReleaseDateId = Math.max(afterReleaseDateId, row.id());
            }
            if (rows.size() < MAX_ROWS_PER_REQUEST) {
                break;
            }
        }
        List<ProviderWork> works = new ArrayList<>();
        for (IgdbGamePayload game : games) {
            List<IgdbReleaseDatePayload> rows = releaseDates.getOrDefault(game.id(), List.of());
            if (rows.size() > settings.maxReleasesPerGame()) {
                continue;
            }
            try {
                works.add(toWork(game, rows));
            } catch (IllegalArgumentException _) {
                // Left out like any other unusable game.
            }
        }
        return new ProviderWorkBatch(works, statistics);
    }

    /** The answered games, each one asked for and answered once. */
    private static List<IgdbGamePayload> requestedGames(
            List<IgdbGamePayload> games, List<String> ids, ProviderCallStatistics statistics) {
        java.util.Set<String> pending = new java.util.HashSet<>(ids);
        for (IgdbGamePayload game : games) {
            if (game == null || game.id() == null || !pending.remove(Long.toString(game.id()))) {
                throw new ProviderRequestException(
                        ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
            }
        }
        return games;
    }

    /** Every row identified, unique, past the cursor and of a requested game. */
    private static void requireReleaseDatesOf(
            List<IgdbReleaseDatePayload> rows,
            List<String> ids,
            long afterReleaseDateId,
            ProviderCallStatistics statistics) {
        java.util.Set<String> requested = java.util.Set.copyOf(ids);
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (IgdbReleaseDatePayload row : rows) {
            if (row == null
                    || row.id() == null
                    || row.id() <= afterReleaseDateId
                    || !seen.add(row.id())
                    || row.game() == null
                    || !requested.contains(Long.toString(row.game()))) {
                throw new ProviderRequestException(
                        ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
            }
        }
    }

    /** One release-date request whose failure also reports the calls made before it. */
    private IgdbApiClient.ApiResponse queryAfter(ProviderCallStatistics previous, String query) {
        try {
            return query(
                    CatalogueSynchronizationMetrics.OPERATION_RELEASE_DATES,
                    IgdbQueries.RELEASE_DATES_ENDPOINT,
                    query);
        } catch (ProviderRequestException failure) {
            throw new ProviderRequestException(failure.code(), previous.plus(failure.statistics()));
        }
    }

    /**
     * Reads the logos of a page's Games in bounded requests, each group of Games paged by logo
     * identity. Any inconsistent answer fails the whole lookup, so the caller keeps every last valid
     * logo rather than publishing a partial picture; an unusable logo alone is ignored.
     */
    @Override
    public LogoBatch logos(List<String> providerIds) {
        if (providerIds.size() > MAX_ROWS_PER_REQUEST) {
            throw new IllegalArgumentException("Too many provider Game IDs");
        }
        List<String> distinct = List.copyOf(new java.util.LinkedHashSet<>(providerIds));
        ProviderCallStatistics statistics = ProviderCallStatistics.none();
        Map<String, List<ProviderImage>> logos = new LinkedHashMap<>();
        boolean unusable = false;
        for (int from = 0; from < distinct.size(); from += LOGO_GAMES_PER_REQUEST) {
            List<String> group =
                    distinct.subList(
                            from, Math.min(distinct.size(), from + LOGO_GAMES_PER_REQUEST));
            java.util.Set<String> requested = java.util.Set.copyOf(group);
            long after = 0;
            for (int page = 1; ; page++) {
                if (page > MAX_LOGO_PAGES_PER_REQUEST_GROUP) {
                    throw new ProviderRequestException(
                            ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
                }
                IgdbApiClient.ApiResponse response;
                try {
                    response =
                            query(
                                    CatalogueSynchronizationMetrics.OPERATION_LOGOS,
                                    IgdbQueries.LOGOS_ENDPOINT,
                                    IgdbQueries.logosForGames(group, after, MAX_ROWS_PER_REQUEST));
                } catch (ProviderRequestException failure) {
                    throw new ProviderRequestException(
                            failure.code(), statistics.plus(failure.statistics()));
                }
                statistics = statistics.plus(response.statistics());
                List<IgdbImagePayload> rows = read(response.body(), IMAGE_LIST, statistics);
                for (IgdbImagePayload row : rows) {
                    // Logo identities must rise strictly and belong to a requested Game; anything
                    // else means the answer is not the page that was asked for.
                    if (row == null
                            || row.id() == null
                            || row.id() <= after
                            || row.game() == null
                            || !requested.contains(Long.toString(row.game()))) {
                        throw new ProviderRequestException(
                                ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
                    }
                    after = row.id();
                    Optional<ProviderImage> logo = image(row, ImageKind.LOGO);
                    if (logo.isPresent()) {
                        logos.computeIfAbsent(Long.toString(row.game()), game -> new ArrayList<>())
                                .add(logo.orElseThrow());
                    } else {
                        unusable = true;
                    }
                }
                if (rows.size() < MAX_ROWS_PER_REQUEST) {
                    break;
                }
            }
        }
        if (unusable) {
            metrics.recordMappingFailures(List.of(ProviderMappingFailure.IMAGE_REFERENCE_INVALID));
        }
        return new LogoBatch(logos, statistics);
    }

    /**
     * Reads the attention signals of a page's Games with bounded requests: one Game request for the
     * game types and related products with their Hypes, then the Want to Play and Visits primitives
     * of those Games and their parent products in groups. Any inconsistent answer fails the whole
     * lookup, so the caller keeps every last valid signal; an out-of-range value alone is absent.
     */
    @Override
    public AttentionBatch attention(List<String> providerIds) {
        if (providerIds.size() > MAX_ROWS_PER_REQUEST) {
            throw new IllegalArgumentException("Too many provider Game IDs");
        }
        List<String> distinct = List.copyOf(new java.util.LinkedHashSet<>(providerIds));
        if (distinct.isEmpty()) {
            return new AttentionBatch(Map.of(), ProviderCallStatistics.none());
        }
        IgdbApiClient.ApiResponse gameResponse =
                query(
                        CatalogueSynchronizationMetrics.OPERATION_ATTENTION,
                        IgdbQueries.GAMES_ENDPOINT,
                        IgdbQueries.attentionGames(distinct));
        ProviderCallStatistics statistics = gameResponse.statistics();
        List<IgdbAttentionGamePayload> games =
                read(gameResponse.body(), ATTENTION_GAME_LIST, statistics);
        java.util.Set<String> requested = java.util.Set.copyOf(distinct);
        Map<String, Optional<IgdbAttentionGamePayload.Parent>> parents = new LinkedHashMap<>();
        for (IgdbAttentionGamePayload game : games) {
            if (game == null
                    || game.id() == null
                    || !requested.contains(Long.toString(game.id()))
                    || parents.containsKey(Long.toString(game.id()))) {
                throw new ProviderRequestException(
                        ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
            }
            parents.put(Long.toString(game.id()), derivedParent(game));
        }
        java.util.Set<String> primitiveGames = new java.util.LinkedHashSet<>(parents.keySet());
        parents.values()
                .forEach(
                        parent -> parent.ifPresent(p -> primitiveGames.add(Long.toString(p.id()))));
        List<String> primitiveIds = List.copyOf(primitiveGames);
        Map<String, Map<Long, IgdbPopularityPrimitivePayload>> primitives = new LinkedHashMap<>();
        for (int from = 0;
                from < primitiveIds.size();
                from += ATTENTION_GAMES_PER_PRIMITIVE_REQUEST) {
            List<String> group =
                    primitiveIds.subList(
                            from,
                            Math.min(
                                    primitiveIds.size(),
                                    from + ATTENTION_GAMES_PER_PRIMITIVE_REQUEST));
            IgdbApiClient.ApiResponse response;
            try {
                response =
                        query(
                                CatalogueSynchronizationMetrics.OPERATION_ATTENTION,
                                IgdbQueries.POPULARITY_PRIMITIVES_ENDPOINT,
                                IgdbQueries.attentionPrimitives(group, MAX_ROWS_PER_REQUEST));
            } catch (ProviderRequestException failure) {
                throw new ProviderRequestException(
                        failure.code(), statistics.plus(failure.statistics()));
            }
            statistics = statistics.plus(response.statistics());
            List<IgdbPopularityPrimitivePayload> rows =
                    read(response.body(), PRIMITIVE_LIST, statistics);
            java.util.Set<String> groupIds = java.util.Set.copyOf(group);
            if (rows.size() >= MAX_ROWS_PER_REQUEST) {
                throw new ProviderRequestException(
                        ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
            }
            for (IgdbPopularityPrimitivePayload row : rows) {
                if (row == null
                        || row.gameId() == null
                        || !groupIds.contains(Long.toString(row.gameId()))
                        || row.popularityType() == null
                        || (row.popularityType() != IgdbQueries.POPULARITY_VISITS
                                && row.popularityType() != IgdbQueries.POPULARITY_WANT_TO_PLAY)) {
                    throw new ProviderRequestException(
                            ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
                }
                // Several calculations of one type keep the latest; equal times keep the first.
                primitives
                        .computeIfAbsent(Long.toString(row.gameId()), id -> new LinkedHashMap<>())
                        .merge(
                                row.popularityType(),
                                row,
                                (kept, offered) ->
                                        calculatedAt(offered) > calculatedAt(kept)
                                                ? offered
                                                : kept);
            }
        }
        Map<String, ProviderAttention> attention = new LinkedHashMap<>();
        for (Map.Entry<String, Optional<IgdbAttentionGamePayload.Parent>> game :
                parents.entrySet()) {
            Map<Long, IgdbPopularityPrimitivePayload> own =
                    primitives.getOrDefault(game.getKey(), Map.of());
            Optional<ParentAttention> parent =
                    game.getValue()
                            .map(
                                    p ->
                                            new ParentAttention(
                                                    positiveHypes(p.hypes()),
                                                    share(
                                                            primitives
                                                                    .getOrDefault(
                                                                            Long.toString(p.id()),
                                                                            Map.of())
                                                                    .get(
                                                                            IgdbQueries
                                                                                    .POPULARITY_WANT_TO_PLAY)),
                                                    share(
                                                            primitives
                                                                    .getOrDefault(
                                                                            Long.toString(p.id()),
                                                                            Map.of())
                                                                    .get(
                                                                            IgdbQueries
                                                                                    .POPULARITY_VISITS))))
                            .filter(p -> !p.isEmpty());
            ProviderAttention value =
                    new ProviderAttention(
                            share(own.get(IgdbQueries.POPULARITY_WANT_TO_PLAY)),
                            share(own.get(IgdbQueries.POPULARITY_VISITS)),
                            parent);
            attention.put(game.getKey(), value);
        }
        if (primitives.values().stream().anyMatch(rows -> unusable(rows.values()))) {
            metrics.recordMappingFailures(
                    List.of(ProviderMappingFailure.FEATURED_EVIDENCE_INVALID));
        }
        return new AttentionBatch(attention, statistics);
    }

    @Override
    public CompanyOriginBatch companyOrigins(List<String> companyProviderIds) {
        if (companyProviderIds.size() > MAX_COMPANIES_PER_REQUEST) {
            throw new IllegalArgumentException("Too many provider company IDs");
        }
        List<String> distinct = List.copyOf(new java.util.LinkedHashSet<>(companyProviderIds));
        if (distinct.isEmpty()) {
            return new CompanyOriginBatch(Map.of(), ProviderCallStatistics.none());
        }
        IgdbApiClient.ApiResponse response =
                query(
                        CatalogueSynchronizationMetrics.OPERATION_COMPANIES,
                        IgdbQueries.COMPANIES_ENDPOINT,
                        IgdbQueries.companyCountries(distinct));
        java.util.Set<String> requested = java.util.Set.copyOf(distinct);
        Map<String, Optional<CountryCode>> origins = new LinkedHashMap<>();
        for (IgdbCompanyPayload company :
                read(response.body(), COMPANY_LIST, response.statistics())) {
            if (company == null
                    || company.id() == null
                    || !requested.contains(Long.toString(company.id()))
                    || origins.containsKey(Long.toString(company.id()))) {
                throw new ProviderRequestException(
                        ProviderFailureCode.PROVIDER_RESPONSE_INVALID, response.statistics());
            }
            origins.put(
                    Long.toString(company.id()), IgdbGameDetailsMapper.country(company.country()));
        }
        return new CompanyOriginBatch(origins, response.statistics());
    }

    /**
     * The product a derived Game comes from: its version parent, else its parent game. Only a
     * remake, remaster, port or expanded game borrows attention; any other type has none.
     */
    private static Optional<IgdbAttentionGamePayload.Parent> derivedParent(
            IgdbAttentionGamePayload game) {
        String type =
                game.gameType() == null
                        ? ""
                        : game.gameType().value().toLowerCase(Locale.ROOT).strip();
        if (!DERIVED_GAME_TYPES.contains(type)) {
            return Optional.empty();
        }
        IgdbAttentionGamePayload.Parent parent =
                game.versionParent() != null ? game.versionParent() : game.parentGame();
        if (parent == null
                || parent.id() == null
                || parent.id() <= 0
                || parent.id().equals(game.id())) {
            return Optional.empty();
        }
        return Optional.of(parent);
    }

    private static Optional<Long> positiveHypes(java.math.BigDecimal hypes) {
        if (hypes == null) {
            return Optional.empty();
        }
        try {
            long value = hypes.longValueExact();
            return value > 0 ? Optional.of(value) : Optional.empty();
        } catch (ArithmeticException notWhole) {
            return Optional.empty();
        }
    }

    /** A primitive's value as a provider share in (0, 1]; anything else is no signal. */
    private static Optional<Double> share(IgdbPopularityPrimitivePayload primitive) {
        if (primitive == null || primitive.value() == null) {
            return Optional.empty();
        }
        double value = primitive.value().doubleValue();
        return value > 0 && value <= 1 ? Optional.of(value) : Optional.empty();
    }

    private static boolean unusable(java.util.Collection<IgdbPopularityPrimitivePayload> rows) {
        return rows.stream()
                .anyMatch(
                        row ->
                                row.value() != null
                                        && share(row).isEmpty()
                                        && row.value().signum() != 0);
    }

    private static long calculatedAt(IgdbPopularityPrimitivePayload primitive) {
        return primitive.calculatedAt() == null ? Long.MIN_VALUE : primitive.calculatedAt();
    }

    private ProviderWork toWork(IgdbGamePayload game, List<IgdbReleaseDatePayload> releaseDates) {
        List<ProviderRelease> releases = new ArrayList<>();
        List<ProviderMappingFailure> failures = new ArrayList<>();
        String gameStatus = game.gameStatus() == null ? "" : game.gameStatus().value();
        for (IgdbReleaseDatePayload releaseDate : releaseDates) {
            IgdbReleaseMapper.Mapped mapped = IgdbReleaseMapper.map(releaseDate, gameStatus);
            mapped.release().ifPresent(releases::add);
            mapped.failure().ifPresent(failures::add);
        }

        Optional<ProviderCover> cover = cover(game);
        if (cover.isEmpty() && game.cover() != null) {
            failures.add(ProviderMappingFailure.COVER_REFERENCE_INVALID);
        }
        List<IgdbImagePayload> offered = new ArrayList<>();
        List<ProviderImage> images = new ArrayList<>();
        images.addAll(images(game.artworks(), ImageKind.ARTWORK, offered));
        images.addAll(images(game.screenshots(), ImageKind.SCREENSHOT, offered));
        if (images.size() < offered.size()) {
            failures.add(ProviderMappingFailure.IMAGE_REFERENCE_INVALID);
        }
        var featured = featuredEvidence(game, failures);
        var details = IgdbGameDetailsMapper.map(game);
        if (details.isEmpty()) {
            failures.add(ProviderMappingFailure.DETAILS_INVALID);
        }
        var playerScore = playerScore(game);
        if (playerScore.isEmpty()) {
            failures.add(ProviderMappingFailure.PLAYER_SCORE_INVALID);
        }
        metrics.recordMappingFailures(failures);

        return new ProviderWork(
                Long.toString(game.id()),
                game.name(),
                IgdbWorkTypeMapper.map(game.gameType() == null ? null : game.gameType().value()),
                game.updatedAt() == null ? null : Instant.ofEpochSecond(game.updatedAt()),
                cover,
                images,
                Optional.ofNullable(attributionUrl(game.url())),
                releases,
                failures,
                featured,
                details,
                playerScore);
    }

    /**
     * The IGDB user rating as the work's player score. The provider documents {@code rating} as
     * the average rating of its users and {@code rating_count} as their number; the adapter declares
     * the 0–100 scale its answers use. No pair, or zero ratings whatever the mean says, is the
     * provider stating no usable score. A partial pair, a mean outside the scale or a count that is
     * not a whole number is not evidence at all, so the Game keeps its last valid score.
     */
    private static Optional<ProviderPlayerScore> playerScore(IgdbGamePayload game) {
        java.math.BigDecimal rating = game.rating();
        java.math.BigDecimal count = game.ratingCount();
        if ((rating == null && count == null) || (count != null && count.signum() == 0)) {
            return Optional.of(ProviderPlayerScore.NONE);
        }
        if (rating == null || count == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(
                    new ProviderPlayerScore(
                            Optional.of(new ExternalScore(rating, count.longValueExact()))));
        } catch (ArithmeticException | IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static Optional<ProviderFeaturedEvidence> featuredEvidence(
            IgdbGamePayload game, List<ProviderMappingFailure> failures) {
        if ((game.hypes() != null && game.hypes().signum() < 0)
                || (game.versionParent() != null && game.versionParent() <= 0)) {
            failures.add(ProviderMappingFailure.FEATURED_EVIDENCE_INVALID);
            return Optional.empty();
        }
        try {
            Optional<java.time.LocalDate> first =
                    Optional.ofNullable(game.firstReleaseDate())
                            .map(
                                    value ->
                                            Instant.ofEpochSecond(value)
                                                    .atZone(java.time.ZoneOffset.UTC)
                                                    .toLocalDate());
            if (first.isPresent()
                    && (first.orElseThrow().getYear() < 1
                            || first.orElseThrow().getYear() > 9999)) {
                failures.add(ProviderMappingFailure.FEATURED_EVIDENCE_INVALID);
                return Optional.empty();
            }
            return Optional.of(
                    new ProviderFeaturedEvidence(
                            first,
                            game.versionParent() != null,
                            Optional.ofNullable(game.hypes())
                                    .map(java.math.BigDecimal::longValueExact)
                                    .filter(value -> value > 0)));
        } catch (java.time.DateTimeException | ArithmeticException failure) {
            failures.add(ProviderMappingFailure.FEATURED_EVIDENCE_INVALID);
            return Optional.empty();
        }
    }

    /**
     * The usable images of one kind in the provider's stable order (rising image identity), which
     * keeps the featured-media selection deterministic. Every offered image is recorded in
     * {@code offered} so the caller can tell when one was ignored. An artwork the provider labels
     * as a cover, a game logo or an icon is not landscape art, so it is never offered at all.
     */
    private static List<ProviderImage> images(
            List<IgdbImagePayload> payloads, ImageKind kind, List<IgdbImagePayload> offered) {
        if (payloads == null) {
            return List.of();
        }
        List<IgdbImagePayload> art =
                payloads.stream()
                        .filter(payload -> kind != ImageKind.ARTWORK || !labelledNonArt(payload))
                        .toList();
        offered.addAll(art);
        return art.stream()
                .filter(payload -> payload != null && payload.id() != null)
                .sorted(Comparator.comparing(IgdbImagePayload::id))
                .map(payload -> image(payload, kind))
                .flatMap(Optional::stream)
                .toList();
    }

    /** ADR-0001: only an opaque image identifier with plausible dimensions is usable. */
    private static Optional<ProviderImage> image(IgdbImagePayload payload, ImageKind kind) {
        if (payload.imageId() == null
                || !COVER_REFERENCE.matcher(payload.imageId()).matches()
                || !plausibleDimension(payload.width())
                || !plausibleDimension(payload.height())) {
            return Optional.empty();
        }
        return Optional.of(
                new ProviderImage(
                        kind,
                        payload.imageId(),
                        payload.width(),
                        payload.height(),
                        Boolean.TRUE.equals(payload.alphaChannel()),
                        Boolean.TRUE.equals(payload.animated()),
                        kind == ImageKind.ARTWORK
                                && payload.imageType() != null
                                && "Key art with logo"
                                        .equalsIgnoreCase(payload.imageType().name())));
    }

    /**
     * IGDB's undocumented artwork labels include covers ("Alternative cover", "Square cover",
     * "Historical cover"), game logos ("Game logo (color)") and icons ("Icon", "Historical
     * icon"). A missing or other label stays art and gets no preference.
     */
    private static boolean labelledNonArt(IgdbImagePayload payload) {
        if (payload == null || payload.imageType() == null || payload.imageType().name() == null) {
            return false;
        }
        String label = payload.imageType().name().strip().toLowerCase(Locale.ROOT);
        return label.endsWith("cover") || label.startsWith("game logo") || label.endsWith("icon");
    }

    private static boolean plausibleDimension(Integer pixels) {
        return pixels != null && pixels > 0 && pixels <= MAX_IMAGE_DIMENSION;
    }

    private IgdbApiClient.ApiResponse query(String operation, String endpoint, String query) {
        long startedAt = System.nanoTime();
        try {
            IgdbApiClient.ApiResponse response = apiClient.query(endpoint, query);
            metrics.recordProviderRequest(operation, "success", startedAt, response.statistics());
            return response;
        } catch (ProviderRequestException exception) {
            metrics.recordProviderRequest(
                    operation, exception.code().name(), startedAt, exception.statistics());
            throw exception;
        }
    }

    private <T> T read(String body, TypeReference<T> type, ProviderCallStatistics statistics) {
        try {
            T value = objectMapper.readValue(body, type);
            if (value == null) {
                throw new ProviderRequestException(
                        ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
            }
            return value;
        } catch (JacksonException exception) {
            // The payload itself is never propagated, logged or measured.
            throw new ProviderRequestException(
                    ProviderFailureCode.PROVIDER_RESPONSE_INVALID, statistics);
        }
    }

    /** ADR-0001: only an opaque image identifier with its documented attribution page is usable. */
    private static Optional<ProviderCover> cover(IgdbGamePayload game) {
        if (game.cover() == null || game.cover().imageId() == null) {
            return Optional.empty();
        }
        String reference = game.cover().imageId();
        String sourceUrl = attributionUrl(game.url());
        if (!COVER_REFERENCE.matcher(reference).matches() || sourceUrl == null) {
            return Optional.empty();
        }
        return Optional.of(new ProviderCover(reference, sourceUrl));
    }

    private static String attributionUrl(String url) {
        return url != null && url.startsWith(ATTRIBUTION_PREFIX) ? url : null;
    }
}
