package com.videogameplatform.catalogue.adapter.persistence.releases;

import static org.assertj.core.api.Assertions.assertThat;

import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort;
import com.videogameplatform.catalogue.domain.AttentionWeights;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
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
 * Opt-in plan evidence for UC-010 (run through {@code scripts/analyze-release-browse.sh}).
 *
 * <p>Every generated game has a popularity signal and a featured image, the worst case for the
 * ranking: the query must still reach the month's releases through the shared period index and join
 * popularity and media by key, so its work follows the month, not the catalogue or those tables.
 */
class FeaturedReleaseScalabilityIT {

    private static final String PUBLICATION_ID = "90000000-0000-4000-8000-000000000151";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Test
    void ranksAMonthWithoutScanningTheCatalogueOrTheAttentionEvidence() throws Exception {
        int rows = Integer.getInteger("release.scale.rows", 100_000);
        if (rows < 10_000 || rows > 1_000_000) {
            throw new IllegalArgumentException(
                    "release.scale.rows must be between 10000 and 1000000");
        }
        String databaseName = PostgreSqlTestDatabase.isolatedDatabaseName("featured_scale_" + rows);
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
        seed(admin, rows);

        DataSource runtime =
                new DriverManagerDataSource(
                        PostgreSqlTestDatabase.runtimeUrl(databaseName),
                        PostgreSqlTestDatabase.runtimeUsername(),
                        PostgreSqlTestDatabase.runtimePassword());
        TransactionTemplate transaction =
                new TransactionTemplate(new JdbcTransactionManager(runtime));
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        transaction.setTimeout(5);
        var adapter =
                new JdbcFeaturedReleaseReadAdapter(
                        new NamedParameterJdbcTemplate(runtime), transaction);
        var criteria =
                new FeaturedReleaseReadPort.Criteria(
                        LocalDate.of(2026, 8, 1),
                        LocalDate.of(2026, 8, 31),
                        LocalDate.of(2026, 7, 1),
                        6,
                        25);

        var result = adapter.findFeaturedReleases(criteria).orElseThrow();
        JsonNode plan = explain(admin, pageSql(criteria, false));
        recordPlan(rows, "month", plan);

        assertThat(result.items()).hasSize(6);
        // Every generated release shares one platform, so each game presents exactly one.
        assertThat(result.items()).allSatisfy(item -> assertThat(item.releases()).hasSize(1));
        assertThat(indexNames(plan)).contains("ix_release_browse_period");
        assertThat(result.items()).allSatisfy(item -> assertThat(item.image()).isPresent());
        // No sequential scans is valid; only scans of these growing tables violate the bound.
        var unboundedTables =
                List.of(
                        "release_snapshot",
                        "game_snapshot",
                        "game_featured_evidence",
                        "game_attention_evidence",
                        "editorial_attention_entry",
                        "release_attention",
                        "game_featured_media");
        assertThat(sequentialScans(plan)).filteredOn(unboundedTables::contains).isEmpty();

        // A week, Monday 27 July to Sunday 2 August, takes the same bounded path over a narrower
        // period.
        var weekCriteria =
                new FeaturedReleaseReadPort.Criteria(
                        LocalDate.of(2026, 7, 27),
                        LocalDate.of(2026, 8, 2),
                        LocalDate.of(2026, 7, 1),
                        6,
                        25);
        var week = adapter.findFeaturedReleases(weekCriteria).orElseThrow();
        JsonNode weekPlan = explain(admin, pageSql(weekCriteria, false));
        recordPlan(rows, "week", weekPlan);
        assertThat(week.items()).hasSize(6);
        assertThat(week.items())
                .allSatisfy(
                        item ->
                                assertThat(item.releases())
                                        .isNotEmpty()
                                        .allSatisfy(
                                                release ->
                                                        assertThat(release.releaseDate())
                                                                .isInstanceOf(
                                                                        com.videogameplatform
                                                                                .catalogue.domain
                                                                                .ReleaseDate.Day
                                                                                .class)));
        assertThat(indexNames(weekPlan)).contains("ix_release_browse_period");
        assertThat(sequentialScans(weekPlan)).filteredOn(unboundedTables::contains).isEmpty();

        var currentYearCriteria =
                new FeaturedReleaseReadPort.Criteria(
                        LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 12, 31),
                        LocalDate.of(2026, 7, 1),
                        6,
                        25);
        var currentYear = adapter.findFeaturedReleases(currentYearCriteria).orElseThrow();
        JsonNode yearPlan =
                explain(admin, pageSql(currentYearCriteria, annualListLoaded(admin, 2026)));
        recordPlan(rows, "current-year", yearPlan);
        assertThat(currentYear.items())
                .extracting(FeaturedReleaseReadPort.Item::gameId)
                .hasSize(6)
                .doesNotHaveDuplicates();
        assertThat(indexNames(yearPlan)).contains("ix_release_browse_period");
        assertThat(sequentialScans(yearPlan)).filteredOn(unboundedTables::contains).isEmpty();

