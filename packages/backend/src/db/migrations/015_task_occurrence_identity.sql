-- up:
-- Stable lineage survives completion and series splits; override identity
-- does not change when its displayed due date is edited.
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS recurrence_series_id UUID;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS occurrence_due_date DATE;
UPDATE tasks SET recurrence_series_id = id
WHERE recurrence_rule IS NOT NULL AND recurrence_series_id IS NULL;
UPDATE tasks t SET recurrence_series_id = COALESCE(p.recurrence_series_id, p.id),
  occurrence_due_date = CASE
    WHEN (SELECT count(*) FROM unnest(p.recurrence_exceptions)) = 1
      AND (SELECT count(*) FROM tasks sibling
        WHERE sibling.parent_task_id = p.id AND sibling.deleted_at IS NULL) = 1
    THEN (SELECT min((e AT TIME ZONE 'UTC')::date) FROM unnest(p.recurrence_exceptions) e)
    ELSE NULL
  END
FROM tasks p WHERE t.parent_task_id = p.id AND t.recurrence_series_id IS NULL;
-- Ambiguous legacy moved overrides keep a null occurrence identity. Completion
-- fails closed until those overrides are removed/recreated rather than guessing
-- an ordering that could allow a future occurrence to complete first.
CREATE INDEX IF NOT EXISTS idx_tasks_recurrence_series ON tasks(recurrence_series_id)
  WHERE deleted_at IS NULL;

-- down:
DROP INDEX IF EXISTS idx_tasks_recurrence_series;
ALTER TABLE tasks DROP COLUMN IF EXISTS occurrence_due_date;
ALTER TABLE tasks DROP COLUMN IF EXISTS recurrence_series_id;
