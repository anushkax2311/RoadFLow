-- Variant C. At the chainage realign_at_m the labels jump back to realign_to_m.
-- Stored positions are always metres of road from the start of the package, so lengths and
-- overlaps need no change; only the labels do. length_m is the real length of road.
ALTER TABLE road_package ADD COLUMN realign_at_m integer;
ALTER TABLE road_package ADD COLUMN realign_to_m integer;

ALTER TABLE road_package ADD CONSTRAINT road_package_realignment CHECK (
    (realign_at_m IS NULL AND realign_to_m IS NULL)
    OR (realign_at_m IS NOT NULL AND realign_to_m IS NOT NULL
        AND realign_to_m > 0 AND realign_to_m < realign_at_m
        AND realign_at_m < length_m - (realign_at_m - realign_to_m)));
