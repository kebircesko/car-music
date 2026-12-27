import Database from "better-sqlite3";
export function openDb(path: string) {
  const db = new Database(path);
  db.pragma("journal_mode = WAL");
  db.pragma("foreign_keys = ON");
  db.exec(`
    CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value INTEGER NOT NULL);
    INSERT OR IGNORE INTO meta VALUES ('version', 1);
    CREATE TABLE IF NOT EXISTS songs (
      id TEXT PRIMARY KEY, title TEXT NOT NULL, artist TEXT NOT NULL, album TEXT NOT NULL,
      duration REAL NOT NULL, size INTEGER NOT NULL, sha256 TEXT NOT NULL UNIQUE,
      version INTEGER NOT NULL, updatedAt TEXT NOT NULL, filename TEXT NOT NULL, artwork TEXT,
      deleted INTEGER NOT NULL DEFAULT 0
    );
    CREATE TABLE IF NOT EXISTS playlists (id TEXT PRIMARY KEY, name TEXT NOT NULL, updatedAt TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS playlist_songs (
      playlistId TEXT NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
      songId TEXT NOT NULL REFERENCES songs(id), position INTEGER NOT NULL,
      PRIMARY KEY(playlistId, songId)
    );
    CREATE TABLE IF NOT EXISTS devices (id TEXT PRIMARY KEY, name TEXT NOT NULL, appVersion TEXT NOT NULL, androidVersion INTEGER NOT NULL, downloadedSongs INTEGER NOT NULL, totalSongs INTEGER NOT NULL, downloadedBytes INTEGER NOT NULL, totalBytes INTEGER NOT NULL, lastSyncAt TEXT, lastSeenAt TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS refresh_tokens (hash TEXT PRIMARY KEY, expires INTEGER NOT NULL);
  `);
  if (
    !(db.prepare("PRAGMA table_info(songs)").all() as { name: string }[]).some(
      (c) => c.name === "loudnessGainDb",
    )
  )
    db.exec("ALTER TABLE songs ADD COLUMN loudnessGainDb REAL");
  return db;
}
export type Db = ReturnType<typeof openDb>;
export const version = (db: Db) =>
  (
    db.prepare("SELECT value FROM meta WHERE key='version'").get() as {
      value: number;
    }
  ).value;
export const bumpVersion = (db: Db) => {
  db.prepare("UPDATE meta SET value=value+1 WHERE key='version'").run();
  return version(db);
};
