package com.videogameplatform.catalogue.domain;

/** A country as its ISO 3166-1 numeric code, the form in which company evidence is recorded. */
public record CountryCode(int value) {

    /** Spain: the origin the Videojuegos españoles section is about. */
    public static final CountryCode SPAIN = new CountryCode(724);

    public static final int MIN = 1;
    public static final int MAX = 999;

    public CountryCode {
        if (!isValid(value)) {
            throw new IllegalArgumentException("An ISO 3166-1 numeric code lies in 1 to 999");
        }
    }

    public static boolean isValid(int value) {
        return value >= MIN && value <= MAX;
    }
}
