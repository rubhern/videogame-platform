package com.videogameplatform.catalogue.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class AttentionLevelsTest {

    private static final AttentionLevels STORED = new AttentionLevels(7, 7.5, 8);

    @Test
    void keepsAScaleWhoseStrongestSignalsBarelyMove() {
        assertThat(STORED.driftedFrom(STORED)).isFalse();
        assertThat(STORED.driftedFrom(new AttentionLevels(7.3, 7.2, 8.3))).isFalse();
    }

    @Test
    void replacesAScaleOnceAnySignalMovesEitherWay() {
        assertThat(STORED.driftedFrom(new AttentionLevels(7.4, 7.5, 8))).isTrue();
        assertThat(STORED.driftedFrom(new AttentionLevels(7, 7.1, 8))).isTrue();
        assertThat(STORED.driftedFrom(new AttentionLevels(7, 7.5, 8.5))).isTrue();
    }

    @Test
    void aFirstSignalReplacesAnEmptyScale() {
        var empty = new AttentionLevels(0, 0, 0);

        assertThat(empty.driftedFrom(empty)).isFalse();
        assertThat(empty.driftedFrom(new AttentionLevels(0.1, 0, 0))).isTrue();
    }

    @Test
    void rejectsALevelThatIsNotAMeasure() {
        assertThatIllegalArgumentException().isThrownBy(() -> new AttentionLevels(-1, 0, 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AttentionLevels(0, Double.NaN, 0));
    }
}
