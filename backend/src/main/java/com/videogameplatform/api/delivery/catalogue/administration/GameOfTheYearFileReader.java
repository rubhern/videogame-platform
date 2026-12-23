package com.videogameplatform.api.delivery.catalogue.administration;

import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.EditionsFile;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.FileEdition;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.FileNominee;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.PreferredImage;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearFileInvalidException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a Game of the Year file with the tolerance of the editorial one: a Markdown code fence and
 * members the schema does not name are ignored, and every invalid member is reported with a JSON
 * Pointer into the file.
 */
final class GameOfTheYearFileReader {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private GameOfTheYearFileReader() {}

    static EditionsFile read(String content) {
        JsonNode root;
        try {
            root = JSON.readTree(EditorialAttentionFileReader.unfenced(content));
        } catch (JacksonException malformed) {
            throw invalid("", "The file is not a JSON document.");
        }
        if (root == null || !root.isObject()) {
            throw invalid("", "The file is not a JSON object.");
        }
        if (integer(root, "schemaVersion", "/schemaVersion", null)
                != GameOfTheYearEditions.SCHEMA_VERSION) {
            throw invalid("/schemaVersion", "Only schema version 1 is supported.");
        }
        List<FileEdition> editions = new ArrayList<>();
        JsonNode array = array(root, "editions", "/editions", GameOfTheYearEditions.MAX_EDITIONS);
        for (int index = 0; index < array.size(); index++) {
            editions.add(edition(array.get(index), "/editions/" + index));
        }
        return new EditionsFile(editions);
    }

    private static FileEdition edition(JsonNode edition, String pointer) {
        if (!edition.isObject()) {
            throw invalid(pointer, "An edition is a JSON object.");
        }
        JsonNode array =
                array(edition, "games", pointer + "/games", GameOfTheYearEditions.MAX_NOMINEES);
        List<FileNominee> games = new ArrayList<>();
        for (int index = 0; index < array.size(); index++) {
            games.add(nominee(array.get(index), pointer + "/games/" + index));
        }
        return new FileEdition(
                integer(edition, "year", pointer + "/year", null),
                text(edition, "source", pointer + "/source").orElse(null),
                games);
    }

    private static FileNominee nominee(JsonNode game, String pointer) {
        if (!game.isObject()) {
            throw invalid(pointer, "A game is a JSON object.");
        }
        JsonNode winner = game.get("winner");
        if (winner != null && !winner.isNull() && !winner.isBoolean()) {
            throw invalid(pointer + "/winner", "Use true or false.");
        }
        return new FileNominee(
                text(game, "title", pointer + "/title").orElse(null),
                text(game, "igdbSlug", pointer + "/igdbSlug"),
                winner != null && winner.asBoolean(false),
                switch (text(game, "image", pointer + "/image").orElse("hero")) {
                    case "hero" -> PreferredImage.HERO;
                    case "card" -> PreferredImage.CARD;
                    default -> throw invalid(pointer + "/image", "Use hero or card.");
                },
                integer(
                        game,
                        "imagePosition",
                        pointer + "/imagePosition",
                        GameOfTheYearEditions.CENTRED));
    }

    private static JsonNode array(JsonNode parent, String name, String pointer, int max) {
        JsonNode node = parent.get(name);
        if (node == null || !node.isArray()) {
            throw invalid(pointer, "The file needs this array.");
        }
        if (node.size() > max) {
            throw invalid(pointer, "The array holds at most " + max + " members.");
        }
        return node;
    }

    private static Optional<String> text(JsonNode parent, String name, String pointer) {
        JsonNode node = parent.get(name);
        if (node == null || node.isNull()) {
            return Optional.empty();
        }
        if (!node.isString()) {
            throw invalid(pointer, "The value is text.");
        }
        String value = node.asString().strip();
        return value.isEmpty() ? Optional.empty() : Optional.of(value);
    }

    /** The member's integer, or {@code absent} when the file omits an optional one. */
    private static int integer(JsonNode parent, String name, String pointer, Integer absent) {
        JsonNode node = parent.get(name);
        if ((node == null || node.isNull()) && absent != null) {
            return absent;
        }
        if (node == null
                || !node.isNumber()
                || !node.canConvertToExactIntegral()
                || !node.canConvertToInt()) {
            throw invalid(pointer, "The value is an integer.");
        }
        return node.asInt();
    }

    private static GameOfTheYearFileInvalidException invalid(String pointer, String reason) {
        return new GameOfTheYearFileInvalidException(pointer, reason);
    }
}
