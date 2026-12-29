package com.videogameplatform.ratings.adapter.persistence;

import com.videogameplatform.ratings.adapter.observability.ReviewActivityMetrics;
import com.videogameplatform.ratings.adapter.observability.ReviewActivityMetrics.Action;
import com.videogameplatform.ratings.application.reviews.PlayerReviews.Exported;
import com.videogameplatform.ratings.application.reviews.PlayerReviews.OwnReview;
import com.videogameplatform.ratings.application.reviews.PlayerReviews.Page;
import com.videogameplatform.ratings.application.reviews.PlayerReviews.PublicReview;
import com.videogameplatform.ratings.application.reviews.ReviewModeration;
import com.videogameplatform.ratings.application.reviews.ReviewModeration.Decision;
import com.videogameplatform.ratings.application.reviews.ReviewModeration.HeldTerms;
import com.videogameplatform.ratings.application.reviews.ReviewModeration.ModeratedReview;
import com.videogameplatform.ratings.application.reviews.ReviewModeration.View;
import com.videogameplatform.ratings.application.reviews.ReviewRejectedException;
import com.videogameplatform.ratings.application.reviews.ReviewRejectedException.Reason;
import com.videogameplatform.ratings.application.reviews.ReviewState;
import com.videogameplatform.ratings.application.reviews.port.ReviewStore;
import com.videogameplatform.ratings.domain.Review;
import com.videogameplatform.ratings.domain.ReviewHold;
import com.videogameplatform.ratings.domain.ReviewHoldPolicy;
import com.videogameplatform.ratings.domain.ReviewReason;
import com.videogameplatform.ratings.domain.ReviewText;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

/**
 * PostgreSQL store of written reviews. A command first locks its author row or its review row, so
 * approvals, the daily count and the moderation state are judged and saved together. Lists are
 * filtered, ordered, counted and paged by PostgreSQL.
 */
public final class JdbcReviewStore implements ReviewStore {
    private static final int DAILY_LIMIT = 5;
    private static final int MAX_OPEN_REPORTS = 20;
    private static final int EXPORT_BATCH = 100;
    private static final int EXPORT_BUDGET = 10_000;
    private static final UUID FIRST = new UUID(0, 0);

    private static final String VISIBLE = "v.published_text IS NOT NULL AND NOT v.hidden";
    private static final String CURRENT_VERSION =
            " WHERE review_id = :review AND version_token = :expected";

    private final NamedParameterJdbcOperations jdbc;
    private final TransactionOperations writes;
    private final TransactionOperations reads;
    private final ReviewActivityMetrics activity;

    /**
     * @param reads a read-only repeatable-read transaction, so a page and its count agree
     */
    public JdbcReviewStore(
            NamedParameterJdbcOperations jdbc,
            TransactionOperations writes,
            TransactionOperations reads,
            ReviewActivityMetrics activity) {
        this.jdbc = jdbc;
        this.writes = writes;
        this.reads = reads;
        this.activity = activity;
    }

    @Override
    public Page<PublicReview> published(String gameId, int page, int pageSize) {
        var game = uuid(gameId);
        if (game.isEmpty()) {
            return new Page<>(List.of(), 0);
        }
        var parameters = page(page, pageSize).addValue("game", game.get());
        return read(
                () ->
                        new Page<>(
                                jdbc.query(
                                        """
                                        SELECT v.review_id, v.user_id, v.published_text,
                                               v.published_spoilers, v.published_at,
                                               v.published_edited_at,
                                               round(r.contribution, 1) AS score
                                        FROM ratings.game_review v
                                        LEFT JOIN ratings.rating r
                                          ON v.show_score AND r.user_id = v.user_id
                                         AND r.game_id = v.game_id
                                        WHERE v.game_id = :game AND
                                        """
                                                + VISIBLE
                                                + " ORDER BY v.published_at DESC, v.review_id DESC"
                                                + " LIMIT :size OFFSET :offset",
                                        parameters,
                                        (rs, row) ->
                                                new PublicReview(
                                                        rs.getString("review_id"),
                                                        rs.getString("user_id"),
                                                        rs.getString("published_text"),
                                                        rs.getBoolean("published_spoilers"),
                                                        rs.getBigDecimal("score"),
                                                        instant(rs, "published_at"),
                                                        instant(rs, "published_edited_at"))),
                                count("v.game_id = :game AND " + VISIBLE, parameters)));
    }

