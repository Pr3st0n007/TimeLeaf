-- up:
CREATE TABLE IF NOT EXISTS calendar_invitation_outcomes (
  invitation_id UUID PRIMARY KEY,
  calendar_id UUID NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  outcome VARCHAR(24) NOT NULL CHECK (outcome IN (
    'pending', 'accepted', 'declined', 'withdrawn', 'deleted_calendar'
  )),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_calendar_invitation_outcomes_user_id
  ON calendar_invitation_outcomes(user_id);
CREATE INDEX IF NOT EXISTS idx_calendar_invitation_outcomes_calendar_user
  ON calendar_invitation_outcomes(calendar_id, user_id, updated_at DESC);

INSERT INTO calendar_invitation_outcomes (
  invitation_id, calendar_id, user_id, outcome, created_at, updated_at
)
SELECT
  cm.id,
  cm.calendar_id,
  cm.user_id,
  'accepted',
  cm.created_at,
  cm.updated_at
FROM calendar_members cm
WHERE cm.accepted_at IS NOT NULL
ON CONFLICT (invitation_id) DO NOTHING;

-- down:
-- The durable outcome evidence is intentionally retained during rollback to avoid
-- discarding completed invitation history.
