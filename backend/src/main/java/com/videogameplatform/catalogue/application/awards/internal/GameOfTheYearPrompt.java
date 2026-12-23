package com.videogameplatform.catalogue.application.awards.internal;

import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.Prompt;

/**
 * The prompt an operator gives a language model with web access to obtain a Game of the Year file.
 * It also documents the file schema, which it owns together with {@code GameOfTheYearEditions}: a
 * change to either is a new prompt version.
 */
final class GameOfTheYearPrompt {

    static final String VERSION = "game-of-the-year@1";

    private static final String TEMPLATE =
            """
            You maintain the Game of the Year (GOTY) section of a Spanish video game guide. Record \
            the official nominees and the winner of the Game of the Year category of The Game \
            Awards for: {{YEARS}}.

            Research
            - Open the official pages of https://thegameawards.com for each year. Only that site \
            is authoritative for nominees and winner; use press coverage only to check it.
            - Record the Game of the Year category alone. Ignore every other category, the \
            Players' Voice vote and other awards.
            - List every official nominee, the winner included, and never add one the official \
            page does not name.
            - Mark the winner only after the ceremony announced it. Before that, list the \
            nominees without a winner. Before the nominees are announced, leave "games" empty.
            - Never guess. If you cannot confirm a year, leave that year out and say so.

            Identify every game on IGDB
            - igdbSlug MUST be copied from the address of an IGDB page you opened \
            (https://www.igdb.com/games/<igdbSlug>); never derive it from the title. Use null \
            when you cannot open the page.
            - Use the entry of the nominated game itself, never a bundle, an edition or a remake \
            that was not nominated.

            Output
            Deliver the result as a downloadable file named game-of-the-year.json, containing one \
            JSON document and nothing else. If you cannot create files, answer with that JSON \
            document alone instead. At most 20 editions, each with at most 10 games. It must \
            follow this shape exactly:

            {
              "schemaVersion": 1,
              "generator": { "prompt": "game-of-the-year@1" },
              "editions": [
                {
                  "year": 2025,
                  "source": "<https address of the official page on thegameawards.com>",
                  "games": [
                    { "title": "<official title>", "igdbSlug": "<slug or null>", "winner": true },
                    { "title": "<official title>", "igdbSlug": "<slug or null>", "winner": false }
                  ]
                }
              ]
            }

            Optional members of a game, for the editor who adjusts how the page looks
            - "image": "hero" (default) or "card", which of the two stored landscape images to \
            prefer.
            - "imagePosition": an integer from 0 (left edge) to 100 (right edge), where a narrow \
            frame keeps the image; 50 by default.
            """;

    private GameOfTheYearPrompt() {}

    static Prompt prompt() {
        return new Prompt(VERSION, TEMPLATE);
    }
}
