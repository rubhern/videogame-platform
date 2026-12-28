package com.videogameplatform.ratings.domain;

import java.text.Normalizer;
import java.util.Optional;
import java.util.regex.Pattern;

/** Plain text of one review: normalized, without invisible controls, 50 to 2,000 code points. */
public record ReviewText(String value) {
    public static final int MIN_LENGTH = 50;
    public static final int MAX_LENGTH = 2000;

    // Joiners and variation selectors stay: emoji need them. Directional overrides do not.
    private static final Pattern INVISIBLE =
            Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Co}\\p{Cs}&&[^\\n\\u200D]]");
    private static final Pattern BLANK_LINES = Pattern.compile("\\n{3,}");

    public ReviewText {
        int length = value.codePointCount(0, value.length());
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            throw new IllegalArgumentException("Review text length is outside its limits");
        }
    }

    public static ReviewText of(String raw) {
        return new ReviewText(clean(raw));
    }

    /** A short optional text of a report or decision; empty when nothing visible remains. */
    public static Optional<String> note(String raw, int maximum) {
        if (raw == null) {
            return Optional.empty();
        }
        String note = clean(raw);
        if (note.codePointCount(0, note.length()) > maximum) {
            throw new IllegalArgumentException("Note is too long");
        }
        return note.isEmpty() ? Optional.empty() : Optional.of(note);
    }

    private static String clean(String raw) {
        String lines =
                Normalizer.normalize(raw, Normalizer.Form.NFC)
                        .replace("\r\n", "\n")
                        .replace('\r', '\n')
                        .replace('\t', ' ');
        String visible = INVISIBLE.matcher(lines).replaceAll("");
        return BLANK_LINES.matcher(visible).replaceAll("\n\n").strip();
    }
}
