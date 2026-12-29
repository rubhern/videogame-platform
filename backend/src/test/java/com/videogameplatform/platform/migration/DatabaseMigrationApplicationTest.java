package com.videogameplatform.platform.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.videogameplatform.test.PostgreSqlTestDatabase;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

@Execution(ExecutionMode.SAME_THREAD)
class DatabaseMigrationApplicationTest {

    @Test
    void appliesProductionMigrationsWithTheDedicatedActorAndReportsTheCurrentVersion()
            throws SQLException {
        String databaseName = PostgreSqlTestDatabase.isolatedDatabaseName("deployment_migration");
        PostgreSqlTestDatabase.createDatabase(databaseName);
        var outputBytes = new ByteArrayOutputStream();

        String migrationVersion;
        try (var output = new PrintStream(outputBytes, true, StandardCharsets.UTF_8)) {
            migrationVersion =
                    DatabaseMigrationApplication.run(
                            Map.of(
                                    "APPLICATION_MIGRATION_DB_URL",
                                    PostgreSqlTestDatabase.adminUrl(databaseName),
                                    "APPLICATION_MIGRATION_DB_USERNAME",
                                    PostgreSqlTestDatabase.migratorUsername(),
                                    "APPLICATION_MIGRATION_DB_PASSWORD",
                                    PostgreSqlTestDatabase.migratorPassword()),
                            output);
        }

        assertThat(migrationVersion).matches("[0-9]+(?:\\.[0-9]+)*");
        assertThat(outputBytes.toString(StandardCharsets.UTF_8))
                .isEqualTo(
                        DatabaseMigrationApplication.MIGRATION_VERSION_PREFIX
                                + migrationVersion
                                + System.lineSeparator());

        try (Connection connection = PostgreSqlTestDatabase.adminConnection(databaseName);
                Statement statement = connection.createStatement()) {
            assertThat(
                            singleInt(
                                    statement,
                                    "SELECT count(*) FROM flyway_schema_history WHERE success"))
                    .isEqualTo(68);
            assertThat(
                            singleString(
                                    statement,
                                    "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1"))
                    .isEqualTo(migrationVersion);
        }

        try (Connection connection = PostgreSqlTestDatabase.runtimeConnection(databaseName);
                Statement statement = connection.createStatement()) {
            assertThat(singleInt(statement, "SELECT count(*) FROM catalogue.game")).isZero();
        }
    }

    @Test
    void splitsAnnualOverridesOnceWithoutChangingTheirProvenance() throws SQLException {
        String database = PostgreSqlTestDatabase.isolatedDatabaseName("annual_indie_upgrade");
        PostgreSqlTestDatabase.createDatabase(database);
        var configuration =
                org.flywaydb.core.Flyway.configure()
                        .dataSource(
                                PostgreSqlTestDatabase.adminUrl(database),
                                PostgreSqlTestDatabase.migratorUsername(),
                                PostgreSqlTestDatabase.migratorPassword())
                        .locations("classpath:db/migration");
        configuration.target("20261208.120000").load().migrate();
        try (var connection = PostgreSqlTestDatabase.runtimeConnection(database);
                var statement = connection.createStatement()) {
            statement.execute(
                    """
                    UPDATE catalogue.product_setting_revision SET revision = 2;
                    INSERT INTO catalogue.product_setting
                        (setting_key, setting_value, revision, changed_at, changed_by)
                    VALUES ('rankings.annual-igdb-minimum-ratings', 120, 1, now(), gen_random_uuid()),
                           ('rankings.annual-community-minimum-ratings', 4, 2, now(), gen_random_uuid())
                    """);
            var flyway = configuration.target("latest").load();
            flyway.migrate();
            assertThat(
                            singleInt(
                                    statement,
                                    """
                                    SELECT count(*) FROM catalogue.product_setting annual
                                    JOIN catalogue.product_setting indie
                                      USING (setting_value, revision, changed_at, changed_by)
                                    WHERE (annual.setting_key, indie.setting_key) IN (
                                        ('rankings.annual-igdb-minimum-ratings', 'rankings.annual-indie-igdb-minimum-ratings'),
                                        ('rankings.annual-community-minimum-ratings', 'rankings.annual-indie-community-minimum-ratings'))
                                    """))
                    .isEqualTo(2);
            statement.execute(
                    "DELETE FROM catalogue.product_setting WHERE setting_key='rankings.annual-indie-igdb-minimum-ratings'");
            flyway.migrate();
            assertThat(singleInt(statement, "SELECT count(*) FROM catalogue.product_setting"))
                    .isEqualTo(3);
        }
    }

