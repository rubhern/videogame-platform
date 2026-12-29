package com.videogameplatform.ratings.domain;

/** Why a review is reported, rejected or hidden. */
public enum ReviewReason {
    INSULTS,
    SPAM,
    SPOILERS,
    ILLEGAL_CONTENT,
    OTHER
}