        var annualCriteria =
                new FeaturedReleaseReadPort.Criteria(
                        LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 12, 31),
                        LocalDate.of(2025, 12, 7),
                        15,
                        25,
                        List.of(),
                        AttentionWeights.DEFAULT,
                        FeaturedReleaseReadPort.Scope.NEXT_YEAR);
        var annual = adapter.findFeaturedReleases(annualCriteria).orElseThrow();
        JsonNode annualPlan =
                explain(admin, pageSql(annualCriteria, annualListLoaded(admin, 2026)));
        recordPlan(rows, "next-year", annualPlan);
        assertThat(annual.items())
                .extracting(FeaturedReleaseReadPort.Item::gameId)
                .hasSize(15)
                .doesNotHaveDuplicates();
        assertThat(indexNames(annualPlan)).contains("ix_release_browse_period");
        assertThat(sequentialScans(annualPlan)).filteredOn(unboundedTables::contains).isEmpty();
    }

    @Test
    void enrichesOnlyTheRankedGamesThroughIndexedMetadataReads() throws Exception {
        // The same representative fixture as the ranking test, with metadata on every game.
        int rows = Integer.getInteger("release.scale.rows", 100_000);
        if (rows < 10_000 || rows > 1_000_000)
            throw new IllegalArgumentException("Unsupported scale fixture");
        String databaseName =
                PostgreSqlTestDatabase.isolatedDatabaseName("featured_metadata_" + rows);
        PostgreSqlTestDatabase.createDatabase(databaseName);
        Flyway.configure()
                .dataSource(
                        PostgreSqlTestDatabase.adminUrl(databaseName),
                        PostgreSqlTestDatabase.migratorUsername(),
                        PostgreSqlTestDatabase.migratorPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        var admin =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                PostgreSqlTestDatabase.adminUrl(databaseName),
                                PostgreSqlTestDatabase.adminUsername(),
                                PostgreSqlTestDatabase.adminPassword()));
        seed(admin, rows);
        admin.update(
                "INSERT INTO catalogue.genre(genre_id,code,display_name) SELECT md5('genre-' || n)::uuid, 'scale-genre-' || n, 'Genre ' || n FROM generate_series(1, 3) n");
        admin.update(
                "INSERT INTO catalogue.game_genre(game_id,genre_id) SELECT g.game_id,t.genre_id FROM catalogue.game g CROSS JOIN catalogue.genre t");
        admin.execute("ANALYZE catalogue.game_genre");
        admin.execute("ANALYZE catalogue.genre");
        admin.update(
                "UPDATE catalogue.game_snapshot SET summary_kind='sourced',summary_text='Source ' || game_id::text,summary_language='en',summary_source_kind='external_provider',summary_source_name='IGDB',summary_source_entity_type='game_summary'");
        admin.update(
                "INSERT INTO catalogue.content_translation(fingerprint,source_text,translated_text,runtime_revision,translated_at) SELECT catalogue.spanish_source_fingerprint(summary_text),summary_text,'Resumen ' || game_id::text,'fixture',clock_timestamp() FROM catalogue.game_snapshot");
        admin.update(
                "INSERT INTO catalogue.game_summary_translation(game_id,fingerprint) SELECT game_id,catalogue.spanish_source_fingerprint(summary_text) FROM catalogue.game_snapshot");
        admin.execute("ANALYZE catalogue.game_snapshot");
        admin.execute("ANALYZE catalogue.content_translation");
        admin.execute("ANALYZE catalogue.game_summary_translation");
        String ids =
                java.util.stream.IntStream.rangeClosed(1, 6)
                        .mapToObj(n -> "md5('game-" + n + "')::uuid")
                        .collect(java.util.stream.Collectors.joining(","));
        for (String fieldName : List.of("GENRES_SQL", "SUMMARY_SQL")) {
            var field =
                    (fieldName.equals("GENRES_SQL")
                                    ? com.videogameplatform.catalogue.adapter.persistence
                                            .CatalogueGenresReader.class
                                    : JdbcFeaturedReleaseReadAdapter.class)
                            .getDeclaredField(fieldName.equals("GENRES_SQL") ? "SQL" : fieldName);
            field.setAccessible(true);
            String sql =
                    ((String) field.get(null))
                            .replace(":genreLimit", "2")
                            .replace(":publicationId", "'" + PUBLICATION_ID + "'")
                            .replace(":gameIds", ids)
                            .replace(":leadId", "md5('game-1')::uuid");
            JsonNode plan = explain(admin, sql);
            var tables =
                    List.of(
                            "game_snapshot",
                            "game_genre",
                            "game_summary_translation",
                            "content_translation");
            assertThat(sequentialScans(plan)).filteredOn(tables::contains).isEmpty();
            assertThat(plan.path("Plan").path("Actual Rows").asInt())
                    .isEqualTo(fieldName.equals("GENRES_SQL") ? 12 : 1);
            Path output =
                    Files.createDirectories(Path.of("target", "query-plans"))
                            .resolve(
                                    "featured-"
                                            + rows
                                            + "-"
                                            + fieldName.toLowerCase(java.util.Locale.ROOT)
                                            + ".json");
            Files.writeString(
                    output,
                    OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(plan));
            System.out.printf(
                    "Featured metadata: rows=%d, query=%s, plan=%s%n", rows, fieldName, output);
        }
    }

    private static void seed(JdbcTemplate jdbc, int rows) {
        jdbc.update(
                "INSERT INTO catalogue.catalogue_publication (publication_id, catalogue_version, published_at, last_synchronized_at, source_kind, source_name, is_current) VALUES (?::uuid, ?, now(), now(), 'product_curated', 'scale fixture', true)",
                PUBLICATION_ID,
                "featured-scale-" + rows);
        jdbc.update(
                "INSERT INTO catalogue.platform (platform_id, code, display_name) VALUES ('91000000-0000-4000-8000-000000000151', 'featured-scale-platform', 'Scale Platform')");
        jdbc.update(
                "INSERT INTO catalogue.region (region_id, code, display_name) VALUES ('92000000-0000-4000-8000-000000000151', 'featured-scale-region', 'Scale Region')");
        jdbc.update(
                "INSERT INTO catalogue.game (game_id, created_at) SELECT md5('game-' || n)::uuid, now() FROM generate_series(1, ?) n",
                rows);
        jdbc.update(
                "INSERT INTO catalogue.game_snapshot (publication_id, game_id, canonical_title, slug, cover_reference, cover_source, cover_usage_mode, cover_alternative_text, cover_usage_status) SELECT ?::uuid, md5('game-' || n)::uuid, 'Scale Game ' || lpad(n::text, 7, '0'), 'scale-game-' || n, '/assets/covers/fallback.svg', 'VideoGame Platform', 'product_owned', 'Scale fallback', 'approved' FROM generate_series(1, ?) n",
                PUBLICATION_ID,
                rows);
        jdbc.update(
                "INSERT INTO catalogue.game_release (release_id, game_id, created_at) SELECT md5('release-' || n)::uuid, md5('game-' || n)::uuid, now() FROM generate_series(1, ?) n",
                rows);
        // Exact days spread over twenty years, every tenth release at month precision, every
        // fiftieth cancelled and every hundredth pending review, so the month filters real rows.
        jdbc.update(
                "INSERT INTO catalogue.release_snapshot (publication_id, release_id, game_id, platform_id, region_id, date_precision, exact_date, release_year, release_month, release_status, source_kind, source_name, source_entity_type, last_synchronized_at, verification_level, review_status) SELECT ?::uuid, md5('release-' || n)::uuid, md5('game-' || n)::uuid, '91000000-0000-4000-8000-000000000151', '92000000-0000-4000-8000-000000000151', CASE WHEN n % 10 = 0 THEN 'month' ELSE 'day' END, CASE WHEN n % 10 <> 0 THEN DATE '2010-01-01' + (n % 7305) END, CASE WHEN n % 10 = 0 THEN 2010 + ((n / 10) % 20) END, CASE WHEN n % 10 = 0 THEN 1 + ((n / 200) % 12) END, CASE WHEN n % 50 = 1 THEN 'cancelled' ELSE 'announced' END, 'external_provider', 'IGDB', 'release_date', now(), 'provider_only', CASE WHEN n % 100 = 3 THEN 'required' ELSE 'not_required' END FROM generate_series(1, ?) n",
                PUBLICATION_ID, rows);
        // Every tenth game also has a second release on the same platform in another region, three
        // days later, so presented-release selection discards real rows at scale.
        jdbc.update(
                "INSERT INTO catalogue.region (region_id, code, display_name) VALUES ('92000000-0000-4000-8000-000000000152', 'featured-scale-region-two', 'Scale Region Two')");
        jdbc.update(
                "INSERT INTO catalogue.game_release (release_id, game_id, created_at) SELECT md5('extra-release-' || n)::uuid, md5('game-' || n)::uuid, now() FROM generate_series(10, ?, 10) n",
                rows);
        jdbc.update(
                "INSERT INTO catalogue.release_snapshot (publication_id, release_id, game_id, platform_id, region_id, date_precision, exact_date, release_status, source_kind, source_name, source_entity_type, last_synchronized_at, verification_level, review_status) SELECT ?::uuid, md5('extra-release-' || n)::uuid, md5('game-' || n)::uuid, '91000000-0000-4000-8000-000000000151', '92000000-0000-4000-8000-000000000152', 'day', DATE '2010-01-01' + (n % 7305) + 3, 'announced', 'external_provider', 'IGDB', 'release_date', now(), 'provider_only', 'not_required' FROM generate_series(10, ?, 10) n",
                PUBLICATION_ID, rows);
        jdbc.update("UPDATE catalogue.release_snapshot SET release_stage='full_release'");
        // Every game has a signal, with deliberate ties, so only the month bounds the ranking.
        jdbc.update(
                "INSERT INTO catalogue.game_featured_evidence (game_id, hypes, first_release_date, eligible_product, source_name, observed_at) SELECT md5('game-' || n)::uuid, (n % 997) + 1, DATE '2026-08-01', true, 'IGDB', now() FROM generate_series(1, ?) n",
                rows);
        // Every game also holds a featured image, so the media table is as large as the catalogue.
        jdbc.update(
                "INSERT INTO catalogue.game_featured_media (game_id, media_role, media_kind, image_reference, width, height, transparent, source_name, source_url, observed_at) SELECT md5('game-' || n)::uuid, 'image', 'artwork', 'ar' || n, 1920, 1080, false, 'IGDB', 'https://www.igdb.com/games/scale-game-' || n, now() FROM generate_series(1, ?) n",
                rows);
        jdbc.execute("ANALYZE catalogue.game_featured_media");
        jdbc.execute("ANALYZE catalogue.game_snapshot");
        jdbc.execute("ANALYZE catalogue.release_snapshot");
        // Every game holds Want to Play and Visits, so the plan probes the attention evidence at
        // full
        // size (ADR-0041).
        jdbc.update(
                "INSERT INTO catalogue.game_attention_evidence (game_id, want_to_play, visits, source_name, observed_at) SELECT md5('game-' || n)::uuid, ((n % 991) + 1) / 1000000.0, ((n % 983) + 1) / 1000000.0, 'IGDB', now() FROM generate_series(1, ?) n",
                rows);
        // Forty monthly lists of fifty entries, ending with the ranked month: the editorial table
        // at
        // the size years of monthly loading reach.
        jdbc.update(
                "INSERT INTO catalogue.editorial_attention_list (list_id, range_from, range_to, prompt_version, loaded_at) SELECT md5('list-' || m)::uuid, (DATE '2026-08-01' - make_interval(months => m))::date, ((DATE '2026-08-01' - make_interval(months => m - 1))::date - 1), 'editorial-anticipation@1', now() FROM generate_series(0, 39) m");
        jdbc.update(
                "INSERT INTO catalogue.editorial_attention_entry (list_id, game_id, entry_rank, score, file_title) SELECT md5('list-' || m)::uuid, md5('game-' || (m * 50 + n))::uuid, n, 101 - n, 'Scale ' || n FROM generate_series(0, 39) m, generate_series(1, 50) n");
        jdbc.execute("ANALYZE catalogue.game_featured_evidence");
        jdbc.execute("ANALYZE catalogue.game_attention_evidence");
        jdbc.execute("ANALYZE catalogue.editorial_attention_entry");
        jdbc.execute("ANALYZE catalogue.editorial_attention_list");
        // The stored attention of the whole fixture, in one pass instead of the step's batches.
        jdbc.update(
                """
                UPDATE catalogue.attention_scale
                SET (hype_level, want_level, visit_level) =
                    (SELECT hype_level, want_level, visit_level
                     FROM catalogue.strongest_attention_levels(0.5))
                """);
        jdbc.update("DELETE FROM catalogue.release_attention");
        jdbc.update(
                "INSERT INTO catalogue.release_attention SELECT * FROM catalogue.release_attentions(NULL)");
        jdbc.execute("ANALYZE catalogue.release_attention");
    }

    private static boolean annualListLoaded(JdbcTemplate jdbc, int year) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM catalogue.editorial_attention_list WHERE annual AND NOT spanish AND range_from = make_date(?, 1, 1))",
                        Boolean.class,
                        year));
    }

    /** The adapter's SQL with literal parameters, so EXPLAIN plans exactly what it runs. */
    private static String pageSql(FeaturedReleaseReadPort.Criteria criteria, boolean listed) {
        String periodStart = criteria.periodStart().toString();
        String periodEnd = criteria.periodEnd().toString();
        return JdbcFeaturedReleaseReadAdapter.pageSql(criteria, listed)
                .replace(":genreLimit", "2")
                .replace(":publicationId", "'" + PUBLICATION_ID + "'")
                .replace(":rangeFrom", "'" + periodStart + "'")
                .replace(":rangeTo", "'" + periodEnd + "'")
                .replace(":attentionFrom", "'" + periodStart + "'")
                .replace(":attentionTo", "'" + periodEnd + "'")
                // The approved attention weights, as the adapter binds them by default.
                .replace(":attentionHypeWeight", "1.0")
                .replace(":attentionWantToPlayWeight", "1.0")
                .replace(":attentionVisitsWeight", "1.0")
                .replace(":attentionEditorialWeight", "0.5")
                .replace(":attentionInheritedShare", "0.5")
                .replace(":attentionReReleaseShare", "0.5")
                .replace(":evaluatedOn", "'" + criteria.evaluatedOn() + "'")
                .replace(":releaseGroupLimit", "25")
                .replace(":limit", Integer.toString(criteria.limit()));
    }

    private static JsonNode explain(JdbcTemplate jdbc, String sql) {
        String json =
                jdbc.queryForObject("EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + sql, String.class);
        return OBJECT_MAPPER.readTree(json).get(0);
    }

    private static void recordPlan(int rows, String period, JsonNode plan) throws Exception {
        Path directory = Files.createDirectories(Path.of("target", "query-plans"));
        Path output = directory.resolve("featured-" + rows + "-" + period + ".json");
        Files.writeString(
                output, OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(plan));
        System.out.printf(
                "Featured %s: rows=%d, executionMs=%s, sharedHitBlocks=%s, plan=%s%n",
                period,
                rows,
                plan.path("Execution Time"),
                plan.path("Plan").path("Shared Hit Blocks"),
                output);
    }

    private static List<String> indexNames(JsonNode plan) {
        return nodes(plan).stream()
                .map(node -> node.path("Index Name"))
                .filter(JsonNode::isString)
                .map(JsonNode::stringValue)
                .toList();
    }

    private static List<String> sequentialScans(JsonNode plan) {
        return nodes(plan).stream()
                .filter(node -> "Seq Scan".equals(node.path("Node Type").stringValue()))
                .map(node -> node.path("Relation Name").stringValue())
                .toList();
    }

    private static List<JsonNode> nodes(JsonNode explain) {
        List<JsonNode> result = new ArrayList<>();
        collect(explain.path("Plan"), result);
        return result;
    }

    private static void collect(JsonNode node, List<JsonNode> result) {
        result.add(node);
        node.path("Plans").forEach(child -> collect(child, result));
    }
}
