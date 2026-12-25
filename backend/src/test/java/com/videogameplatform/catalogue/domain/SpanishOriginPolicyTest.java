package com.videogameplatform.catalogue.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.videogameplatform.catalogue.domain.SpanishOriginPolicy.Basis;
import com.videogameplatform.catalogue.domain.SpanishOriginPolicy.Classification;
import com.videogameplatform.catalogue.domain.SpanishOriginPolicy.DeveloperOrigin;
import com.videogameplatform.catalogue.domain.SpanishOriginPolicy.GameDecision;
import com.videogameplatform.catalogue.domain.SpanishOriginPolicy.Origin;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SpanishOriginPolicyTest {
    private static final int SPAIN = 724;
    private static final int DENMARK = 208;
    private static final int NONE = 0;

    @Test
    void oneSpanishDeveloperIsEnoughWhateverTheOthersAre() {
        assertThat(classify(null, developer(SPAIN, NONE)))
                .isEqualTo(new Classification(Origin.SPANISH, Basis.PROVIDER));
        assertThat(classify(null, developer(DENMARK, NONE), developer(SPAIN, NONE)))
                .isEqualTo(new Classification(Origin.SPANISH, Basis.PROVIDER));
        assertThat(classify(null, developer(SPAIN, NONE), developer(NONE, NONE)))
                .isEqualTo(new Classification(Origin.SPANISH, Basis.PROVIDER));
    }

    @Test
    void missingEvidenceStaysUnknownAndCompleteForeignEvidenceDoesNot() {
        assertThat(classify(null))
                .isEqualTo(new Classification(Origin.UNKNOWN, Basis.INSUFFICIENT_EVIDENCE));
        assertThat(classify(null, developer(DENMARK, NONE), developer(NONE, NONE)))
                .isEqualTo(new Classification(Origin.UNKNOWN, Basis.INSUFFICIENT_EVIDENCE));
        assertThat(classify(null, developer(DENMARK, NONE)))
                .isEqualTo(new Classification(Origin.NOT_SPANISH, Basis.PROVIDER));
    }

    @Test
    void aCorrectionReplacesOnlyItsOwnStudio() {
        assertThat(classify(null, developer(NONE, SPAIN)))
                .isEqualTo(new Classification(Origin.SPANISH, Basis.STUDIO_CORRECTION));
        assertThat(classify(null, developer(SPAIN, DENMARK)))
                .isEqualTo(new Classification(Origin.NOT_SPANISH, Basis.STUDIO_CORRECTION));
        assertThat(classify(null, developer(SPAIN, DENMARK), developer(SPAIN, NONE)))
                .isEqualTo(new Classification(Origin.SPANISH, Basis.PROVIDER));
    }

    @Test
    void theGameDecisionPrevailsOverEveryDeveloper() {
        assertThat(classify(GameDecision.EXCLUDE, developer(SPAIN, SPAIN)))
                .isEqualTo(new Classification(Origin.NOT_SPANISH, Basis.GAME_EXCEPTION));
        assertThat(classify(GameDecision.INCLUDE, developer(DENMARK, DENMARK)))
                .isEqualTo(new Classification(Origin.SPANISH, Basis.GAME_EXCEPTION));
        assertThat(classify(GameDecision.INCLUDE))
                .isEqualTo(new Classification(Origin.SPANISH, Basis.GAME_EXCEPTION));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1000})
    void aCountryIsAnIsoNumericCode(int value) {
        assertThat(CountryCode.isValid(value)).isFalse();
        assertThatThrownBy(() -> new CountryCode(value))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Classification classify(GameDecision decision, DeveloperOrigin... developers) {
        return SpanishOriginPolicy.classify(Optional.ofNullable(decision), List.of(developers));
    }

    private static DeveloperOrigin developer(int provider, int editorial) {
        return new DeveloperOrigin(country(provider), country(editorial));
    }

    private static Optional<CountryCode> country(int value) {
        return value == NONE ? Optional.empty() : Optional.of(new CountryCode(value));
    }
}
