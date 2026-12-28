package com.videogameplatform.catalogue.adapter.persistence.releases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.videogameplatform.catalogue.adapter.persistence.attention.JdbcStoredAttentionStore;
import com.videogameplatform.catalogue.application.attention.port.StoredAttentionStore.Scale;
import com.videogameplatform.catalogue.domain.AttentionLevels;
import com.videogameplatform.catalogue.domain.AttentionWeights;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * The attention Explorar catálogo stores (ATT-010) against real PostgreSQL: it repeats the formula
 * the ranged views apply, follows each signal that changes and survives a scale replacement.
 */
@Execution(ExecutionMode.SAME_THREAD)
class StoredAttentionIntegrationTest {

    private static final LocalDate DAY = LocalDate.of(2026, 9, 10);
    private static final String PUBLICATION = "00000000-0000-4000-8000-0000000000cc";
    private static final String PLATFORM = "10000000-0000-4000-8000-0000000000c1";
    private static final String EARLIER_PLATFORM = "10000000-0000-4000-8000-0000000000c2";
    private static final String REGION = "20000000-0000-4000-8000-0000000000c1";
    private static final AttentionWeights WEIGHTS = new AttentionWeights(2, 1, 0.5, 0.25, 0.75);

    private JdbcTemplate admin;
    private String runtimeUrl;
    private JdbcStoredAttentionStore store;
    private final Map<String, String> games = new LinkedHashMap<>();
    private int releaseSequence;

