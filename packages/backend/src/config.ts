import { z } from 'zod';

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
  ATTACHMENTS_ALLOWED_MIME: z
    .string()
    .default('application/pdf,image/jpeg,image/png,image/webp,text/plain'),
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
