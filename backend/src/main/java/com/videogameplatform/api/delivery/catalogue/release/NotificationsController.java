package com.videogameplatform.api.delivery.catalogue.release;

import com.videogameplatform.api.delivery.ApiRequestException;
import com.videogameplatform.api.delivery.catalogue.CatalogueCoverMapper;
import com.videogameplatform.api.generated.NotificationsApi;
import com.videogameplatform.api.generated.model.NotificationInbox;
import com.videogameplatform.api.generated.model.ProblemCode;
import com.videogameplatform.api.generated.model.WishlistNotificationPreferenceChange;
import com.videogameplatform.api.generated.model.WishlistNotificationPreferences;
import com.videogameplatform.api.generated.model.WishlistReleaseNotification;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail;
import com.videogameplatform.catalogue.application.wishlist.WishlistNotifications;
import com.videogameplatform.identity.application.AccountOperationException;
import com.videogameplatform.identity.application.CurrentUser;
import com.videogameplatform.identity.application.CurrentUserUnavailableException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class NotificationsController implements NotificationsApi {
    private final CurrentUser user;
    private final WishlistNotifications notifications;
    private final CatalogueCoverMapper covers;
    private final WishlistEmail email;

    public NotificationsController(
            CurrentUser user,
            WishlistNotifications notifications,
            CatalogueCoverMapper covers,
            WishlistEmail email) {
        this.user = user;
        this.notifications = notifications;
        this.covers = covers;
        this.email = email;
    }

    @Override
    public ResponseEntity<WishlistNotificationPreferences> getMyNotificationPreferences() {
        var owner = user.currentUserId().orElseThrow(CurrentUserUnavailableException::new);
        return preference(email.preference(owner, verifiedEmail()));
    }

    @Override
    public ResponseEntity<WishlistNotificationPreferences> updateMyNotificationPreferences(
            String csrfToken, WishlistNotificationPreferenceChange choice) {
        try {
            return preference(
                    user.changeAsCurrentUser(
                            owner ->
                                    email.change(
                                            owner,
                                            verifiedEmail(),
                                            choice.getEmailEnabled(),
                                            choice.getNoticeVersion().getValue())));
        } catch (WishlistEmail.EnrollmentUnavailable unavailable) {
            throw new AccountOperationException(AccountOperationException.Reason.UNAVAILABLE);
        }
    }

    @Override
    public ResponseEntity<Void> unsubscribeWishlistEmail(String token, String action) {
        if (!"One-Click".equals(action)) {
            throw new ApiRequestException(ProblemCode.FILTER_INVALID, "/form/List-Unsubscribe");
        }
        email.unsubscribe(UUID.fromString(token));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static ResponseEntity<WishlistNotificationPreferences> preference(
            WishlistEmail.Preference value) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new WishlistNotificationPreferences(value.enabled(), value.canEnable()));
    }

    private static String verifiedEmail() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof OidcUser principal)) return null;
        // The aligned realm gates sign-in on email verification. Production's deliberately
        // narrow UserInfo projection can omit email_verified, but any explicit false fails closed.
        if (Boolean.FALSE.equals(principal.getClaimAsBoolean("email_verified"))) return null;
        var info = principal.getUserInfo();
        String address = info == null ? null : info.getEmail();
        if (address == null) address = principal.getIdToken().getEmail();
        if (address == null
                || address.isBlank()
                || address.length() > 500
                || address.codePoints().anyMatch(Character::isISOControl)) return null;
        try {
            var mailbox = new InternetAddress(address, true);
            mailbox.validate();
            return !mailbox.isGroup() && address.equals(mailbox.getAddress()) ? address : null;
        } catch (AddressException invalid) {
            return null;
        }
    }

    @Override
    public ResponseEntity<NotificationInbox> listMyNotifications() {
        var owner = user.currentUserId().orElseThrow(CurrentUserUnavailableException::new);
        var items =
                notifications.unread(owner).stream()
                        .map(
                                item ->
                                        new WishlistReleaseNotification(
                                                item.gameId(),
                                                item.slug(),
                                                item.title(),
                                                covers.toResponse(item.cover()),
                                                item.releaseDay()))
                        .toList();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new NotificationInbox(items));
    }

    @Override
    public ResponseEntity<Void> readMyReleaseNotification(
            String gameId, LocalDate releaseDay, String csrfToken) {
        user.changeAsCurrentUser(
                owner -> {
                    notifications.markRead(owner, gameId, releaseDay);
                    return null;
                });
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
