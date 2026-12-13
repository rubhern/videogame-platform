package com.videogameplatform.catalogue.application.releases;

/** Reads the highlights of the next Madrid calendar year from the published catalogue. */
public interface BrowseNextYearHighlightsUseCase {
    NextYearHighlightsResult browseNextYear(boolean indieOnly);
}
