export function resolveInternalApiUrl(): string {
  return process.env['INTERNAL_API_URL'] ?? process.env['BACKEND_URL'] ?? 'http://localhost:3000';
}