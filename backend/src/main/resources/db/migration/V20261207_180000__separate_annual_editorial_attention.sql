ALTER TABLE catalogue.editorial_attention_list
    DROP CONSTRAINT ck_editorial_list_range,
    DROP CONSTRAINT ex_editorial_list_range,
    ADD COLUMN annual boolean GENERATED ALWAYS AS (range_to - range_from >= 92) STORED,
    ADD CONSTRAINT ck_editorial_list_range CHECK (
        range_to >= range_from AND (
            NOT annual OR (
                extract(month FROM range_from) = 1 AND extract(day FROM range_from) = 1
                AND extract(month FROM range_to) = 12 AND extract(day FROM range_to) = 31
                AND extract(year FROM range_from) = extract(year FROM range_to)
            )
        )
    ),
    ADD CONSTRAINT ex_editorial_list_range EXCLUDE USING gist (
        daterange(range_from, range_to, '[]') WITH &&
    ) WHERE (NOT annual);

CREATE UNIQUE INDEX uq_editorial_annual_year
    ON catalogue.editorial_attention_list (range_from) WHERE annual;
