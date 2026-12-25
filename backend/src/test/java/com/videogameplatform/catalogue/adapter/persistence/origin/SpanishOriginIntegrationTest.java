package com.videogameplatform.catalogue.adapter.persistence.origin;

import static org.assertj.core.api.Assertions.assertThat;

import com.videogameplatform.catalogue.adapter.persistence.synchronization.JdbcCatalogueSynchronizationStore;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Justification;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.OriginBasis;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.OriginDecision;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.OriginStatus;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.PageRequest;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Studio;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.StudioFilter;
import com.videogameplatform.catalogue.application.origin.internal.SpanishOriginService;
import com.videogameplatform.catalogue.application.synchronization.CatalogueSynchronizationReport;
import com.videogameplatform.catalogue.application.synchronization.CatalogueSynchronizationRequest;
import com.videogameplatform.catalogue.application.synchronization.SynchronizationOutcome;
import com.videogameplatform.catalogue.application.synchronization.internal.CatalogueSynchronizationService;
import com.videogameplatform.catalogue.application.synchronization.internal.CoverSelectionPolicy;
import com.videogameplatform.catalogue.application.synchronization.internal.SynchronizationPolicy;
import com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderCallStatistics;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderFailureCode;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderReleaseSignal;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderRequestException;
import com.videogameplatform.catalogue.application.synchronization.port.ProviderWorkType;
import com.videogameplatform.catalogue.application.synchronization.port.SynchronizationProgress;
import com.videogameplatform.catalogue.domain.CountryCode;
import com.videogameplatform.catalogue.domain.ReleaseDate;
import com.videogameplatform.catalogue.domain.ReleaseStage;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PostgreSQL evidence for #614: synchronization, the catch-up of older studios, the operator's
 * corrections and decisions, and the stored classification every public read filters by.
 */
class SpanishOriginIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-12-25T08:00:00Z");
    private static final CatalogueSynchronizationRequest WINDOW =
            new CatalogueSynchronizationRequest(
                    LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-31"));
    private static final PageRequest FIRST = new PageRequest(1, 20);
    private static final Justification WHY =
            Justification.of("Su sede está en España.", "https://example.com/estudio");
    private static final int SPAIN = 724;
    private static final int DENMARK = 208;

    private JdbcTemplate jdbc;
    private JdbcCatalogueSynchronizationStore synchronization;
    private SpanishOriginEvidence evidence;
    private FixtureProvider provider;
    private Instant now = NOW;

    @BeforeEach
    void database() throws Exception {
        String database = PostgreSqlTestDatabase.isolatedDatabaseName("spanish_origin");
        PostgreSqlTestDatabase.createDatabase(database);
        Flyway.configure()
                .dataSource(
                        PostgreSqlTestDatabase.adminUrl(database),
                        PostgreSqlTestDatabase.migratorUsername(),
                        PostgreSqlTestDatabase.migratorPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        // The runtime role, so the test also proves its privileges on the new tables.
        var dataSource =
                new DriverManagerDataSource(
                        PostgreSqlTestDatabase.runtimeUrl(database),
                        PostgreSqlTestDatabase.runtimeUsername(),
                        PostgreSqlTestDatabase.runtimePassword());
        jdbc = new JdbcTemplate(dataSource);
        var transaction = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        synchronization =
                new JdbcCatalogueSynchronizationStore(
                        new NamedParameterJdbcTemplate(jdbc), transaction, "IGDB", gameId -> {});
        evidence =
                new SpanishOriginService(
                        new JdbcSpanishOriginStore(
                                new NamedParameterJdbcTemplate(jdbc), transaction),
                        Clock.fixed(NOW, ZoneId.of("Europe/Madrid")));
        provider = new FixtureProvider();
    }

    @Test
    void anyCreditedDeveloperFromSpainClassifiesTheGameAndAPublisherNever() {
        provider.game("1", "Spanish studio", List.of(studio("10", SPAIN)), List.of());
        provider.game(
                "2",
                "International codevelopment",
                List.of(studio("20", DENMARK), studio("10", SPAIN)),
                List.of());
        provider.game(
                "3",
                "Spanish publisher only",
                List.of(studio("20", DENMARK)),
                List.of(studio("30", SPAIN)));
        provider.game("4", "Unknown studio", List.of(studio("40", null)), List.of());
        provider.game("5", "No credits", List.of(), List.of(studio("30", SPAIN)));
        provider.game(
                "6",
                "Develops and publishes",
                List.of(studio("30", SPAIN)),
                List.of(studio("30", SPAIN)));

        assertThat(synchronize().outcome()).isEqualTo(SynchronizationOutcome.SUCCEEDED);

        assertThat(spanishTitles())
                .containsExactly(
                        "Develops and publishes", "International codevelopment", "Spanish studio");
        assertThat(origin("3")).isEqualTo(OriginStatus.NOT_SPANISH);
        assertThat(origin("4")).isEqualTo(OriginStatus.UNKNOWN);
        assertThat(origin("5")).isEqualTo(OriginStatus.UNKNOWN);
        assertProjectionMatchesThePolicy();

        // Repeating the run changes neither the classification nor the published revision.
        String version = version();
        assertThat(synchronize().outcome()).isEqualTo(SynchronizationOutcome.SUCCEEDED);
        assertThat(version()).isEqualTo(version);
        assertThat(spanishTitles()).hasSize(3);
    }

    @Test
    void providerCorrectionsMoveGamesAndAMissingCountryKeepsTheLastOne() {
        provider.game("1", "Relocated", List.of(studio("10", DENMARK)), List.of());
        synchronize();
        assertThat(spanishTitles()).isEmpty();
        String before = version();

        provider.game("1", "Relocated", List.of(studio("10", SPAIN)), List.of());
        synchronize();
        assertThat(spanishTitles()).containsExactly("Relocated");
        assertThat(version()).isNotEqualTo(before);

        // The provider stops stating the country: an absence never destroys valid evidence.
        provider.game("1", "Relocated", List.of(studio("10", null)), List.of());
        synchronize();
        assertThat(spanishTitles()).containsExactly("Relocated");

        // The credit itself moves to another studio.
        provider.game("1", "Relocated", List.of(studio("20", DENMARK)), List.of());
        synchronize();
        assertThat(spanishTitles()).isEmpty();
        assertProjectionMatchesThePolicy();
    }

    @Test
    void aStudioCorrectionReachesEveryGameSurvivesSynchronizationAndCanBeWithdrawn() {
        provider.game("1", "First", List.of(studio("10", null)), List.of());
        provider.game("2", "Second", List.of(studio("10", null), studio("20", DENMARK)), List.of());
        provider.game("3", "Other", List.of(studio("20", DENMARK)), List.of());
        synchronize();
        String before = version();

        Studio corrected = evidence.correctCountry(company("10"), SPAIN, WHY).orElseThrow();
        assertThat(corrected.providerCountry()).isEmpty();
        assertThat(corrected.effectiveCountry()).contains(SPAIN);
        assertThat(corrected.correction().orElseThrow().correctedAt()).isEqualTo(NOW);
        assertThat(spanishTitles()).containsExactly("First", "Second");
        assertThat(version()).isNotEqualTo(before);

        // The provider now states another country: it is recorded apart and does not win.
        provider.game("1", "First", List.of(studio("10", DENMARK)), List.of());
        provider.game(
                "2", "Second", List.of(studio("10", DENMARK), studio("20", DENMARK)), List.of());
        synchronize();
        assertThat(spanishTitles()).containsExactly("First", "Second");
        assertThat(evidence.studio(company("10"), FIRST).orElseThrow().studio().providerCountry())
                .contains(DENMARK);
        assertProjectionMatchesThePolicy();

        // A new Game of the corrected studio is classified on arrival.
        provider.game("4", "Fourth", List.of(studio("10", DENMARK)), List.of());
        synchronize();
        assertThat(spanishTitles()).containsExactly("First", "Fourth", "Second");

        assertThat(evidence.removeCorrection(company("10"))).isTrue();
        assertThat(evidence.removeCorrection(company("10"))).isTrue();
        assertThat(spanishTitles()).isEmpty();
        assertThat(evidence.removeCorrection(UUID.randomUUID().toString())).isFalse();
        assertThat(evidence.correctCountry(UUID.randomUUID().toString(), SPAIN, WHY)).isEmpty();
    }

    @Test
    void correctingOneStudioNeverHidesAnotherSpanishDeveloper() {
        provider.game("1", "Shared", List.of(studio("10", SPAIN), studio("20", SPAIN)), List.of());
        synchronize();

        evidence.correctCountry(company("10"), DENMARK, WHY).orElseThrow();
        assertThat(spanishTitles()).containsExactly("Shared");

        evidence.correctCountry(company("20"), DENMARK, WHY).orElseThrow();
        assertThat(spanishTitles()).isEmpty();
        assertProjectionMatchesThePolicy();
    }

    @Test
    void aGameDecisionPrevailsOverStudiosAndReturnsToAutomatic() {
        provider.game("1", "Spanish division", List.of(studio("20", DENMARK)), List.of());
        provider.game("2", "Ported in Spain", List.of(studio("10", SPAIN)), List.of());
        provider.game("3", "Automatic", List.of(studio("10", SPAIN)), List.of());
        synchronize();

        var included = evidence.decide(game("1"), OriginDecision.INCLUDE, WHY).orElseThrow();
        assertThat(included.game().basis()).isEqualTo(OriginBasis.GAME_EXCEPTION);
        assertThat(included.decision().orElseThrow().why()).isEqualTo(WHY);
        evidence.decide(game("2"), OriginDecision.EXCLUDE, WHY).orElseThrow();
        assertThat(spanishTitles()).containsExactly("Automatic", "Spanish division");

        // Neither a later synchronization nor a studio correction overrides the decision.
        provider.game("1", "Spanish division", List.of(studio("30", DENMARK)), List.of());
        synchronize();
        evidence.correctCountry(company("10"), SPAIN, WHY).orElseThrow();
        assertThat(spanishTitles()).containsExactly("Automatic", "Spanish division");
        assertProjectionMatchesThePolicy();
        assertThat(evidence.decisions(FIRST).items())
                .extracting(decided -> decided.game().title())
                .containsExactlyInAnyOrder("Spanish division", "Ported in Spain");

        assertThat(evidence.removeDecision(game("1"))).isTrue();
        assertThat(evidence.removeDecision(game("2"))).isTrue();
        assertThat(spanishTitles()).containsExactly("Automatic", "Ported in Spain");
        assertThat(evidence.removeDecision(UUID.randomUUID().toString())).isFalse();
        assertThat(evidence.decide(UUID.randomUUID().toString(), OriginDecision.INCLUDE, WHY))
                .isEmpty();
    }

    @Test
    void theCatchUpClassifiesOlderGamesResumesAndStopsWhenEveryStudioIsObserved() {
        for (int id = 1; id <= 3; id++) {
            provider.game("" + id, "Older " + id, List.of(studio("1" + id, null)), List.of());
        }
        synchronize();
        // Studios stored before this capability have no observation, and their Games fall outside
        // the requested window.
        jdbc.update("UPDATE catalogue.company SET origin_observed_at = NULL");
        provider.works.clear();
        provider.companies.put("11", Optional.of(new CountryCode(SPAIN)));
        provider.companies.put("13", Optional.of(new CountryCode(DENMARK)));

        provider.companyFailure = true;
        var interrupted = synchronize();
        assertThat(interrupted.outcome()).isEqualTo(SynchronizationOutcome.SUCCEEDED);
        assertThat(spanishTitles()).isEmpty();
        assertThat(evidence.overview().studiosPendingObservation()).isEqualTo(3);

        provider.companyFailure = false;
        String before = version();
        synchronize();
        assertThat(spanishTitles()).containsExactly("Older 1");
        assertThat(version()).isNotEqualTo(before);
        // A studio the provider no longer returns counts as asked, so the catch-up ends.
        assertThat(evidence.overview().studiosPendingObservation()).isZero();
        assertProjectionMatchesThePolicy();

        int requests = provider.companyRequests;
        String settled = version();
        synchronize();
        assertThat(provider.companyRequests).isEqualTo(requests);
        assertThat(version()).isEqualTo(settled);

        // A month later the answer is old: a later absence keeps the country, a new one replaces
        // it.
        now = NOW.plus(Duration.ofDays(31));
        provider.companies.remove("11");
        provider.companies.put("12", Optional.of(new CountryCode(SPAIN)));
        synchronize();
        assertThat(provider.companyRequests).isEqualTo(requests + 1);
        assertThat(spanishTitles()).containsExactly("Older 1", "Older 2");
    }

    @Test
    void theOperatorFindsStudiosByNameAndEvidence() {
        provider.game(
                "1",
                "Awaited",
                90L,
                List.of(new Credit("10", "Árbol Beluga Studio", null)),
                List.of());
        provider.game(
                "2", "Quiet", 5L, List.of(new Credit("20", "Beluga Norte", SPAIN)), List.of());
        provider.game("3", "Foreign", null, List.of(new Credit("30", "Zeta", DENMARK)), List.of());
        provider.game(
                "4",
                "Published",
                null,
                List.of(new Credit("30", "Zeta", DENMARK)),
                List.of(new Credit("99", "Only a publisher", SPAIN)));
        synchronize();
        evidence.correctCountry(company("30"), DENMARK, WHY).orElseThrow();

        // Ordered by the most anticipated Game; a publisher is not a studio.
        assertThat(names(Optional.empty(), StudioFilter.ALL))
                .containsExactly("Árbol Beluga Studio", "Beluga Norte", "Zeta");
        assertThat(names(Optional.of("arbol"), StudioFilter.ALL))
                .containsExactly("Árbol Beluga Studio");
        assertThat(names(Optional.of("studio belu"), StudioFilter.ALL))
                .containsExactly("Árbol Beluga Studio");
        assertThat(names(Optional.of("beluga"), StudioFilter.MISSING_COUNTRY))
                .containsExactly("Árbol Beluga Studio");
        assertThat(names(Optional.empty(), StudioFilter.CORRECTED)).containsExactly("Zeta");
        assertThat(names(Optional.empty(), StudioFilter.SPANISH)).containsExactly("Beluga Norte");

        var second = evidence.studios(Optional.empty(), StudioFilter.ALL, new PageRequest(2, 2));
        assertThat(second.items()).extracting(Studio::name).containsExactly("Zeta");
        assertThat(second.totalItems()).isEqualTo(3);
        assertThat(second.totalPages()).isEqualTo(2);
        var games = evidence.studio(company("30"), new PageRequest(1, 1)).orElseThrow();
        assertThat(games.studio().developedGames()).isEqualTo(2);
        assertThat(games.games().totalItems()).isEqualTo(2);
        assertThat(games.games().items())
                .singleElement()
                .satisfies(
                        game -> {
                            assertThat(game.title()).isEqualTo("Foreign");
                            assertThat(game.firstReleaseYear()).contains(2026);
                        });
        assertThat(evidence.studio(company("99"), FIRST)).isEmpty();

        var overview = evidence.overview();
        assertThat(overview.studios()).isEqualTo(3);
        assertThat(overview.studiosWithoutCountry()).isEqualTo(1);
        assertThat(overview.correctedStudios()).isEqualTo(1);
        assertThat(overview.spanishGames()).isEqualTo(1);
        assertThat(overview.decidedGames()).isZero();
    }

    /** PostgreSQL classifies sets and the policy explains one Game; both must always agree. */
    private void assertProjectionMatchesThePolicy() {
        List<String> stored =
                jdbc.queryForList("SELECT game_id::text FROM catalogue.spanish_game", String.class);
        for (String id :
                jdbc.queryForList("SELECT game_id::text FROM catalogue.game", String.class)) {
            assertThat(evidence.game(id).orElseThrow().game().status())
                    .as(id)
                    .satisfies(
                            origin ->
                                    assertThat(origin == OriginStatus.SPANISH)
                                            .isEqualTo(stored.contains(id)));
        }
    }

    private List<String> names(Optional<String> name, StudioFilter filter) {
        return evidence.studios(name, filter, FIRST).items().stream().map(Studio::name).toList();
    }

    private OriginStatus origin(String providerId) {
        return evidence.game(game(providerId)).orElseThrow().game().status();
    }

    private List<String> spanishTitles() {
        return jdbc.queryForList(
                "SELECT canonical_title FROM catalogue.spanish_game JOIN catalogue.game_snapshot"
                        + " USING (game_id) ORDER BY canonical_title",
                String.class);
    }

    private String version() {
        return jdbc.queryForObject(
                "SELECT catalogue_version FROM catalogue.catalogue_publication WHERE is_current",
                String.class);
    }

    private String game(String providerId) {
        return synchronization.loadGame(providerId, 25).orElseThrow().gameId().toString();
    }

    private String company(String providerId) {
        return jdbc.queryForObject(
                "SELECT company_id::text FROM catalogue.company_external_reference"
                        + " WHERE provider = 'IGDB' AND provider_id = ?",
                String.class,
                providerId);
    }

    private CatalogueSynchronizationReport synchronize() {
        return new CatalogueSynchronizationService(
                        synchronization,
                        provider,
                        Clock.fixed(now, ZoneId.of("Europe/Madrid")),
                        new SynchronizationPolicy(10, 25, 50, Duration.ofMinutes(30)),
                        new CoverSelectionPolicy(
                                "/assets/covers/fallback.svg", "VideoGame Platform"),
                        SynchronizationProgress.NONE)
                .synchronize(WINDOW);
    }

    private static Credit studio(String id, Integer country) {
        return new Credit(id, "Studio " + id, country);
    }

    private record Credit(String id, String name, Integer country) {
        CatalogueProviderPort.ProviderCompany company() {
            return new CatalogueProviderPort.ProviderCompany(
                    id, name, Optional.ofNullable(country).map(CountryCode::new));
        }
    }

    private static final class FixtureProvider implements CatalogueProviderPort {
        final Map<String, ProviderWork> works = new TreeMap<>();
        final Map<String, Optional<CountryCode>> companies = new HashMap<>();
        boolean companyFailure;
        int companyRequests;

        void game(String id, String title, List<Credit> developers, List<Credit> publishers) {
            game(id, title, null, developers, publishers);
        }

        void game(
                String id,
                String title,
                Long hypes,
                List<Credit> developers,
                List<Credit> publishers) {
            LocalDate day = LocalDate.parse("2026-12-10");
            works.put(
                    id,
                    new ProviderWork(
                            id,
                            title,
                            ProviderWorkType.MAIN_GAME,
                            NOW,
                            Optional.empty(),
                            List.of(),
                            Optional.empty(),
                            List.of(
                                    new ProviderRelease(
                                            "9" + id,
                                            new ProviderPlatform("6", "Windows PC", "win"),
                                            Optional.of(new ProviderRegion("8", "worldwide")),
                                            new ReleaseDate.Day(day),
                                            ProviderReleaseSignal.NONE,
                                            ReleaseStage.FULL_RELEASE)),
                            List.of(),
                            Optional.of(
                                    new ProviderFeaturedEvidence(
                                            Optional.of(day), false, Optional.ofNullable(hypes))),
                            Optional.of(
                                    new ProviderGameDetails(
                                            Optional.empty(),
                                            developers.stream().map(Credit::company).toList(),
                                            publishers.stream().map(Credit::company).toList(),
                                            List.of(),
                                            List.of()))));
        }

        @Override
        public String providerName() {
            return "IGDB";
        }

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public ReleasePage releaseGames(LocalDate from, LocalDate to, long after, int limit) {
            List<String> page =
                    works.keySet().stream().filter(id -> Long.parseLong(id) > after).toList();
            return new ReleasePage(
                    page,
                    page.size(),
                    page.isEmpty() ? after : Long.parseLong(page.getLast()),
                    true,
                    ProviderCallStatistics.none());
        }

        @Override
        public ProviderWorkBatch fetchWorks(List<String> ids) {
            return new ProviderWorkBatch(
                    new ArrayList<>(ids.stream().map(works::get).filter(Objects::nonNull).toList()),
                    ProviderCallStatistics.none());
        }

        @Override
        public CompanyOriginBatch companyOrigins(List<String> ids) {
            companyRequests++;
            if (companyFailure) {
                throw new ProviderRequestException(
                        ProviderFailureCode.PROVIDER_UNAVAILABLE, ProviderCallStatistics.none());
            }
            Map<String, Optional<CountryCode>> origins = new HashMap<>(companies);
            origins.keySet().retainAll(ids);
            return new CompanyOriginBatch(origins, ProviderCallStatistics.none());
        }

        @Override
        public AttentionBatch attention(List<String> ids) {
            return new AttentionBatch(Map.of(), ProviderCallStatistics.none());
        }

        @Override
        public LogoBatch logos(List<String> ids) {
            return new LogoBatch(Map.of(), ProviderCallStatistics.none());
        }
    }
}
