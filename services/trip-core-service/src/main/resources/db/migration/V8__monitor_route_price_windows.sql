ALTER TABLE price_monitors
    ADD COLUMN travel_start_date DATE,
    ADD COLUMN travel_end_date DATE;

UPDATE price_monitors
SET travel_start_date = CURRENT_DATE,
    travel_end_date = CURRENT_DATE + 30
WHERE travel_start_date IS NULL
   OR travel_end_date IS NULL;

ALTER TABLE price_monitors
    ALTER COLUMN travel_start_date SET NOT NULL,
    ALTER COLUMN travel_end_date SET NOT NULL,
    DROP COLUMN departure_time,
    DROP COLUMN arrival_time,
    ADD CONSTRAINT ck_price_monitors_travel_window
        CHECK (travel_end_date >= travel_start_date);

CREATE INDEX idx_price_monitors_active_window
    ON price_monitors(status, travel_end_date)
    WHERE status = 'ACTIVE';
