import { buildApp } from './app.js';
import { config } from './config.js';
import { closeDb, ensureSchemaCompatibility } from './db/index.js';
import { startNotificationDispatcher } from './notifications/reminder-dispatcher.js';

async function main() {
  await ensureSchemaCompatibility();
  const app = await buildApp();
  const stopNotificationDispatcher = startNotificationDispatcher();

  const signals: NodeJS.Signals[] = ['SIGINT', 'SIGTERM'];
  for (const signal of signals) {
    process.on(signal, async () => {
      stopNotificationDispatcher();
      await app.close();
      await closeDb();
      process.exit(0);
    });
  }

  try {
    await app.listen({ port: config.PORT, host: '0.0.0.0' });
    app.log.info(`Server accessible at 0.0.0.0:${config.PORT}`);
  } catch (err) {
    app.log.error(err);
    stopNotificationDispatcher();
    await closeDb();
    process.exit(1);
  }
}

main();
