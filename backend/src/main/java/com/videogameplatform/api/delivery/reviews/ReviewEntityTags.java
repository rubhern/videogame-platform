package com.videogameplatform.api.delivery.reviews;

import com.videogameplatform.api.delivery.ApiRequestException;
import com.videogameplatform.api.generated.model.ProblemCode;
import java.util.regex.Pattern;

/** Strong entity tags of a review version. */
final class ReviewEntityTags {
    private static final Pattern STRONG = Pattern.compile("\"([^\"]+)\"");
    private static final Pattern VERSION =
            Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    private ReviewEntityTags() {}

    static String of(String versionToken) {
        return '"' + versionToken + '"';
    }

    /**
     * The version an {@code If-Match} names. A strong tag this product never issued cannot match,
     * so it stays a valid, stale version.
     */
    static String version(String ifMatch) {
        if (ifMatch == null) {
            throw new ApiRequestException(ProblemCode.PRECONDITION_REQUIRED, "/headers/If-Match");
        }
        var tag = STRONG.matcher(ifMatch);
        if (!tag.matches()) {
            throw new ApiRequestException(ProblemCode.REQUEST_MALFORMED, "/headers/If-Match");
        }
        return VERSION.matcher(tag.group(1)).matches()
                ? tag.group(1)
                : "00000000-0000-0000-0000-000000000000";
    }
}