    @Test
    void retiringTheWebPreferenceKeepsExistingEmailSubscriptions() throws SQLException {
        String database = PostgreSqlTestDatabase.isolatedDatabaseName("wishlist_notice_upgrade");
        PostgreSqlTestDatabase.createDatabase(database);
        var configuration =
                org.flywaydb.core.Flyway.configure()
                        .dataSource(
                                PostgreSqlTestDatabase.adminUrl(database),
                                PostgreSqlTestDatabase.migratorUsername(),
                                PostgreSqlTestDatabase.migratorPassword())
                        .locations("classpath:db/migration");
        configuration.target("20261204.120000").load().migrate();
        try (var connection = PostgreSqlTestDatabase.runtimeConnection(database);
                var statement = connection.createStatement()) {
            statement.execute(
                    """
                    INSERT INTO catalogue.wishlist_web_notice_opt_out (user_id)
                    VALUES ('00000000-0000-4000-8000-0000000000a1');
                    INSERT INTO catalogue.wishlist_email_subscription
                        (user_id, recipient, capability, accepted_at, notice_version)
                    VALUES ('00000000-0000-4000-8000-0000000000a1', 'alice@example.test',
                        gen_random_uuid(), now(), 'wishlist-launch-email-v1')
                    """);
        }
        assertThat(configuration.target("latest").load().migrate().migrationsExecuted)
                .isEqualTo(13);
        try (var connection = PostgreSqlTestDatabase.runtimeConnection(database);
                var statement = connection.createStatement()) {
            assertThat(
                            singleInt(
                                    statement,
                                    """
                    SELECT count(*) FROM pg_catalog.pg_class WHERE oid = to_regclass(
                        'catalogue.wishlist_web_notice_opt_out'
                    )
                    """))
                    .isZero();
            assertThat(
                            singleString(
                                    statement,
                                    "SELECT recipient FROM catalogue.wishlist_email_subscription"))
                    .isEqualTo("alice@example.test");
        }
    }

    @Test
    void profileSectionUpgradeWithdrawsAliasOnlyProfilesAndClearsPrivateSwitches()
            throws SQLException {
        String database = PostgreSqlTestDatabase.isolatedDatabaseName("profile_sections_upgrade");
        PostgreSqlTestDatabase.createDatabase(database);
        var configuration =
                org.flywaydb.core.Flyway.configure()
                        .dataSource(
                                PostgreSqlTestDatabase.adminUrl(database),
                                PostgreSqlTestDatabase.migratorUsername(),
                                PostgreSqlTestDatabase.migratorPassword())
                        .locations("classpath:db/migration");
        configuration.target("20261124.140000").load().migrate();
        try (var connection = PostgreSqlTestDatabase.runtimeConnection(database);
                var statement = connection.createStatement()) {
            statement.execute(
                    """
                    INSERT INTO identity.player_alias
                        (alias, user_id, chosen_at, revision, ever_published, published,
                         share_ratings, share_wishlist)
                    VALUES ('alias-only', gen_random_uuid(), now(), gen_random_uuid(), true, true, false, false),
                        ('private-switch', gen_random_uuid(), now(), gen_random_uuid(), false, false, true, false),
                        ('shared-profile', gen_random_uuid(), now(), gen_random_uuid(), true, true, false, true)
                    """);
        }
        assertThat(configuration.target("latest").load().migrate().migrationsExecuted)
                .isEqualTo(18);
        try (var connection = PostgreSqlTestDatabase.runtimeConnection(database);
                var statement = connection.createStatement()) {
            assertThat(
                            singleInt(
                                    statement,
                                    """
                    SELECT count(*) FROM identity.player_alias
                    WHERE alias IN ('alias-only','private-switch')
                      AND NOT published AND NOT share_ratings AND NOT share_wishlist
                    """))
                    .isEqualTo(2);
            assertThat(
                            singleInt(
                                    statement,
                                    """
                    SELECT count(*) FROM identity.player_alias
                    WHERE alias = 'alias-only' AND ever_published
                    """))
                    .isEqualTo(1);
            assertThat(
                            singleInt(
                                    statement,
                                    """
                    SELECT count(*) FROM identity.player_alias
                    WHERE alias = 'shared-profile' AND published AND share_wishlist
                    """))
                    .isEqualTo(1);
        }
    }

