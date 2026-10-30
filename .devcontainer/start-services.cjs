const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { execFileSync } = require('node:child_process');
const { createRequire } = require('node:module');

const workspaceDir = path.resolve(__dirname, '..');
const backendRequire = createRequire(path.join(workspaceDir, 'packages/backend/package.json'));
const { parse } = backendRequire('dotenv');

function normalizeDatabaseUrl(contents) {
  const { DATABASE_URL: databaseUrl } = parse(contents);
  if (!databaseUrl) return contents;

  let url;
  try {
    url = new URL(databaseUrl);
  } catch {
    throw new Error('DATABASE_URL must be a valid PostgreSQL URL.');
  }

  const localHosts = ['localhost', '127.0.0.1', 'postgres', 'host.docker.internal'];
  if (!['postgres:', 'postgresql:'].includes(url.protocol)
    || !localHosts.includes(url.hostname)
    || !['', '5432', '5435'].includes(url.port)) return contents;

  url.hostname = 'postgres';
  url.port = '5432';
  return contents.replace(
    /^[\t ]*(?:export[\t ]+)?DATABASE_URL[\t ]*=[^\r\n]*/m,
    (line) => line.replace(databaseUrl, () => url.toString()),
  );
}

function main() {
  const envPath = path.join(workspaceDir, 'infrastructure/.env');
  if (!fs.existsSync(envPath)) {
    console.log('Create infrastructure/.env from infrastructure/.env.example, then run node .devcontainer/start-services.cjs.');
    return;
  }

  const contents = fs.readFileSync(envPath, 'utf8');
  const normalized = normalizeDatabaseUrl(contents);
  if (normalized !== contents) {
    fs.writeFileSync(envPath, normalized);
    console.log('Configured the local database endpoint as postgres:5432.');
  }

  execFileSync('docker', ['compose', '-p', 'infrastructure', '-f', 'infrastructure/docker-compose.yml', 'up', '-d', 'postgres', 'ntfy'], {
    cwd: workspaceDir,
    stdio: 'inherit',
  });

  const container = os.hostname();
  const networks = JSON.parse(execFileSync('docker', [
    'inspect', '--format', '{{json .NetworkSettings.Networks}}', container,
  ], { encoding: 'utf8' }));
  if (!Object.hasOwn(networks, 'infrastructure_default')) {
    execFileSync('docker', ['network', 'connect', 'infrastructure_default', container], { stdio: 'inherit' });
  }
  console.log('Development services are running and the Compose network is connected.');
}

module.exports = { normalizeDatabaseUrl };

if (require.main === module) main();