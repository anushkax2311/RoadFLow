-- Variant A: how long after a layer is approved before the layer above may be requested there.
-- A layer with no row has no waiting time.
CREATE TABLE curing_time (
    layer_id   bigint PRIMARY KEY REFERENCES layer (id),
    wait_hours integer NOT NULL CHECK (wait_hours BETWEEN 1 AND 720)
);