    @Test
    void forwardCorrectionRemovesVisitsAndPreservesGamesAndSelectedMedia() throws SQLException {
        String database = PostgreSqlTestDatabase.isolatedDatabaseName("featured_upgrade");
        PostgreSqlTestDatabase.createDatabase(database);
        org.flywaydb.core.Flyway.configure()
                .dataSource(
                        PostgreSqlTestDatabase.adminUrl(database),
                        PostgreSqlTestDatabase.migratorUsername(),
                        PostgreSqlTestDatabase.migratorPassword())
                .locations("classpath:db/migration")
                .target("20261003.160000")
                .load()
                .migrate();
        try (var connection = PostgreSqlTestDatabase.adminConnection(database);
                var statement = connection.createStatement()) {
            statement.execute(
                    "INSERT INTO catalogue.game VALUES ('30000000-0000-4000-8000-000000000151', now())");
            statement.execute(
                    "INSERT INTO catalogue.game_popularity VALUES ('30000000-0000-4000-8000-000000000151', 0.1, 'IGDB', NULL, now())");
            statement.execute(
                    "INSERT INTO catalogue.game_featured_media VALUES ('30000000-0000-4000-8000-000000000151', 'image', 'artwork', 'arupgrade', 1920, 1080, false, 'IGDB', 'https://www.igdb.com/games/upgrade', now())");
        }
        org.flywaydb.core.Flyway.configure()
                .dataSource(
                        PostgreSqlTestDatabase.adminUrl(database),
                        PostgreSqlTestDatabase.migratorUsername(),
                        PostgreSqlTestDatabase.migratorPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        try (var connection = PostgreSqlTestDatabase.runtimeConnection(database);
                var statement = connection.createStatement()) {
            assertThat(singleInt(statement, "SELECT count(*) FROM catalogue.game")).isEqualTo(1);
            assertThat(singleInt(statement, "SELECT count(*) FROM catalogue.game_featured_media"))
                    .isEqualTo(2);
            assertThat(
                            singleString(
                                    statement,
                                    "SELECT image_reference FROM catalogue.game_featured_media WHERE media_role = 'card_image'"))
                    .isEqualTo("arupgrade");
            assertThat(
                            singleInt(
                                    statement,
                                    "SELECT count(*) FROM catalogue.game_featured_evidence"))
                    .isZero();
            assertThat(
                            singleString(
                                    statement,
                                    "SELECT to_regclass('catalogue.game_popularity')::text"))
                    .isNull();
        }
    }

    @Test
    void localizationUpgradeCuratesStableReferencesAndPreservesOriginalsWithoutInference()
            throws SQLException {
        String database = PostgreSqlTestDatabase.isolatedDatabaseName("localization_upgrade");
        PostgreSqlTestDatabase.createDatabase(database);
        var configuration =
                org.flywaydb.core.Flyway.configure()
                        .dataSource(
                                PostgreSqlTestDatabase.adminUrl(database),
                                PostgreSqlTestDatabase.migratorUsername(),
                                PostgreSqlTestDatabase.migratorPassword())
                        .locations("classpath:db/migration", "classpath:db/dev-seed");
        configuration.target("20261004.120000").load().migrate();
        var jdbc =
                new org.springframework.jdbc.core.JdbcTemplate(
                        new org.springframework.jdbc.datasource.DriverManagerDataSource(
                                PostgreSqlTestDatabase.runtimeUrl(database),
                                PostgreSqlTestDatabase.runtimeUsername(),
                                PostgreSqlTestDatabase.runtimePassword()));
        jdbc.update(
                "INSERT INTO catalogue.genre(genre_id,code,display_name) VALUES ('10000000-0000-0000-0000-000000000001','igdb-12','Role-playing (RPG)'),('10000000-0000-0000-0000-000000000002','igdb-999','Unknown genre')");
        jdbc.update(
                "INSERT INTO catalogue.genre_external_reference(provider,provider_id,genre_id) VALUES ('IGDB','12','10000000-0000-0000-0000-000000000001'),('IGDB','999','10000000-0000-0000-0000-000000000002')");
        jdbc.update(
                "INSERT INTO catalogue.game_mode(game_mode_id,code,display_name) VALUES ('20000000-0000-0000-0000-000000000001','igdb-1','Single player')");
        jdbc.update(
                "INSERT INTO catalogue.game_mode_external_reference(provider,provider_id,game_mode_id) VALUES ('IGDB','1','20000000-0000-0000-0000-000000000001')");
        jdbc.update(
                "UPDATE catalogue.game_snapshot SET summary_kind='sourced',summary_text='Original English summary.',summary_language='en',summary_source_kind='external_provider',summary_source_name='IGDB',summary_source_entity_type='games' WHERE slug='death-stranding-2-on-the-beach'");
        var sources =
                jdbc.queryForList(
                        "SELECT game_id,summary_text,summary_language,summary_source_name FROM catalogue.game_snapshot ORDER BY game_id");
        var identities =
                jdbc.queryForList(
                        "SELECT * FROM catalogue.genre_external_reference ORDER BY provider_id");
        var revision =
                jdbc.queryForObject(
                        "SELECT catalogue_version FROM catalogue.catalogue_publication",
                        String.class);

        configuration.target("latest").load().migrate();

        assertThat(
                        jdbc.queryForList(
                                "SELECT game_id,summary_text,summary_language,summary_source_name FROM catalogue.game_snapshot ORDER BY game_id"))
                .isEqualTo(sources);
        assertThat(
                        jdbc.queryForList(
                                "SELECT * FROM catalogue.genre_external_reference ORDER BY provider_id"))
                .isEqualTo(identities);
        assertThat(
                        jdbc.queryForMap(
                                "SELECT display_name,source_label,label_origin FROM catalogue.genre WHERE code='igdb-12'"))
                .containsEntry("display_name", "Rol (RPG)")
                .containsEntry("source_label", "Role-playing (RPG)")
                .containsEntry("label_origin", "curated");
        assertThat(
                        jdbc.queryForMap(
                                "SELECT display_name,source_label,label_origin FROM catalogue.genre WHERE code='igdb-999'"))
                .containsEntry("display_name", "Unknown genre")
                .containsEntry("source_label", "Unknown genre")
                .containsEntry("label_origin", "source");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT display_name FROM catalogue.game_mode", String.class))
                .isEqualTo("Un jugador");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM catalogue.content_translation",
                                Integer.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM catalogue.game_summary_translation",
                                Integer.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT catalogue_version FROM catalogue.catalogue_publication",
                                String.class))
                .isNotEqualTo(revision);
    }

    @Test
    void migratingWishlistPositionsPreservesTheExistingOrder() throws SQLException {
        String database = PostgreSqlTestDatabase.isolatedDatabaseName("wishlist_order_upgrade");
        PostgreSqlTestDatabase.createDatabase(database);
        var configuration =
                org.flywaydb.core.Flyway.configure()
                        .dataSource(
                                PostgreSqlTestDatabase.adminUrl(database),
                                PostgreSqlTestDatabase.migratorUsername(),
                                PostgreSqlTestDatabase.migratorPassword())
                        .locations("classpath:db/migration");
        configuration.target("20261121.120000").load().migrate();
        try (var connection = PostgreSqlTestDatabase.adminConnection(database);
                var statement = connection.createStatement()) {
            statement.execute(
                    """
                INSERT INTO catalogue.game (game_id, created_at) VALUES
                    ('00000000-0000-4000-8000-000000000001', now()),
                    ('00000000-0000-4000-8000-000000000002', now());
                INSERT INTO catalogue.game_library_entry (user_id, game_id, wished_at, priority)
                VALUES
                    ('00000000-0000-4000-8000-000000000100', '00000000-0000-4000-8000-000000000001', now(), NULL),
                    ('00000000-0000-4000-8000-000000000100', '00000000-0000-4000-8000-000000000002', now(), 7);
                """);
        }
        assertThat(configuration.target("latest").load().migrate().migrationsExecuted)
                .isEqualTo(22);
        try (var connection = PostgreSqlTestDatabase.runtimeConnection(database);
                var statement = connection.createStatement()) {
            assertThat(
                            singleString(
                                    statement,
                                    """
                SELECT string_agg(right(game_id::text, 1), ',' ORDER BY position_key)
                FROM catalogue.game_library_entry
                """))
                    .isEqualTo("2,1");
            // #591: existing entries are wishes whose state changed when they were saved.
            assertThat(
                            singleInt(
                                    statement,
                                    """
                SELECT count(*) FROM catalogue.game_library_entry
                WHERE state = 'wished' AND state_changed_at = wished_at
                """))
                    .isEqualTo(2);
        }
    }

    @Test
    void deferredPolicyUpgradePreservesTheAppliedHistoricalMigrationAndCheckpoint()
            throws SQLException {
        String database = PostgreSqlTestDatabase.isolatedDatabaseName("historical_upgrade");
        PostgreSqlTestDatabase.createDatabase(database);
        var configuration =
                org.flywaydb.core.Flyway.configure()
                        .dataSource(
                                PostgreSqlTestDatabase.adminUrl(database),
                                PostgreSqlTestDatabase.migratorUsername(),
                                PostgreSqlTestDatabase.migratorPassword())
                        .locations("classpath:db/migration");
        configuration.target("20261023.120000").load().migrate();
        try (var connection = PostgreSqlTestDatabase.adminConnection(database);
                var statement = connection.createStatement()) {
            assertThat(
                            singleInt(
                                    statement,
                                    "SELECT checksum FROM flyway_schema_history WHERE version='20261023.120000'"))
                    .isEqualTo(1998861081);
            statement.execute(
                    """
                    INSERT INTO catalogue.historical_backfill
                        (backfill_id,execution_id,window_from,window_to,covered_months,state,
                         next_from,completed_months,started_at,activity_at)
                    VALUES ('30000000-0000-4000-8000-000000000246',
                            '30000000-0000-4000-8000-000000000247',
                            DATE '2017-03-01',DATE '2017-04-30','skip','stopped',
                            DATE '2017-04-01',1,now(),now())
                    """);
        }

        var flyway = configuration.target("latest").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(36);
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        try (var connection = PostgreSqlTestDatabase.runtimeConnection(database);
                var statement = connection.createStatement()) {
            assertThat(
                            singleString(
                                    statement,
                                    "SELECT next_from::text FROM catalogue.historical_backfill WHERE state='stopped' AND completed_months=1"))
                    .isEqualTo("2017-04-01");
            assertThat(
                            singleInt(
                                    statement,
                                    "SELECT count(*) FROM catalogue.deferred_synchronization_policy"))
                    .isZero();
        }
    }

    @Test
    void upgradesAppliedDeletionAdmissionWithoutRepairAndRequiresCompletionEvidence()
            throws SQLException {
        String database = PostgreSqlTestDatabase.isolatedDatabaseName("deletion_upgrade");
        PostgreSqlTestDatabase.createDatabase(database);
        var configuration =
                org.flywaydb.core.Flyway.configure()
                        .dataSource(
                                PostgreSqlTestDatabase.adminUrl(database),
                                PostgreSqlTestDatabase.migratorUsername(),
                                PostgreSqlTestDatabase.migratorPassword())
                        .locations("classpath:db/migration");
        configuration.target("20261028.120000").load().migrate();
        try (var connection = PostgreSqlTestDatabase.runtimeConnection(database);
                var statement = connection.createStatement()) {
            statement.execute(
                    """
                    INSERT INTO identity.account_deletion
                        (user_id,subject,request_id,receipt_hash,receipt_expires_at,
                         requested_at,state,next_attempt_at,completed_at)
                    SELECT gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
                           repeat(n::text,64), now() + interval '1 day', now(),
                           CASE WHEN n=1 THEN 'pending' ELSE 'complete' END, now(),
                           CASE WHEN n=2 THEN now() END
                    FROM generate_series(1,2) n
                    """);
        }
        var flyway = configuration.target("latest").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(33);
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        try (var connection = PostgreSqlTestDatabase.adminConnection(database);
                var statement = connection.createStatement()) {
            assertThat(
                            singleInt(
                                    statement,
                                    "SELECT checksum FROM flyway_schema_history WHERE version='20261028.120000'"))
                    .isEqualTo(-1818520783);
        }
        try (var connection = PostgreSqlTestDatabase.runtimeConnection(database);
                var statement = connection.createStatement()) {
            assertThat(
                            singleInt(
                                    statement,
                                    "SELECT count(*) FROM identity.account_deletion WHERE state='pending' AND completed_at IS NULL"))
                    .isEqualTo(2);
            assertThat(
                            singleInt(
                                    statement,
                                    "SELECT count(*) FROM identity.account_deletion WHERE receipt_hash IN (repeat('1',64), repeat('2',64))"))
                    .isEqualTo(2);
            assertThatThrownBy(
                            () ->
                                    statement.execute(
                                            "UPDATE identity.account_deletion SET state='complete', completed_at=now()"))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
            statement.execute(
                    "UPDATE identity.account_deletion SET ledger_digest=repeat('a',64), proof_digest=repeat('b',64), state='complete', completed_at=now()");
            assertThat(
                            singleInt(
                                    statement,
                                    "SELECT count(*) FROM identity.account_deletion WHERE state='complete'"))
                    .isEqualTo(2);
            statement.execute("INSERT INTO identity.deletion_executor (seen_at) VALUES (now())");
            assertThat(singleInt(statement, "SELECT count(*) FROM identity.deletion_executor"))
                    .isEqualTo(1);
        }
    }

    @Test
    void rejectsMissingMigrationConfigurationBeforeStartingFlyway() {
        try (var output = new PrintStream(new ByteArrayOutputStream())) {
            assertThatThrownBy(() -> DatabaseMigrationApplication.run(Map.of(), output))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage(
                            "Required migration configuration is missing: APPLICATION_MIGRATION_DB_URL");
        }
    }

    private static int singleInt(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }

    private static String singleString(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getString(1);
        }
    }
}
