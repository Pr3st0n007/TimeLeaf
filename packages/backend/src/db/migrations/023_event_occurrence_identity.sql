-- Stable lineage and original-slot identity for recurring event overrides.
-- up:
ALTER TABLE events ADD COLUMN IF NOT EXISTS recurrence_series_id UUID;
ALTER TABLE events ADD COLUMN IF NOT EXISTS occurrence_start TIMESTAMPTZ;

UPDATE events SET recurrence_series_id = id
WHERE recurrence_rule IS NOT NULL AND recurrence_series_id IS NULL;

UPDATE events child SET
  recurrence_series_id = COALESCE(parent.recurrence_series_id, parent.id),
  occurrence_start = CASE
    WHEN child.start_at = ANY(parent.recurrence_exceptions)
      AND (
        SELECT count(*)
        FROM events sibling
        WHERE sibling.parent_event_id = parent.id
          AND sibling.start_at = child.start_at
          AND sibling.deleted_at IS NULL
      ) = 1
    THEN child.start_at
    WHEN (
      SELECT count(*)
      FROM events sibling
      WHERE sibling.parent_event_id = parent.id
        AND sibling.deleted_at IS NULL
    ) = 1
      AND cardinality(parent.recurrence_exceptions) = 1
    THEN parent.recurrence_exceptions[1]
    ELSE child.occurrence_start
  END
FROM events parent
WHERE child.parent_event_id = parent.id
  AND child.recurrence_series_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_events_recurrence_series
  ON events(recurrence_series_id)
  WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_events_live_occurrence_identity
  ON events(recurrence_series_id, occurrence_start)
  WHERE occurrence_start IS NOT NULL AND deleted_at IS NULL;

-- down:
DROP INDEX IF EXISTS uq_events_live_occurrence_identity;
DROP INDEX IF EXISTS idx_events_recurrence_series;
ALTER TABLE events DROP COLUMN IF EXISTS occurrence_start;
ALTER TABLE events DROP COLUMN IF EXISTS recurrence_series_id;
