-- Variant D: the shortest stretch an RFI may cover. 0 switches the rule off.
CREATE TABLE rule_setting (
    id           smallint PRIMARY KEY CHECK (id = 1),
    min_length_m integer NOT NULL DEFAULT 0 CHECK (min_length_m BETWEEN 0 AND 1000)
);

INSERT INTO rule_setting (id) VALUES (1);
