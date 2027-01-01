package com.videogameplatform.catalogue.application.releases;

import java.time.LocalDate;
import java.util.List;

/** A bounded selection for the annual edition starting in June, derived from the catalogue clock. */
public record NextYearHighlightsResult(
        LocalDate evaluatedOn,
        BrowseReleasesResult.Window window,
        FeaturedReleasesResult.Selection selection,
        List<FeaturedReleasesResult.Item> items) {}
