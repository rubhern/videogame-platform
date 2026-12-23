package com.videogameplatform.catalogue.adapter.persistence.rankings;

import static org.assertj.core.api.Assertions.assertThat;

import com.videogameplatform.catalogue.application.rankings.RankGamesUseCase.Source;
import com.videogameplatform.catalogue.application.rankings.port.GameRankingReadPort;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Opt-in local scalability evidence for UC-018; intentionally excluded from the normal test
 * pattern. Run with {@code -Dtest=GameRankingScalabilityIT -Dranking.scale.games=100000}.
 */
class GameRankingScalabilityIT {

    private static final String PUBLICATION_ID = "90000000-0000-4000-8000-000000000386";
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Test
    void ranksCountsAndPagesInPostgreSqlFromTheRankIndexes() throws Exception {
        int games = Integer.getInteger("ranking.scale.games", 100_000);
        if (games < 10_000 || games > 1_000_000) {
            throw new IllegalArgumentException(
                    "ranking.scale.games must be between 10000 and 1000000");
        }
        String databaseName = PostgreSqlTestDatabase.isolatedDatabaseName("ranking_scale_" + games);
        PostgreSqlTestDatabase.createDatabase(databaseName);
        Flyway.configure()
                .dataSource(
                        PostgreSqlTestDatabase.adminUrl(databaseName),
                        PostgreSqlTestDatabase.migratorUsername(),
                        PostgreSqlTestDatabase.migratorPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        JdbcTemplate admin =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                PostgreSqlTestDatabase.adminUrl(databaseName),
                                PostgreSqlTestDatabase.adminUsername(),
                                PostgreSqlTestDatabase.adminPassword()));
        seed(admin, games);

        DataSource runtime =
                new DriverManagerDataSource(
                        PostgreSqlTestDatabase.runtimeUrl(databaseName),
                        PostgreSqlTestDatabase.runtimeUsername(),
                        PostgreSqlTestDatabase.runtimePassword());
        var jdbc = new NamedParameterJdbcTemplate(runtime);
        var adapter = new JdbcGameRankingReadAdapter(jdbc, readTransaction(runtime));

