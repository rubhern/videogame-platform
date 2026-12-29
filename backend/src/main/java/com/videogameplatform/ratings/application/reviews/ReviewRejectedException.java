package com.videogameplatform.ratings.application.reviews;

/** A review command that changed nothing, with the stable reason delivery translates. */
public final class ReviewRejectedException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public enum Reason {
        NOT_FOUND,
        TEXT_INVALID,
        ALIAS_REQUIRED,
        DAILY_LIMIT_REACHED,
        NOT_ELIGIBLE,
        ALREADY_EXISTS,
        WRITE_CONFLICT,
        REPORT_INVALID,
        DECISION_INVALID,
        HELD_TERMS_INVALID,
        HELD_TERMS_CONFLICT
    }

    private final Reason reason;
    private final String eligibility;

    public ReviewRejectedException(Reason reason) {
        this(reason, null);
    }

    private ReviewRejectedException(Reason reason, String eligibility) {
        super(reason.name());
        this.reason = reason;
        this.eligibility = eligibility;
    }

    public static ReviewRejectedException notEligible(String eligibility) {
        return new ReviewRejectedException(Reason.NOT_ELIGIBLE, eligibility);
    }

    public Reason reason() {
        return reason;
    }

    /** The release evidence that blocks authoring; present only with {@code NOT_ELIGIBLE}. */
    public String eligibility() {
        return eligibility;
    }
}
