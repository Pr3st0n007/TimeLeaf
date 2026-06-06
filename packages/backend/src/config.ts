import { z } from 'zod';
import { config as loadEnv } from 'dotenv';
import path from 'path';

loadEnv({ path: path.resolve(process.cwd(), '.env') });

const ConfigSchema = z.object({
  DATABASE_URL: z.string().min(1),
  JWT_PRIVATE_KEY: z.string().min(1),
  JWT_PUBLIC_KEY: z.string().min(1),
  JWT_ACCESS_EXPIRY: z.coerce.number().default(900),
  JWT_REFRESH_EXPIRY: z.coerce.number().default(2592000),
  NTFY_BASE_URL: z.string().optional(),
  NTFY_ACCESS_TOKEN: z.string().optional(),
  WEB_HOST: z.string().optional(),
  TAILSCALE_HOST: z.string().optional(),
  NODE_ENV: z.enum(['development', 'production', 'test']).default('development'),
  PORT: z.coerce.number().default(3000),
  CORS_ORIGINS: z.string().default('http://localhost:3001'),
  ATTACHMENTS_DIR: z.string().default('/var/lib/timeleaf/attachments'),
  ATTACHMENTS_MAX_FILE_SIZE: z.coerce.number().int().positive().default(10 * 1024 * 1024),
  /**
   * Optional opt-in MIME allowlist (comma separated). When set, only the listed
   * types are accepted and the denylist below is ignored. Leave empty to allow
   * any MIME type subject only to the executable/script denylist.
   */
  ATTACHMENTS_ALLOWED_MIME: z.string().default(''),
  /**
   * MIME types that are always rejected (comma separated). Defaults cover
   * common executable / script types that browsers sometimes upload as
   * `application/octet-stream` — the extension denylist below catches the rest.
   */
  ATTACHMENTS_BLOCKED_MIME: z
    .string()
    .default(
      [
        'application/x-msdownload',
        'application/x-msdos-program',
        'application/x-executable',
        'application/vnd.microsoft.portable-executable',
        'application/x-sh',
        'application/x-bat',
        'application/javascript',
        'text/javascript',
        'application/ecmascript',
        'text/ecmascript',
        'text/html',
        'application/xhtml+xml',
        'application/x-httpd-php',
        'application/java-archive',
      ].join(','),
    ),
  /**
   * Filename extensions (with leading dot, comma separated) that are always
   * rejected regardless of the reported MIME type. This is the primary defence
   * because browsers often report `application/octet-stream` for unknown types.
   */
  ATTACHMENTS_BLOCKED_EXTENSIONS: z
    .string()
    .default(
      [
        '.exe', '.bat', '.cmd', '.com', '.msi', '.scr', '.dll',
        '.sh', '.ps1', '.vbs', '.wsf', '.app',
        '.js', '.mjs', '.cjs',
        '.html', '.htm', '.xhtml',
        '.php', '.phtml',
        '.jar',
      ].join(','),
    ),
});

export type Config = z.infer<typeof ConfigSchema>;

function loadConfig(): Config {
  const result = ConfigSchema.safeParse(process.env);
  if (!result.success) {
    console.error('Invalid configuration:', result.error.flatten());
    process.exit(1);
  }
  return result.data;
}

export const config = loadConfig();