        for (Source source : Source.values()) {
            var first = adapter.findRankedGames(criteria(source, 1)).orElseThrow();
            var deep = adapter.findRankedGames(criteria(source, 200)).orElseThrow();
            // A page of 20 stays 20 games in Java whatever the catalogue holds.
            assertThat(first.items()).hasSize(20);
            assertThat(first.items())
                    .extracting(GameRankingReadPort.Item::gameId)
                    .doesNotHaveDuplicates();
            assertThat(deep.items()).hasSizeLessThanOrEqualTo(20);

            Map<String, Object> parameters =
                    GameRankingSql.parameters(PUBLICATION_ID, criteria(source, 1), List.of());
            JsonNode page = explain(jdbc, GameRankingSql.page(source, false), parameters);
            JsonNode deepPage =
                    explain(
                            jdbc,
                            GameRankingSql.page(source, false),
                            GameRankingSql.parameters(
                                    PUBLICATION_ID, criteria(source, 200), List.of()));
            JsonNode count = explain(jdbc, GameRankingSql.count(source, false), parameters);
            String name = source.name().toLowerCase();
            recordPlan(games, name + "-page", page);
            recordPlan(games, name + "-page-200", deepPage);
            recordPlan(games, name + "-count", count);
            assertUsesIndex(
                    page,
                    source == Source.IGDB_PLAYERS
                            ? "ix_game_external_score_player_rank"
                            : "ix_game_community_score_rank");
            assertUsesIndex(
                    page,
                    "ix_release_snapshot_publication_game_period",
                    "ix_release_snapshot_presentation_game");

            for (var scope :
                    Map.of("annual", List.<String>of(), "annual-sparse", List.of(SPARSE_PLATFORM))
                            .entrySet()) {
                var ids = scope.getValue();
                var annual =
                        new GameRankingReadPort.Criteria(
                                source,
                                ids,
                                TODAY,
                                new GameRankingReadPort.Pagination(1, 10, 0),
                                3,
                                source.minimumRatings(),
                                true);
                var result = adapter.findRankedGames(annual).orElseThrow();
                assertThat(result.items()).hasSize(10);
                assertThat(result.totalItems()).isEqualTo(10);
                assertThat(result.items())
                        .extracting(GameRankingReadPort.Item::gameId)
                        .doesNotHaveDuplicates();
                recordPlan(
                        games,
                        name + "-" + scope.getKey(),
                        explain(
                                jdbc,
                                GameRankingSql.page(source, !ids.isEmpty(), true),
                                GameRankingSql.parameters(PUBLICATION_ID, annual, ids)));
            }

            var platforms = List.of(BROAD_PLATFORM);
            var filtered =
                    new GameRankingReadPort.Criteria(
                            source,
                            platforms,
                            TODAY,
                            new GameRankingReadPort.Pagination(1, 20, 0),
                            3,
                            source.minimumRatings(),
                            false,
                            "racing");
            var matched = adapter.findRankedGames(filtered).orElseThrow();
            assertThat(matched.items()).hasSize(20);
            assertThat(matched.totalItems()).isBetween(20L, games / 7L);
            var parametersForGenre = GameRankingSql.parameters(PUBLICATION_ID, filtered, platforms);
            recordPlan(
                    games,
                    name + "-genre-page",
                    explain(
                            jdbc,
                            GameRankingSql.page(source, true, false, true),
                            parametersForGenre));
            recordPlan(
                    games,
                    name + "-genre-count",
                    explain(jdbc, GameRankingSql.count(source, true, true), parametersForGenre));

            // A platform scope (RNK-005): one platform holding every game, and a sparse one
            // holding two games in a hundred, whose page has to look further down the rank.
            for (var scope :
                    Map.of("broad", BROAD_PLATFORM, "sparse", SPARSE_PLATFORM).entrySet()) {
                var scoped = criteria(source, List.of(scope.getValue()), 1);
                var result = adapter.findRankedGames(scoped).orElseThrow();
                assertThat(result.items()).hasSizeLessThanOrEqualTo(20);
                assertThat(result.items())
                        .allSatisfy(item -> assertThat(item.platformRelease()).isPresent());
                Map<String, Object> scopedParameters =
                        GameRankingSql.parameters(
                                PUBLICATION_ID, scoped, List.of(scope.getValue()));
                recordPlan(
                        games,
                        name + "-" + scope.getKey() + "-years",
                        explain(jdbc, GameRankingSql.AVAILABLE_YEARS, scopedParameters));
                recordPlan(
                        games,
                        name + "-" + scope.getKey() + "-page",
                        explain(jdbc, GameRankingSql.page(source, true), scopedParameters));
                recordPlan(
                        games,
                        name + "-" + scope.getKey() + "-count",
                        explain(jdbc, GameRankingSql.count(source, true), scopedParameters));
            }
        }
    }

    private static final String BROAD_PLATFORM = "91000000-0000-4000-8000-000000000001";
    private static final String SPARSE_PLATFORM = "91000000-0000-4000-8000-000000000004";

    private static GameRankingReadPort.Criteria criteria(Source source, int page) {
        return criteria(source, List.of(), page);
    }

    private static GameRankingReadPort.Criteria criteria(
            Source source, List<String> platformIds, int page) {
        return new GameRankingReadPort.Criteria(
                source,
                platformIds,
                TODAY,
                new GameRankingReadPort.Pagination(page, 20, (long) (page - 1) * 20),
                3);
    }

    /**
     * Every game has three releases, one on each of the first three platforms; one in ten has only
     * future releases, one in fifty a cancelled one. Two games in a hundred also came out on the
     * sparse fourth platform. Four in five carry an IGDB score drawn from a narrow band, so ties on the
     * mean are common; one in ten holds a community score. One in ten has annual launch evidence.
     */
    private static void seed(JdbcTemplate jdbc, int games) {
        jdbc.update(
                "INSERT INTO catalogue.catalogue_publication (publication_id, catalogue_version, published_at, last_synchronized_at, source_kind, source_name, is_current) VALUES (?::uuid, ?, now(), now(), 'product_curated', 'ranking scale fixture', true)",
                PUBLICATION_ID,
                "ranking-scale-" + games);
        jdbc.update(
                "INSERT INTO catalogue.platform (platform_id, code, display_name) SELECT ('91000000-0000-4000-8000-00000000000' || p)::uuid, 'ranking-scale-' || p, 'Ranking Platform ' || p FROM generate_series(1, 4) p");
        jdbc.update(
                "INSERT INTO catalogue.region (region_id, code, display_name) VALUES ('92000000-0000-4000-8000-000000000386', 'ranking-scale-region', 'Mundial')");
        jdbc.update(
                "INSERT INTO catalogue.game (game_id, created_at) SELECT md5('ranking-game-' || n)::uuid, now() FROM generate_series(1, ?) n",
                games);
        jdbc.update(
                "INSERT INTO catalogue.game_snapshot (publication_id, game_id, canonical_title, slug, cover_reference, cover_source, cover_usage_mode, cover_alternative_text, cover_usage_status) SELECT ?::uuid, md5('ranking-game-' || n)::uuid, 'Ranking Game ' || n, 'ranking-scale-game-' || n, '/assets/covers/fallback.svg', 'VideoGame Platform', 'product_owned', 'Scale fallback', 'approved' FROM generate_series(1, ?) n",
                PUBLICATION_ID,
                games);
        jdbc.update(
                "INSERT INTO catalogue.game_release (release_id, game_id, created_at) SELECT md5('ranking-release-' || n || '-' || r)::uuid, md5('ranking-game-' || n)::uuid, now() FROM generate_series(1, ?) n, generate_series(1, 3) r",
                games);
        jdbc.update(
                """
                INSERT INTO catalogue.release_snapshot (publication_id, release_id, game_id, platform_id, region_id, date_precision, exact_date, release_status, source_kind, source_name, source_entity_type, last_synchronized_at, verification_level, review_status)
                SELECT ?::uuid, md5('ranking-release-' || n || '-' || r)::uuid, md5('ranking-game-' || n)::uuid,
                       ('91000000-0000-4000-8000-00000000000' || r)::uuid, '92000000-0000-4000-8000-000000000386', 'day',
                       CASE WHEN n % 10 = 0 THEN DATE '2027-01-01' + r
                            WHEN n % 20 IN (3, 7) THEN DATE '2026-01-01' + (n % 240) + r - 1
                            ELSE DATE '2005-01-01' + ((n * 3 + r) % 7000) END,
                       CASE WHEN n % 50 = 1 THEN 'cancelled' ELSE 'announced' END,
                       'external_provider', 'IGDB', 'release_date', now(), 'provider_only', 'not_required'
                FROM generate_series(1, ?) n, generate_series(1, 3) r
                """,
                PUBLICATION_ID, games);
        jdbc.update(
                "INSERT INTO catalogue.game_release (release_id, game_id, created_at) SELECT md5('ranking-release-' || n || '-4')::uuid, md5('ranking-game-' || n)::uuid, now() FROM generate_series(1, ?) n WHERE n % 100 IN (3, 7)",
                games);
        jdbc.update(
                """
                INSERT INTO catalogue.release_snapshot (publication_id, release_id, game_id, platform_id, region_id, date_precision, exact_date, release_status, source_kind, source_name, source_entity_type, last_synchronized_at, verification_level, review_status)
                SELECT ?::uuid, md5('ranking-release-' || n || '-4')::uuid, md5('ranking-game-' || n)::uuid,
                       ?::uuid, '92000000-0000-4000-8000-000000000386', 'day', DATE '2026-09-01' + n % 30,
                       'announced', 'external_provider', 'IGDB', 'release_date', now(), 'provider_only', 'not_required'
                FROM generate_series(1, ?) n WHERE n % 100 IN (3, 7)
                """,
                PUBLICATION_ID, SPARSE_PLATFORM, games);
        jdbc.update(
                """
                INSERT INTO catalogue.game_external_score (game_id, source_name, score_kind, score, score_count, source_url, observed_at, changed_at)
                SELECT md5('ranking-game-' || n)::uuid, 'IGDB', 'player', 60 + (n % 400) / 10.0, 1 + (n * 7) % 1000,
                       'https://www.igdb.com/games/ranking-' || n, now(), now()
                FROM generate_series(1, ?) n WHERE n % 5 <> 0
                """,
                games);
        jdbc.update(
                """
                INSERT INTO catalogue.game_community_score (game_id, mean, exact_mean, rating_count)
                SELECT md5('ranking-game-' || n)::uuid, round(5 + (n % 500) / 100.0, 1), 5 + (n % 500) / 100.0, 1 + n % 7
                FROM generate_series(1, ?) n WHERE n % 10 = 3
                """,
                games);
        jdbc.update(
                """
                INSERT INTO catalogue.game_featured_evidence
                    (game_id, first_release_date, eligible_product, original_work, source_name, observed_at)
                SELECT md5('ranking-game-' || n)::uuid, DATE '2026-01-01' + n % 240,
                       true, true, 'IGDB', now()
                FROM generate_series(1, ?) n WHERE n % 20 IN (3, 7)
                """,
                games);
        jdbc.update(
                "INSERT INTO catalogue.genre (genre_id, code, display_name) VALUES (md5('ranking-genre')::uuid, 'racing', 'Carreras')");
        jdbc.update(
                """
            INSERT INTO catalogue.game_genre(game_id,genre_id)
            SELECT md5('ranking-game-' || n)::uuid, md5('ranking-genre')::uuid
            FROM generate_series(1, ?) n WHERE n % 7 = 0
            """,
                games);
        for (String table :
                List.of(
                        "game_genre",
                        "game_snapshot",
                        "game_featured_evidence",
                        "release_snapshot",
                        "game_external_score",
                        "game_community_score")) {
            jdbc.execute("ANALYZE catalogue." + table);
        }
    }

    private static TransactionTemplate readTransaction(DataSource dataSource) {
        TransactionTemplate transaction =
                new TransactionTemplate(new JdbcTransactionManager(dataSource));
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        transaction.setTimeout(30);
        return transaction;
    }

    private static JsonNode explain(
            NamedParameterJdbcTemplate jdbc, String sql, Map<String, Object> parameters) {
        String json =
                jdbc.queryForObject(
                        "EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + sql, parameters, String.class);
        return OBJECT_MAPPER.readTree(json).get(0);
    }

    private static void recordPlan(int games, String operation, JsonNode plan) throws Exception {
        Path directory = Files.createDirectories(Path.of("target", "query-plans"));
        Path output = directory.resolve("ranking-" + games + "-" + operation + ".json");
        Files.writeString(
                output, OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(plan));
        System.out.printf(
                "Ranking %s: games=%d, executionMs=%s, rows=%s, sharedHitBlocks=%s, plan=%s%n",
                operation,
                games,
                plan.path("Execution Time"),
                plan.path("Plan").path("Actual Rows"),
                plan.path("Plan").path("Shared Hit Blocks"),
                output);
    }

    private static void assertUsesIndex(JsonNode plan, String... indexNames) {
        assertThat(
                        planNodes(plan).stream()
                                .map(node -> node.path("Index Name"))
                                .filter(JsonNode::isString)
                                .map(JsonNode::stringValue))
                .containsAnyOf(indexNames);
    }

    private static List<JsonNode> planNodes(JsonNode explain) {
        List<JsonNode> result = new ArrayList<>();
        collectPlanNodes(explain.path("Plan"), result);
        return result;
    }

    private static void collectPlanNodes(JsonNode plan, List<JsonNode> result) {
        result.add(plan);
        plan.path("Plans").forEach(child -> collectPlanNodes(child, result));
    }
}
