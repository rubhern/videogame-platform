package com.videogameplatform.api.delivery;

import com.videogameplatform.api.generated.ReleasesApi;
import com.videogameplatform.api.generated.model.CatalogueSynchronizationWindow;
import com.videogameplatform.api.generated.model.ErrorCategory;
import com.videogameplatform.api.generated.model.FeaturedGranularity;
import com.videogameplatform.api.generated.model.FeedbackSubmission;
import com.videogameplatform.api.generated.model.PlatformPreferencesWrite;
import com.videogameplatform.api.generated.model.Problem;
import com.videogameplatform.api.generated.model.ProblemCode;
import com.videogameplatform.api.generated.model.PublicProfileSettingsCommand;
import com.videogameplatform.api.generated.model.ReleaseSort;
import com.videogameplatform.api.generated.model.Violation;
import com.videogameplatform.catalogue.application.CatalogueNotReadyException;
import com.videogameplatform.catalogue.application.CatalogueReadException;
import com.videogameplatform.catalogue.application.details.GameNotFoundException;
import com.videogameplatform.catalogue.application.preferences.PlatformPreferenceInvalidException;
import com.videogameplatform.catalogue.application.releases.FeaturedPeriodOutOfRangeException;
import com.videogameplatform.catalogue.application.releases.ReleaseQueryValidationException;
import com.videogameplatform.catalogue.application.search.SearchQueryInvalidException;
import com.videogameplatform.identity.application.CurrentUserUnavailableException;
import com.videogameplatform.identity.application.PlayerProfiles.Rejected;
import com.videogameplatform.ratings.application.PersonalRatingReadException;
import com.videogameplatform.ratings.application.PersonalRatingsReadException;
import com.videogameplatform.ratings.application.RatingAlreadyExistsException;
import com.videogameplatform.ratings.application.RatingNotEligibleException;
import com.videogameplatform.ratings.application.RatingNotFoundException;
import com.videogameplatform.ratings.application.RatingPlatformNotSupportedException;
import com.videogameplatform.ratings.application.RatingPlatformsInvalidException;
import com.videogameplatform.ratings.application.RatingScoreSourceInvalidException;
import com.videogameplatform.ratings.application.RatingValueInvalidException;
import com.videogameplatform.ratings.application.RatingWriteConflictException;
import com.videogameplatform.ratings.application.RatingWriteException;
import com.videogameplatform.ratings.application.reviews.ReviewRejectedException;
import jakarta.servlet.http.HttpServletResponse;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

