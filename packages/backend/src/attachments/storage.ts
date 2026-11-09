import { randomUUID } from 'node:crypto';
import { open, mkdir, unlink } from 'node:fs/promises';
import path from 'node:path';

export async function ensureAttachmentStorage(directory: string): Promise<void> {
  let probePath: string | undefined;

  try {
    await mkdir(directory, { recursive: true });
    probePath = path.join(directory, `.timeleaf-write-check-${randomUUID()}`);
    const probe = await open(probePath, 'wx', 0o600);
    await probe.close();
    await unlink(probePath);
  } catch (error) {
    if (probePath) {
      await unlink(probePath).catch(() => undefined);
    }

    const detail = error instanceof Error ? error.message : String(error);
    throw new Error(
      `Attachment storage directory "${directory}" must be writable: ${detail}`,
      { cause: error },
    );
  }
}