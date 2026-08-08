import { afterAll } from '@jest/globals';
import { closeDb } from '../src/db/index.js';

// Ensure the shared postgres pool is closed so Jest can exit cleanly.
afterAll(async () => {
  await closeDb();
});
