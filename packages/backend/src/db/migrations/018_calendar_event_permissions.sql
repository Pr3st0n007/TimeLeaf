-- up:
ALTER TABLE calendar_members DROP CONSTRAINT IF EXISTS calendar_members_role_check;
ALTER TABLE calendar_members
  ADD CONSTRAINT calendar_members_role_check CHECK (role IN ('owner', 'member', 'reader'));

ALTER TABLE group_members
  ADD COLUMN IF NOT EXISTS calendar_role VARCHAR(16) NOT NULL DEFAULT 'editor';
ALTER TABLE group_members DROP CONSTRAINT IF EXISTS group_members_calendar_role_check;
ALTER TABLE group_members
  ADD CONSTRAINT group_members_calendar_role_check CHECK (calendar_role IN ('editor', 'reader'));

ALTER TABLE event_permissions ALTER COLUMN can_edit DROP NOT NULL;
ALTER TABLE event_permissions ALTER COLUMN can_edit DROP DEFAULT;

-- Existing can_edit=false rows intentionally remain false as explicit read-only restrictions.
-- Existing ordinary group members receive the editor default; new invitations specify reader.

-- down:
UPDATE event_permissions SET can_edit = FALSE WHERE can_edit IS NULL;
ALTER TABLE event_permissions ALTER COLUMN can_edit SET DEFAULT FALSE;
ALTER TABLE event_permissions ALTER COLUMN can_edit SET NOT NULL;

UPDATE calendar_members SET role = 'member' WHERE role = 'reader';
ALTER TABLE calendar_members DROP CONSTRAINT IF EXISTS calendar_members_role_check;
ALTER TABLE calendar_members
  ADD CONSTRAINT calendar_members_role_check CHECK (role IN ('owner', 'member'));

ALTER TABLE group_members DROP COLUMN IF EXISTS calendar_role;