    @Override
    public Optional<OwnReview> find(String userId, String gameId) {
        var game = uuid(gameId);
        return game.isEmpty() ? Optional.empty() : own(UUID.fromString(userId), game.get());
    }

    @Override
    public OwnReview create(
            String userId,
            String gameId,
            boolean showScore,
            LocalDate today,
            Instant now,
            Function<Rules, Review> first) {
        var user = UUID.fromString(userId);
        var game = UUID.fromString(gameId);
        return write(
                Action.CREATED,
                () -> {
                    boolean trusted = admitNewReview(user, today);
                    var review = first.apply(rules(trusted));
                    int inserted =
                            jdbc.update(
                                    """
                                    INSERT INTO ratings.game_review(
                                        review_id, user_id, game_id, published_text,
                                        published_spoilers, published_at, published_edited_at,
                                        draft_text, draft_spoilers, draft_rejected,
                                        draft_submitted_at, hold_reasons, hidden, show_score,
                                        moderation_reason, moderation_note, moderated_at,
                                        created_at, updated_at, version_token)
                                    VALUES (:review, :user, :game, :publishedText,
                                        :publishedSpoilers, :publishedAt, :editedAt, :draftText,
                                        :draftSpoilers, :draftRejected, :submittedAt,
                                        CAST(:holds AS text[]), :hidden, :showScore, :reason,
                                        :note, :moderatedAt, :now, :now, :next)
                                    ON CONFLICT (user_id, game_id) DO NOTHING
                                    """,
                                    state(review, now)
                                            .addValue("review", UUID.randomUUID())
                                            .addValue("user", user)
                                            .addValue("game", game)
                                            .addValue("showScore", showScore));
                    if (inserted == 0) {
                        throw new ReviewRejectedException(Reason.ALREADY_EXISTS);
                    }
                    if (review.pending()) {
                        noticeDue();
                    }
                    return own(user, game).orElseThrow();
                });
    }

    @Override
    public OwnReview edit(
            String userId,
            String gameId,
            boolean showScore,
            String expectedVersion,
            Instant now,
            BiFunction<Review, Rules, Review> change) {
        var user = UUID.fromString(userId);
        var game = uuid(gameId).orElseThrow(JdbcReviewStore::notFound);
        return write(
                Action.UPDATED,
                () -> {
                    // The author row is locked before the review row, as decisions do.
                    boolean trusted = trusted(user);
                    var current =
                            row(
                                            "v.user_id = :user AND v.game_id = :game",
                                            Map.of("user", user, "game", game))
                                    .orElseThrow(JdbcReviewStore::notFound);
                    requireVersion(current, expectedVersion);
                    var changed = change.apply(current.review(), rules(trusted));
                    save(current, changed, expectedVersion, showScore, now);
                    if (changed.pending() && !current.waiting()) {
                        noticeDue();
                    }
                    return own(user, game).orElseThrow();
                });
    }

    @Override
    public void delete(String userId, String gameId, String expectedVersion) {
        var user = UUID.fromString(userId);
        var game = uuid(gameId).orElseThrow(JdbcReviewStore::notFound);
        write(
                Action.DELETED,
                () -> {
                    var current =
                            row(
                                            "v.user_id = :user AND v.game_id = :game",
                                            Map.of("user", user, "game", game))
                                    .orElseThrow(JdbcReviewStore::notFound);
                    requireVersion(current, expectedVersion);
                    // Its reports cascade with it.
                    return jdbc.update(
                            "DELETE FROM ratings.game_review WHERE review_id = :review",
                            Map.of("review", current.id()));
                });
    }

