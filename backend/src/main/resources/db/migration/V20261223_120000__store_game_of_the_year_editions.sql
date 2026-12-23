-- Game of the Year editions (#615): the award's official nominees and winner, as the catalogue
-- operator records them from the source each edition names. The award is a fact with its own
-- source; it never feeds a score, a ranking or release attention.
CREATE TABLE catalogue.game_of_the_year_edition (
    edition_year smallint PRIMARY KEY CHECK (edition_year BETWEEN 2003 AND 2099),
    source_url varchar(500) NOT NULL CHECK (source_url LIKE 'https://_%'),
    loaded_at timestamptz NOT NULL
);

-- A nominee the catalogue does not hold keeps its title without a Game: an official nominee is
-- never dropped. The image role names which stored landscape image the edition prefers and the
-- image position where a narrower frame crops it.
CREATE TABLE catalogue.game_of_the_year_nominee (
    edition_year smallint NOT NULL
        REFERENCES catalogue.game_of_the_year_edition (edition_year) ON DELETE CASCADE,
    position smallint NOT NULL CHECK (position BETWEEN 1 AND 10),
    title varchar(200) NOT NULL CHECK (btrim(title) <> ''),
    game_id uuid REFERENCES catalogue.game (game_id),
    winner boolean NOT NULL,
    image_role varchar(16) NOT NULL CHECK (image_role IN ('image', 'card_image')),
    image_position smallint NOT NULL CHECK (image_position BETWEEN 0 AND 100),
    PRIMARY KEY (edition_year, position),
    CONSTRAINT uq_game_of_the_year_nominee_game UNIQUE (edition_year, game_id)
);

CREATE UNIQUE INDEX uq_game_of_the_year_winner
    ON catalogue.game_of_the_year_nominee (edition_year) WHERE winner;

COMMENT ON TABLE catalogue.game_of_the_year_edition IS
    'Operator-loaded editions of The Game Awards Game of the Year with their official source.';
COMMENT ON TABLE catalogue.game_of_the_year_nominee IS
    'One official nominee of an edition; at most one is its winner, and the Game is optional.';