/** Maps delivery and catalogue failures to the reviewed stable Problem Details contract. */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    private static final String CORRELATION_ID_NAME = "correlationId";
    // Read by the platform request-completion event; the name is shared by literal convention.
    private static final String ERROR_CODE_ATTRIBUTE =
            "com.videogameplatform.observability.error-code";
    private static final Pattern SQL_STATE = Pattern.compile("[0-9A-Z]{5}");
    private static final Pattern PLATFORM_VALUE_FIELD =
            Pattern.compile("platforms\\[(\\d+)]\\.value");
    private static final int MAX_CAUSE_DEPTH = 16;
    private static final String GAME_ID_PATH_POINTER = "/path/gameId";
    private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(com.videogameplatform.identity.application.AccountOperationException.class)
    public ResponseEntity<Problem> accountOperation(
            com.videogameplatform.identity.application.AccountOperationException failure,
            HttpServletResponse response) {
        boolean recent =
                failure.reason()
                        == com.videogameplatform.identity.application.AccountOperationException
                                .Reason.RECENT_AUTHENTICATION;
        return problem(
                response,
                recent ? HttpStatus.FORBIDDEN : HttpStatus.SERVICE_UNAVAILABLE,
                recent
                        ? ProblemCode.RECENT_AUTHENTICATION_REQUIRED
                        : ProblemCode.ACCOUNT_OPERATION_UNAVAILABLE,
                recent ? "Recent authentication required" : "Account operation unavailable",
                recent
                        ? "Authenticate again before confirming account deletion."
                        : "Retry later or contact the owner. No completion is claimed.",
                recent ? ErrorCategory.AUTHENTICATION : ErrorCategory.TECHNICAL,
                "/",
                "Account operation was not completed.");
    }

    @ExceptionHandler(Rejected.class)
    ResponseEntity<Problem> publicProfileRejected(
            Rejected rejection, HttpServletResponse response) {
        return switch (rejection.reason()) {
            case INVALID_ALIAS -> invalidAlias(response);
            case SECTION_REQUIRED ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            ProblemCode.PUBLIC_PROFILE_SECTION_REQUIRED,
                            "Public profile requires a section",
                            "Choose ratings or wishlist before publishing.",
                            ErrorCategory.VALIDATION,
                            "/body/published",
                            "Enable at least one section.");
            case ALIAS_UNAVAILABLE ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            ProblemCode.PUBLIC_ALIAS_UNAVAILABLE,
                            "Alias is unavailable",
                            "Choose another alias.",
                            ErrorCategory.CONFLICT,
                            "/body/alias",
                            "This alias is unavailable.");
            case CHANGE_TOO_SOON ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            ProblemCode.PUBLIC_ALIAS_CHANGE_TOO_SOON,
                            "Alias change is too soon",
                            "Wait 30 days from choosing or changing the alias.",
                            ErrorCategory.CONFLICT,
                            "/body/alias",
                            "Keep the current alias until the wait ends.");
            case STALE_REVISION ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            ProblemCode.PUBLIC_PROFILE_REVISION_CONFLICT,
                            "Profile revision has changed",
                            "Read the latest settings before trying again.",
                            ErrorCategory.CONFLICT,
                            "/body/revision",
                            "The current revision is required.");
            case NOT_FOUND ->
                    problem(
                            response,
                            HttpStatus.NOT_FOUND,
                            ProblemCode.PUBLIC_PROFILE_NOT_FOUND,
                            "Public profile was not found",
                            "The requested profile or section is unavailable.",
                            ErrorCategory.NOT_FOUND,
                            "/path/alias",
                            "Check the address.");
        };
    }

    private static ResponseEntity<Problem> invalidAlias(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.UNPROCESSABLE_CONTENT,
                ProblemCode.PUBLIC_ALIAS_INVALID,
                "Alias is invalid",
                "Choose a valid alias that is not reserved.",
                ErrorCategory.VALIDATION,
                "/body/alias",
                "Use 3 to 24 letters, digits and interior hyphens.");
    }

    @ExceptionHandler(ApiRequestException.class)
    public ResponseEntity<Problem> requestInvalid(
            ApiRequestException exception, HttpServletResponse response) {
        return switch (exception.code()) {
            case SORT_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            ProblemCode.SORT_INVALID,
                            "Sort is invalid",
                            "Use a supported sort and direction.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Select a supported ordering.");
            case FILTER_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Release filter is invalid",
                            "Correct the release range or filter combination.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Use exactly one supported release range or filter value.");
            case PAGINATION_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Pagination is invalid",
                            "Use page at least 1 and pageSize from 1 through 100.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Use an integer inside the supported pagination range.");
            case SEARCH_QUERY_INVALID -> searchQueryInvalid(response, exception.pointer());
            case COVERAGE_RANGE_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Coverage range is invalid",
                            "Use one from and one to date, with from not after to.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Use a single ISO date that does not precede from.");
            case HISTORICAL_SYNCHRONIZATION_RANGE_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Historical synchronization rejected",
                            "Use an inclusive date range between 1950 and 2099.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Use an inclusive date range between 1950 and 2099.");
            case HISTORICAL_SYNCHRONIZATION_NOT_FOUND ->
                    problem(
                            response,
                            HttpStatus.NOT_FOUND,
                            exception.code(),
                            "Historical synchronization rejected",
                            "The named historical synchronization does not exist.",
                            ErrorCategory.NOT_FOUND,
                            exception.pointer(),
                            "The named historical synchronization does not exist.");
            case TRANSLATION_EXECUTION_CONFLICT ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            exception.code(),
                            "Translation execution rejected",
                            "Read the execution again. It has changed or does not accept this command.",
                            ErrorCategory.CONFLICT,
                            exception.pointer(),
                            "Read the execution again before issuing a command.");
            case HISTORICAL_SYNCHRONIZATION_CONFLICT ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            exception.code(),
                            "Historical synchronization rejected",
                            "Read the historical state. Existing unfinished work or an active run prevents this command.",
                            ErrorCategory.CONFLICT,
                            exception.pointer(),
                            "Read the historical state. Existing unfinished work or an active run prevents this command.");
            case SYNCHRONIZATION_RANGE_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Synchronization interval is invalid",
                            "Use from not after to, at most 184 days apart, between 1950-01-01"
                                    + " and 2099-12-31.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Use a supported date inside a bounded interval.");
            case SYNCHRONIZATION_DISABLED ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Synchronization is disabled",
                            "This environment has no provider access; nothing was started.",
                            ErrorCategory.BUSINESS_RULE,
                            exception.pointer(),
                            "Configure provider access before requesting a synchronization.");
            case SYNCHRONIZATION_ALREADY_RUNNING ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            exception.code(),
                            "A synchronization is already running",
                            "Wait for the current run to finish, then request again.",
                            ErrorCategory.CONFLICT,
                            exception.pointer(),
                            "Only one synchronization runs at a time.");
            case EDITORIAL_ATTENTION_FILE_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Editorial attention file rejected",
                            "Correct the indicated member of the file, then preview it again.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Use a value the editorial file schema accepts.");
            case EDITORIAL_ATTENTION_RANGE_CONFLICT ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            exception.code(),
                            "Another editorial list covers part of the range",
                            "Delete the overlapping list, then load the file again.",
                            ErrorCategory.CONFLICT,
                            exception.pointer(),
                            "Editorial list ranges never overlap.");
            case GAME_OF_THE_YEAR_FILE_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Game of the Year file rejected",
                            "Correct the indicated member of the file, then preview it again.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Use a value the Game of the Year file schema accepts.");
            case GAME_OF_THE_YEAR_EDITION_NOT_FOUND ->
                    problem(
                            response,
                            HttpStatus.NOT_FOUND,
                            exception.code(),
                            "Game of the Year edition was not found",
                            "No available edition has this year.",
                            ErrorCategory.NOT_FOUND,
                            exception.pointer(),
                            "Use the year of an available edition.");
            case STUDIO_NOT_FOUND ->
                    problem(
                            response,
                            HttpStatus.NOT_FOUND,
                            exception.code(),
                            "Studio was not found",
                            "No studio of the catalogue has this identity.",
                            ErrorCategory.NOT_FOUND,
                            exception.pointer(),
                            "Use a studio identity from the studio list.");
            case GAME_NOT_FOUND ->
                    problem(
                            response,
                            HttpStatus.NOT_FOUND,
                            exception.code(),
                            "Game was not found",
                            "No game of the catalogue has this identity.",
                            ErrorCategory.NOT_FOUND,
                            exception.pointer(),
                            "Use the identity of a catalogued game.");
            case SPANISH_ORIGIN_EVIDENCE_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Spanish origin evidence rejected",
                            "Correct the indicated member, then save again.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "State a country or decision, a justification and, optionally, an https"
                                    + " page.");
            case PRODUCT_SETTING_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Product setting change rejected",
                            "Correct the indicated change, then save again.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Use a registered setting once, a value inside its range and kind,"
                                    + " and keep the cross-setting rules.");
            case PRODUCT_SETTINGS_REVISION_CONFLICT ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            exception.code(),
                            "Product settings changed meanwhile",
                            "Read the settings again, then repeat the change.",
                            ErrorCategory.CONFLICT,
                            exception.pointer(),
                            "Settings change one revision at a time.");
            case EDITORIAL_ATTENTION_LIST_NOT_FOUND ->
                    problem(
                            response,
                            HttpStatus.NOT_FOUND,
                            exception.code(),
                            "Editorial list was not found",
                            "No list has this identity; nothing changed.",
                            ErrorCategory.NOT_FOUND,
                            exception.pointer(),
                            "Use a list identity from the editorial attention overview.");
            case SYNCHRONIZATION_RUN_NOT_FOUND ->
                    problem(
                            response,
                            HttpStatus.NOT_FOUND,
                            exception.code(),
                            "Synchronization run was not found",
                            "Run history holds no run with this identifier; nothing changed.",
                            ErrorCategory.NOT_FOUND,
                            exception.pointer(),
                            "Use a run identifier from the synchronization status.");
            case SYNCHRONIZATION_RUN_FINISHED ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            exception.code(),
                            "The synchronization run already finished",
                            "Read the run status for its result; nothing changed.",
                            ErrorCategory.CONFLICT,
                            exception.pointer(),
                            "The run no longer holds synchronization ownership.");
            case SYNCHRONIZATION_RUN_NOT_STALE ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            exception.code(),
                            "The synchronization run is still alive",
                            "Its worker gave a heartbeat within the abandonment period; request its"
                                    + " stop instead.",
                            ErrorCategory.CONFLICT,
                            exception.pointer(),
                            "Only a run without a recent heartbeat can be abandoned.");
            case REQUEST_PARAMETER_UNKNOWN ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Request parameter is unknown",
                            "Remove unsupported query parameters.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "This query parameter is not supported.");
            case FEEDBACK_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            exception.code(),
                            "Feedback is invalid",
                            "Check the selected category, message and optional contact email.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Correct the indicated field.");
            case REQUEST_TOO_LARGE ->
                    problem(
                            response,
                            HttpStatus.CONTENT_TOO_LARGE,
                            exception.code(),
                            "Request is too large",
                            "The request body exceeds the allowed size.",
                            ErrorCategory.VALIDATION,
                            exception.pointer(),
                            "Send a smaller body.");
            case FEEDBACK_UNAVAILABLE, SERVICE_OVERLOADED ->
                    feedbackUnavailable(exception, response);
            case PRECONDITION_REQUIRED -> preconditionRequired(response);
            case REQUEST_MALFORMED ->
                    "/body".equals(exception.pointer())
                            ? requestMalformed(response)
                            : preconditionHeaderMalformed(response, exception.pointer());
            default -> unexpectedFailure(exception, response);
        };
    }

    @ExceptionHandler(
            com.videogameplatform.ratings.application.PersonalRatingsQueryInvalidException.class)
    ResponseEntity<Problem> personalRatingsQueryInvalid(
            com.videogameplatform.ratings.application.PersonalRatingsQueryInvalidException
                    exception,
            HttpServletResponse response) {
        var code =
                switch (exception.field()) {
                    case SEARCH -> ProblemCode.SEARCH_QUERY_INVALID;
                    case SORT, DIRECTION -> ProblemCode.SORT_INVALID;
                    case PAGINATION -> ProblemCode.PAGINATION_INVALID;
                    case GAME_IDS -> ProblemCode.FILTER_INVALID;
                };
        String pointer =
                switch (exception.field()) {
                    case SEARCH -> "/query/q";
                    case SORT -> "/query/sort";
                    case DIRECTION -> "/query/direction";
                    case PAGINATION -> "/query/page";
                    case GAME_IDS -> "/query/gameIds";
                };
        return requestInvalid(new ApiRequestException(code, pointer), response);
    }

    /**
     * The session was revoked or ended after the security filters admitted the request; answers
     * exactly like the authentication entry point.
     */
    @ExceptionHandler(
            com.videogameplatform.catalogue.application.administration
                    .EditorialAttentionFileInvalidException.class)
    ResponseEntity<Problem> editorialAttentionFileInvalid(
            com.videogameplatform.catalogue.application.administration
                            .EditorialAttentionFileInvalidException
                    exception,
            HttpServletResponse response) {
        // An assignment pointer names the request; any other names the file under /content.
        String pointer =
                exception.pointer().startsWith("/assignments")
                        ? exception.pointer()
                        : "/content" + exception.pointer();
        return requestInvalid(
                new ApiRequestException(ProblemCode.EDITORIAL_ATTENTION_FILE_INVALID, pointer),
                response);
    }

    /** A Game of the Year file or an assignment the operator can correct (UC-029). */
    @ExceptionHandler(
            com.videogameplatform.catalogue.application.administration
                    .GameOfTheYearFileInvalidException.class)
    ResponseEntity<Problem> gameOfTheYearFileInvalid(
            com.videogameplatform.catalogue.application.administration
                            .GameOfTheYearFileInvalidException
                    exception,
            HttpServletResponse response) {
        // An assignment pointer names the request; any other names the file under /content.
        String pointer =
                exception.pointer().startsWith("/assignments")
                        ? exception.pointer()
                        : "/content" + exception.pointer();
        return requestInvalid(
                new ApiRequestException(ProblemCode.GAME_OF_THE_YEAR_FILE_INVALID, pointer),
                response);
    }

    @ExceptionHandler(
            com.videogameplatform.catalogue.application.awards.GameOfTheYearEditionNotFoundException
                    .class)
    ResponseEntity<Problem> gameOfTheYearEditionNotFound(HttpServletResponse response) {
        return requestInvalid(
                new ApiRequestException(
                        ProblemCode.GAME_OF_THE_YEAR_EDITION_NOT_FOUND, "/query/year"),
                response);
    }

    @ExceptionHandler(CurrentUserUnavailableException.class)
    ResponseEntity<Problem> currentUserUnavailable(HttpServletResponse response) {
        String correlationId = correlationId(response);
        reportErrorCode(ProblemCode.AUTHENTICATION_REQUIRED);
        Problem body =
                new Problem(
                        "urn:videogame-platform:problem:authentication-required",
                        "Authentication is required",
                        HttpStatus.UNAUTHORIZED.value(),
                        "Establish a session before accessing this resource.",
                        "urn:videogame-platform:problem-instance:" + correlationId,
                        ProblemCode.AUTHENTICATION_REQUIRED,
                        ErrorCategory.AUTHENTICATION,
                        correlationId);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(CORRELATION_ID_HEADER, correlationId)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    @ExceptionHandler(RatingNotFoundException.class)
    ResponseEntity<Problem> ratingNotFound(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.NOT_FOUND,
                ProblemCode.RATING_NOT_FOUND,
                "Rating was not found",
                "No active rating exists in the authenticated scope.",
                ErrorCategory.NOT_FOUND,
                GAME_ID_PATH_POINTER,
                "Read a rating owned by the authenticated user.");
    }

    @ExceptionHandler(RatingAlreadyExistsException.class)
    ResponseEntity<Problem> ratingAlreadyExists(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.PRECONDITION_FAILED,
                ProblemCode.RATING_ALREADY_EXISTS,
                "Rating already exists",
                "Read the existing rating before choosing update intent.",
                ErrorCategory.CONFLICT,
                "/headers/If-None-Match",
                "Use the current strong ETag with update intent.");
    }

    @ExceptionHandler(RatingWriteConflictException.class)
    ResponseEntity<Problem> ratingWriteConflict(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.PRECONDITION_FAILED,
                ProblemCode.RATING_WRITE_CONFLICT,
                "Rating write conflict",
                "The rating changed; refresh before explicitly retrying.",
                ErrorCategory.CONFLICT,
                "/headers/If-Match",
                "Use the current strong ETag.");
    }

    @ExceptionHandler(RatingNotEligibleException.class)
    ResponseEntity<Problem> ratingNotEligible(
            RatingNotEligibleException exception, HttpServletResponse response) {
        boolean review = "RELEASE_REVIEW_REQUIRED".equals(exception.reason());
        ResponseEntity<Problem> result =
                problem(
                        response,
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        review
                                ? ProblemCode.RELEASE_DATA_REVIEW_REQUIRED
                                : ProblemCode.RATING_NOT_ELIGIBLE,
                        review ? "Release data requires review" : "Rating is not eligible",
                        review
                                ? "Current release evidence cannot authorize this rating command safely."
                                : "The game does not currently have qualifying release evidence.",
                        ErrorCategory.BUSINESS_RULE,
                        GAME_ID_PATH_POINTER,
                        "Choose a game with qualifying release evidence.");
        result.getBody()
                .setEligibilityReason(Problem.EligibilityReasonEnum.valueOf(exception.reason()));
        return result;
    }

    @ExceptionHandler(ReviewRejectedException.class)
    ResponseEntity<Problem> reviewRejected(
            ReviewRejectedException rejection, HttpServletResponse response) {
        return switch (rejection.reason()) {
            case NOT_FOUND ->
                    problem(
                            response,
                            HttpStatus.NOT_FOUND,
                            ProblemCode.REVIEW_NOT_FOUND,
                            "Review was not found",
                            "No review in this scope has this identity.",
                            ErrorCategory.NOT_FOUND,
                            "/path",
                            "Use the identity of an existing review.");
            case TEXT_INVALID -> reviewTextInvalid(response);
            case ALIAS_REQUIRED ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            ProblemCode.REVIEW_ALIAS_REQUIRED,
                            "A public alias is required",
                            "Choose a public alias before publishing a review.",
                            ErrorCategory.BUSINESS_RULE,
                            "/alias",
                            "Save an alias in the public profile settings.");
            case DAILY_LIMIT_REACHED ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            ProblemCode.REVIEW_DAILY_LIMIT_REACHED,
                            "Daily review limit reached",
                            "Five new reviews can be created each day. Try again tomorrow.",
                            ErrorCategory.BUSINESS_RULE,
                            "/review",
                            "Existing reviews can still be edited.");
            case NOT_ELIGIBLE -> reviewNotEligible(rejection.eligibility(), response);
            case ALREADY_EXISTS ->
                    problem(
                            response,
                            HttpStatus.PRECONDITION_FAILED,
                            ProblemCode.REVIEW_ALREADY_EXISTS,
                            "Review already exists",
                            "Read the existing review before editing it.",
                            ErrorCategory.CONFLICT,
                            "/headers/If-None-Match",
                            "Use the current strong ETag to edit.");
            case WRITE_CONFLICT ->
                    problem(
                            response,
                            HttpStatus.PRECONDITION_FAILED,
                            ProblemCode.REVIEW_WRITE_CONFLICT,
                            "Review write conflict",
                            "The review changed; read it again before retrying.",
                            ErrorCategory.CONFLICT,
                            "/headers/If-Match",
                            "Use the current strong ETag.");
            case REPORT_INVALID ->
                    reviewCommandInvalid(ProblemCode.REVIEW_REPORT_INVALID, response);
            case DECISION_INVALID ->
                    reviewCommandInvalid(ProblemCode.REVIEW_DECISION_INVALID, response);
            case HELD_TERMS_INVALID ->
                    reviewCommandInvalid(ProblemCode.REVIEW_HELD_TERMS_INVALID, response);
            case HELD_TERMS_CONFLICT ->
                    problem(
                            response,
                            HttpStatus.CONFLICT,
                            ProblemCode.REVIEW_HELD_TERMS_CONFLICT,
                            "Held terms changed meanwhile",
                            "Read the list again, then repeat the change.",
                            ErrorCategory.CONFLICT,
                            "/revision",
                            "Use the current revision.");
        };
    }

    private static ResponseEntity<Problem> reviewTextInvalid(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.UNPROCESSABLE_CONTENT,
                ProblemCode.REVIEW_TEXT_INVALID,
                "Review text is invalid",
                "Write between 50 and 2000 characters.",
                ErrorCategory.VALIDATION,
                "/text",
                "Use plain text of 50 to 2000 characters without surrounding blanks.");
    }

    private static ResponseEntity<Problem> reviewNotEligible(
            String eligibility, HttpServletResponse response) {
        boolean review = "RELEASE_REVIEW_REQUIRED".equals(eligibility);
        ResponseEntity<Problem> result =
                problem(
                        response,
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        review
                                ? ProblemCode.RELEASE_DATA_REVIEW_REQUIRED
                                : ProblemCode.REVIEW_NOT_ELIGIBLE,
                        review ? "Release data requires review" : "Review is not eligible",
                        "The game does not currently have qualifying release evidence.",
                        ErrorCategory.BUSINESS_RULE,
                        GAME_ID_PATH_POINTER,
                        "Choose a game with qualifying release evidence.");
        result.getBody().setEligibilityReason(Problem.EligibilityReasonEnum.valueOf(eligibility));
        return result;
    }

    private static ResponseEntity<Problem> reviewCommandInvalid(
            ProblemCode code, HttpServletResponse response) {
        return switch (code) {
            case REVIEW_TEXT_INVALID -> reviewTextInvalid(response);
            case REVIEW_REPORT_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            code,
                            "Review report is invalid",
                            "Choose a reason and use at most 500 characters.",
                            ErrorCategory.VALIDATION,
                            "/body",
                            "Correct the reason or the details.");
            case REVIEW_DECISION_INVALID ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            code,
                            "Review decision rejected",
                            "The action does not apply to the current state or lacks its reason.",
                            ErrorCategory.BUSINESS_RULE,
                            "/action",
                            "Read the review again and choose an action it accepts.");
            default ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            code,
                            "Held terms rejected",
                            "Use at most 300 terms of 2 to 60 letters, digits or spaces.",
                            ErrorCategory.VALIDATION,
                            "/terms",
                            "Correct the list; nothing changed.");
        };
    }

    /** The Problem code of a review command body that fails its schema. */
    private static Optional<ProblemCode> reviewBodyCode(Class<?> type) {
        if (com.videogameplatform.api.generated.model.ReviewWrite.class.equals(type)) {
            return Optional.of(ProblemCode.REVIEW_TEXT_INVALID);
        }
        if (com.videogameplatform.api.generated.model.ReviewReportSubmission.class.equals(type)) {
            return Optional.of(ProblemCode.REVIEW_REPORT_INVALID);
        }
        if (com.videogameplatform.api.generated.model.ReviewDecision.class.equals(type)) {
            return Optional.of(ProblemCode.REVIEW_DECISION_INVALID);
        }
        return com.videogameplatform.api.generated.model.ReviewHeldTerms.class.equals(type)
                ? Optional.of(ProblemCode.REVIEW_HELD_TERMS_INVALID)
                : Optional.empty();
    }

    @ExceptionHandler(RatingValueInvalidException.class)
    ResponseEntity<Problem> ratingValueInvalid(
            RatingValueInvalidException exception, HttpServletResponse response) {
        return exception.platformIndex() == null
                ? ratingValueInvalid(response)
                : ratingValueInvalid(
                        response, "/platforms/" + exception.platformIndex() + "/value");
    }

    @ExceptionHandler(RatingPlatformsInvalidException.class)
    ResponseEntity<Problem> ratingPlatformsInvalid(
            RatingPlatformsInvalidException exception, HttpServletResponse response) {
        return ratingPlatformsInvalid(response);
    }

    @ExceptionHandler(RatingScoreSourceInvalidException.class)
    ResponseEntity<Problem> ratingScoreSourceInvalid(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.UNPROCESSABLE_CONTENT,
                ProblemCode.RATING_SCORE_SOURCE_INVALID,
                "Rating score source is invalid",
                "A rating has exactly one score source.",
                ErrorCategory.VALIDATION,
                "/value",
                "Send a direct value exactly when no platform carries a score.");
    }

    @ExceptionHandler(RatingPlatformNotSupportedException.class)
    ResponseEntity<Problem> ratingPlatformUnsupported(
            RatingPlatformNotSupportedException exception, HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.UNPROCESSABLE_CONTENT,
                ProblemCode.PLATFORM_NOT_SUPPORTED,
                "Platform is not supported",
                "Choose platforms from the game's releases.",
                ErrorCategory.VALIDATION,
                "/platforms/" + exception.platformIndex() + "/platformId",
                "Must name one of the game's release platforms or a platform already saved on"
                        + " this rating.");
    }

    @ExceptionHandler(RatingWriteException.class)
    ResponseEntity<Problem> ratingWriteFailed(
            RatingWriteException exception, HttpServletResponse response) {
        logTechnicalFailure(ProblemCode.RATING_WRITE_FAILED, exception);
        return problem(
                response,
                HttpStatus.INTERNAL_SERVER_ERROR,
                ProblemCode.RATING_WRITE_FAILED,
                "Rating write failed",
                "The previous valid personal and aggregate state was preserved.",
                ErrorCategory.TECHNICAL,
                "/rating",
                "Retry after rating persistence is restored.");
    }

    @ExceptionHandler(PersonalRatingReadException.class)
    ResponseEntity<Problem> personalRatingReadFailed(
            PersonalRatingReadException exception, HttpServletResponse response) {
        logTechnicalFailure(ProblemCode.INTERNAL_ERROR, exception);
        return internalError(response);
    }

    @ExceptionHandler(PersonalRatingsReadException.class)
    ResponseEntity<Problem> personalRatingsReadFailed(
            PersonalRatingsReadException exception, HttpServletResponse response) {
        logTechnicalFailure(ProblemCode.PERSONAL_RATINGS_READ_FAILED, exception);
        return problem(
                response,
                HttpStatus.INTERNAL_SERVER_ERROR,
                ProblemCode.PERSONAL_RATINGS_READ_FAILED,
                "Personal ratings read failed",
                "Your ratings cannot currently be read.",
                ErrorCategory.TECHNICAL,
                "/rating",
                "Retry after personal ratings access is restored.");
    }

    @ExceptionHandler(ReleaseQueryValidationException.class)
    ResponseEntity<Problem> taxonomyUnsupported(
            ReleaseQueryValidationException exception, HttpServletResponse response) {
        return switch (exception.code()) {
            case PLATFORM_NOT_SUPPORTED ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            ProblemCode.PLATFORM_NOT_SUPPORTED,
                            "Platform is not supported",
                            "Select a platform from the normalized available filters.",
                            ErrorCategory.VALIDATION,
                            "/query/platformIds",
                            "Use a supported platform identifier.");
            case REGION_NOT_SUPPORTED ->
                    problem(
                            response,
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            ProblemCode.REGION_NOT_SUPPORTED,
                            "Region is not supported",
                            "Select a region from the normalized available filters.",
                            ErrorCategory.VALIDATION,
                            "/query/regionIds",
                            "Use a supported region identifier.");
            case GENRE_NOT_SUPPORTED ->
                    requestInvalid(
                            new ApiRequestException(ProblemCode.FILTER_INVALID, "/query/genreId"),
                            response);
            case RANGE_START_MISSING ->
                    requestInvalid(
                            new ApiRequestException(ProblemCode.FILTER_INVALID, "/query/from"),
                            response);
            case RANGE_END_MISSING, RANGE_INVALID ->
                    requestInvalid(
                            new ApiRequestException(ProblemCode.FILTER_INVALID, "/query/to"),
                            response);
            // A calendar month outside the bounds fails like a malformed one, as featured months
            // do.
            case MONTH_OUT_OF_RANGE ->
                    requestInvalid(
                            new ApiRequestException(ProblemCode.FILTER_INVALID, "/query/month"),
                            response);
        };
    }

    @ExceptionHandler(PlatformPreferenceInvalidException.class)
    ResponseEntity<Problem> preferredPlatformUnsupported(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.UNPROCESSABLE_CONTENT,
                ProblemCode.PLATFORM_NOT_SUPPORTED,
                "Platform is not supported",
                "Choose platforms from the selectable platform list.",
                ErrorCategory.VALIDATION,
                "/platformIds",
                "Every value must name a selectable platform.");
    }

    /** A period outside the navigation bounds fails the same filter validation as a malformed one. */
    @ExceptionHandler(FeaturedPeriodOutOfRangeException.class)
    ResponseEntity<Problem> featuredPeriodOutOfRange(
            FeaturedPeriodOutOfRangeException exception, HttpServletResponse response) {
        String pointer =
                switch (exception.granularity()) {
                    case WEEK -> "/query/week";
                    case MONTH -> "/query/month";
                    case YEAR ->
                            throw new IllegalStateException("The current year is always in range");
                };
        return requestInvalid(
                new ApiRequestException(ProblemCode.FILTER_INVALID, pointer), response);
    }

    @ExceptionHandler(
            com.videogameplatform.catalogue.application.platformgames.PlatformGamesQueryException
                    .class)
    ResponseEntity<Problem> platformGamesQueryInvalid(
            com.videogameplatform.catalogue.application.platformgames.PlatformGamesQueryException
                    exception,
            HttpServletResponse response) {
        return switch (exception.code()) {
            case PLATFORM_NOT_SUPPORTED ->
                    taxonomyUnsupported(
                            new ReleaseQueryValidationException(
                                    ReleaseQueryValidationException.Code.PLATFORM_NOT_SUPPORTED),
                            response);
            case GENRE_NOT_SUPPORTED ->
                    requestInvalid(
                            new ApiRequestException(ProblemCode.FILTER_INVALID, "/query/genreIds"),
                            response);
            case YEAR_RANGE_INVALID ->
                    requestInvalid(
                            new ApiRequestException(ProblemCode.FILTER_INVALID, "/query/toYear"),
                            response);
        };
    }

    @ExceptionHandler(SearchQueryInvalidException.class)
    ResponseEntity<Problem> searchQueryInvalid(HttpServletResponse response) {
        return searchQueryInvalid(response, "/query/q");
    }

    @ExceptionHandler(
            com.videogameplatform.catalogue.application.wishlist.WishlistGameNotFoundException
                    .class)
    ResponseEntity<Problem> wishlistGameNotFound(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.NOT_FOUND,
                ProblemCode.WISHLIST_GAME_NOT_FOUND,
                "Saved game not found",
                "One of the games is absent from your wishlist.",
                ErrorCategory.NOT_FOUND,
                GAME_ID_PATH_POINTER,
                "Choose a saved game.");
    }

    @ExceptionHandler(
            com.videogameplatform.catalogue.application.wishlist.GameNotReleasedException.class)
    ResponseEntity<Problem> gameNotReleased(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.UNPROCESSABLE_CONTENT,
                ProblemCode.GAME_NOT_RELEASED,
                "Game not released",
                "Only Deseado can be chosen until the game has a release that has occurred.",
                ErrorCategory.BUSINESS_RULE,
                "/state",
                "Choose Deseado, or wait until a release has occurred.");
    }

    @ExceptionHandler(GameNotFoundException.class)
    ResponseEntity<Problem> gameNotFound(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.NOT_FOUND,
                ProblemCode.GAME_NOT_FOUND,
                "Game not found",
                "The game is not in the current local catalogue.",
                ErrorCategory.NOT_FOUND,
                GAME_ID_PATH_POINTER,
                "Use an internal identifier from the local catalogue.");
    }

    @ExceptionHandler(CatalogueNotReadyException.class)
    ResponseEntity<Problem> catalogueNotReady(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.SERVICE_UNAVAILABLE,
                ProblemCode.CATALOGUE_NOT_READY,
                "Catalogue is not ready",
                "No valid local catalogue snapshot has been published yet.",
                ErrorCategory.TECHNICAL,
                "/catalogue",
                "Publish a valid local catalogue snapshot before retrying.");
    }

    @ExceptionHandler(CatalogueReadException.class)
    ResponseEntity<Problem> catalogueReadFailed(
            CatalogueReadException exception, HttpServletResponse response) {
        logTechnicalFailure(ProblemCode.CATALOGUE_READ_FAILED, exception);
        return problem(
                response,
                HttpStatus.SERVICE_UNAVAILABLE,
                ProblemCode.CATALOGUE_READ_FAILED,
                "Catalogue read failed",
                "Local catalogue data cannot currently be read.",
                ErrorCategory.TECHNICAL,
                "/catalogue",
                "Retry after local catalogue access is restored.");
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    ResponseEntity<Problem> representationNotAcceptable(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.NOT_ACCEPTABLE,
                ProblemCode.REPRESENTATION_NOT_ACCEPTABLE,
                "Representation is not acceptable",
                "Request application/json for this resource.",
                ErrorCategory.VALIDATION,
                "/headers/Accept",
                "Use application/json in the Accept header.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<Problem> methodNotAllowed(
            HttpRequestMethodNotSupportedException exception, HttpServletResponse servletResponse) {
        ResponseEntity<Problem> response =
                problem(
                        servletResponse,
                        HttpStatus.METHOD_NOT_ALLOWED,
                        ProblemCode.METHOD_NOT_ALLOWED,
                        "Method is not allowed",
                        "Use a supported method for this resource.",
                        ErrorCategory.VALIDATION,
                        "/method",
                        "This HTTP method is not supported.");
        HttpHeaders headers = new HttpHeaders();
        headers.putAll(response.getHeaders());
        if (exception.getSupportedHttpMethods() != null) {
            headers.setAllow(exception.getSupportedHttpMethods());
        }
        return new ResponseEntity<>(response.getBody(), headers, response.getStatusCode());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<Problem> requestMalformed(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.BAD_REQUEST,
                ProblemCode.REQUEST_MALFORMED,
                "Request is malformed",
                "A required parameter is missing or cannot be parsed.",
                ErrorCategory.VALIDATION,
                "/query",
                "Use parameter names and primitive values defined by the API contract.");
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<Problem> requestHeaderMissing(
            MissingRequestHeaderException exception, HttpServletResponse response) {
        if ("If-Match".equalsIgnoreCase(exception.getHeaderName())) {
            return preconditionRequired(response);
        }
        return requestMalformed(response);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Problem> requestBodyInvalid(
            MethodArgumentNotValidException exception, HttpServletResponse response) {
        var reviewCode = reviewBodyCode(exception.getParameter().getParameterType());
        if (reviewCode.isPresent()) {
            return reviewCommandInvalid(reviewCode.get(), response);
        }
        var fields = exception.getBindingResult().getFieldErrors();
        if (exception.getParameter().getParameterType() == PublicProfileSettingsCommand.class
                && exception.getBindingResult().hasFieldErrors("alias")) {
            return invalidAlias(response);
        }
        if (exception.getParameter().getParameterType() == FeedbackSubmission.class
                && !fields.isEmpty()) {
            return requestInvalid(
                    new ApiRequestException(
                            ProblemCode.FEEDBACK_INVALID, "/body/" + fields.getFirst().getField()),
                    response);
        }
        if (fields.stream()
                .anyMatch(
                        error ->
                                "value".equals(error.getField())
                                        || error.getField().startsWith("platforms"))) {
            return ratingWriteInvalid(fields, response);
        }
        return requestMalformed(response);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Problem> requestBodyUnreadable(
            HttpMessageNotReadableException exception, HttpServletResponse response) {
        if (hasCause(exception, UnrecognizedPropertyException.class)) {
            return problem(
                    response,
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    ProblemCode.REQUEST_PROPERTY_UNKNOWN,
                    "Request property is unknown",
                    "Remove unsupported command properties.",
                    ErrorCategory.VALIDATION,
                    "/body",
                    "Use only properties defined by the command contract.");
        }
        return requestMalformed(response);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Problem> mediaTypeUnsupported(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ProblemCode.MEDIA_TYPE_UNSUPPORTED,
                "Media type is unsupported",
                "Send the request body as application/json.",
                ErrorCategory.VALIDATION,
                "/headers/Content-Type",
                "Use application/json.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<Problem> requestValueInvalid(
            MethodArgumentTypeMismatchException exception, HttpServletResponse response) {
        if (ReleaseSort.class.equals(exception.getRequiredType())) {
            return requestInvalid(
                    new ApiRequestException(ProblemCode.SORT_INVALID, "/query/sort"), response);
        }
        // A malformed release range bound is a filter value the contract does not accept.
        boolean releaseRangeBound =
                LocalDate.class.equals(exception.getRequiredType())
                        && ReleasesApi.class.isAssignableFrom(
                                exception.getParameter().getContainingClass());
        if (releaseRangeBound || FeaturedGranularity.class.equals(exception.getRequiredType())) {
            return problem(
                    response,
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    ProblemCode.FILTER_INVALID,
                    "Release filter is invalid",
                    "Correct the release range or filter combination.",
                    ErrorCategory.VALIDATION,
                    "/query/" + exception.getName(),
                    "Use exactly one supported release range or filter value.");
        }
        return requestMalformed(response);
    }

    /**
     * The Problem code of an administration body that failed its schema: an editorial file or
     * load (UC-023), a product settings update (UC-024) or origin evidence (UC-031).
     */
    private static Optional<ProblemCode> bodyFieldCode(HandlerMethodValidationException exception) {
        for (var result : exception.getParameterValidationResults()) {
            Class<?> type = result.getMethodParameter().getParameterType();
            if (com.videogameplatform.api.generated.model.EditorialAttentionUpload.class.equals(
                            type)
                    || com.videogameplatform.api.generated.model.EditorialAttentionLoad.class
                            .equals(type)) {
                return Optional.of(ProblemCode.EDITORIAL_ATTENTION_FILE_INVALID);
            }
            if (com.videogameplatform.api.generated.model.GameOfTheYearUpload.class.equals(type)
                    || com.videogameplatform.api.generated.model.GameOfTheYearLoad.class.equals(
                            type)) {
                return Optional.of(ProblemCode.GAME_OF_THE_YEAR_FILE_INVALID);
            }
            if (com.videogameplatform.api.generated.model.ProductSettingsUpdate.class.equals(
                    type)) {
                return Optional.of(ProblemCode.PRODUCT_SETTING_INVALID);
            }
            if (com.videogameplatform.api.generated.model.StudioCountryCorrectionWrite.class.equals(
                            type)
                    || com.videogameplatform.api.generated.model.GameSpanishOriginDecisionWrite
                            .class
                            .equals(type)) {
                return Optional.of(ProblemCode.SPANISH_ORIGIN_EVIDENCE_INVALID);
            }
        }
        return Optional.empty();
    }

    /** The JSON Pointer of the first invalid body field, or of {@code fallback}. */
    private static String firstFieldPointer(
            HandlerMethodValidationException exception, String fallback) {
        String field =
                exception.getParameterValidationResults().stream()
                        .filter(ParameterErrors.class::isInstance)
                        .map(ParameterErrors.class::cast)
                        .map(ParameterErrors::getFieldError)
                        .filter(java.util.Objects::nonNull)
                        .map(FieldError::getField)
                        .findFirst()
                        .orElse(fallback);
        return "/" + field.replace('.', '/').replace("[", "/").replace("]", "");
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<Problem> requestConstraintInvalid(
            HandlerMethodValidationException exception, HttpServletResponse response) {
        String parameter =
                exception.getParameterValidationResults().stream()
                        .map(result -> result.getMethodParameter().getParameterName())
                        .filter(java.util.Objects::nonNull)
                        .findFirst()
                        .orElse("query");
        if ("q".equals(parameter)) {
            return searchQueryInvalid(response, "/query/q");
        }
        if ("ifMatch".equals(parameter)) {
            return preconditionHeaderMalformed(response, "/headers/If-Match");
        }
        if ("ifNoneMatch".equals(parameter)) {
            return preconditionHeaderMalformed(response, "/headers/If-None-Match");
        }
        if (exception.getParameterValidationResults().stream()
                .filter(ParameterErrors.class::isInstance)
                .map(ParameterErrors.class::cast)
                .anyMatch(
                        errors ->
                                errors.getMethodParameter().getParameterType()
                                                == PublicProfileSettingsCommand.class
                                        && errors.hasFieldErrors("alias"))) {
            return invalidAlias(response);
        }
        var reviewCode =
                exception.getParameterValidationResults().stream()
                        .map(result -> result.getMethodParameter().getParameterType())
                        .map(ApiExceptionHandler::reviewBodyCode)
                        .flatMap(Optional::stream)
                        .findFirst();
        if (reviewCode.isPresent()) {
            return reviewCommandInvalid(reviewCode.get(), response);
        }
        if ("ratingWrite".equals(parameter)) {
            return ratingWriteInvalid(
                    exception.getParameterValidationResults().stream()
                            .filter(ParameterErrors.class::isInstance)
                            .map(ParameterErrors.class::cast)
                            .flatMap(errors -> errors.getFieldErrors().stream())
                            .toList(),
                    response);
        }
        // A preferred-platform command outside its schema (too many or blank values) is malformed.
        if (exception.getParameterValidationResults().stream()
                .anyMatch(
                        result ->
                                PlatformPreferencesWrite.class.equals(
                                        result.getMethodParameter().getParameterType()))) {
            return requestMalformed(response);
        }
        if (exception.getParameterValidationResults().stream()
                .anyMatch(
                        result ->
                                com.videogameplatform.api.generated.model
                                        .HistoricalSynchronizationTarget.class
                                        .equals(result.getMethodParameter().getParameterType()))) {
            return requestInvalid(
                    new ApiRequestException(
                            ProblemCode.HISTORICAL_SYNCHRONIZATION_RANGE_INVALID,
                            "/historicalSynchronization"),
                    response);
        }
        Optional<ProblemCode> bodyCode = bodyFieldCode(exception);
        if (bodyCode.isPresent()) {
            // An administration body outside its schema names the member to correct.
            return requestInvalid(
                    new ApiRequestException(
                            bodyCode.get(),
                            firstFieldPointer(
                                    exception,
                                    bodyCode.get() == ProblemCode.PRODUCT_SETTING_INVALID
                                            ? "changes"
                                            : "content")),
                    response);
        }
        if (exception.getParameterValidationResults().stream()
                .anyMatch(
                        result ->
                                CatalogueSynchronizationWindow.class.equals(
                                        result.getMethodParameter().getParameterType()))) {
            // A missing interval date names the date to supply, like any other invalid bound.
            String field =
                    exception.getParameterValidationResults().stream()
                            .filter(ParameterErrors.class::isInstance)
                            .map(ParameterErrors.class::cast)
                            .map(ParameterErrors::getFieldError)
                            .filter(java.util.Objects::nonNull)
                            .map(FieldError::getField)
                            .filter(name -> "from".equals(name) || "to".equals(name))
                            .findFirst()
                            .orElse("from");
            return requestInvalid(
                    new ApiRequestException(ProblemCode.SYNCHRONIZATION_RANGE_INVALID, "/" + field),
                    response);
        }
        boolean pagination = "page".equals(parameter) || "pageSize".equals(parameter);
        return problem(
                response,
                HttpStatus.UNPROCESSABLE_CONTENT,
                pagination ? ProblemCode.PAGINATION_INVALID : ProblemCode.FILTER_INVALID,
                pagination ? "Pagination is invalid" : "Release filter is invalid",
                pagination
                        ? "Use page at least 1 and pageSize from 1 through 100."
                        : "Correct the release range or filter combination.",
                ErrorCategory.VALIDATION,
                "/query/" + parameter,
                pagination
                        ? "Use an integer inside the supported pagination range."
                        : "Use a value accepted by the API contract.");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Void> resourceNotFound() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Problem> unexpectedFailure(Exception exception, HttpServletResponse response) {
        logTechnicalFailure(ProblemCode.INTERNAL_ERROR, exception);
        return internalError(response);
    }

    private static ResponseEntity<Problem> searchQueryInvalid(
            HttpServletResponse response, String pointer) {
        return problem(
                response,
                HttpStatus.UNPROCESSABLE_CONTENT,
                ProblemCode.SEARCH_QUERY_INVALID,
                "Search query is invalid",
                "Supply a non-blank query of at most 100 Unicode code points.",
                ErrorCategory.VALIDATION,
                pointer,
                "Use a single searchable query inside the supported bounds.");
    }

    private static ResponseEntity<Problem> ratingValueInvalid(HttpServletResponse response) {
        return ratingValueInvalid(response, "/value");
    }

    /**
     * A rating command outside its schema: a score outside 1–10 names its position, too many
     * platforms is the set's own failure and anything else, such as a blank platform, is malformed.
     */
    private ResponseEntity<Problem> ratingWriteInvalid(
            List<FieldError> fields, HttpServletResponse response) {
        if (fields.stream().anyMatch(error -> "value".equals(error.getField()))) {
            return ratingValueInvalid(response);
        }
        for (var error : fields) {
            var match = PLATFORM_VALUE_FIELD.matcher(error.getField());
            if (match.matches()) {
                return ratingValueInvalid(response, "/platforms/" + match.group(1) + "/value");
            }
        }
        if (fields.stream().anyMatch(error -> "platforms".equals(error.getField()))) {
            return ratingPlatformsInvalid(response);
        }
        return requestMalformed(response);
    }

    private static ResponseEntity<Problem> ratingValueInvalid(
            HttpServletResponse response, String pointer) {
        return problem(
                response,
                HttpStatus.UNPROCESSABLE_CONTENT,
                ProblemCode.RATING_VALUE_INVALID,
                "Rating value is invalid",
                "Correct the rating value before retrying.",
                ErrorCategory.VALIDATION,
                pointer,
                "Must be an integer from 1 through 10.");
    }

    private static ResponseEntity<Problem> ratingPlatformsInvalid(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.UNPROCESSABLE_CONTENT,
                ProblemCode.RATING_PLATFORMS_INVALID,
                "Rating platforms are invalid",
                "Name each platform at most once and at most 50 platforms.",
                ErrorCategory.VALIDATION,
                "/platforms",
                "Platform identifiers must be unique.");
    }

    /** A precondition header is present but is not the quoted strong tag the contract requires. */
    private static ResponseEntity<Problem> preconditionHeaderMalformed(
            HttpServletResponse response, String pointer) {
        return problem(
                response,
                HttpStatus.BAD_REQUEST,
                ProblemCode.REQUEST_MALFORMED,
                "Request is malformed",
                "A precondition header does not match the API contract.",
                ErrorCategory.VALIDATION,
                pointer,
                "Use the double-quoted strong entity tag from a previous ETag, or"
                        + " If-None-Match: * for create.");
    }

    private static ResponseEntity<Problem> preconditionRequired(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.PRECONDITION_REQUIRED,
                ProblemCode.PRECONDITION_REQUIRED,
                "A request precondition is required",
                "Declare exactly one supported intent precondition.",
                ErrorCategory.VALIDATION,
                "/headers",
                "Use If-None-Match: * for create or one strong If-Match for update/delete.");
    }

    private static boolean hasCause(Throwable exception, Class<? extends Throwable> type) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            if (type.isInstance(current)) {
                return true;
            }
        }
        return false;
    }

    private static ResponseEntity<Problem> feedbackUnavailable(
            ApiRequestException exception, HttpServletResponse response) {
        boolean busy = exception.code() == ProblemCode.SERVICE_OVERLOADED;
        var result =
                problem(
                        response,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        exception.code(),
                        busy ? "Service is overloaded" : "Feedback channel is unavailable",
                        busy
                                ? "Feedback capacity is busy."
                                : "SMTP acceptance could not be confirmed.",
                        ErrorCategory.TECHNICAL,
                        "/request",
                        "Wait before retrying explicitly.");
        return ResponseEntity.status(result.getStatusCode())
                .headers(result.getHeaders())
                .header("Retry-After", busy ? "5" : "30")
                .body(result.getBody());
    }

    private static ResponseEntity<Problem> internalError(HttpServletResponse response) {
        return problem(
                response,
                HttpStatus.INTERNAL_SERVER_ERROR,
                ProblemCode.INTERNAL_ERROR,
                "Internal error",
                "The request could not be completed.",
                ErrorCategory.TECHNICAL,
                "/request",
                "The request could not be completed safely.");
    }

    private static ResponseEntity<Problem> problem(
            HttpServletResponse response,
            HttpStatus status,
            ProblemCode code,
            String title,
            String detail,
            ErrorCategory category,
            String pointer,
            String message) {
        String correlationId = correlationId(response);
        reportErrorCode(code);
        String type =
                "urn:videogame-platform:problem:"
                        + code.getValue().toLowerCase(Locale.ROOT).replace('_', '-');
        Problem body =
                new Problem(
                        type,
                        title,
                        status.value(),
                        detail,
                        "urn:videogame-platform:problem-instance:" + correlationId,
                        code,
                        category,
                        correlationId);
        body.setViolations(List.of(new Violation(pointer, code, message)));
        return ResponseEntity.status(status)
                .header(CORRELATION_ID_HEADER, correlationId)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    private static String correlationId(HttpServletResponse response) {
        String responseCorrelationId = response.getHeader(CORRELATION_ID_HEADER);
        if (responseCorrelationId != null && !responseCorrelationId.isBlank()) {
            return responseCorrelationId;
        }
        String mdcCorrelationId = MDC.get(CORRELATION_ID_NAME);
        String effectiveCorrelationId =
                mdcCorrelationId == null ? UUID.randomUUID().toString() : mdcCorrelationId;
        response.setHeader(CORRELATION_ID_HEADER, effectiveCorrelationId);
        return effectiveCorrelationId;
    }

    private static void reportErrorCode(ProblemCode code) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(
                    ERROR_CODE_ATTRIBUTE, code.getValue(), RequestAttributes.SCOPE_REQUEST);
        }
    }

    /**
     * Logs a technical failure with bounded diagnostics only.
     *
     * <p>Exception and SQLState types are code-owned vocabularies; exception messages and stack
     * traces may carry SQL, connection details or data values, so they are written only at DEBUG.
     */
    private static void logTechnicalFailure(ProblemCode code, Exception exception) {
        String type = exception.getClass().getName();
        String rootCauseType = rootCause(exception).getClass().getName();
        Optional<String> sqlState = sqlState(exception);
        LoggingEventBuilder event =
                LOGGER.atError()
                        .addKeyValue("error.code", code.getValue())
                        .addKeyValue("error.type", type)
                        .addKeyValue("error.root_cause_type", rootCauseType);
        sqlState.ifPresent(state -> event.addKeyValue("error.sql_state", state));
        event.log(
                "API request failed: code={} type={} root_cause_type={}{}",
                code.getValue(),
                type,
                rootCauseType,
                sqlState.map(state -> " sql_state=" + state).orElse(""));
        LOGGER.atDebug().setCause(exception).log("API request failure cause");
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0;
                depth < MAX_CAUSE_DEPTH
                        && current.getCause() != null
                        && current.getCause() != current;
                depth++) {
            current = current.getCause();
        }
        return current;
    }

    private static Optional<String> sqlState(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; depth < MAX_CAUSE_DEPTH && current != null; depth++) {
            if (current instanceof SQLException sql
                    && sql.getSQLState() != null
                    && SQL_STATE.matcher(sql.getSQLState()).matches()) {
                return Optional.of(sql.getSQLState());
            }
            current = current.getCause();
        }
        return Optional.empty();
    }
}