    @Override
    public void report(String reviewId, ReviewReason reason, String details, Instant now) {
        write(
                Action.REPORTED,
                () -> {
                    var review = Map.of("review", UUID.fromString(reviewId));
                    var current =
                            row("v.review_id = :review", review)
                                    .filter(found -> found.review().publiclyVisible())
                                    .orElseThrow(JdbcReviewStore::notFound);
                    if (current.openReports() >= MAX_OPEN_REPORTS) {
                        return 0;
                    }
                    var parameters =
                            new MapSqlParameterSource(review)
                                    .addValue("report", UUID.randomUUID())
                                    .addValue("reason", name(reason))
                                    .addValue("details", details, Types.VARCHAR)
                                    .addValue("now", timestamp(now));
                    jdbc.update(
                            """
                            INSERT INTO ratings.review_report(
                                report_id, review_id, reason, details, reported_at)
                            VALUES (:report, :review, :reason, :details, :now)
                            """,
                            parameters);
                    // The version stays: a report must not conflict with the author's edit.
                    jdbc.update(
                            """
                            UPDATE ratings.game_review
                            SET open_reports = open_reports + 1,
                                first_reported_at = coalesce(first_reported_at, :now)
                            WHERE review_id = :review
                            """,
                            parameters);
                    if (!current.waiting()) {
                        noticeDue();
                    }
                    return 1;
                });
    }

    @Override
    public void export(String userId, Consumer<Exported> consume) {
        var user = UUID.fromString(userId);
        UUID after = FIRST;
        int total = 0;
        while (true) {
            var batch =
                    jdbc.query(
                            """
                            SELECT v.*, g.canonical_title
                            FROM ratings.game_review v
                            LEFT JOIN ratings.game_listing g ON g.game_id = v.game_id
                            WHERE v.user_id = :user AND v.game_id > :after
                            ORDER BY v.game_id LIMIT :size
                            """,
                            Map.of("user", user, "after", after, "size", EXPORT_BATCH),
                            (rs, row) ->
                                    new Exported(rs.getString("canonical_title"), ownReview(rs)));
            for (var item : batch) {
                if (++total > EXPORT_BUDGET) {
                    throw new IllegalStateException("Export review budget exceeded");
                }
                consume.accept(item);
                after = UUID.fromString(item.review().gameId());
            }
            if (batch.size() < EXPORT_BATCH) {
                return;
            }
        }
    }

    @Override
    public Page<ModeratedReview> moderated(View view, int page, int pageSize) {
        String filter =
                switch (view) {
                    case ATTENTION -> "v.attention_since IS NOT NULL";
                    case PUBLISHED -> VISIBLE;
                    case WITHDRAWN -> "(v.hidden OR v.draft_rejected)";
                };
        String order =
                view == View.ATTENTION
                        ? "v.attention_since, v.review_id"
                        : "v.updated_at DESC, v.review_id DESC";
        var parameters = page(page, pageSize);
        return read(
                () ->
                        new Page<>(
                                moderated(
                                        filter
                                                + " ORDER BY "
                                                + order
                                                + " LIMIT :size OFFSET :offset",
                                        parameters),
                                count(filter, parameters)));
    }

