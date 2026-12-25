package com.videogameplatform.catalogue.adapter.provider.igdb.model;

/**
 * IGDB company transport shape. {@code id} is the stable provider identity the product maps through a
 * typed external reference; {@code name} is descriptive only; {@code country} is the ISO 3166-1
 * numeric code, absent for most companies.
 */
public record IgdbCompanyPayload(Long id, String name, Integer country) {}
