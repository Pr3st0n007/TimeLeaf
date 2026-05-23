/**
 * Classify an attachment for in-app preview rendering.
 *
 * Returns the preview kind to render in the preview modal, or `null` when no
 * preview is supported and the user should just download the file.
 */
export type PreviewKind = 'image' | 'pdf' | 'audio' | 'video' | 'text' | null;

const TEXT_MIME_PREFIX = 'text/';
const TEXT_MIME_EXACT = new Set<string>([
  'application/json',
  'application/ld+json',
  'application/xml',
  'application/x-yaml',
  'application/yaml',
  'application/x-sh',
  'application/x-toml',
  'application/x-www-form-urlencoded',
]);

const TEXT_EXTENSIONS = new Set<string>([
  'md', 'markdown', 'txt', 'log', 'csv', 'tsv',
  'json', 'yaml', 'yml', 'xml', 'toml', 'ini', 'conf', 'cfg', 'env',
  'ts', 'tsx', 'js', 'jsx', 'mjs', 'cjs',
  'py', 'rb', 'go', 'rs', 'java', 'kt', 'kts', 'swift',
  'c', 'cc', 'cpp', 'h', 'hpp',
  'sh', 'bash', 'zsh', 'fish',
  'sql', 'graphql', 'gql',
  'css', 'scss', 'less',
  'dockerfile', 'gitignore', 'gitattributes',
]);

/** Maximum number of bytes to fetch when rendering a text preview. */
export const TEXT_PREVIEW_MAX_BYTES = 256 * 1024;

function getExtension(name: string): string {
  const dot = name.lastIndexOf('.');
  if (dot < 0 || dot === name.length - 1) return '';
  return name.slice(dot + 1).toLowerCase();
}

export function getPreviewKind(mime: string, name: string): PreviewKind {
  const m = (mime || '').toLowerCase();
  if (m.startsWith('image/')) return 'image';
  if (m === 'application/pdf') return 'pdf';
  if (m.startsWith('audio/')) return 'audio';
  if (m.startsWith('video/')) return 'video';
  if (m.startsWith(TEXT_MIME_PREFIX) || TEXT_MIME_EXACT.has(m)) return 'text';
  const ext = getExtension(name);
  if (ext && TEXT_EXTENSIONS.has(ext)) return 'text';
  return null;
}
