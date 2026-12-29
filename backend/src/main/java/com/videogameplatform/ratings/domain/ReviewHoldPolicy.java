package com.videogameplatform.ratings.domain;

import java.text.Normalizer;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides which texts wait for the operator. A match never refuses a text, so the patterns prefer
 * to hold a harmless one over publishing contact details or a link.
 */
public final class ReviewHoldPolicy {
    /** Approved reviews, since the last refusal, after which an author publishes directly. */
    public static final int TRUSTED_AFTER = 2;

    private static final Pattern LINK =
            Pattern.compile(
                    "\\b(?:https?://|www\\.)\\S|\\b[a-z0-9-]{2,63}\\.(?:com|es|net|org|info|io|gg|tv|me"
                            + "|eu|co|app|dev|shop|store|online|site|xyz|link|club|biz|ru|ly)\\b");
    private static final Pattern EMAIL =
            Pattern.compile("[a-z0-9._%+-]{1,64}\\s?@\\s?[a-z0-9-]{1,63}\\.[a-z]{2,}");
    // Nine to fifteen digits, optionally grouped as telephone numbers are.
    private static final Pattern PHONE =
            Pattern.compile("(?<!\\d)(?:\\+|00)?(?:\\d[ .()/-]{0,2}){8,14}\\d(?!\\d)");
    private static final Pattern MARKS = Pattern.compile("[\\p{M}\\p{Cf}]+");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");

    private ReviewHoldPolicy() {}

    public static Set<ReviewHold> holds(
            ReviewText text, boolean trusted, Collection<String> terms) {
        var holds = EnumSet.noneOf(ReviewHold.class);
        if (!trusted) {
            holds.add(ReviewHold.NEW_AUTHOR);
        }
        String compatible =
                Normalizer.normalize(text.value(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        if (EMAIL.matcher(compatible).find()) {
            holds.add(ReviewHold.EMAIL);
        } else if (LINK.matcher(compatible).find()) {
            holds.add(ReviewHold.LINK);
        }
        if (PHONE.matcher(compatible).find()) {
            holds.add(ReviewHold.PHONE);
        }
        String words = " " + words(text.value()) + " ";
        if (terms.stream().anyMatch(term -> words.contains(" " + term + " "))) {
            holds.add(ReviewHold.HELD_TERM);
        }
        return holds;
    }

    /** Lower-case words without accents, separated by one space: the form terms compare in. */
    public static String words(String raw) {
        String plain =
                MARKS.matcher(Normalizer.normalize(raw, Normalizer.Form.NFKD))
                        .replaceAll("")
                        .toLowerCase(Locale.ROOT);
        return SEPARATORS.matcher(plain).replaceAll(" ").strip();
    }
}
