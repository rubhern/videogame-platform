-- One annual editorial list per calendar year may order the reads of Spanish-developed games (#614,
-- ATT-009, ADR-0055), beside the general annual list of the same year. Existing lists stay general.
ALTER TABLE catalogue.editorial_attention_list
    ADD COLUMN spanish boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT ck_editorial_list_spanish CHECK (NOT spanish OR annual);

DROP INDEX catalogue.uq_editorial_annual_year;
CREATE UNIQUE INDEX uq_editorial_annual_year
    ON catalogue.editorial_attention_list (range_from, spanish) WHERE annual;

COMMENT ON COLUMN catalogue.editorial_attention_list.spanish IS
    'The list orders only reads restricted to Spanish-developed games; every general read ignores it.';
