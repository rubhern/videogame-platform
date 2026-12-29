package com.videogameplatform.keycloak;

import static com.videogameplatform.keycloak.VerifiedSignups.transition;
import static org.keycloak.events.EventType.*;

import java.time.Instant;

public final class VerifiedSignupsTest {
    public static void main(String[] args) {
        long before = Instant.parse("2027-01-03T22:59:59.999Z").toEpochMilli();
        long after = before + 1;
        String waiting = transition(null, REGISTER, false, before);
        assert "pending".equals(waiting);
        assert "pending".equals(transition(waiting, VERIFY_EMAIL, false, after));
        String verified = transition(waiting, VERIFY_EMAIL, true, after);
        assert "2027-W01".equals(verified);
        assert verified.equals(transition(verified, VERIFY_EMAIL, true, after + 604800000L));
        assert verified.equals(transition(verified, REGISTER, true, before));
        assert "2026-W53".equals(transition(null, REGISTER, true, before));
        assert "2026-W14".equals(transition(null, REGISTER, true,
                Instant.parse("2026-03-29T22:00:00Z").toEpochMilli()));
        // Verification of an imported/admin account, linking and failed registration never enrol.
        assert transition(null, VERIFY_EMAIL, true, after) == null;
        assert transition(null, FEDERATED_IDENTITY_LINK, true, after) == null;
        assert transition(null, REGISTER_ERROR, false, after) == null;
    }
}