    @Override
    public ModeratedReview decide(
            String reviewId,
            Decision decision,
            String expectedVersion,
            Instant now,
            UnaryOperator<Review> change) {
        var review = Map.of("review", UUID.fromString(reviewId));
        return write(
                Action.DECIDED,
                () -> {
                    var author =
                            jdbc
                                    .queryForList(
                                            "SELECT user_id FROM ratings.game_review"
                                                    + " WHERE review_id = :review",
                                            review,
                                            UUID.class)
                                    .stream()
                                    .findFirst()
                                    .orElseThrow(JdbcReviewStore::notFound);
                    trusted(author);
                    var current =
                            row("v.review_id = :review", review)
                                    .orElseThrow(JdbcReviewStore::notFound);
                    requireVersion(current, expectedVersion);
                    boolean closesReports =
                            switch (decision.action()) {
                                case APPROVE, HIDE, DISMISS_REPORTS -> true;
                                case REJECT, RESTORE -> false;
                            };
                    if (decision.action() == ReviewModeration.Action.DISMISS_REPORTS
                            && current.openReports() == 0) {
                        throw new ReviewRejectedException(Reason.DECISION_INVALID);
                    }
                    Review changed;
                    try {
                        changed = change.apply(current.review());
                    } catch (IllegalStateException _) {
                        throw new ReviewRejectedException(Reason.DECISION_INVALID);
                    }
                    save(current, changed, expectedVersion, current.showScore(), now);
                    if (closesReports) {
                        closeReports(current, now);
                    }
                    switch (decision.action()) {
                        case APPROVE -> countApproval(author, current);
                        case REJECT, HIDE -> withdrawTrust(author);
                        case RESTORE, DISMISS_REPORTS -> {
                            // Neither changes how much the author is trusted.
                        }
                    }
                    jdbc.update(
                            """
                            INSERT INTO ratings.review_decision(
                                review_id, game_id, action, reason, note, decided_at)
                            VALUES (:review, :game, :action, :reason, :note, :now)
                            """,
                            new MapSqlParameterSource(review)
                                    .addValue("game", current.game())
                                    .addValue(
                                            "action",
                                            decision.action().name().toLowerCase(Locale.ROOT))
                                    .addValue(
                                            "reason",
                                            decision.reason() == null
                                                    ? null
                                                    : decision.reason().toLowerCase(Locale.ROOT),
                                            Types.VARCHAR)
                                    .addValue("note", decision.note(), Types.VARCHAR)
                                    .addValue("now", timestamp(now)));
                    return moderated("v.review_id = :review", new MapSqlParameterSource(review))
                            .getFirst();
                });
    }

    @Override
    public HeldTerms heldTerms() {
        return Objects.requireNonNull(
                jdbc.queryForObject(
                        "SELECT held_terms, terms_revision FROM ratings.review_moderation",
                        Map.of(),
                        (rs, row) ->
                                new HeldTerms(
                                        strings(rs, "held_terms"), rs.getLong("terms_revision"))));
    }

    @Override
    public HeldTerms replaceHeldTerms(HeldTerms terms) {
        int updated =
                jdbc.update(
                        """
                        UPDATE ratings.review_moderation
                        SET held_terms = CAST(:terms AS text[]), terms_revision = terms_revision + 1
                        WHERE terms_revision = :revision
                        """,
                        Map.of("terms", array(terms.terms()), "revision", terms.revision()));
        if (updated == 0) {
            throw new ReviewRejectedException(Reason.HELD_TERMS_CONFLICT);
        }
        return new HeldTerms(terms.terms(), terms.revision() + 1);
    }

    /** Locks the author, counts one new review of the day and returns whether they are trusted. */
    private boolean admitNewReview(UUID user, LocalDate today) {
        jdbc.update(
                """
                INSERT INTO ratings.review_author(user_id, created_on) VALUES (:user, :today)
                ON CONFLICT (user_id) DO NOTHING
                """,
                Map.of("user", user, "today", today));
        var approved =
                jdbc.queryForList(
                        """
                        UPDATE ratings.review_author
                        SET created_count = CASE WHEN created_on = :today THEN created_count + 1 ELSE 1 END,
                            created_on = :today
                        WHERE user_id = :user AND (created_on <> :today OR created_count < :limit)
                        RETURNING approved_reviews
                        """,
                        Map.of("user", user, "today", today, "limit", DAILY_LIMIT),
                        Integer.class);
        if (approved.isEmpty()) {
            throw new ReviewRejectedException(Reason.DAILY_LIMIT_REACHED);
        }
        return approved.getFirst() >= ReviewHoldPolicy.TRUSTED_AFTER;
    }

