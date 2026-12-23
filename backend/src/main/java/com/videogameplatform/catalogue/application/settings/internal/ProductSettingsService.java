package com.videogameplatform.catalogue.application.settings.internal;

import com.videogameplatform.catalogue.application.administration.ManageProductSettings;
import com.videogameplatform.catalogue.application.releases.UpcomingHorizon;
import com.videogameplatform.catalogue.application.settings.CurrentProductSettings;
import com.videogameplatform.catalogue.application.settings.ProductSetting;
import com.videogameplatform.catalogue.application.settings.ProductSettings;
import com.videogameplatform.catalogue.application.settings.port.ProductSettingStore;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Framework-independent implementation of the product settings (#450, UC-024).
 *
 * <p>The store holds only operator overrides; every other setting takes its default, which is the
 * approved product value or, for the synchronization windows, the deployment's configured policy.
 * A stored value that no longer fits its setting, or a stored combination that breaks a
 * cross-setting rule, is ignored in favour of the defaults of that rule's settings, so a read never
 * fails and a valid operator choice is never overwritten by a restart or a deployment.
 */
// Modulith observability uses a class proxy for this bean, which exposes two use cases.
public class ProductSettingsService implements CurrentProductSettings, ManageProductSettings {

    /** Which scheduled acquisition policies this deployment registers. */
    public record ScheduledAcquisition(
            boolean enabled, boolean nearTermScheduled, boolean upcomingScheduled) {}

    private static final Set<ProductSetting> ATTENTION_PROVIDER_WEIGHTS =
            EnumSet.of(
                    ProductSetting.ATTENTION_HYPES_WEIGHT,
                    ProductSetting.ATTENTION_WANT_TO_PLAY_WEIGHT,
                    ProductSetting.ATTENTION_VISITS_WEIGHT);

    private static final Set<ProductSetting> INTEREST_THRESHOLDS =
            EnumSet.of(
                    ProductSetting.CALENDAR_LOW_INTEREST_HYPES,
                    ProductSetting.CALENDAR_MODERATE_INTEREST_HYPES,
                    ProductSetting.CALENDAR_HIGH_INTEREST_HYPES,
                    ProductSetting.CALENDAR_VERY_HIGH_INTEREST_HYPES);

    private final ProductSettingStore store;
    private final Clock clock;
    private final Map<ProductSetting, BigDecimal> defaults;
    private final ScheduledAcquisition acquisition;

    /**
     * @param deploymentDefaults the configured value of every setting without a fixed default
     * @throws IllegalArgumentException when a default is missing or invalid, so a misconfigured
     *     deployment refuses to start instead of serving an unvalidated value
     */
    public ProductSettingsService(
            ProductSettingStore store,
            Clock clock,
            Map<ProductSetting, BigDecimal> deploymentDefaults,
            ScheduledAcquisition acquisition) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.acquisition = Objects.requireNonNull(acquisition, "acquisition");
        EnumMap<ProductSetting, BigDecimal> resolved = new EnumMap<>(ProductSetting.class);
        for (ProductSetting setting : ProductSetting.values()) {
            BigDecimal value =
                    setting.fixedDefault().orElseGet(() -> deploymentDefaults.get(setting));
            if (!setting.admits(value)) {
                throw new IllegalArgumentException(
                        "The default of product setting " + setting.key() + " is invalid");
            }
            resolved.put(setting, value.stripTrailingZeros());
        }
        new ProductSettings(0, resolved);
        this.defaults = Map.copyOf(resolved);
    }

    @Override
    public ProductSettings current() {
        return resolve(store.read()).settings();
    }

    @Override
    public ProductSettings forRanking(List<String> scopes) {
        return resolve(store.readRanking(scopes)).settings();
    }

    @Override
    public Optional<Overview> rankingOverview(String scope) {
        if (scope.length() > 55 || !store.knownScope(scope)) return Optional.empty();
        return Optional.of(overview(resolve(store.readRanking(List.of(scope))), scope));
    }

    @Override
    public Overview overview() {
        return overview(resolve(store.read()));
    }

    @Override
    public UpdateOutcome update(long expectedRevision, List<Change> changes, String operatorId) {
        Objects.requireNonNull(operatorId, "operatorId");
        if (changes == null || changes.isEmpty() || changes.size() > MAX_CHANGES) {
            return new UpdateOutcome.ChangesInvalid();
        }
        Change first = changes.getFirst();
        if (first != null
                && first.key() != null
                && (first.key().startsWith("rankings.igdb.")
                        || first.key().startsWith("rankings.community."))) {
            return updateScope(
                    expectedRevision,
                    changes,
                    operatorId,
                    first.key().substring(first.key().lastIndexOf('.') + 1));
        }
        Resolution before = resolve(store.read());
        if (before.settings().revision() != expectedRevision) {
            return new UpdateOutcome.Stale(before.settings().revision());
        }

        Requested requested = requested(changes);
        if (requested.rejection() != null) {
            return requested.rejection();
        }

        EnumMap<ProductSetting, BigDecimal> after = new EnumMap<>(before.settings().values());
        requested
                .values()
                .forEach(
                        (setting, value) ->
                                after.put(setting, value.orElse(defaults.get(setting))));
        Optional<Rule> broken = brokenRule(after);
        if (broken.isPresent()) {
            return new UpdateOutcome.Inconsistent(broken.get());
        }

        List<ProductSettingStore.Write> writes = writes(before, requested.values(), after);
        if (writes.isEmpty()) {
            return new UpdateOutcome.Updated(overview(before));
        }
        Optional<Long> applied = store.apply(expectedRevision, writes, operatorId, clock.instant());
        if (applied.isEmpty()) {
            return new UpdateOutcome.Stale(store.read().revision());
        }
        return new UpdateOutcome.Updated(overview());
    }

    private UpdateOutcome updateScope(
            long revision, List<Change> changes, String operator, String scope) {
        if (scope.length() > 55 || !store.knownScope(scope))
            return new UpdateOutcome.UnknownSetting(0);
        ProductSettings before = forRanking(List.of(scope));
        if (before.revision() != revision) return new UpdateOutcome.Stale(before.revision());
        var writes = new ArrayList<ProductSettingStore.Write>();
        var seen = new HashSet<String>();
        for (int i = 0; i < changes.size(); i++) {
            Change change = changes.get(i);
            if (change == null || !seen.add(change.key()))
                return new UpdateOutcome.UnknownSetting(i);
            boolean igdb = ProductSettings.rankingKey(scope, true).equals(change.key());
            if (!igdb && !ProductSettings.rankingKey(scope, false).equals(change.key()))
                return new UpdateOutcome.UnknownSetting(i);
            ProductSetting base =
                    igdb
                            ? ProductSetting.RANKINGS_IGDB_MINIMUM_RATINGS
                            : ProductSetting.RANKINGS_COMMUNITY_MINIMUM_RATINGS;
            if (change.value().isPresent() && !base.admits(change.value().get()))
                return new UpdateOutcome.ValueInvalid(i);
            Integer old = before.rankingMinimum(scope, igdb);
            if (Objects.equals(old, change.value().map(BigDecimal::intValueExact).orElse(null)))
                continue;
            writes.add(
                    new ProductSettingStore.Write(
                            change.key(),
                            change.value(),
                            old == null ? before.value(base) : BigDecimal.valueOf(old),
                            change.value().orElse(before.value(base))));
        }
        if (!writes.isEmpty() && store.apply(revision, writes, operator, clock.instant()).isEmpty())
            return new UpdateOutcome.Stale(store.read().revision());
        return new UpdateOutcome.Updated(
                overview(resolve(store.readRanking(List.of(scope))), scope));
    }

    /** The validated changes by setting, or the outcome that rejects the first invalid one. */
    private record Requested(
            Map<ProductSetting, Optional<BigDecimal>> values, UpdateOutcome rejection) {}

    private static Requested requested(List<Change> changes) {
        EnumMap<ProductSetting, Optional<BigDecimal>> values = new EnumMap<>(ProductSetting.class);
        for (int index = 0; index < changes.size(); index++) {
            Change change = changes.get(index);
            Optional<ProductSetting> setting =
                    change == null ? Optional.empty() : ProductSetting.byKey(change.key());
            if (setting.isEmpty() || values.containsKey(setting.get())) {
                return new Requested(values, new UpdateOutcome.UnknownSetting(index));
            }
            if (change.value().filter(value -> !setting.get().admits(value)).isPresent()) {
                return new Requested(values, new UpdateOutcome.ValueInvalid(index));
            }
            values.put(setting.get(), change.value().map(BigDecimal::stripTrailingZeros));
        }
        return new Requested(values, null);
    }

    /**
     * One write per requested setting whose value or origin changes. An unchanged value with an
     * unchanged origin is no change to record; restoring the default also clears an override the
     * reader ignored as invalid.
     */
    private static List<ProductSettingStore.Write> writes(
            Resolution before,
            Map<ProductSetting, Optional<BigDecimal>> requested,
            Map<ProductSetting, BigDecimal> after) {
        List<ProductSettingStore.Write> writes = new ArrayList<>();
        requested.forEach(
                (setting, value) -> {
                    Origin origin = before.origins().get(setting);
                    BigDecimal previous = before.settings().value(setting);
                    boolean changed =
                            value.map(
                                            next ->
                                                    origin != Origin.OPERATOR
                                                            || previous.compareTo(next) != 0)
                                    .orElse(
                                            origin == Origin.OPERATOR
                                                    || origin == Origin.INVALID_OVERRIDE);
                    if (changed) {
                        writes.add(
                                new ProductSettingStore.Write(
                                        setting.key(), value, previous, after.get(setting)));
                    }
                });
        return writes;
    }

    private record Resolution(
            ProductSettings settings,
            Map<ProductSetting, Origin> origins,
            Map<ProductSetting, Instant> changedAt) {}

    private Resolution resolve(ProductSettingStore.Stored stored) {
        EnumMap<ProductSetting, BigDecimal> values = new EnumMap<>(defaults);
        EnumMap<ProductSetting, Origin> origins = new EnumMap<>(ProductSetting.class);
        EnumMap<ProductSetting, Instant> changedAt = new EnumMap<>(ProductSetting.class);
        for (ProductSetting setting : ProductSetting.values()) {
            origins.put(setting, defaultOrigin(setting));
            ProductSettingStore.StoredValue override = stored.overrides().get(setting.key());
            if (override == null) {
                continue;
            }
            if (setting.admits(override.value())) {
                values.put(setting, override.value().stripTrailingZeros());
                origins.put(setting, Origin.OPERATOR);
                changedAt.put(setting, override.changedAt());
            } else {
                origins.put(setting, Origin.INVALID_OVERRIDE);
            }
        }
        // A stored combination that breaks a rule falls back to the defaults of that rule's
        // settings; the defaults satisfy every rule.
        for (Rule rule : Rule.values()) {
            if (!breaks(rule, values)) {
                continue;
            }
            for (ProductSetting setting : settingsOf(rule)) {
                if (origins.get(setting) == Origin.OPERATOR) {
                    origins.put(setting, Origin.INVALID_OVERRIDE);
                    changedAt.remove(setting);
                }
                values.put(setting, defaults.get(setting));
            }
        }
        var scoped = new HashMap<String, Integer>();
        stored.overrides()
                .forEach(
                        (key, entry) -> {
                            if ((key.startsWith("rankings.igdb.")
                                            || key.startsWith("rankings.community."))
                                    && ProductSetting.RANKINGS_IGDB_MINIMUM_RATINGS.admits(
                                            entry.value()))
                                scoped.put(key, entry.value().intValueExact());
                        });
        return new Resolution(
                new ProductSettings(stored.revision(), values, scoped), origins, changedAt);
    }

    private static Set<ProductSetting> settingsOf(Rule rule) {
        return switch (rule) {
            case ATTENTION_PROVIDER_WEIGHT -> ATTENTION_PROVIDER_WEIGHTS;
            case INTEREST_THRESHOLDS_ASCENDING -> INTEREST_THRESHOLDS;
        };
    }

    private static Optional<Rule> brokenRule(Map<ProductSetting, BigDecimal> values) {
        for (Rule rule : Rule.values()) {
            if (breaks(rule, values)) {
                return Optional.of(rule);
            }
        }
        return Optional.empty();
    }

    private static boolean breaks(Rule rule, Map<ProductSetting, BigDecimal> values) {
        return switch (rule) {
            case ATTENTION_PROVIDER_WEIGHT ->
                    ATTENTION_PROVIDER_WEIGHTS.stream()
                                    .map(values::get)
                                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                                    .signum()
                            <= 0;
            case INTEREST_THRESHOLDS_ASCENDING -> {
                List<BigDecimal> thresholds =
                        List.of(
                                values.get(ProductSetting.CALENDAR_LOW_INTEREST_HYPES),
                                values.get(ProductSetting.CALENDAR_MODERATE_INTEREST_HYPES),
                                values.get(ProductSetting.CALENDAR_HIGH_INTEREST_HYPES),
                                values.get(ProductSetting.CALENDAR_VERY_HIGH_INTEREST_HYPES));
                boolean ascending = true;
                for (int index = 1; index < thresholds.size(); index++) {
                    ascending &= thresholds.get(index).compareTo(thresholds.get(index - 1)) > 0;
                }
                yield !ascending;
            }
        };
    }

    private static Origin defaultOrigin(ProductSetting setting) {
        return setting.fixedDefault().isPresent() ? Origin.DEFAULT : Origin.DEPLOYMENT;
    }

    private Overview overview(Resolution resolution) {
        return overview(resolution, null);
    }

    private Overview overview(Resolution resolution, String scope) {
        ProductSettings settings = resolution.settings();
        List<Entry> entries = new ArrayList<>();
        for (ProductSetting setting : ProductSetting.values()) {
            entries.add(
                    new Entry(
                            setting,
                            settings.value(setting),
                            defaults.get(setting),
                            resolution.origins().get(setting),
                            Optional.ofNullable(resolution.changedAt().get(setting))));
        }
        List<RecentChange> recent =
                store.recentChanges(RECENT_CHANGES_LIMIT).stream()
                        .map(
                                change ->
                                        new RecentChange(
                                                change.revision(),
                                                ProductSetting.byKey(change.key()),
                                                change.key(),
                                                change.previous(),
                                                change.next(),
                                                change.restoredDefault(),
                                                change.changedAt()))
                        .toList();
        return new Overview(
                settings.revision(),
                entries,
                coverage(settings),
                recent,
                settings.rankingMinimum(scope, true),
                settings.rankingMinimum(scope, false));
    }

    /**
     * The configured acquisition horizon against the presentation windows. The scheduled policies
     * request {@code today + futureDays} as their last day, so that day is the horizon's end.
     */
    private Coverage coverage(ProductSettings settings) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), clock.getZone());
        int forwardDays = 0;
        if (acquisition.nearTermScheduled()) {
            forwardDays =
                    Math.max(
                            forwardDays,
                            settings.integer(ProductSetting.SYNCHRONIZATION_NEAR_TERM_FUTURE_DAYS));
        }
        if (acquisition.upcomingScheduled()) {
            forwardDays =
                    Math.max(
                            forwardDays,
                            settings.integer(ProductSetting.SYNCHRONIZATION_UPCOMING_FUTURE_DAYS));
        }
        LocalDate acquisitionEnd = today.plusDays(forwardDays);
        YearMonth featuredLast =
                YearMonth.from(today)
                        .plusMonths(settings.integer(ProductSetting.FEATURED_MONTHS_FORWARD));
        LocalDate upcomingEnd =
                UpcomingHorizon.end(
                        today, settings.integer(ProductSetting.UPCOMING_HIGHLIGHTS_HORIZON_MONTHS));
        return new Coverage(
                today,
                acquisition.enabled(),
                forwardDays,
                acquisitionEnd,
                featuredLast,
                featuredLast.atEndOfMonth().isAfter(acquisitionEnd),
                upcomingEnd,
                upcomingEnd.isAfter(acquisitionEnd));
    }
}
