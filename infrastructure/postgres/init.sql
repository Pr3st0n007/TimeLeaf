CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS users (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  username VARCHAR(40) NOT NULL UNIQUE,
  email VARCHAR(255) UNIQUE,
  password_hash TEXT NOT NULL,
  display_name VARCHAR(120) NOT NULL,
  is_admin BOOLEAN NOT NULL DEFAULT FALSE,
  avatar_url TEXT,
  avatar_data BYTEA,
  timezone VARCHAR(64) NOT NULL DEFAULT 'UTC',
  use_browser_timezone BOOLEAN NOT NULL DEFAULT FALSE,
  language VARCHAR(8) NOT NULL DEFAULT 'en',
  date_format VARCHAR(16) NOT NULL DEFAULT 'auto',
  time_format VARCHAR(8) NOT NULL DEFAULT 'auto',
  week_start SMALLINT NOT NULL DEFAULT 1,
  german_state VARCHAR(2),
  public_holidays_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS is_admin BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_data BYTEA;
ALTER TABLE users ADD COLUMN IF NOT EXISTS use_browser_timezone BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS language VARCHAR(8) NOT NULL DEFAULT 'en';
ALTER TABLE users ADD COLUMN IF NOT EXISTS date_format VARCHAR(16) NOT NULL DEFAULT 'auto';
ALTER TABLE users ADD COLUMN IF NOT EXISTS time_format VARCHAR(8) NOT NULL DEFAULT 'auto';
ALTER TABLE users ADD COLUMN IF NOT EXISTS week_start SMALLINT NOT NULL DEFAULT 1;
ALTER TABLE users ADD COLUMN IF NOT EXISTS german_state VARCHAR(2);
ALTER TABLE users ADD COLUMN IF NOT EXISTS public_holidays_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS german_states VARCHAR(2)[] NOT NULL DEFAULT '{}';
ALTER TABLE users ADD COLUMN IF NOT EXISTS username VARCHAR(40);
ALTER TABLE users ALTER COLUMN email DROP NOT NULL;

WITH username_candidates AS (
  SELECT
    id,
    trim(both '-' from regexp_replace(lower(coalesce(nullif(split_part(email, '@', 1), ''), nullif(display_name, ''), 'user')), '[^a-z0-9._-]+', '-', 'g')) AS base
  FROM users
  WHERE username IS NULL
)
UPDATE users u
SET username = left(coalesce(nullif(c.base, ''), 'user'), 31) || '_' || substr(replace(u.id::text, '-', ''), 1, 8)
FROM username_candidates c
WHERE u.id = c.id;

ALTER TABLE users ALTER COLUMN username SET NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS idx_users_username_unique ON users (lower(username));
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_language_check;
ALTER TABLE users ADD CONSTRAINT users_language_check CHECK (language IN ('en', 'de', 'es'));
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_date_format_check;
ALTER TABLE users ADD CONSTRAINT users_date_format_check CHECK (date_format IN ('auto', 'iso', 'eu_dot', 'eu_slash', 'us_slash', 'long'));
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_time_format_check;
ALTER TABLE users ADD CONSTRAINT users_time_format_check CHECK (time_format IN ('auto', 'h24', 'h12'));
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_week_start_check;
ALTER TABLE users ADD CONSTRAINT users_week_start_check CHECK (week_start IN (0, 1, 6));
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_german_state_check;
ALTER TABLE users ADD CONSTRAINT users_german_state_check CHECK (
  german_state IS NULL OR german_state IN (
    'BW', 'BY', 'BE', 'BB', 'HB', 'HH', 'HE', 'MV',
    'NI', 'NW', 'RP', 'SL', 'SN', 'ST', 'SH', 'TH'
  )
);
UPDATE users
SET german_states = ARRAY[german_state]::VARCHAR(2)[]
WHERE german_state IS NOT NULL
  AND cardinality(german_states) = 0;
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_german_states_check;
ALTER TABLE users ADD CONSTRAINT users_german_states_check CHECK (
  german_states <@ ARRAY[
    'BW', 'BY', 'BE', 'BB', 'HB', 'HH', 'HE', 'MV',
    'NI', 'NW', 'RP', 'SL', 'SN', 'ST', 'SH', 'TH'
  ]::VARCHAR(2)[]
  AND cardinality(german_states) <= 16
);

CREATE TABLE IF NOT EXISTS app_settings (
  id SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
  allow_self_registration BOOLEAN NOT NULL DEFAULT FALSE,
  setup_completed_at TIMESTAMPTZ,
  setup_completed_by UUID REFERENCES users(id) ON DELETE SET NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO app_settings (id)
VALUES (1)
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS persons (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id UUID UNIQUE REFERENCES users(id),
  created_by UUID REFERENCES persons(id),
  creator_released_at TIMESTAMPTZ,
  display_name VARCHAR(120) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at TIMESTAMPTZ
);

ALTER TABLE persons ADD COLUMN IF NOT EXISTS created_by UUID REFERENCES persons(id);
ALTER TABLE persons ADD COLUMN IF NOT EXISTS creator_released_at TIMESTAMPTZ;

CREATE OR REPLACE FUNCTION create_login_person() RETURNS TRIGGER AS $$
BEGIN
  INSERT INTO persons (id, user_id, display_name)
  VALUES (NEW.id, NEW.id, NEW.display_name)
  ON CONFLICT (id) DO UPDATE SET user_id = NEW.id, display_name = NEW.display_name, updated_at = now();
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE TRIGGER users_person_profile
AFTER INSERT OR UPDATE OF display_name ON users
FOR EACH ROW EXECUTE FUNCTION create_login_person();

CREATE TABLE IF NOT EXISTS person_managers (
  person_id UUID NOT NULL REFERENCES persons(id),
  manager_id UUID NOT NULL REFERENCES persons(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (person_id, manager_id),
  CHECK (person_id <> manager_id)
);
CREATE INDEX IF NOT EXISTS idx_person_managers_manager ON person_managers(manager_id);

UPDATE persons p SET created_by = (
  SELECT pm.manager_id FROM person_managers pm
  WHERE pm.person_id = p.id AND pm.created_at < u.created_at
  ORDER BY pm.created_at, pm.manager_id LIMIT 1
)
FROM users u
WHERE p.user_id = u.id AND p.created_by IS NULL
  AND EXISTS (SELECT 1 FROM person_managers pm WHERE pm.person_id = p.id AND pm.created_at < u.created_at);
CREATE INDEX IF NOT EXISTS idx_persons_created_by ON persons(created_by);

CREATE TABLE IF NOT EXISTS groups (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  name VARCHAR(120) NOT NULL,
  created_by UUID NOT NULL REFERENCES persons(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS group_members (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  group_id UUID NOT NULL REFERENCES groups(id),
  person_id UUID NOT NULL REFERENCES persons(id),
  role VARCHAR(16) NOT NULL DEFAULT 'member' CHECK (role IN ('admin', 'member')),
  calendar_role VARCHAR(16) NOT NULL DEFAULT 'editor' CHECK (calendar_role IN ('editor', 'reader')),
  accepted_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (group_id, person_id)
);
ALTER TABLE group_members ADD COLUMN IF NOT EXISTS calendar_role VARCHAR(16) NOT NULL DEFAULT 'editor';
ALTER TABLE group_members DROP CONSTRAINT IF EXISTS group_members_calendar_role_check;
ALTER TABLE group_members ADD CONSTRAINT group_members_calendar_role_check CHECK (calendar_role IN ('editor', 'reader'));
CREATE INDEX IF NOT EXISTS idx_group_members_person ON group_members(person_id, group_id);

CREATE TABLE IF NOT EXISTS person_shares (
  person_id UUID NOT NULL REFERENCES persons(id),
  recipient_id UUID NOT NULL REFERENCES persons(id),
  visibility VARCHAR(8) NOT NULL CHECK (visibility IN ('none', 'busy', 'title', 'full')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (person_id, recipient_id),
  CHECK (person_id <> recipient_id)
);
CREATE INDEX IF NOT EXISTS idx_person_shares_recipient ON person_shares(recipient_id);

CREATE TABLE IF NOT EXISTS calendars (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  owner_id UUID REFERENCES persons(id),
  group_id UUID REFERENCES groups(id),
  personal_user_id UUID REFERENCES users(id) ON DELETE CASCADE,
  default_visibility VARCHAR(8) NOT NULL DEFAULT 'full' CHECK (default_visibility IN ('none', 'busy', 'title', 'full')),
  name VARCHAR(120) NOT NULL,
  color VARCHAR(16) NOT NULL DEFAULT '#2E6F40',
  description TEXT,
  is_default BOOLEAN NOT NULL DEFAULT FALSE,
  default_event_duration_minutes INTEGER NOT NULL DEFAULT 60 CHECK (default_event_duration_minutes > 0 AND default_event_duration_minutes <= 1440),
  default_event_start_hour INTEGER NOT NULL DEFAULT 12 CHECK (default_event_start_hour >= 0 AND default_event_start_hour <= 23),
    default_event_assignment VARCHAR(8) NOT NULL DEFAULT 'creator' CHECK (default_event_assignment IN ('creator', 'all', 'none')),
    default_task_assignment VARCHAR(8) NOT NULL DEFAULT 'creator' CHECK (default_task_assignment IN ('creator', 'all', 'none')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at TIMESTAMPTZ,
  CHECK ((owner_id IS NOT NULL) <> (group_id IS NOT NULL))
);

-- Idempotent additions for existing databases (safe to re-run on upgrades).
ALTER TABLE calendars ADD COLUMN IF NOT EXISTS default_event_duration_minutes INTEGER NOT NULL DEFAULT 60;
ALTER TABLE calendars ADD COLUMN IF NOT EXISTS default_event_start_hour INTEGER NOT NULL DEFAULT 12;
ALTER TABLE calendars ADD COLUMN IF NOT EXISTS default_event_assignment VARCHAR(8);
ALTER TABLE calendars ADD COLUMN IF NOT EXISTS default_task_assignment VARCHAR(8);
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'calendars_default_event_assignment_check') THEN
    ALTER TABLE calendars ADD CONSTRAINT calendars_default_event_assignment_check
      CHECK (default_event_assignment IN ('creator', 'all', 'none'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'calendars_default_task_assignment_check') THEN
    ALTER TABLE calendars ADD CONSTRAINT calendars_default_task_assignment_check
      CHECK (default_task_assignment IN ('creator', 'all', 'none'));
  END IF;
END $$;
ALTER TABLE calendars DROP COLUMN IF EXISTS timezone;
ALTER TABLE calendars ADD COLUMN IF NOT EXISTS personal_user_id UUID REFERENCES users(id) ON DELETE CASCADE;
CREATE UNIQUE INDEX IF NOT EXISTS idx_calendars_personal_user_id
  ON calendars(personal_user_id) WHERE personal_user_id IS NOT NULL;
-- Retry-safe creates from offline clients.
ALTER TABLE calendars ADD COLUMN IF NOT EXISTS created_by UUID REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE calendars ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_calendars_created_by_client_request
  ON calendars (created_by, client_request_id)
  WHERE client_request_id IS NOT NULL;

ALTER TABLE users ADD COLUMN IF NOT EXISTS default_event_calendar_id UUID;
ALTER TABLE users ADD COLUMN IF NOT EXISTS default_task_calendar_id UUID;
ALTER TABLE users ADD COLUMN IF NOT EXISTS default_memo_calendar_id UUID;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'users_default_event_calendar_fk') THEN
    ALTER TABLE users ADD CONSTRAINT users_default_event_calendar_fk
      FOREIGN KEY (default_event_calendar_id) REFERENCES calendars(id) ON DELETE SET NULL;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'users_default_task_calendar_fk') THEN
    ALTER TABLE users ADD CONSTRAINT users_default_task_calendar_fk
      FOREIGN KEY (default_task_calendar_id) REFERENCES calendars(id) ON DELETE SET NULL;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'users_default_memo_calendar_fk') THEN
    ALTER TABLE users ADD CONSTRAINT users_default_memo_calendar_fk
      FOREIGN KEY (default_memo_calendar_id) REFERENCES calendars(id) ON DELETE SET NULL;
  END IF;
END $$;

CREATE TABLE IF NOT EXISTS calendar_members (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id UUID NOT NULL REFERENCES calendars(id),
  user_id UUID NOT NULL REFERENCES users(id),
  role VARCHAR(16) NOT NULL CHECK (role IN ('owner', 'member', 'reader')),
  invited_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  accepted_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (calendar_id, user_id)
);
ALTER TABLE calendar_members DROP CONSTRAINT IF EXISTS calendar_members_role_check;
ALTER TABLE calendar_members ADD CONSTRAINT calendar_members_role_check CHECK (role IN ('owner', 'member', 'reader'));

CREATE TABLE IF NOT EXISTS calendar_access_revocations (
  calendar_id UUID NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  revoked_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (calendar_id, user_id)
);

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
CREATE INDEX IF NOT EXISTS idx_calendar_invitation_outcomes_user_id
  ON calendar_invitation_outcomes(user_id);
CREATE INDEX IF NOT EXISTS idx_calendar_invitation_outcomes_calendar_user
  ON calendar_invitation_outcomes(calendar_id, user_id, updated_at DESC);
ALTER TABLE calendar_invitation_outcomes DROP CONSTRAINT IF EXISTS calendar_invitation_outcomes_outcome_check;
ALTER TABLE calendar_invitation_outcomes ADD CONSTRAINT calendar_invitation_outcomes_outcome_check CHECK (
  outcome IN ('pending', 'accepted', 'declined', 'withdrawn', 'deleted_calendar', 'unknown')
);

UPDATE calendars SET is_default = FALSE WHERE is_default;

WITH new_personal_calendars AS (
  INSERT INTO calendars (owner_id, personal_user_id, name, color, is_default)
  SELECT u.id, u.id,
    CASE u.language
      WHEN 'de' THEN u.display_name || 's Kalender'
      WHEN 'es' THEN u.display_name || ' - Calendario'
      ELSE u.display_name || '''s Calendar'
    END,
    '#2E6F40', TRUE
  FROM users u
  WHERE NOT EXISTS (
    SELECT 1 FROM calendars c WHERE c.personal_user_id = u.id AND c.deleted_at IS NULL
  )
  RETURNING id, personal_user_id
)
INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
SELECT id, personal_user_id, 'owner', now()
FROM new_personal_calendars
ON CONFLICT (calendar_id, user_id) DO NOTHING;

INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
SELECT c.id, c.personal_user_id, 'owner', now()
FROM calendars c
WHERE c.personal_user_id IS NOT NULL
ON CONFLICT (calendar_id, user_id) DO UPDATE
SET role = 'owner', accepted_at = COALESCE(calendar_members.accepted_at, now()), updated_at = now();

UPDATE calendars SET is_default = (personal_user_id IS NOT NULL);
UPDATE calendars SET
  default_event_assignment = CASE
    WHEN personal_user_id IS NOT NULL AND default_event_assignment = 'all' THEN 'creator'
    ELSE COALESCE(default_event_assignment, CASE WHEN personal_user_id IS NOT NULL THEN 'creator' ELSE 'all' END)
  END,
  default_task_assignment = CASE
    WHEN personal_user_id IS NOT NULL AND default_task_assignment = 'all' THEN 'creator'
    ELSE COALESCE(default_task_assignment, CASE WHEN personal_user_id IS NOT NULL THEN 'creator' ELSE 'all' END)
  END
WHERE default_event_assignment IS NULL OR default_task_assignment IS NULL
   OR (personal_user_id IS NOT NULL AND (default_event_assignment = 'all' OR default_task_assignment = 'all'));
ALTER TABLE calendars ALTER COLUMN default_event_assignment SET DEFAULT 'creator';
ALTER TABLE calendars ALTER COLUMN default_event_assignment SET NOT NULL;
ALTER TABLE calendars ALTER COLUMN default_task_assignment SET DEFAULT 'creator';
ALTER TABLE calendars ALTER COLUMN default_task_assignment SET NOT NULL;
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'calendars_personal_assignment_check') THEN
    ALTER TABLE calendars ADD CONSTRAINT calendars_personal_assignment_check
      CHECK (personal_user_id IS NULL OR (default_event_assignment <> 'all' AND default_task_assignment <> 'all'));
  END IF;
END $$;

UPDATE users u SET
  default_event_calendar_id = COALESCE(u.default_event_calendar_id, c.id),
  default_task_calendar_id = COALESCE(u.default_task_calendar_id, c.id),
  default_memo_calendar_id = COALESCE(u.default_memo_calendar_id, c.id)
FROM calendars c
WHERE c.personal_user_id = u.id;

CREATE TABLE IF NOT EXISTS events (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id UUID NOT NULL REFERENCES calendars(id),
  attendee_group_id UUID REFERENCES groups(id) ON DELETE SET NULL,
  created_by UUID NOT NULL REFERENCES users(id),
  title VARCHAR(200) NOT NULL,
  description TEXT,
  start_at TIMESTAMPTZ NOT NULL,
  end_at TIMESTAMPTZ NOT NULL,
  all_day BOOLEAN NOT NULL DEFAULT FALSE,
  location TEXT,
  label_color VARCHAR(16),
  url TEXT,
  recurrence_rule TEXT,
  recurrence_until TIMESTAMPTZ,
  parent_event_id UUID REFERENCES events(id),
  status VARCHAR(16) NOT NULL DEFAULT 'confirmed' CHECK (status IN ('confirmed', 'tentative', 'cancelled')),
  pinned BOOLEAN NOT NULL DEFAULT FALSE,
  version INTEGER NOT NULL DEFAULT 1,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at TIMESTAMPTZ,
  CHECK (end_at > start_at)
);
ALTER TABLE events ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_events_created_by_client_request
  ON events (created_by, client_request_id)
  WHERE client_request_id IS NOT NULL;

ALTER TABLE events DROP COLUMN IF EXISTS timezone;

ALTER TABLE events ADD COLUMN IF NOT EXISTS label_color VARCHAR(16);
ALTER TABLE events ADD COLUMN IF NOT EXISTS url TEXT;
ALTER TABLE events ADD COLUMN IF NOT EXISTS pinned BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE events ADD COLUMN IF NOT EXISTS recurrence_exceptions TIMESTAMPTZ[] NOT NULL DEFAULT '{}';
ALTER TABLE events ADD COLUMN IF NOT EXISTS recurrence_series_id UUID;
ALTER TABLE events ADD COLUMN IF NOT EXISTS occurrence_start TIMESTAMPTZ;
ALTER TABLE events ADD COLUMN IF NOT EXISTS attendee_group_id UUID REFERENCES groups(id) ON DELETE SET NULL;
ALTER TABLE events DROP COLUMN IF EXISTS participants_visible;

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

CREATE TABLE IF NOT EXISTS calendar_reminder_settings (
  calendar_id UUID PRIMARY KEY REFERENCES calendars(id) ON DELETE CASCADE,
  days_before INTEGER CHECK (days_before BETWEEN 0 AND 365),
  time_of_day VARCHAR(5) NOT NULL DEFAULT '09:00' CHECK (time_of_day ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
  repeat_minutes INTEGER CHECK (repeat_minutes BETWEEN 15 AND 10080),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS calendar_reminder_subscriptions (
  calendar_id UUID NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  enabled BOOLEAN NOT NULL DEFAULT FALSE,
  timezone VARCHAR(64) NOT NULL DEFAULT 'UTC',
  activated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  scanned_through TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (calendar_id, user_id)
);

CREATE TABLE IF NOT EXISTS calendar_event_reminder_preferences (
  event_id UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  mode VARCHAR(8) NOT NULL DEFAULT 'inherit' CHECK (mode IN ('inherit', 'off', 'custom')),
  days_before INTEGER NOT NULL DEFAULT 1 CHECK (days_before BETWEEN 0 AND 365),
  time_of_day VARCHAR(5) NOT NULL DEFAULT '09:00' CHECK (time_of_day ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
  repeat_minutes INTEGER CHECK (repeat_minutes BETWEEN 15 AND 10080),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (event_id, user_id)
);

CREATE TABLE IF NOT EXISTS event_comments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  author_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  client_request_id UUID,
  body TEXT NOT NULL CHECK (length(body) BETWEEN 1 AND 4000),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at TIMESTAMPTZ
);

ALTER TABLE event_comments ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_event_comments_create_request
  ON event_comments(event_id, author_id, client_request_id)
  WHERE client_request_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_event_comments_event_created
  ON event_comments(event_id, created_at DESC);

CREATE TABLE IF NOT EXISTS event_reactions (
  event_id UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  emoji TEXT NOT NULL CHECK (length(emoji) BETWEEN 1 AND 16),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (event_id, user_id, emoji)
);

CREATE INDEX IF NOT EXISTS idx_event_reactions_event_id
  ON event_reactions(event_id);

CREATE TABLE IF NOT EXISTS event_comment_reactions (
  comment_id UUID NOT NULL REFERENCES event_comments(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  emoji TEXT NOT NULL CHECK (length(emoji) BETWEEN 1 AND 16),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  PRIMARY KEY (comment_id, user_id, emoji)
);

CREATE TABLE IF NOT EXISTS event_reminders (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id    UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  offset_min  INTEGER NOT NULL,
  sent_at     TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (event_id, user_id, offset_min)
);

CREATE INDEX IF NOT EXISTS idx_event_reminders_event_id ON event_reminders(event_id);
CREATE INDEX IF NOT EXISTS idx_event_reminders_unsent ON event_reminders(sent_at) WHERE sent_at IS NULL;

CREATE TABLE IF NOT EXISTS event_attendees (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id UUID NOT NULL REFERENCES events(id),
  user_id UUID NOT NULL REFERENCES persons(id),
  response_status VARCHAR(16) NOT NULL DEFAULT 'pending' CHECK (response_status IN ('accepted', 'declined', 'tentative', 'pending')),
  is_optional BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (event_id, user_id)
);
ALTER TABLE event_attendees
  ADD COLUMN IF NOT EXISTS is_optional BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE event_attendees
  ALTER COLUMN is_optional SET DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS event_permissions (
  event_id UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  person_id UUID NOT NULL REFERENCES persons(id),
  visibility VARCHAR(8) CHECK (visibility IN ('none', 'busy', 'title', 'full')),
  can_edit BOOLEAN DEFAULT NULL,
  private_note TEXT NOT NULL DEFAULT '' CHECK (length(private_note) <= 4000),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (event_id, person_id)
);
ALTER TABLE event_permissions ALTER COLUMN can_edit DROP NOT NULL;
ALTER TABLE event_permissions ALTER COLUMN can_edit DROP DEFAULT;
CREATE INDEX IF NOT EXISTS idx_event_permissions_person ON event_permissions(person_id);
CREATE INDEX IF NOT EXISTS idx_event_attendees_person ON event_attendees(user_id, event_id);
CREATE INDEX IF NOT EXISTS idx_calendars_group ON calendars(group_id) WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS tasks (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  client_request_id UUID,
  calendar_id UUID REFERENCES calendars(id),
  assignee_group_id UUID REFERENCES groups(id) ON DELETE SET NULL,
  created_by UUID NOT NULL REFERENCES users(id),
  assigned_to UUID REFERENCES users(id),
  title VARCHAR(200) NOT NULL,
  description TEXT,
  priority VARCHAR(16) NOT NULL DEFAULT 'medium' CHECK (priority IN ('low', 'medium', 'high', 'urgent')),
  due_date DATE,
  due_time TIME,
  status VARCHAR(20) NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'in_progress', 'done', 'cancelled')),
  linked_event_id UUID REFERENCES events(id),
  recurrence_rule TEXT,
  recurrence_until TIMESTAMPTZ,
  recurrence_exceptions TIMESTAMPTZ[] NOT NULL DEFAULT '{}',
  parent_task_id UUID REFERENCES tasks(id) ON DELETE SET NULL,
  reminder_offsets INTEGER[] NOT NULL DEFAULT '{}',
  version INTEGER NOT NULL DEFAULT 1,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS task_assignees (
  task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
  person_id UUID NOT NULL REFERENCES persons(id) ON DELETE CASCADE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  PRIMARY KEY (task_id, person_id)
);

DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'task_assignees' AND column_name = 'user_id'
  ) THEN
    ALTER TABLE task_assignees DROP CONSTRAINT IF EXISTS task_assignees_user_id_fkey;
    ALTER TABLE task_assignees RENAME COLUMN user_id TO person_id;
    ALTER TABLE task_assignees ADD CONSTRAINT task_assignees_person_id_fkey
      FOREIGN KEY (person_id) REFERENCES persons(id) ON DELETE CASCADE;
  END IF;
END $$;

DO $$
BEGIN
  IF to_regclass('public.task_person_assignees') IS NOT NULL THEN
    EXECUTE 'INSERT INTO task_assignees (task_id, person_id)
      SELECT task_id, person_id FROM task_person_assignees
      ON CONFLICT (task_id, person_id) DO NOTHING';
    EXECUTE 'DROP TABLE task_person_assignees';
  END IF;
END $$;

INSERT INTO task_assignees (task_id, person_id)
SELECT t.id, p.id FROM tasks t JOIN persons p ON p.user_id = t.assigned_to
WHERE t.assigned_to IS NOT NULL
ON CONFLICT (task_id, person_id) DO NOTHING;

DROP INDEX IF EXISTS idx_task_assignees_user_id;
CREATE INDEX IF NOT EXISTS idx_task_assignees_person_id ON task_assignees(person_id);

-- Idempotent additions for existing databases.
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS recurrence_rule TEXT;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS assignee_group_id UUID REFERENCES groups(id) ON DELETE SET NULL;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS recurrence_until TIMESTAMPTZ;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS recurrence_exceptions TIMESTAMPTZ[] NOT NULL DEFAULT '{}';
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS parent_task_id UUID REFERENCES tasks(id) ON DELETE SET NULL;
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS reminder_offsets INTEGER[] NOT NULL DEFAULT '{}';
ALTER TABLE tasks ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_tasks_created_by_client_request
  ON tasks (created_by, client_request_id)
  WHERE client_request_id IS NOT NULL;

UPDATE tasks t
SET calendar_id = c.id
FROM calendars c
WHERE t.calendar_id IS NULL
  AND c.personal_user_id = t.created_by;

DO $$
BEGIN
  IF to_regclass('public.notifications') IS NOT NULL THEN
    DELETE FROM notifications n
    USING tasks t
    WHERE t.calendar_id IS NULL
      AND n.reference_type = 'task'
      AND n.reference_id = t.id;
  END IF;
END $$;

DELETE FROM tasks WHERE calendar_id IS NULL;

ALTER TABLE tasks ALTER COLUMN calendar_id SET NOT NULL;

CREATE TABLE IF NOT EXISTS task_subtasks (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
  created_by UUID NOT NULL REFERENCES users(id),
  title VARCHAR(200) NOT NULL,
  is_done BOOLEAN NOT NULL DEFAULT FALSE,
  position INTEGER NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_task_subtasks_task_id ON task_subtasks(task_id);

CREATE TABLE IF NOT EXISTS task_comments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
  created_by UUID NOT NULL REFERENCES users(id),
  body TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  deleted_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_task_comments_task_id ON task_comments(task_id);
CREATE INDEX IF NOT EXISTS idx_task_comments_created_at ON task_comments(task_id, created_at DESC) WHERE deleted_at IS NULL;
ALTER TABLE task_comments ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_task_comments_create_request
  ON task_comments(task_id, created_by, client_request_id)
  WHERE client_request_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS notifications (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id UUID NOT NULL REFERENCES users(id),
  reference_type VARCHAR(16) NOT NULL CHECK (reference_type IN ('event', 'task', 'calendar')),
  reference_id UUID NOT NULL,
  type VARCHAR(32) NOT NULL CHECK (type IN (
    'reminder', 'invite', 'update', 'new_event', 'event_update',
    'calendar_invite', 'task_assignment', 'event_activity',
    'calendar_membership', 'event_unavailable'
  )),
  channel VARCHAR(16) NOT NULL CHECK (channel IN ('push', 'browser', 'email')),
  payload JSONB NOT NULL DEFAULT '{}'::jsonb,
  trigger_at TIMESTAMPTZ NOT NULL,
  sent_at TIMESTAMPTZ,
  read_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Backfill invitation outcomes for existing databases (needs notifications).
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

ALTER TABLE notifications ALTER COLUMN type TYPE VARCHAR(32);
ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_type_check;
ALTER TABLE notifications
  ADD CONSTRAINT notifications_type_check
  CHECK (type IN (
    'reminder', 'invite', 'update', 'new_event', 'event_update',
    'calendar_invite', 'task_assignment', 'event_activity',
    'calendar_membership', 'event_unavailable'
  )) NOT VALID;

CREATE TABLE IF NOT EXISTS user_notification_preferences (
  user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  push_preferences JSONB NOT NULL DEFAULT '{
    "new_event": true,
    "event_update": true,
    "calendar_invite": true,
    "reminder": true,
    "task_assignment": true,
    "event_activity": true,
    "calendar_membership": true
  }'::jsonb,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE notifications ADD COLUMN IF NOT EXISTS delivery_claimed_at TIMESTAMPTZ;
ALTER TABLE notifications ADD COLUMN IF NOT EXISTS delivery_attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE notifications ADD COLUMN IF NOT EXISTS calendar_reminder BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE notifications ADD COLUMN IF NOT EXISTS occurrence_start TIMESTAMPTZ;
ALTER TABLE notifications ADD COLUMN IF NOT EXISTS reminder_offset_min INTEGER;
ALTER TABLE notifications ADD COLUMN IF NOT EXISTS next_reminder_at TIMESTAMPTZ;
ALTER TABLE notifications ADD COLUMN IF NOT EXISTS confirmed_at TIMESTAMPTZ;
ALTER TABLE notifications ADD COLUMN IF NOT EXISTS reminder_stopped BOOLEAN NOT NULL DEFAULT FALSE;
DROP INDEX IF EXISTS uq_notifications_calendar_occurrence;
CREATE UNIQUE INDEX IF NOT EXISTS uq_notifications_calendar_occurrence_offset
  ON notifications (user_id, reference_id, occurrence_start, reminder_offset_min)
  WHERE calendar_reminder AND reminder_offset_min IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_notifications_calendar_reminder_due
  ON notifications (next_reminder_at) WHERE calendar_reminder AND confirmed_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_notifications_due_unclaimed
  ON notifications(trigger_at, delivery_claimed_at)
  WHERE sent_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_notifications_user_history
  ON notifications (user_id, created_at DESC, id DESC);
CREATE UNIQUE INDEX IF NOT EXISTS idx_notifications_event_unavailable_once
  ON notifications (user_id, reference_id)
  WHERE reference_type = 'event' AND type = 'event_unavailable';

CREATE TABLE IF NOT EXISTS event_reminder_deliveries (
  id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_reminder_id   UUID NOT NULL REFERENCES event_reminders(id) ON DELETE CASCADE,
  occurrence_start    TIMESTAMPTZ NOT NULL,
  notification_id     UUID REFERENCES notifications(id) ON DELETE SET NULL,
  delivery_claimed_at TIMESTAMPTZ,
  delivery_attempts   INTEGER NOT NULL DEFAULT 0,
  sent_at             TIMESTAMPTZ,
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (event_reminder_id, occurrence_start)
);
CREATE INDEX IF NOT EXISTS idx_event_reminder_deliveries_due
  ON event_reminder_deliveries(sent_at, delivery_claimed_at)
  WHERE sent_at IS NULL;

CREATE TABLE IF NOT EXISTS refresh_tokens (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id UUID NOT NULL REFERENCES users(id),
  token_hash TEXT NOT NULL UNIQUE,
  issued_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at TIMESTAMPTZ NOT NULL,
  revoked_at TIMESTAMPTZ,
  user_agent TEXT,
  ip_addr INET,
  replaced_by_token_id UUID REFERENCES refresh_tokens(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_calendars_owner_id ON calendars(owner_id);
CREATE INDEX IF NOT EXISTS idx_calendar_members_user_id ON calendar_members(user_id);
CREATE INDEX IF NOT EXISTS idx_calendar_members_calendar_id ON calendar_members(calendar_id);
CREATE INDEX IF NOT EXISTS idx_events_calendar_id ON events(calendar_id);
CREATE INDEX IF NOT EXISTS idx_events_start_at ON events(start_at);
CREATE INDEX IF NOT EXISTS idx_events_deleted_at ON events(deleted_at) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_tasks_calendar_id ON tasks(calendar_id);
CREATE INDEX IF NOT EXISTS idx_tasks_assigned_to ON tasks(assigned_to);
CREATE INDEX IF NOT EXISTS idx_tasks_deleted_at ON tasks(deleted_at) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_tasks_parent_task_id ON tasks(parent_task_id);
CREATE INDEX IF NOT EXISTS idx_tasks_recurrence ON tasks(recurrence_rule) WHERE recurrence_rule IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_notifications_user_id ON notifications(user_id);
CREATE INDEX IF NOT EXISTS idx_refresh_tokens_token_hash ON refresh_tokens(token_hash);

CREATE TABLE IF NOT EXISTS push_devices (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  endpoint TEXT NOT NULL,
  instance_id TEXT NOT NULL UNIQUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_push_devices_user_id ON push_devices(user_id);

-- 010_memos: Keep/Memos — unscheduled notes attached to a calendar.
CREATE TABLE IF NOT EXISTS memos (
  id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id  UUID        NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  author_id    UUID        NOT NULL REFERENCES users(id),
  body         TEXT        NOT NULL CHECK (length(body) BETWEEN 1 AND 2000),
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at   TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_memos_calendar_deleted ON memos(calendar_id, deleted_at);

CREATE TABLE IF NOT EXISTS memo_comments (
  id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
  memo_id     UUID        NOT NULL REFERENCES memos(id) ON DELETE CASCADE,
  author_id   UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  body        TEXT        NOT NULL CHECK (length(body) BETWEEN 1 AND 4000),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at  TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_memo_comments_memo_created
  ON memo_comments(memo_id, created_at DESC)
  WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS memo_reactions (
  memo_id    UUID        NOT NULL REFERENCES memos(id) ON DELETE CASCADE,
  user_id    UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  emoji      TEXT        NOT NULL CHECK (length(emoji) BETWEEN 1 AND 16),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (memo_id, user_id, emoji)
);

CREATE INDEX IF NOT EXISTS idx_memo_reactions_memo_id
  ON memo_reactions(memo_id);

-- Issue #265: memo-text optimistic locking and idempotent offline replays.
-- Existing memos start at version 1; comments/reactions never change it.
ALTER TABLE memos ADD COLUMN IF NOT EXISTS version INTEGER NOT NULL DEFAULT 1;
ALTER TABLE memos DROP CONSTRAINT IF EXISTS memos_version_positive;
ALTER TABLE memos ADD CONSTRAINT memos_version_positive CHECK (version >= 1);
ALTER TABLE memos ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_memos_author_client_request
  ON memos(author_id, client_request_id)
  WHERE client_request_id IS NOT NULL;
ALTER TABLE memo_comments ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_memo_comments_create_request
  ON memo_comments(memo_id, author_id, client_request_id)
  WHERE client_request_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS event_attachments (
  id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id         UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  uploaded_by      UUID NOT NULL REFERENCES users(id),
  original_name    VARCHAR(255) NOT NULL,
  stored_name      VARCHAR(255) NOT NULL UNIQUE,
  mime_type        VARCHAR(120) NOT NULL,
  size_bytes       BIGINT NOT NULL CHECK (size_bytes > 0),
  storage_path     TEXT NOT NULL,
  checksum_sha256  CHAR(64),
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at       TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_event_attachments_event_id
  ON event_attachments(event_id)
  WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_event_attachments_uploaded_by
  ON event_attachments(uploaded_by)
  WHERE deleted_at IS NULL;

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