    private boolean trusted(UUID user) {
        return jdbc
                .queryForList(
                        "SELECT approved_reviews FROM ratings.review_author"
                                + " WHERE user_id = :user FOR UPDATE",
                        Map.of("user", user),
                        Integer.class)
                .stream()
                .anyMatch(approved -> approved >= ReviewHoldPolicy.TRUSTED_AFTER);
    }

    /** Each review counts once towards trust, however often its edits are approved. */
    private void countApproval(UUID author, Row review) {
        if (review.approvalCounted()) {
            return;
        }
        jdbc.update(
                "UPDATE ratings.game_review SET approval_counted = true WHERE review_id = :review",
                Map.of("review", review.id()));
        jdbc.update(
                "UPDATE ratings.review_author SET approved_reviews = least(approved_reviews + 1, 2)"
                        + " WHERE user_id = :user",
                Map.of("user", author));
    }

    private void withdrawTrust(UUID author) {
        var user = Map.of("user", author);
        jdbc.update(
                "UPDATE ratings.review_author SET approved_reviews = 0 WHERE user_id = :user",
                user);
        jdbc.update(
                "UPDATE ratings.game_review SET approval_counted = false"
                        + " WHERE user_id = :user AND approval_counted",
                user);
    }

    private void closeReports(Row review, Instant now) {
        if (review.openReports() == 0) {
            return;
        }
        var parameters = Map.of("review", review.id(), "now", timestamp(now));
        jdbc.update(
                "UPDATE ratings.review_report SET resolved_at = :now"
                        + " WHERE review_id = :review AND resolved_at IS NULL",
                parameters);
        jdbc.update(
                "UPDATE ratings.game_review SET open_reports = 0, first_reported_at = NULL"
                        + " WHERE review_id = :review",
                parameters);
    }

    private Rules rules(boolean trusted) {
        return new Rules(trusted, heldTerms().terms());
    }

    private void noticeDue() {
        jdbc.update(
                "UPDATE ratings.review_moderation SET notice_due = true WHERE NOT notice_due",
                Map.of());
    }

    private void save(
            Row current, Review changed, String expectedVersion, boolean showScore, Instant now) {
        int updated =
                jdbc.update(
                        """
                        UPDATE ratings.game_review
                        SET published_text = :publishedText, published_spoilers = :publishedSpoilers,
                            published_at = :publishedAt, published_edited_at = :editedAt,
                            draft_text = :draftText, draft_spoilers = :draftSpoilers,
                            draft_rejected = :draftRejected, draft_submitted_at = :submittedAt,
                            hold_reasons = CAST(:holds AS text[]), hidden = :hidden,
                            show_score = :showScore, moderation_reason = :reason,
                            moderation_note = :note, moderated_at = :moderatedAt,
                            updated_at = :now, version_token = :next
                        """
                                + CURRENT_VERSION,
                        state(changed, now)
                                .addValue("review", current.id())
                                .addValue("expected", UUID.fromString(expectedVersion))
                                .addValue("showScore", showScore));
        if (updated == 0) {
            throw new ReviewRejectedException(Reason.WRITE_CONFLICT);
        }
    }