    @BeforeEach
    void prepareCatalogue() throws Exception {
        String database = PostgreSqlTestDatabase.isolatedDatabaseName("stored_attention");
        PostgreSqlTestDatabase.createDatabase(database);
        Flyway.configure()
                .dataSource(
                        PostgreSqlTestDatabase.adminUrl(database),
                        PostgreSqlTestDatabase.migratorUsername(),
                        PostgreSqlTestDatabase.migratorPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        admin =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                PostgreSqlTestDatabase.adminUrl(database),
                                PostgreSqlTestDatabase.adminUsername(),
                                PostgreSqlTestDatabase.adminPassword()));
        runtimeUrl = PostgreSqlTestDatabase.runtimeUrl(database);
        store = new JdbcStoredAttentionStore(runtime());
        seed();
    }

    @Test
    void repeatsTheFormulaOfTheRangedViewsForEverySignalAndExclusion() {
        store.replace(store.scale(), WEIGHTS, store.strongestLevels(WEIGHTS.inheritedShare()));
        settle();

        Map<String, BigDecimal> stored = stored();
        Map<String, BigDecimal> interests = interests();
        Map<String, BigDecimal> ranged = ranged();
        for (String signalled :
                List.of("strongest", "same signals", "re-release", "cancelled before", "derived")) {
            // Without a score, the provider block fills half of the ranged scale (ATT-009).
            assertThat(interests.get(signalled))
                    .as(signalled)
                    .isCloseTo(
                            ranged.get(signalled).multiply(BigDecimal.TWO),
                            within(new BigDecimal("0.0001")));
        }
        assertThat(interests).containsEntry("silent", null).containsEntry("early access", null);
        assertThat(stored.get("strongest")).isEqualByComparingTo("100");
        assertThat(stored.get("editorial only")).isEqualByComparingTo("180");
        // The annual score wins for a launch; a re-release only keeps the shorter list's.
        assertThat(stored.get("both lists")).isEqualByComparingTo("290");
        assertThat(stored.get("re-release listed")).isEqualByComparingTo("140");
        assertThat(stored).containsEntry("silent", null).containsEntry("early access", null);
        assertThat(stored.get("re-release")).isPositive().isLessThan(stored.get("same signals"));
        assertThat(stored.get("cancelled before")).isEqualByComparingTo(stored.get("same signals"));
        assertThat(stored.get("derived")).isPositive();
    }

    @Test
    void scoresAgainOnlyTheGamesWhoseSignalsChange() {
        store.replace(store.scale(), WEIGHTS, store.strongestLevels(WEIGHTS.inheritedShare()));
        settle();
        BigDecimal before = stored().get("same signals");

        // A synchronization that observes the same signals leaves nothing to do.
        admin.update("UPDATE catalogue.game_featured_evidence SET observed_at = now()");
        admin.update("UPDATE catalogue.game_attention_evidence SET observed_at = now()");
        assertThat(stale()).isZero();

        admin.update(
                "UPDATE catalogue.game_featured_evidence SET hypes = 900 WHERE game_id = ?::uuid",
                games.get("same signals"));
        assertThat(stale()).isEqualTo(1);
        assertThat(stored().get("same signals")).isEqualByComparingTo(before);
        assertThat(store.rescore(100)).isEqualTo(1);
        assertThat(stored().get("same signals")).isGreaterThan(before);
        assertThat(store.rescore(100)).isZero();
    }

    @Test
    void followsAnEditorialListWhenItIsLoadedMovedAndDeleted() {
        settle();
        assertThat(stored().get("editorial only")).isEqualByComparingTo("180");

        admin.update(
                "UPDATE catalogue.editorial_attention_list SET range_from = '2026-10-01', range_to = '2026-10-31' WHERE NOT annual");
        settle();
        assertThat(stored()).containsEntry("editorial only", null);

        admin.update("DELETE FROM catalogue.editorial_attention_list WHERE annual");
        settle();
        assertThat(stored()).containsEntry("both lists", null);
    }

    /** The stored interest is the general one: a Spanish list orders only its own views (ATT-009). */
    @Test
    void aListOfSpanishGamesNeverChangesTheStoredAttention() throws Exception {
        settle();
        Map<String, BigDecimal> platform = stored();
        Map<String, BigDecimal> catalogue = storedInCatalogue();

        admin.update(
                "INSERT INTO catalogue.editorial_attention_list (list_id, range_from, range_to, prompt_version, loaded_at, spanish) VALUES ('60000000-0000-4000-8000-0000000000c3', '2026-01-01', '2026-12-31', 'fixture', now(), true)");
        entry("silent", 3, 90);
        entry("same signals", 3, 100);
        entry("both lists", 3, 100);
        assertThat(stale()).isEqualTo(3);
        settle();

        assertThat(stored()).isEqualTo(platform);
        assertThat(storedInCatalogue()).isEqualTo(catalogue);

        // A catalogue that scored such a list before the function ignored it settles it again.
        admin.execute(
                new ClassPathResource(
                                "db/migration/V20261225_210000__keep_spanish_lists_out_of_stored_attention.sql")
                        .getContentAsString(StandardCharsets.UTF_8));
        assertThat(stale()).isEqualTo(3);
    }

    @Test
    void aNewScaleLeavesEveryGameToScoreAndAnOutdatedOneChangesNothing() {
        settle();
        Scale outdated = store.scale();
        store.replace(outdated, WEIGHTS, outdated.levels());
        assertThat(stale()).isEqualTo(games.size());

        store.replace(outdated, AttentionWeights.DEFAULT, new AttentionLevels(1, 1, 1));

        assertThat(store.scale().revision()).isEqualTo(outdated.revision() + 1);
        assertThat(store.scale().weights()).isEqualTo(WEIGHTS);
        // Bounded batches settle all of them, the games without signals too.
        assertThat(store.rescore(4)).isEqualTo(4);
        settle();
        assertThat(stale()).isZero();
        assertThat(stored()).containsEntry("silent", null);
    }

    @Test
    void skipsAGameAnotherWriterHoldsAndSettlesItLater() throws Exception {
        store.replace(store.scale(), WEIGHTS, store.scale().levels());
        try (var connection = PostgreSqlTestDatabase.adminConnection(databaseName());
                var statement =
                        connection.prepareStatement(
                                "SELECT 1 FROM catalogue.platform_game_presentation_revision"
                                        + " WHERE game_id = ?::uuid FOR UPDATE")) {
            connection.setAutoCommit(false);
            statement.setString(1, games.get("strongest"));
            statement.executeQuery();

            settle();

            assertThat(stale()).isEqualTo(1);
            connection.rollback();
        }
        assertThat(store.rescore(100)).isEqualTo(1);
    }

    @Test
    void asksForTheSignalsOnceAfterEachSynchronization() {
        assertThat(store.scale().signalsDue()).isTrue();
        store.confirm(store.scale());
        assertThat(store.scale().signalsDue()).isFalse();

        admin.update(
                """
                INSERT INTO catalogue.synchronization_run (run_id, provider, window_from, window_to,
                    started_at, completed_at, run_status, outcome_code)
                VALUES (gen_random_uuid(), 'IGDB', '2026-09-01', '2026-09-30',
                    now() - interval '1 minute', now(), 'succeeded', 'COMPLETED')
                """);

        assertThat(store.scale().signalsDue()).isTrue();
        store.confirm(store.scale());
        assertThat(store.scale().signalsDue()).isFalse();
    }

    @Test
    void theStrongestLevelsCountAParentAfterItsShare() {
        AttentionLevels half = store.strongestLevels(0.5);
        AttentionLevels all = store.strongestLevels(1);

        assertThat(half.hypes()).isEqualTo(Math.log(1 + 1000d));
        assertThat(all.hypes()).isEqualTo(Math.log(1 + 1600d));
        assertThat(half.wantToPlay()).isEqualTo(Math.log(1 + 2000d));
    }

    private void settle() {
        while (store.rescore(5) > 0) {
            // Each call is one bounded transaction, as in the background.
        }
    }

    private int stale() {
        return admin.queryForObject(
                """
                SELECT count(*) FROM catalogue.platform_game_presentation_revision
                WHERE scale_revision < (SELECT revision FROM catalogue.attention_scale)
                """,
                Integer.class);
    }

    /** What the platform's presentations store for the releases of {@link #DAY}. */
    private Map<String, BigDecimal> stored() {
        return byName(
                """
                SELECT game_id, attention FROM catalogue.platform_game_presentation
                WHERE platform_id = CAST(:platform AS uuid)
                  AND valid_from <= CAST(:attentionFrom AS date)
                  AND valid_until > CAST(:attentionFrom AS date)
                """);
    }

    /** What the presentations across every platform store on {@link #DAY}. */
    private Map<String, BigDecimal> storedInCatalogue() {
        return byName(
                """
                SELECT game_id, attention FROM catalogue.catalogue_game_presentation
                WHERE valid_from <= CAST(:attentionFrom AS date)
                  AND valid_until > CAST(:attentionFrom AS date)
                """);
    }

    /** The provider interest stored for the releases of {@link #DAY}. */
    private Map<String, BigDecimal> interests() {
        return byName(
                """
                SELECT rs.game_id, stored.interest AS attention
                FROM catalogue.release_snapshot rs
                LEFT JOIN catalogue.release_attention stored USING (publication_id, release_id)
                WHERE rs.platform_id = CAST(:platform AS uuid)
                  AND rs.exact_date = CAST(:attentionFrom AS date)
                """);
    }

    /** What a read of Spanish-developed games computes for the same releases on its request. */
    private Map<String, BigDecimal> ranged() {
        return byName(
                """
                WITH candidates AS (
                    SELECT game_id, exact_date, release_stage IN %s AS full_launch
                    FROM catalogue.release_snapshot
                    WHERE platform_id = CAST(:platform AS uuid)
                      AND exact_date = CAST(:attentionFrom AS date)
                ),
                %s
                SELECT game_id, attention FROM game_signal
                """
                        .formatted(
                                ReleaseAttentionSql.LAUNCH_STAGES,
                                ReleaseAttentionSql.spanishSignals("candidates")));
    }

    private Map<String, BigDecimal> byName(String sql) {
        Map<String, Object> parameters =
                new HashMap<>(ReleaseAttentionSql.parameters(DAY, DAY, WEIGHTS));
        parameters.put("platform", PLATFORM);
        parameters.put("publicationId", PUBLICATION);
        Map<String, BigDecimal> attention = new HashMap<>();
        new NamedParameterJdbcTemplate(admin)
                .query(
                        sql,
                        parameters,
                        (org.springframework.jdbc.core.RowCallbackHandler)
                                rs ->
                                        games.forEach(
                                                (name, id) -> {
                                                    try {
                                                        if (id.equals(rs.getString("game_id"))) {
                                                            attention.put(
                                                                    name,
                                                                    rs.getBigDecimal("attention"));
                                                        }
                                                    } catch (java.sql.SQLException failure) {
                                                        throw new IllegalStateException(failure);
                                                    }
                                                }));
        assertThat(attention).hasSize(games.size());
        return attention;
    }

    private void seed() {
        admin.update(
                "INSERT INTO catalogue.catalogue_publication (publication_id, catalogue_version, published_at, last_synchronized_at, source_kind, source_name, is_current) VALUES (?::uuid, 'stored-attention', now(), now(), 'product_curated', 'stored attention fixture', true)",
                PUBLICATION);
        admin.update(
                "INSERT INTO catalogue.platform (platform_id, code, display_name) VALUES (?::uuid, 'sa-platform', 'Presented'), (?::uuid, 'sa-earlier', 'Earlier')",
                PLATFORM,
                EARLIER_PLATFORM);
        admin.update(
                "INSERT INTO catalogue.region (region_id, code, display_name) VALUES (?::uuid, 'sa-world', 'Mundial')",
                REGION);
        admin.update(
                "INSERT INTO catalogue.editorial_attention_list (list_id, range_from, range_to, prompt_version, loaded_at) VALUES ('60000000-0000-4000-8000-0000000000c1', '2026-09-01', '2026-09-30', 'fixture', now()), ('60000000-0000-4000-8000-0000000000c2', '2026-01-01', '2026-12-31', 'fixture', now())");

        game("strongest", "full_release");
        signals("strongest", 1000, 0.002, 0.003, null, null, null);
        game("silent", "full_release");
        game("same signals", "full_release");
        signals("same signals", 200, 0.0004, 0.0006, null, null, null);
        game("re-release", "full_release");
        signals("re-release", 200, 0.0004, 0.0006, null, null, null);
        release("re-release", EARLIER_PLATFORM, "2020-01-01", "full_release", "released");
        game("cancelled before", "full_release");
        signals("cancelled before", 200, 0.0004, 0.0006, null, null, null);
        release("cancelled before", EARLIER_PLATFORM, "2020-01-01", "full_release", "cancelled");
        game("derived", "unknown");
        signals("derived", 5, null, 0.0001, 1600, 0.001, 0.002);
        game("early access", "early_access");
        signals("early access", 700, 0.001, 0.001, null, null, null);
        game("editorial only", "full_release");
        entry("editorial only", 1, 80);
        game("both lists", "full_release");
        entry("both lists", 1, 30);
        entry("both lists", 2, 90);
        game("re-release listed", "full_release");
        release("re-release listed", EARLIER_PLATFORM, "2021-01-01", "unknown", "released");
        entry("re-release listed", 1, 40);
        entry("re-release listed", 2, 95);
    }

    private void game(String name, String stage) {
        String id = "30000000-0000-4000-8000-%012d".formatted(games.size() + 1);
        games.put(name, id);
        admin.update(
                "INSERT INTO catalogue.game (game_id, created_at) VALUES (?::uuid, now())", id);
        admin.update(
                """
                INSERT INTO catalogue.game_snapshot
                    (publication_id, game_id, canonical_title, slug, cover_reference, cover_source,
                     cover_usage_mode, cover_alternative_text, cover_usage_status)
                VALUES (?::uuid, ?::uuid, ?, ?, '/assets/covers/fallback.svg', 'VideoGame Platform',
                        'product_owned', 'Stored attention fixture', 'approved')
                """,
                PUBLICATION,
                id,
                name,
                "stored-attention-" + games.size());
        release(name, PLATFORM, DAY.toString(), stage, "announced");
    }

    private void release(String game, String platform, String day, String stage, String status) {
        String id = "40000000-0000-4000-8000-%012d".formatted(++releaseSequence);
        admin.update(
                "INSERT INTO catalogue.game_release (release_id, game_id, created_at) VALUES (?::uuid, ?::uuid, now())",
                id,
                games.get(game));
        admin.update(
                """
                INSERT INTO catalogue.release_snapshot (publication_id, release_id, game_id,
                    platform_id, region_id, date_precision, exact_date, release_status,
                    release_stage, source_kind, source_name, source_entity_type,
                    last_synchronized_at, verification_level, review_status)
                VALUES (?::uuid, ?::uuid, ?::uuid, ?::uuid, ?::uuid, 'day', ?::date, ?, ?,
                    'external_provider', 'IGDB', 'release_date', now(), 'provider_only',
                    'not_required')
                """,
                PUBLICATION,
                id,
                games.get(game),
                platform,
                REGION,
                day,
                status,
                stage);
    }

    private void signals(
            String game,
            Integer hypes,
            Double wantToPlay,
            Double visits,
            Integer parentHypes,
            Double parentWantToPlay,
            Double parentVisits) {
        admin.update(
                "INSERT INTO catalogue.game_featured_evidence (game_id, hypes, eligible_product, source_name, observed_at) VALUES (?::uuid, ?, true, 'IGDB', now())",
                games.get(game),
                hypes);
        admin.update(
                "INSERT INTO catalogue.game_attention_evidence (game_id, want_to_play, visits, parent_hypes, parent_want_to_play, parent_visits, source_name, observed_at) VALUES (?::uuid, ?, ?, ?, ?, ?, 'IGDB', now())",
                games.get(game),
                wantToPlay,
                visits,
                parentHypes,
                parentWantToPlay,
                parentVisits);
    }

    private void entry(String game, int list, int score) {
        admin.update(
                """
                INSERT INTO catalogue.editorial_attention_entry
                    (list_id, game_id, entry_rank, score, file_title)
                SELECT list_id, ?::uuid, 1 + (SELECT count(*) FROM catalogue.editorial_attention_entry e
                    WHERE e.list_id = l.list_id), ?, 'Fixture'
                FROM catalogue.editorial_attention_list l
                WHERE list_id = ('60000000-0000-4000-8000-0000000000c' || ?)::uuid
                """,
                games.get(game),
                score,
                list);
    }

    private String databaseName() {
        return runtimeUrl.substring(runtimeUrl.lastIndexOf('/') + 1).replaceAll("\\?.*", "");
    }

    private NamedParameterJdbcTemplate runtime() {
        return new NamedParameterJdbcTemplate(
                new DriverManagerDataSource(
                        runtimeUrl,
                        PostgreSqlTestDatabase.runtimeUsername(),
                        PostgreSqlTestDatabase.runtimePassword()));
    }
}
