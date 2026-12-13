package com.videogameplatform.catalogue.application.releases;

import java.time.LocalDate;
import java.util.List;

/** A bounded selection for the next calendar year, derived from the catalogue clock. */
public record NextYearHighlightsResult(
        LocalDate evaluatedOn,
        BrowseReleasesResult.Window window,
        FeaturedReleasesResult.Selection selection,
        List<FeaturedReleasesResult.Item> items) {}
