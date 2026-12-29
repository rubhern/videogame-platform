package com.videogameplatform.ratings.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ReviewTest {
    private static final Instant T0 = Instant.parse("2026-12-28T10:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);
    private static final Instant T2 = T1.plusSeconds(60);
    private static final String BASE =
            "Una aventura que respeta tu tiempo: explorar siempre tiene premio.";
    private static final Review.Moderation WHY =
            new Review.Moderation(ReviewReason.INSULTS, "Insulta.", T1);

    private static Review.Version version(String text) {
        return new Review.Version(ReviewText.of(text), false);
    }

    @Test
    void countsCodePointsAfterNormalizing() {
        assertThat(ReviewText.of("  " + "🎮".repeat(50) + "\r\n").value())
                .isEqualTo("🎮".repeat(50));
        assertThatIllegalArgumentException().isThrownBy(() -> ReviewText.of("a".repeat(49)));
        assertThatIllegalArgumentException().isThrownBy(() -> ReviewText.of(" ".repeat(80)));
        assertThatIllegalArgumentException().isThrownBy(() -> ReviewText.of("a\u200B".repeat(49)));
        assertThat(ReviewText.of("a".repeat(2000)).value()).hasSize(2000);
        assertThatIllegalArgumentException().isThrownBy(() -> ReviewText.of("a".repeat(2001)));
    }

    @Test
    void keepsLineBreaksAndRemovesInvisibleControls() {
        assertThat(ReviewText.of("a".repeat(50) + "\r\n\r\n\r\n\r\nb\u0000\u202Ec").value())
                .isEqualTo("a".repeat(50) + "\n\nbc");
    }

    @Test
    void anUnheldTextIsPublicAtOnceAndAHeldOneWaits() {
        assertThat(Review.create(version(BASE), Set.of(), T0).status())
                .isEqualTo(Review.Status.PUBLISHED);
        var waiting = Review.create(version(BASE), Set.of(ReviewHold.NEW_AUTHOR), T0);
        assertThat(waiting.status()).isEqualTo(Review.Status.PENDING);
        assertThat(waiting.publiclyVisible()).isFalse();
        assertThat(waiting.approve(T1).published().publishedAt()).isEqualTo(T1);
    }

    @Test
    void theApprovedTextStaysPublicWhileAnEditWaitsAndAfterItsRejection() {
        var edited =
                Review.create(version(BASE), Set.of(), T0)
                        .edit(version(BASE + " Más."), Set.of(ReviewHold.LINK), T1);
        assertThat(edited.status()).isEqualTo(Review.Status.PENDING);
        assertThat(edited.published().version()).isEqualTo(version(BASE));
        assertThat(edited.publiclyVisible()).isTrue();

        var rejected = edited.reject(WHY);
        assertThat(rejected.status()).isEqualTo(Review.Status.REJECTED);
        assertThat(rejected.publiclyVisible()).isTrue();

        var approved = edited.approve(T2);
        assertThat(approved.published())
                .isEqualTo(new Review.Published(version(BASE + " Más."), T0, T2));
        assertThat(approved.draft()).isNull();
    }

    @Test
    void anotherEditKeepsTheTurnInTheQueueAndRevertingLeavesIt() {
        var waiting =
                Review.create(version(BASE), Set.of(), T0)
                        .edit(version(BASE + " Uno."), Set.of(ReviewHold.LINK), T1);
        assertThat(waiting.edit(version(BASE + " Dos."), Set.of(ReviewHold.LINK), T2).draft())
                .extracting(Review.Draft::submittedAt)
                .isEqualTo(T1);
        assertThat(waiting.edit(version(BASE), Set.of(ReviewHold.NEW_AUTHOR), T2).status())
                .isEqualTo(Review.Status.PUBLISHED);
    }

    @Test
    void addingASpoilerWarningNeedsNoApproval() {
        var warned =
                Review.create(version(BASE), Set.of(), T0)
                        .edit(
                                new Review.Version(ReviewText.of(BASE), true),
                                Set.of(ReviewHold.NEW_AUTHOR),
                                T1);
        assertThat(warned.status()).isEqualTo(Review.Status.PUBLISHED);
        assertThat(warned.published().version().containsSpoilers()).isTrue();
        assertThat(warned.published().editedAt()).isNull();
    }

    @Test
    void aHiddenReviewReturnsOnlyByADecision() {
        var hidden = Review.create(version(BASE), Set.of(), T0).hide(WHY);
        assertThat(hidden.status()).isEqualTo(Review.Status.HIDDEN);
        // Neither the same text nor a new one from a trusted author makes it public.
        assertThat(hidden.edit(version(BASE), Set.of(), T1).publiclyVisible()).isFalse();
        var corrected = hidden.edit(version(BASE + " Corregida."), Set.of(), T1);
        assertThat(corrected.publiclyVisible()).isFalse();
        assertThat(corrected.draft().holds()).containsExactly(ReviewHold.HIDDEN);
        assertThat(corrected.approve(T2).publiclyVisible()).isTrue();
        assertThat(hidden.restore().status()).isEqualTo(Review.Status.PUBLISHED);
    }

    @Test
    void aDecisionThatDoesNotApplyIsRefused() {
        var published = Review.create(version(BASE), Set.of(), T0);
        assertThatIllegalStateException().isThrownBy(() -> published.approve(T1));
        assertThatIllegalStateException().isThrownBy(() -> published.reject(WHY));
        assertThatIllegalStateException().isThrownBy(published::restore);
        assertThatIllegalStateException().isThrownBy(() -> published.hide(WHY).hide(WHY));
    }

    @ParameterizedTest
    @CsvSource({
        "Mira https://ejemplo.test/oferta, LINK",
        "Más en mi blog www.ejemplo, LINK",
        "Compra en baratisimo.shop hoy, LINK",
        "Escríbeme a alguien@ejemplo.com, EMAIL",
        "Llámame al 612 345 678 cuando quieras, PHONE",
        "Llámame al +34 612-34-56-78, PHONE",
        "Es un TÍMO completo, HELD_TERM"
    })
    void holdsContactDetailsLinksAndHeldTerms(String fragment, ReviewHold expected) {
        assertThat(
                        ReviewHoldPolicy.holds(
                                ReviewText.of(BASE + " " + fragment), true, List.of("timo")))
                .containsExactly(expected);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Le pongo un 8.5 de 10 y lo jugué en 2024 durante 120 horas.",
                "Me gustó más que Final Fantasy VII, de 1997. Un último intento.",
                "El combate...es lento.Pero mejora; optimismo garantizado."
            })
    void ordinaryTextIsNotHeld(String fragment) {
        assertThat(
                        ReviewHoldPolicy.holds(
                                ReviewText.of(BASE + " " + fragment), true, List.of("timo")))
                .isEmpty();
    }

    @Test
    void anAuthorWithoutTwoApprovalsWaits() {
        assertThat(ReviewHoldPolicy.holds(ReviewText.of(BASE), false, List.of()))
                .containsExactly(ReviewHold.NEW_AUTHOR);
    }
}
