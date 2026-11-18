-- up:
CREATE TABLE IF NOT EXISTS calendar_invitation_outcomes (
  invitation_id UUID PRIMARY KEY,
  calendar_id UUID NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  outcome VARCHAR(24) NOT NULL CHECK (outcome IN (
    'pending', 'accepted', 'declined', 'withdrawn', 'deleted_calendar', 'unknown'
  )),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
ALTER TABLE calendar_invitation_outcomes DROP CONSTRAINT IF EXISTS calendar_invitation_outcomes_outcome_check;
ALTER TABLE calendar_invitation_outcomes ADD CONSTRAINT calendar_invitation_outcomes_outcome_check CHECK (
  outcome IN ('pending', 'accepted', 'declined', 'withdrawn', 'deleted_calendar', 'unknown')
);

CREATE INDEX IF NOT EXISTS idx_calendar_invitation_outcomes_user_id
  ON calendar_invitation_outcomes(user_id);
CREATE INDEX IF NOT EXISTS idx_calendar_invitation_outcomes_calendar_user
  ON calendar_invitation_outcomes(calendar_id, user_id, updated_at DESC);

WITH inserted AS (
  INSERT INTO calendar_invitation_outcomes (
    invitation_id, calendar_id, user_id, outcome, created_at, updated_at
  )
  SELECT
    cm.id,
    cm.calendar_id,
    cm.user_id,
    CASE WHEN cm.accepted_at IS NULL THEN 'unknown' ELSE 'accepted' END,
    cm.created_at,
    cm.updated_at
  FROM calendar_members cm
  ON CONFLICT (invitation_id) DO NOTHING
  RETURNING invitation_id
)
UPDATE notifications n
SET updated_at = now()
FROM inserted i
WHERE n.reference_type = 'calendar'
  AND n.type IN ('invite', 'calendar_invite')
  AND n.payload ->> 'member_id' = i.invitation_id::text;

WITH inserted AS (
  INSERT INTO calendar_invitation_outcomes (
    invitation_id, calendar_id, user_id, outcome, created_at, updated_at
  )
  SELECT DISTINCT ON (n.payload ->> 'member_id')
    (n.payload ->> 'member_id')::uuid,
    n.reference_id,
    n.user_id,
    'unknown',
    n.created_at,
    n.updated_at
  FROM notifications n
  JOIN calendars c ON c.id = n.reference_id
  LEFT JOIN calendar_members cm ON cm.id::text = n.payload ->> 'member_id'
  LEFT JOIN calendar_invitation_outcomes cio ON cio.invitation_id::text = n.payload ->> 'member_id'
  WHERE n.reference_type = 'calendar'
    AND n.type IN ('invite', 'calendar_invite')
    AND n.payload ->> 'member_id' ~ '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
    AND cm.id IS NULL
    AND cio.invitation_id IS NULL
  ORDER BY n.payload ->> 'member_id', n.created_at DESC
  ON CONFLICT (invitation_id) DO NOTHING
  RETURNING invitation_id
)
UPDATE notifications n
SET updated_at = now()
FROM inserted i
WHERE n.reference_type = 'calendar'
  AND n.type IN ('invite', 'calendar_invite')
  AND n.payload ->> 'member_id' = i.invitation_id::text;

-- down:
-- The durable outcome evidence is intentionally retained during rollback to avoid
-- discarding completed invitation history.
