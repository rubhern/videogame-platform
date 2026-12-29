package com.videogameplatform.ratings.domain;

/** Why a text waits for the operator before it is public. */
public enum ReviewHold {
    NEW_AUTHOR,
    LINK,
    EMAIL,
    PHONE,
    HELD_TERM,
    /** A new text for a review the operator hid. */
    HIDDEN
}
