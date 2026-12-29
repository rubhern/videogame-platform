package com.videogameplatform.api.delivery;

import com.videogameplatform.api.generated.CatalogueAdministrationApi;
import com.videogameplatform.api.generated.CatalogueApi;
import com.videogameplatform.api.generated.FeaturedReleasesApi;
import com.videogameplatform.api.generated.LibraryApi;
import com.videogameplatform.api.generated.NotificationsApi;
import com.videogameplatform.api.generated.PlatformPreferencesApi;
import com.videogameplatform.api.generated.PublicProfilesApi;
import com.videogameplatform.api.generated.RankingsApi;
import com.videogameplatform.api.generated.RatingsApi;
import com.videogameplatform.api.generated.ReleaseCalendarApi;
import com.videogameplatform.api.generated.ReleasesApi;
import com.videogameplatform.api.generated.ReviewModerationApi;
import com.videogameplatform.api.generated.ReviewsApi;
import com.videogameplatform.api.generated.WishlistApi;
import com.videogameplatform.api.generated.model.ProblemCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Central enforcement of the API convention that query parameters are closed.
 */
@Component
final class StrictQueryParameterInterceptor implements HandlerInterceptor {

    private static final String SEARCH_PARAMETER = "q";

    /** Parameters that choose an order: a sort, or the source whose ratings rank games. */
    private static final Set<String> ORDER_PARAMETERS = Set.of("sort", "source");

    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!(handler instanceof HandlerMethod method)) return true;
        boolean wishlist =
                WishlistApi.class.isAssignableFrom(method.getBeanType())
                        || LibraryApi.class.isAssignableFrom(method.getBeanType());
        boolean get = HttpMethod.GET.matches(request.getMethod());
        boolean publicProfiles = PublicProfilesApi.class.isAssignableFrom(method.getBeanType());
        boolean notifications = NotificationsApi.class.isAssignableFrom(method.getBeanType());
        if (!wishlist
                && !publicProfiles
                && !notifications
                && (!get || !isClosedQueryOperation(method))) return true;
        if ((wishlist || notifications)
                && !get
                && !Set.of(
                                "moveMyWish",
                                "setMyGameState",
                                "updateMyNotificationPreferences",
                                "unsubscribeWishlistEmail")
                        .contains(method.getMethod().getName())
                && request.getInputStream().read() != -1) {
            throw new HttpMessageNotReadableException(
                    "Commands without a declared body take none",
                    new ServletServerHttpRequest(request));
        }
        Set<QueryParameter> parameters = queryParameters(method);
        Set<String> allowed =
                parameters.stream()
                        .map(QueryParameter::name)
                        .collect(Collectors.toUnmodifiableSet());

        String unknown =
                request.getParameterMap().keySet().stream()
                        .filter(name -> !allowed.contains(name))
                        .sorted()
                        .findFirst()
                        .orElse(null);
        if (unknown != null) {
            ApiRequestException exception =
                    new ApiRequestException(
                            ProblemCode.REQUEST_PARAMETER_UNKNOWN, "/query/" + unknown);
            throw exception;
        }
        for (QueryParameter parameter : parameters) {
            String[] values = request.getParameterValues(parameter.name());
            if (values != null
                    && values[0].isBlank()
                    && com.videogameplatform.api.generated.RatingsApi.class.isAssignableFrom(
                            method.getBeanType())) {
                throw new ApiRequestException(
                        repeatedParameterCode(parameter, method), "/query/" + parameter.name());
            }
            if (values != null && values.length > 1 && !parameter.multiValued()) {
                ApiRequestException exception =
                        new ApiRequestException(
                                repeatedParameterCode(parameter, method),
                                "/query/" + parameter.name());
                throw exception;
            }
            if (values != null
                    && !parameter.acceptedValues().isEmpty()
                    && !parameter.acceptedValues().contains(values[0])) {
                ApiRequestException exception =
                        new ApiRequestException(
                                ORDER_PARAMETERS.contains(parameter.name())
                                        ? ProblemCode.SORT_INVALID
                                        : ProblemCode.FILTER_INVALID,
                                "/query/" + parameter.name());
                throw exception;
            }
        }
        return true;
    }

    /**
     * The public catalogue, personal and administration reads declare a closed query; other
     * operations are unaffected.
     */
    private static boolean isClosedQueryOperation(HandlerMethod method) {
        Class<?> beanType = method.getBeanType();
        return com.videogameplatform.api.generated.ProfileApi.class.isAssignableFrom(beanType)
                || com.videogameplatform.api.generated.HistoricalSynchronizationApi.class
                        .isAssignableFrom(beanType)
                || com.videogameplatform.api.generated.CatalogueTranslationsApi.class
                        .isAssignableFrom(beanType)
                || ReleasesApi.class.isAssignableFrom(beanType)
                || RankingsApi.class.isAssignableFrom(beanType)
                || com.videogameplatform.api.generated.PlatformCatalogueApi.class.isAssignableFrom(
                        beanType)
                || ReleaseCalendarApi.class.isAssignableFrom(beanType)
                || FeaturedReleasesApi.class.isAssignableFrom(beanType)
                || com.videogameplatform.api.generated.GameOfTheYearApi.class.isAssignableFrom(
                        beanType)
                || com.videogameplatform.api.generated.UpcomingHighlightsApi.class.isAssignableFrom(
                        beanType)
                || com.videogameplatform.api.generated.SpanishOriginApi.class.isAssignableFrom(
                        beanType)
                || CatalogueApi.class.isAssignableFrom(beanType)
                || RatingsApi.class.isAssignableFrom(beanType)
                || PlatformPreferencesApi.class.isAssignableFrom(beanType)
                || ReviewsApi.class.isAssignableFrom(beanType)
                || ReviewModerationApi.class.isAssignableFrom(beanType)
                || CatalogueAdministrationApi.class.isAssignableFrom(beanType);
    }

    private static Set<QueryParameter> queryParameters(HandlerMethod method) {
        return Arrays.stream(method.getMethodParameters())
                .map(StrictQueryParameterInterceptor::queryParameter)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** A repeated value is reported against the parameter it actually belongs to. */
    private static ProblemCode repeatedParameterCode(
            QueryParameter parameter, HandlerMethod method) {
        if (parameter.pagination()) {
            return ProblemCode.PAGINATION_INVALID;
        }
        if (ORDER_PARAMETERS.contains(parameter.name()) || "direction".equals(parameter.name()))
            return ProblemCode.SORT_INVALID;
        if (Set.of("from", "to").contains(parameter.name())) {
            // The release range is a filter; only the coverage read names its own range code.
            return ReleasesApi.class.isAssignableFrom(method.getBeanType())
                            || WishlistApi.class.isAssignableFrom(method.getBeanType())
                    ? ProblemCode.FILTER_INVALID
                    : ProblemCode.COVERAGE_RANGE_INVALID;
        }
        return SEARCH_PARAMETER.equals(parameter.name())
                ? ProblemCode.SEARCH_QUERY_INVALID
                : ProblemCode.FILTER_INVALID;
    }

    private static QueryParameter queryParameter(MethodParameter parameter) {
        RequestParam annotation = parameter.getParameterAnnotation(RequestParam.class);
        if (annotation == null) {
            return null;
        }
        String name = annotation.name().isBlank() ? annotation.value() : annotation.name();
        // A collection-typed parameter (an OpenAPI array such as platformIds/regionIds)
        // legitimately
        // repeats; scalar parameters stay single-valued and reject repetition.
        boolean multiValued =
                java.util.Collection.class.isAssignableFrom(parameter.getParameterType());
        return new QueryParameter(
                name,
                parameter.hasParameterAnnotation(Min.class),
                multiValued,
                acceptedValues(parameter.getParameterType()));
    }

    private static Set<String> acceptedValues(Class<?> parameterType) {
        // Only the canonical boolean literals; Spring's lenient on/yes/1 spellings stay outside
        // the closed query.
        if (Boolean.class.equals(parameterType)) {
            return Set.of("true", "false");
        }
        if (!parameterType.isEnum()) {
            return Set.of();
        }
        return Arrays.stream(parameterType.getEnumConstants())
                .map(Object::toString)
                .collect(Collectors.toUnmodifiableSet());
    }

    private record QueryParameter(
            String name, boolean pagination, boolean multiValued, Set<String> acceptedValues) {}
}
