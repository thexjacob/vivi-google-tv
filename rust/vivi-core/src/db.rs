use rusqlite::Connection;

use crate::error::ViviError;

pub fn init_schema(conn: &Connection) -> Result<(), ViviError> {
    conn.execute_batch(
        r#"
        PRAGMA foreign_keys = ON;
        PRAGMA journal_mode = WAL;

        CREATE TABLE IF NOT EXISTS media_sources (
            id TEXT PRIMARY KEY,
            label TEXT NOT NULL,
            kind TEXT NOT NULL,
            root_uri TEXT NOT NULL UNIQUE,
            is_online INTEGER NOT NULL DEFAULT 1,
            last_scanned_epoch INTEGER NOT NULL DEFAULT 0
        );

        CREATE TABLE IF NOT EXISTS media_items (
            id TEXT PRIMARY KEY,
            source_id TEXT NOT NULL,
            uri TEXT NOT NULL,
            relative_path TEXT NOT NULL,
            folder_path TEXT NOT NULL,
            filename TEXT NOT NULL,
            title TEXT NOT NULL,
            media_type TEXT NOT NULL,
            size_bytes INTEGER NOT NULL DEFAULT 0,
            duration_ms INTEGER NOT NULL DEFAULT 0,
            position_ms INTEGER NOT NULL DEFAULT 0,
            watched INTEGER NOT NULL DEFAULT 0,
            is_available INTEGER NOT NULL DEFAULT 1,
            video_codec TEXT,
            audio_codec TEXT,
            updated_at_epoch INTEGER NOT NULL DEFAULT 0,
            UNIQUE(source_id, relative_path),
            FOREIGN KEY(source_id) REFERENCES media_sources(id) ON DELETE CASCADE
        );

        CREATE INDEX IF NOT EXISTS idx_media_items_source ON media_items(source_id);
        CREATE INDEX IF NOT EXISTS idx_media_items_folder ON media_items(source_id, folder_path);
        CREATE INDEX IF NOT EXISTS idx_media_items_type ON media_items(media_type);

        CREATE TABLE IF NOT EXISTS playlists (
            id TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            created_at_epoch INTEGER NOT NULL,
            updated_at_epoch INTEGER NOT NULL
        );

        CREATE TABLE IF NOT EXISTS playlist_items (
            playlist_id TEXT NOT NULL,
            media_id TEXT NOT NULL,
            position INTEGER NOT NULL,
            PRIMARY KEY (playlist_id, media_id),
            FOREIGN KEY(playlist_id) REFERENCES playlists(id) ON DELETE CASCADE,
            FOREIGN KEY(media_id) REFERENCES media_items(id) ON DELETE CASCADE
        );

        CREATE INDEX IF NOT EXISTS idx_playlist_items_order ON playlist_items(playlist_id, position);

        CREATE TABLE IF NOT EXISTS pinned_folders (
            id TEXT PRIMARY KEY,
            path TEXT NOT NULL UNIQUE,
            label TEXT NOT NULL,
            created_at_epoch INTEGER NOT NULL
        );

        CREATE TABLE IF NOT EXISTS video_bookmarks (
            id TEXT PRIMARY KEY,
            media_id TEXT NOT NULL,
            position_ms INTEGER NOT NULL,
            label TEXT NOT NULL,
            created_at_epoch INTEGER NOT NULL
        );

        CREATE INDEX IF NOT EXISTS idx_bookmarks_media ON video_bookmarks(media_id, position_ms);
        "#,
    )?;
    Ok(())
}