    private static MapSqlParameterSource state(Review review, Instant now) {
        var published = review.published();
        var draft = review.draft();
        var why = review.moderation();
        return new MapSqlParameterSource("now", timestamp(now))
                .addValue("next", UUID.randomUUID())
                .addValue(
                        "publishedText",
                        published == null ? null : published.version().text().value(),
                        Types.VARCHAR)
                .addValue(
                        "publishedSpoilers",
                        published == null ? null : published.version().containsSpoilers(),
                        Types.BOOLEAN)
                .addValue(
                        "publishedAt",
                        published == null ? null : timestamp(published.publishedAt()),
                        Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue(
                        "editedAt",
                        published == null ? null : timestamp(published.editedAt()),
                        Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue(
                        "draftText",
                        draft == null ? null : draft.version().text().value(),
                        Types.VARCHAR)
                .addValue(
                        "draftSpoilers",
                        draft == null ? null : draft.version().containsSpoilers(),
                        Types.BOOLEAN)
                .addValue("draftRejected", draft == null ? null : draft.rejected(), Types.BOOLEAN)
                .addValue(
                        "submittedAt",
                        draft == null ? null : timestamp(draft.submittedAt()),
                        Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue(
                        "holds",
                        array(
                                draft == null
                                        ? List.of()
                                        : draft.holds().stream()
                                                .sorted()
                                                .map(JdbcReviewStore::name)
                                                .toList()))
                .addValue("hidden", review.hidden())
                .addValue("reason", why == null ? null : name(why.reason()), Types.VARCHAR)
                .addValue("note", why == null ? null : why.note(), Types.VARCHAR)
                .addValue(
                        "moderatedAt",
                        why == null ? null : timestamp(why.decidedAt()),
                        Types.TIMESTAMP_WITH_TIMEZONE);
    }

    private List<ModeratedReview> moderated(String filter, MapSqlParameterSource parameters) {
        record Item(Row row, OwnReview own, String slug, String title) {}
        var items =
                jdbc.query(
                        """
                        SELECT v.*, g.slug, g.canonical_title
                        FROM ratings.game_review v
                        JOIN ratings.game_listing g ON g.game_id = v.game_id
                        WHERE
                        """
                                + filter,
                        parameters,
                        (rs, row) ->
                                new Item(
                                        stored(rs),
                                        ownReview(rs),
                                        rs.getString("slug"),
                                        rs.getString("canonical_title")));
        // One batch for the page: at most twenty open reports for each of its reviews.
        var reported =
                items.stream()
                        .filter(item -> item.row().openReports() > 0)
                        .map(item -> item.row().id())
                        .toList();
        var reports = new HashMap<UUID, List<ReviewModeration.Report>>();
        if (!reported.isEmpty()) {
            jdbc.query(
                    """
                    SELECT review_id, reason, details, reported_at FROM ratings.review_report
                    WHERE review_id IN (:reviews) AND resolved_at IS NULL
                    ORDER BY review_id, reported_at, report_id
                    """,
                    Map.of("reviews", reported),
                    rs -> {
                        reports.computeIfAbsent(
                                        rs.getObject("review_id", UUID.class),
                                        id -> new ArrayList<>())
                                .add(
                                        new ReviewModeration.Report(
                                                rs.getString("reason").toUpperCase(Locale.ROOT),
                                                rs.getString("details"),
                                                instant(rs, "reported_at")));
                    });
        }
        return items.stream()
                .map(
                        item ->
                                new ModeratedReview(
                                        item.own().reviewId(),
                                        item.row().author().toString(),
                                        item.own().gameId(),
                                        item.slug(),
                                        item.title(),
                                        item.own().state(),
                                        reports.getOrDefault(item.row().id(), List.of()),
                                        item.own().createdAt(),
                                        item.own().updatedAt(),
                                        item.own().versionToken()))
                .toList();
    }

    private Optional<OwnReview> own(UUID user, UUID game) {
        return jdbc
                .query(
                        "SELECT v.* FROM ratings.game_review v"
                                + " WHERE v.user_id = :user AND v.game_id = :game",
                        Map.of("user", user, "game", game),
                        (rs, row) -> ownReview(rs))
                .stream()
                .findFirst();
    }

    private Optional<Row> row(String filter, Map<String, ?> parameters) {
        return jdbc
                .query(
                        "SELECT v.* FROM ratings.game_review v WHERE " + filter + " FOR UPDATE",
                        parameters,
                        (rs, row) -> stored(rs))
                .stream()
                .findFirst();
    }

    private long count(String filter, MapSqlParameterSource parameters) {
        return Objects.requireNonNull(
                jdbc.queryForObject(
                        "SELECT count(*) FROM ratings.game_review v WHERE " + filter,
                        parameters,
                        Long.class));
    }

    private <T> T read(java.util.function.Supplier<T> query) {
        return Objects.requireNonNull(reads.execute(status -> query.get()));
    }

    private <T> T write(Action action, java.util.function.Supplier<T> command) {
        return Objects.requireNonNull(
                writes.execute(
                        status -> {
                            T result = command.get();
                            activity.afterCommit(action);
                            return result;
                        }));
    }

    private record Row(
            UUID id,
            UUID author,
            UUID game,
            Review review,
            boolean showScore,
            boolean approvalCounted,
            int openReports,
            String version) {
        /** Already in the operator's queue, so a further change needs no new notice. */
        boolean waiting() {
            return review.pending() || openReports > 0;
        }
    }

    private static Row stored(ResultSet rs) throws SQLException {
        return new Row(
                rs.getObject("review_id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getObject("game_id", UUID.class),
                review(rs),
                rs.getBoolean("show_score"),
                rs.getBoolean("approval_counted"),
                rs.getInt("open_reports"),
                rs.getString("version_token"));
    }

    private static OwnReview ownReview(ResultSet rs) throws SQLException {
        return new OwnReview(
                rs.getString("review_id"),
                rs.getString("game_id"),
                ReviewState.of(review(rs)),
                rs.getBoolean("show_score"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"),
                rs.getString("version_token"));
    }

    private static Review review(ResultSet rs) throws SQLException {
        String published = rs.getString("published_text");
        String draft = rs.getString("draft_text");
        String reason = rs.getString("moderation_reason");
        return new Review(
                published == null
                        ? null
                        : new Review.Published(
                                new Review.Version(
                                        new ReviewText(published),
                                        rs.getBoolean("published_spoilers")),
                                instant(rs, "published_at"),
                                instant(rs, "published_edited_at")),
                draft == null
                        ? null
                        : new Review.Draft(
                                new Review.Version(
                                        new ReviewText(draft), rs.getBoolean("draft_spoilers")),
                                rs.getBoolean("draft_rejected"),
                                instant(rs, "draft_submitted_at"),
                                strings(rs, "hold_reasons").stream()
                                        .map(
                                                hold ->
                                                        ReviewHold.valueOf(
                                                                hold.toUpperCase(Locale.ROOT)))
                                        .collect(Collectors.toSet())),
                rs.getBoolean("hidden"),
                reason == null
                        ? null
                        : new Review.Moderation(
                                ReviewReason.valueOf(reason.toUpperCase(Locale.ROOT)),
                                rs.getString("moderation_note"),
                                instant(rs, "moderated_at")));
    }

    private static void requireVersion(Row current, String expected) {
        if (!current.version().equals(expected)) {
            throw new ReviewRejectedException(Reason.WRITE_CONFLICT);
        }
    }

    private static ReviewRejectedException notFound() {
        return new ReviewRejectedException(Reason.NOT_FOUND);
    }

    private static MapSqlParameterSource page(int page, int pageSize) {
        return new MapSqlParameterSource("size", pageSize)
                .addValue("offset", (page - 1L) * pageSize);
    }

    private static Optional<UUID> uuid(String value) {
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    private static String name(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    /** A PostgreSQL array literal; terms and hold names contain only letters, digits and spaces. */
    private static String array(List<String> values) {
        return values.stream()
                .map(value -> '"' + value + '"')
                .collect(Collectors.joining(",", "{", "}"));
    }

    private static List<String> strings(ResultSet rs, String column) throws SQLException {
        return Arrays.asList((String[]) rs.getArray(column).getArray());
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value == null ? null : OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }
}
