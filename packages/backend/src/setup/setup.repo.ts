import type { TransactionSql } from 'postgres';
import { getDb } from '../db/index.js';
import type { DbUser } from '../auth/auth.repo.js';

interface AppSettingsRow {
  id: number;
  allow_self_registration: boolean;
  setup_completed_at: Date | null;
  setup_completed_by: string | null;
  created_at: Date;
  updated_at: Date;
}

interface CountRow {
  count: number;
}

interface PostgresErrorLike {
  code?: string;
  message?: string;
}

function isMissingRelationError(error: unknown, relationName?: string): error is PostgresErrorLike {
  if (!error || typeof error !== 'object') {
    return false;
  }

  const pgError = error as PostgresErrorLike;
  if (pgError.code !== '42P01') {
    return false;
  }

  if (!relationName) {
    return true;
  }

  return pgError.message?.includes(`relation "${relationName}" does not exist`) ?? false;
}

async function ensureSettingsRow(sql: TransactionSql | ReturnType<typeof getDb>): Promise<void> {
  await sql`
    CREATE TABLE IF NOT EXISTS app_settings (
      id SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
      allow_self_registration BOOLEAN NOT NULL DEFAULT FALSE,
      setup_completed_at TIMESTAMPTZ,
      setup_completed_by UUID REFERENCES users(id) ON DELETE SET NULL,
      created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
      updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
    )
  `;

  await sql`
    INSERT INTO app_settings (id)
    VALUES (1)
    ON CONFLICT (id) DO NOTHING
  `;
}

export async function getSystemState(): Promise<{
  users_count: number;
  setup_completed: boolean;
  allow_self_registration: boolean;
}> {
  const sql = getDb();
  try {
    await ensureSettingsRow(sql);

    const [settings] = await sql<AppSettingsRow[]>`SELECT * FROM app_settings WHERE id = 1 LIMIT 1`;
    const [countRow] = await sql<CountRow[]>`SELECT COUNT(*)::int AS count FROM users`;
    const usersCount = countRow?.count ?? 0;

    // Backward compatibility for existing installations: if users already exist
    // and setup_completed_at is not present yet, treat setup as complete and keep
    // self-registration enabled until an admin explicitly changes it.
    const setupCompleted = Boolean(settings?.setup_completed_at) || usersCount > 0;
    const allowSelfRegistration = settings?.setup_completed_at
      ? settings.allow_self_registration
      : setupCompleted;

    return {
      users_count: usersCount,
      setup_completed: setupCompleted,
      allow_self_registration: allowSelfRegistration,
    };
  } catch (error) {
    // On a completely fresh DB where base tables do not exist yet, status should
    // indicate that setup is required instead of failing with 500.
    if (isMissingRelationError(error, 'users')) {
      return {
        users_count: 0,
        setup_completed: false,
        allow_self_registration: false,
      };
    }
    throw error;
  }
}

export async function isUserAdmin(userId: string): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ is_admin: boolean }[]>`
    SELECT is_admin
    FROM users
    WHERE id = ${userId}
    LIMIT 1
  `;
  return rows[0]?.is_admin ?? false;
}

export async function bootstrapInitialSetup(params: {
  username: string;
  email: string | null;
  password_hash: string;
  display_name: string;
  timezone: string;
  language: 'en' | 'de' | 'es';
  calendar_name: string;
  calendar_color: string;
  allow_self_registration: boolean;
}): Promise<{ user: DbUser }> {
  const sql = getDb();

  return sql.begin(async (tx) => {
    await ensureSettingsRow(tx);

    const [settings] = await tx<AppSettingsRow[]>`
      SELECT * FROM app_settings WHERE id = 1 FOR UPDATE
    `;
    const [countRow] = await tx<CountRow[]>`SELECT COUNT(*)::int AS count FROM users`;
    const usersCount = countRow?.count ?? 0;

    if (settings?.setup_completed_at || usersCount > 0) {
      throw new Error('SETUP_ALREADY_COMPLETED');
    }

    const insertedUsers = await tx<DbUser[]>`
      INSERT INTO users (username, email, password_hash, display_name, timezone, language, is_admin)
      VALUES (${params.username}, ${params.email}, ${params.password_hash}, ${params.display_name}, ${params.timezone}, ${params.language}, TRUE)
      RETURNING *
    `;
    const user = insertedUsers[0];

    const insertedCalendars = await tx<{ id: string }[]>`
      INSERT INTO calendars (
        owner_id,
        personal_user_id,
        name,
        color,
        is_default,
        default_event_duration_minutes,
        default_event_start_hour,
        default_event_assignment,
        default_task_assignment
      )
      VALUES (${user.id}, ${user.id}, ${params.calendar_name}, ${params.calendar_color}, TRUE, 60, 12, 'creator', 'creator')
      RETURNING id
    `;

    await tx`
      INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${insertedCalendars[0].id}, ${user.id}, 'owner', now())
    `;

    const [initializedUser] = await tx<DbUser[]>`
      UPDATE users SET
        default_event_calendar_id = ${insertedCalendars[0].id},
        default_task_calendar_id = ${insertedCalendars[0].id},
        default_memo_calendar_id = ${insertedCalendars[0].id}
      WHERE id = ${user.id}
      RETURNING *
    `;

    await tx`
      UPDATE app_settings
      SET
        allow_self_registration = ${params.allow_self_registration},
        setup_completed_at = now(),
        setup_completed_by = ${user.id},
        updated_at = now()
      WHERE id = 1
    `;

    return { user: initializedUser };
  });
}

export async function updateAllowSelfRegistration(userId: string, allow: boolean): Promise<void> {
  const sql = getDb();
  await ensureSettingsRow(sql);
  await sql`
    UPDATE app_settings
    SET
      allow_self_registration = ${allow},
      setup_completed_at = COALESCE(setup_completed_at, now()),
      setup_completed_by = COALESCE(setup_completed_by, ${userId}),
      updated_at = now()
    WHERE id = 1
  `;
}
