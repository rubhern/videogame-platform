package com.videogameplatform.catalogue.domain;

import java.util.List;
import java.util.Optional;

/**
 * Whether a Game counts as developed in Spain, and on what evidence (ORI-001 to ORI-004).
 *
 * <p>Only the companies credited as developers count: a publisher, a language, a title or a release
 * region never qualifies a Game. PostgreSQL applies the same rule to whole sets of Games in {@code
 * catalogue.refresh_spanish_games}; this policy explains one Game to the operator, and an
 * integration test keeps both equal.
 */
public final class SpanishOriginPolicy {

    private SpanishOriginPolicy() {}

    /** The evidence of one credited developer: its provider country and the operator's correction. */
    public record DeveloperOrigin(Optional<CountryCode> provider, Optional<CountryCode> editorial) {

        /** The correction, else the provider's country; empty while neither exists. */
        public Optional<CountryCode> effective() {
            return editorial.or(() -> provider);
        }

        private boolean spanish() {
            return effective().filter(CountryCode.SPAIN::equals).isPresent();
        }
    }

    /** The operator's decision about one Game; it prevails over its developers. */
    public enum GameDecision {
        INCLUDE,
        EXCLUDE
    }

    public enum Origin {
        SPANISH,
        NOT_SPANISH,
        /** No developer is Spanish and at least one, or every credit, is missing its country. */
        UNKNOWN
    }

    /** The evidence that decided the origin, by precedence. */
    public enum Basis {
        GAME_EXCEPTION,
        STUDIO_CORRECTION,
        PROVIDER,
        INSUFFICIENT_EVIDENCE
    }

    public record Classification(Origin origin, Basis basis) {}

    public static Classification classify(
            Optional<GameDecision> exception, List<DeveloperOrigin> developers) {
        if (exception.isPresent()) {
            return new Classification(
                    exception.orElseThrow() == GameDecision.INCLUDE
                            ? Origin.SPANISH
                            : Origin.NOT_SPANISH,
                    Basis.GAME_EXCEPTION);
        }
        // Each developer is evaluated on its own, so a correction never hides another one.
        List<DeveloperOrigin> spanish =
                developers.stream().filter(DeveloperOrigin::spanish).toList();
        if (!spanish.isEmpty()) {
            boolean provider = spanish.stream().anyMatch(d -> d.editorial().isEmpty());
            return new Classification(
                    Origin.SPANISH, provider ? Basis.PROVIDER : Basis.STUDIO_CORRECTION);
        }
        if (developers.isEmpty() || developers.stream().anyMatch(d -> d.effective().isEmpty())) {
            return new Classification(Origin.UNKNOWN, Basis.INSUFFICIENT_EVIDENCE);
        }
        boolean corrected = developers.stream().anyMatch(d -> d.editorial().isPresent());
        return new Classification(
                Origin.NOT_SPANISH, corrected ? Basis.STUDIO_CORRECTION : Basis.PROVIDER);
    }
}
