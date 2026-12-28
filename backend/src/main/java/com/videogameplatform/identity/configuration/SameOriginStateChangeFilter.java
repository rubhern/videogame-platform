package com.videogameplatform.identity.configuration;

import com.videogameplatform.identity.application.CurrentUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates personal and administration APIs before CSRF and rejects cross-origin state
 * changes.
 */
final class SameOriginStateChangeFilter extends OncePerRequestFilter {

    private static final String FETCH_SITE_HEADER = "Sec-Fetch-Site";

    private static final String FEEDBACK_PATH = "/api/v1/feedback";

    private static final Pattern REVIEW_REPORT =
            Pattern.compile("/api/v1/reviews/[0-9A-Fa-f-]{36}/reports");

    private static final String PERSONAL_API_PATH = "/api/v1/me/";

    private static final String ADMINISTRATION_API_PATH = "/api/v1/admin/";

    private final CsrfProblemAccessDeniedHandler accessDeniedHandler;
    private final AuthenticationProblemEntryPoint authenticationEntryPoint;
    private final CurrentUser currentUser;

    SameOriginStateChangeFilter(
            CsrfProblemAccessDeniedHandler accessDeniedHandler,
            AuthenticationProblemEntryPoint authenticationEntryPoint,
            CurrentUser currentUser) {
        this.accessDeniedHandler = accessDeniedHandler;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.currentUser = currentUser;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !isPersonalApi(request)
                && !isAdministrationApi(request)
                && !isSessionMutation(request)
                && !isFeedbackSubmission(request)
                && !isGameDetailVisit(request)
                && !isReviewReport(request)
                && !isRatingIntentStart(request);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if ((isPersonalApi(request) || isAdministrationApi(request))
                && currentUser.currentUserId().isEmpty()) {
            authenticationEntryPoint.commence(
                    request,
                    response,
                    new InsufficientAuthenticationException("Authenticated OIDC session required"));
            return;
        }
        if (isStateChange(request)
                && (!hasTrustedOrigin(request) || !hasTrustedFetchMetadata(request))) {
            accessDeniedHandler.handle(
                    request, response, new CsrfException("Cross-origin state change rejected"));
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static boolean isPersonalApi(HttpServletRequest request) {
        return request.getRequestURI().startsWith(request.getContextPath() + PERSONAL_API_PATH);
    }

    private static boolean isAdministrationApi(HttpServletRequest request) {
        return request.getRequestURI()
                .startsWith(request.getContextPath() + ADMINISTRATION_API_PATH);
    }

    private static boolean isSessionMutation(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod())
                && (request.getContextPath() + IdentitySecurityConfiguration.SESSION_PATH)
                        .equals(request.getRequestURI());
    }

    static boolean isFeedbackSubmission(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod())
                && (request.getContextPath() + FEEDBACK_PATH).equals(request.getRequestURI());
    }

    static boolean isGameDetailVisit(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod())
                && (request.getContextPath() + "/api/v1/game-detail-visits")
                        .equals(request.getRequestURI());
    }

    /** Exactly {@code POST /api/v1/reviews/{reviewId}/reports}; no other path may match. */
    static boolean isReviewReport(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod())
                && request.getRequestURI().startsWith(request.getContextPath())
                && REVIEW_REPORT
                        .matcher(
                                request.getRequestURI()
                                        .substring(request.getContextPath().length()))
                        .matches();
    }

    private static boolean isRatingIntentStart(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod())
                && (request.getContextPath() + "/auth/rating-intent/start")
                        .equals(request.getRequestURI());
    }

    private static boolean isStateChange(HttpServletRequest request) {
        return isSessionMutation(request)
                || isFeedbackSubmission(request)
                || isGameDetailVisit(request)
                || isReviewReport(request)
                || isRatingIntentStart(request)
                || (isPersonalApi(request)
                        && (HttpMethod.POST.matches(request.getMethod())
                                || HttpMethod.PUT.matches(request.getMethod())
                                || HttpMethod.DELETE.matches(request.getMethod())))
                || (isAdministrationApi(request) && HttpMethod.POST.matches(request.getMethod()));
    }

    private static boolean hasTrustedOrigin(HttpServletRequest request) {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin == null) {
            return true;
        }
        try {
            URI value = new URI(origin);
            return value.getUserInfo() == null
                    && value.getPath().isEmpty()
                    && value.getQuery() == null
                    && value.getFragment() == null
                    && request.getScheme().equalsIgnoreCase(value.getScheme())
                    && request.getServerName().equalsIgnoreCase(value.getHost())
                    && effectivePort(request.getScheme(), request.getServerPort())
                            == effectivePort(value.getScheme(), value.getPort());
        } catch (URISyntaxException exception) {
            return false;
        }
    }

    private static boolean hasTrustedFetchMetadata(HttpServletRequest request) {
        String fetchSite = request.getHeader(FETCH_SITE_HEADER);
        return fetchSite == null || "same-origin".equals(fetchSite.toLowerCase(Locale.ROOT));
    }

    private static int effectivePort(String scheme, int port) {
        if (port >= 0) {
            return port;
        }
        return "https".equalsIgnoreCase(scheme) ? 443 : 80;
    }
}
