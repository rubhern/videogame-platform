package com.videogameplatform.catalogue.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ReleaseExpectationPolicyTest {

    @ParameterizedTest(name = "{1} games on level {0} make a level {2} day")
    @CsvSource({
        // One game alone decides its day, on every level.
        "1, 1, 1",
        "2, 1, 2",
        "3, 1, 3",
        "4, 1, 4",
        "5, 1, 5",
        // However many barely known games share a day, they never raise it.
        "1, 150, 1",
        "2, 150, 2",
        // Three anticipated games on the same level raise it by one, and only by one.
        "3, 2, 3",
        "3, 3, 4",
        "3, 40, 4",
        "4, 2, 4",
        "4, 3, 5",
        "5, 3, 5"
    })
    void aDayFollowsItsStrongestGameAndOnlyAnticipatedGamesRaiseIt(
            int strongest, long games, int expected) {
        assertThat(ReleaseExpectationPolicy.dayLevel(strongest, games)).isEqualTo(expected);
    }
}
