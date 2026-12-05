CREATE TABLE day_optimization_previews (
    id          UUID PRIMARY KEY,
    user_id     BIGINT NOT NULL,
    trip_id     BIGINT NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    day_id      BIGINT NOT NULL REFERENCES trip_days(id) ON DELETE CASCADE,
    plan        TEXT,
    expires_at  TIMESTAMPTZ NOT NULL DEFAULT (CURRENT_TIMESTAMP + INTERVAL '30 minutes'),
    applied_at  TIMESTAMPTZ,
    CHECK ((applied_at IS NULL) = (plan IS NOT NULL))
);
CREATE INDEX idx_day_optimization_previews_day ON day_optimization_previews(day_id);
CREATE INDEX idx_day_optimization_previews_trip ON day_optimization_previews(trip_id);

-- New activity inserts take a key-share lock on their parent day. Confirmation locks that
-- same day FOR UPDATE before checking its whole activity set. Leave historic orphans intact.
ALTER TABLE trip_activities ADD CONSTRAINT fk_trip_activities_day
    FOREIGN KEY (trip_day_id) REFERENCES trip_days(id) ON DELETE CASCADE NOT VALID;
