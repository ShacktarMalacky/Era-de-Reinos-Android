import path from 'node:path';
import { createCompetitiveApp } from './app.js';
import { CompetitiveDatabase } from './db.js';

const port = Number(process.env.PORT || 8080);
const host = process.env.HOST || '0.0.0.0';
const dbPath = process.env.DB_PATH || path.join(process.cwd(), 'data', 'competitive.sqlite');

import { mkdirSync } from 'node:fs';
if (dbPath !== ':memory:') {
  mkdirSync(path.dirname(dbPath), { recursive: true });
}

const db = new CompetitiveDatabase(dbPath);
db.ensureDefaultSeason();

const server = createCompetitiveApp({
  db,
  logger: (entry) => console.log(JSON.stringify(entry)),
});

server.listen(port, host, () => {
  console.log(JSON.stringify({ event: 'server_started', host, port, dbPath }));
});

function shutdown() {
  server.close(() => {
    db.close();
    process.exit(0);
  });
}

process.on('SIGINT', shutdown);
process.on('SIGTERM', shutdown);
