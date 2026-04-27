import { getDb } from '../db/index.js';

export interface DbEventAttachment {
  id: string;
  event_id: string;
  uploaded_by: string;
  original_name: string;
  stored_name: string;
  mime_type: string;
  size_bytes: number | string;
  storage_path: string;
  checksum_sha256: string | null;
  created_at: Date;
  deleted_at: Date | null;
}

export async function insertAttachment(params: {
  event_id: string;
  uploaded_by: string;
  original_name: string;
  stored_name: string;
  mime_type: string;
  size_bytes: number;
  storage_path: string;
  checksum_sha256: string | null;
}): Promise<DbEventAttachment> {
  const sql = getDb();
  const rows = await sql<DbEventAttachment[]>`
    INSERT INTO event_attachments (
      event_id, uploaded_by, original_name, stored_name, mime_type,
      size_bytes, storage_path, checksum_sha256
    ) VALUES (
      ${params.event_id}, ${params.uploaded_by}, ${params.original_name},
      ${params.stored_name}, ${params.mime_type}, ${params.size_bytes},
      ${params.storage_path}, ${params.checksum_sha256}
    )
    RETURNING *
  `;
  return rows[0];
}

export async function listAttachmentsByEvent(eventId: string): Promise<DbEventAttachment[]> {
  const sql = getDb();
  return sql<DbEventAttachment[]>`
    SELECT * FROM event_attachments
    WHERE event_id = ${eventId} AND deleted_at IS NULL
    ORDER BY created_at ASC
  `;
}

export async function findAttachmentById(id: string): Promise<DbEventAttachment | null> {
  const sql = getDb();
  const rows = await sql<DbEventAttachment[]>`
    SELECT * FROM event_attachments
    WHERE id = ${id} AND deleted_at IS NULL
    LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function softDeleteAttachment(id: string): Promise<void> {
  const sql = getDb();
  await sql`UPDATE event_attachments SET deleted_at = now() WHERE id = ${id} AND deleted_at IS NULL`;
}
