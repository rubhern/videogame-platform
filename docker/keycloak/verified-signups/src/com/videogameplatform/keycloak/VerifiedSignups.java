package com.videogameplatform.keycloak;

import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.IsoFields;
import java.util.Locale;
import org.keycloak.Config;
import org.keycloak.events.Event;
import org.keycloak.events.EventListenerProvider;
import org.keycloak.events.EventListenerProviderFactory;
import org.keycloak.events.EventType;
import org.keycloak.events.admin.AdminEvent;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;

/** Keep one private attribute in the user's own transaction. Never persist the event. */
public final class VerifiedSignups implements EventListenerProviderFactory {
    static final String ATTRIBUTE = "gameometro.firstVerifiedWeek";
    private static final String PENDING = "pending";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    static String transition(String previous, EventType event, boolean verified, long millis) {
        if (event == EventType.REGISTER && previous == null) {
            if (!verified) return PENDING;
        } else if (event != EventType.VERIFY_EMAIL || !PENDING.equals(previous) || !verified) {
            return previous;
        }
        var date = Instant.ofEpochMilli(millis).atZone(MADRID);
        return String.format(Locale.ROOT, "%04d-W%02d",
                date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }

    @Override
    public EventListenerProvider create(KeycloakSession session) {
        return new EventListenerProvider() {
            @Override
            public void onEvent(Event event) {
                if (event.getError() != null || event.getUserId() == null
                        || (event.getType() != EventType.REGISTER && event.getType() != EventType.VERIFY_EMAIL)) {
                    return;
                }
                RealmModel realm = session.getContext().getRealm();
                if (realm == null || !realm.getId().equals(event.getRealmId())
                        || !("gameometro".equals(realm.getName()) || "videogame-platform".equals(realm.getName()))) {
                    return;
                }
                UserModel user = session.users().getUserById(realm, event.getUserId());
                if (user == null || user.getServiceAccountClientLink() != null) return;
                String previous = user.getFirstAttribute(ATTRIBUTE);
                String next = transition(previous, event.getType(), user.isEmailVerified(), event.getTime());
                if (next != null && !next.equals(previous)) user.setSingleAttribute(ATTRIBUTE, next);
            }

            @Override public void onEvent(AdminEvent event, boolean includeRepresentation) {}
            @Override public void close() {}
        };
    }

    @Override public boolean isGlobal() { return true; }
    @Override public String getId() { return "gameometro-verified-signups"; }
    @Override public void init(Config.Scope config) {}
    @Override public void postInit(KeycloakSessionFactory factory) {}
    @Override public void close() {}
}
