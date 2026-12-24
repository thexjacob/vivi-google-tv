pub mod db;
pub mod error;
pub mod models;
pub mod playlist;
pub mod scanner;

use std::sync::Mutex;

use rusqlite::{params, Connection, OptionalExtension};
use uuid::Uuid;

use crate::error::ViviError;
use crate::models::{
    MediaItem, MediaSourceRecord, MediaType, PinnedFolder, PlaylistDetail, PlaylistSummary,
    ScannedFileEntry, SourceKind, SyncReport, VideoBookmark,
};
use crate::playlist::row_to_media_item;
use crate::scanner::{classify_extension, clean_title_from_filename, now_epoch, sync_scanned_entries};

uniffi::setup_scaffolding!();

#[derive(uniffi::Object)]
pub struct ViviCore {
    conn: Mutex<Connection>,
}

#[uniffi::export]
impl ViviCore {
    #[uniffi::constructor]
    pub fn open(db_path: String) -> Result<Self, ViviError> {
        let conn = Connection::open(db_path)?;
        db::init_schema(&conn)?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    #[uniffi::constructor]
    pub fn open_in_memory() -> Result<Self, ViviError> {
        let conn = Connection::open_in_memory()?;
        db::init_schema(&conn)?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    // ---- Media Sources (USB Drives & future NAS) ----

    pub fn register_source(
        &self,
        label: String,
        kind: SourceKind,
        root_uri: String,
    ) -> Result<MediaSourceRecord, ViviError> {
        let conn = self.lock_conn()?;
        let existing: Option<(String, i64, i64)> = conn
            .query_row(
                "SELECT id, is_online, last_scanned_epoch FROM media_sources WHERE root_uri = ?1",
                params![root_uri],
                |row| Ok((row.get(0)?, row.get(1)?, row.get(2)?)),
            )
            .optional()?;

        let id = if let Some((existing_id, _, _)) = existing {
            conn.execute(
                "UPDATE media_sources SET label = ?1, kind = ?2, is_online = 1 WHERE id = ?3",
                params![label, kind.as_str(), existing_id],
            )?;
            existing_id
        } else {
            let new_id = Uuid::new_v4().to_string();
            conn.execute(
                "INSERT INTO media_sources (id, label, kind, root_uri, is_online, last_scanned_epoch) VALUES (?1, ?2, ?3, ?4, 1, 0)",
                params![new_id, label, kind.as_str(), root_uri],
            )?;
            new_id
        };

        self.get_source_locked(&conn, &id)
    }

    pub fn set_source_online(&self, source_id: String, is_online: bool) -> Result<(), ViviError> {
        let conn = self.lock_conn()?;
        let flag = if is_online { 1 } else { 0 };
        let changed = conn.execute(
            "UPDATE media_sources SET is_online = ?1 WHERE id = ?2",
            params![flag, source_id],
        )?;
        if changed == 0 {
            return Err(ViviError::NotFound(format!("Source {source_id}")));
        }
        conn.execute(
            "UPDATE media_items SET is_available = ?1 WHERE source_id = ?2",
            params![flag, source_id],
        )?;
        Ok(())
    }

    pub fn remove_source(&self, source_id: String) -> Result<(), ViviError> {
        let conn = self.lock_conn()?;
        let changed = conn.execute(
            "DELETE FROM media_sources WHERE id = ?1",
            params![source_id],
        )?;
        if changed == 0 {
            return Err(ViviError::NotFound(format!("Source {source_id}")));
        }
        Ok(())
    }

    pub fn list_sources(&self) -> Result<Vec<MediaSourceRecord>, ViviError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn.prepare(
            r#"
            SELECT s.id, s.label, s.kind, s.root_uri, s.is_online, s.last_scanned_epoch,
                   COUNT(m.id) as item_count
            FROM media_sources s
            LEFT JOIN media_items m ON m.source_id = s.id
            GROUP BY s.id
            ORDER BY s.label ASC
            "#,
        )?;
        let rows = stmt.query_map([], |row| {
            let kind_str: String = row.get(2)?;
            Ok(MediaSourceRecord {
                id: row.get(0)?,
                label: row.get(1)?,
                kind: SourceKind::from_str(&kind_str),
                root_uri: row.get(3)?,
                is_online: row.get::<_, i64>(4)? != 0,
                last_scanned_epoch: row.get(5)?,
                item_count: row.get::<_, i64>(6)? as u32,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn sync_source_files(
        &self,
        source_id: String,
        entries: Vec<ScannedFileEntry>,
    ) -> Result<SyncReport, ViviError> {
        let mut conn = self.lock_conn()?;
        sync_scanned_entries(&mut conn, &source_id, &entries)
    }

    pub fn scan_local_directory(
        &self,
        source_id: String,
        root_path: String,
    ) -> Result<SyncReport, ViviError> {
        let entries = scanner::walk_local_directory(std::path::Path::new(&root_path))?;
        let mut conn = self.lock_conn()?;
        sync_scanned_entries(&mut conn, &source_id, &entries)
    }

    // ---- Library Queries ----

    pub fn list_media(
        &self,
        media_type: Option<MediaType>,
        search_query: Option<String>,
    ) -> Result<Vec<MediaItem>, ViviError> {
        let conn = self.lock_conn()?;
        let query_pattern = search_query
            .as_ref()
            .map(|q| q.trim())
            .filter(|q| !q.is_empty())
            .map(|q| format!("%{}%", q.to_lowercase()));

        let sql = r#"
            SELECT id, source_id, uri, relative_path, folder_path, filename, title,
                   media_type, size_bytes, duration_ms, position_ms, watched,
                   is_available, video_codec, audio_codec, updated_at_epoch
            FROM media_items
            WHERE (?1 IS NULL OR media_type = ?1)
              AND (?2 IS NULL OR LOWER(title) LIKE ?2 OR LOWER(filename) LIKE ?2)
            ORDER BY is_available DESC, title ASC
        "#;
        let type_str = media_type.map(|t| t.as_str().to_string());
        let mut stmt = conn.prepare(sql)?;
        let rows = stmt.query_map(params![type_str, query_pattern], row_to_media_item)?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn list_continue_watching(&self, limit: u32) -> Result<Vec<MediaItem>, ViviError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn.prepare(
            r#"
            SELECT id, source_id, uri, relative_path, folder_path, filename, title,
                   media_type, size_bytes, duration_ms, position_ms, watched,
                   is_available, video_codec, audio_codec, updated_at_epoch
            FROM media_items
            WHERE position_ms > 0 AND watched = 0
            ORDER BY updated_at_epoch DESC
            LIMIT ?1
            "#,
        )?;
        let rows = stmt.query_map(params![limit as i64], row_to_media_item)?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn list_folders(&self, source_id: Option<String>) -> Result<Vec<String>, ViviError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn.prepare(
            r#"
            SELECT DISTINCT folder_path
            FROM media_items
            WHERE (?1 IS NULL OR source_id = ?1)
            ORDER BY folder_path ASC
            "#,
        )?;
        let rows = stmt.query_map(params![source_id], |row| row.get::<_, String>(0))?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn list_media_in_folder(
        &self,
        folder_path: String,
        source_id: Option<String>,
    ) -> Result<Vec<MediaItem>, ViviError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn.prepare(
            r#"
            SELECT id, source_id, uri, relative_path, folder_path, filename, title,
                   media_type, size_bytes, duration_ms, position_ms, watched,
                   is_available, video_codec, audio_codec, updated_at_epoch
            FROM media_items
            WHERE folder_path = ?1 AND (?2 IS NULL OR source_id = ?2)
            ORDER BY filename ASC
            "#,
        )?;
        let rows = stmt.query_map(params![folder_path, source_id], row_to_media_item)?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn update_playback_progress(
        &self,
        media_id: String,
        position_ms: i64,
        duration_ms: i64,
        video_codec: Option<String>,
        audio_codec: Option<String>,
    ) -> Result<(), ViviError> {
        let conn = self.lock_conn()?;
        let watched = duration_ms > 0 && (position_ms as f64 / duration_ms as f64) >= 0.92;
        let final_pos = if watched { 0 } else { position_ms.max(0) };
        let changed = conn.execute(
            r#"
            UPDATE media_items
            SET position_ms = ?1,
                duration_ms = CASE WHEN ?2 > 0 THEN ?2 ELSE duration_ms END,
                watched = ?3,
                video_codec = COALESCE(?4, video_codec),
                audio_codec = COALESCE(?5, audio_codec),
                updated_at_epoch = ?6
            WHERE id = ?7
            "#,
            params![
                final_pos,
                duration_ms,
                if watched { 1 } else { 0 },
                video_codec,
                audio_codec,
                now_epoch(),
                media_id,
            ],
        )?;
        if changed == 0 {
            return Err(ViviError::NotFound(format!("Media {media_id}")));
        }
        Ok(())
    }

    // ---- Playlists ----

    pub fn create_playlist(&self, name: String) -> Result<PlaylistSummary, ViviError> {
        let conn = self.lock_conn()?;
        playlist::create_playlist(&conn, &name)
    }

    pub fn rename_playlist(&self, playlist_id: String, new_name: String) -> Result<(), ViviError> {
        let conn = self.lock_conn()?;
        playlist::rename_playlist(&conn, &playlist_id, &new_name)
    }

    pub fn delete_playlist(&self, playlist_id: String) -> Result<(), ViviError> {
        let conn = self.lock_conn()?;
        playlist::delete_playlist(&conn, &playlist_id)
    }

    pub fn list_playlists(&self) -> Result<Vec<PlaylistSummary>, ViviError> {
        let conn = self.lock_conn()?;
        playlist::list_playlists(&conn)
    }

    pub fn get_playlist_detail(&self, playlist_id: String) -> Result<PlaylistDetail, ViviError> {
        let conn = self.lock_conn()?;
        playlist::get_playlist_detail(&conn, &playlist_id)
    }

    pub fn add_to_playlist(&self, playlist_id: String, media_id: String) -> Result<(), ViviError> {
        let conn = self.lock_conn()?;
        playlist::add_to_playlist(&conn, &playlist_id, &media_id)
    }

    pub fn remove_from_playlist(
        &self,
        playlist_id: String,
        media_id: String,
    ) -> Result<(), ViviError> {
        let mut conn = self.lock_conn()?;
        playlist::remove_from_playlist(&mut conn, &playlist_id, &media_id)
    }

    pub fn reorder_playlist_item(
        &self,
        playlist_id: String,
        from_index: u32,
        to_index: u32,
    ) -> Result<(), ViviError> {
        let mut conn = self.lock_conn()?;
        playlist::reorder_playlist_item(&mut conn, &playlist_id, from_index, to_index)
    }

    /// Creates a new playlist named `name` containing all indexed media items
    /// whose URI starts with `folder_prefix` (e.g., `/storage/102D-0904/Movies`).
    pub fn create_playlist_from_folder(
        &self,
        name: String,
        folder_prefix: String,
    ) -> Result<PlaylistSummary, ViviError> {
        let conn = self.lock_conn()?;
        let normalized = folder_prefix.trim_end_matches('/');
        let like_pattern = format!("{normalized}/%");

        let mut media_ids: Vec<String> = Vec::new();
        {
            let mut stmt = conn.prepare(
                "SELECT id FROM media_items WHERE uri LIKE ?1 ORDER BY folder_path ASC, filename ASC",
            )?;
            let rows = stmt.query_map(params![like_pattern], |row| row.get::<_, String>(0))?;
            for r in rows {
                media_ids.push(r?);
            }
        }

        let summary = playlist::create_playlist(&conn, &name)?;
        for mid in &media_ids {
            playlist::add_to_playlist(&conn, &summary.id, mid)?;
        }

        Ok(PlaylistSummary {
            item_count: media_ids.len() as u32,
            ..summary
        })
    }

    // ---- Pinned Folders ----

    pub fn pin_folder(&self, path: String, label: String) -> Result<PinnedFolder, ViviError> {
        let conn = self.lock_conn()?;
        let trimmed_path = path.trim().to_string();
        if trimmed_path.is_empty() {
            return Err(ViviError::InvalidInput("Folder path cannot be empty".to_string()));
        }
        let existing: Option<PinnedFolder> = conn
            .query_row(
                "SELECT id, path, label, created_at_epoch FROM pinned_folders WHERE path = ?1",
                params![trimmed_path],
                |row| {
                    Ok(PinnedFolder {
                        id: row.get(0)?,
                        path: row.get(1)?,
                        label: row.get(2)?,
                        created_at_epoch: row.get(3)?,
                    })
                },
            )
            .optional()?;

        if let Some(found) = existing {
            return Ok(found);
        }

        let id = Uuid::new_v4().to_string();
        let now = now_epoch();
        conn.execute(
            "INSERT INTO pinned_folders (id, path, label, created_at_epoch) VALUES (?1, ?2, ?3, ?4)",
            params![id, trimmed_path, label, now],
        )?;
        Ok(PinnedFolder {
            id,
            path: trimmed_path,
            label,
            created_at_epoch: now,
        })
    }

    pub fn unpin_folder(&self, path: String) -> Result<(), ViviError> {
        let conn = self.lock_conn()?;
        conn.execute("DELETE FROM pinned_folders WHERE path = ?1", params![path])?;
        Ok(())
    }

    pub fn list_pinned_folders(&self) -> Result<Vec<PinnedFolder>, ViviError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn.prepare(
            "SELECT id, path, label, created_at_epoch FROM pinned_folders ORDER BY created_at_epoch DESC",
        )?;
        let rows = stmt.query_map([], |row| {
            Ok(PinnedFolder {
                id: row.get(0)?,
                path: row.get(1)?,
                label: row.get(2)?,
                created_at_epoch: row.get(3)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }
    // ---- In-Video Bookmarks ----

    pub fn add_bookmark(
        &self,
        media_id: String,
        position_ms: i64,
        label: String,
    ) -> Result<VideoBookmark, ViviError> {
        let conn = self.lock_conn()?;
        let id = Uuid::new_v4().to_string();
        let now = now_epoch();
        let clean_pos = position_ms.max(0);
        conn.execute(
            "INSERT INTO video_bookmarks (id, media_id, position_ms, label, created_at_epoch) VALUES (?1, ?2, ?3, ?4, ?5)",
            params![id, media_id, clean_pos, label, now],
        )?;
        Ok(VideoBookmark {
            id,
            media_id,
            position_ms: clean_pos,
            label,
            created_at_epoch: now,
        })
    }

    pub fn list_bookmarks(&self, media_id: String) -> Result<Vec<VideoBookmark>, ViviError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn.prepare(
            "SELECT id, media_id, position_ms, label, created_at_epoch FROM video_bookmarks WHERE media_id = ?1 ORDER BY position_ms ASC",
        )?;
        let rows = stmt.query_map(params![media_id], |row| {
            Ok(VideoBookmark {
                id: row.get(0)?,
                media_id: row.get(1)?,
                position_ms: row.get(2)?,
                label: row.get(3)?,
                created_at_epoch: row.get(4)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn delete_bookmark(&self, bookmark_id: String) -> Result<(), ViviError> {
        let conn = self.lock_conn()?;
        conn.execute("DELETE FROM video_bookmarks WHERE id = ?1", params![bookmark_id])?;
        Ok(())
    }
}

impl ViviCore {
    fn lock_conn(&self) -> Result<std::sync::MutexGuard<'_, Connection>, ViviError> {
        self.conn
            .lock()
            .map_err(|e| ViviError::Lock(e.to_string()))
    }

    fn get_source_locked(
        &self,
        conn: &Connection,
        source_id: &str,
    ) -> Result<MediaSourceRecord, ViviError> {
        conn.query_row(
            r#"
            SELECT s.id, s.label, s.kind, s.root_uri, s.is_online, s.last_scanned_epoch,
                   COUNT(m.id) as item_count
            FROM media_sources s
            LEFT JOIN media_items m ON m.source_id = s.id
            WHERE s.id = ?1
            GROUP BY s.id
            "#,
            params![source_id],
            |row| {
                let kind_str: String = row.get(2)?;
                Ok(MediaSourceRecord {
                    id: row.get(0)?,
                    label: row.get(1)?,
                    kind: SourceKind::from_str(&kind_str),
                    root_uri: row.get(3)?,
                    is_online: row.get::<_, i64>(4)? != 0,
                    last_scanned_epoch: row.get(5)?,
                    item_count: row.get::<_, i64>(6)? as u32,
                })
            },
        )
        .map_err(ViviError::from)
    }
}

#[uniffi::export]
pub fn classify_media_filename(filename: String) -> Option<MediaType> {
    classify_extension(&filename)
}

#[uniffi::export]
pub fn format_media_title(filename: String) -> String {
    clean_title_from_filename(&filename)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_entry(path: &str, folder: &str, filename: &str, media_type: MediaType) -> ScannedFileEntry {
        ScannedFileEntry {
            uri: format!("content://usb/{path}"),
            relative_path: path.to_string(),
            folder_path: folder.to_string(),
            filename: filename.to_string(),
            title: clean_title_from_filename(filename),
            media_type,
            size_bytes: 1_500_000_000,
            duration_ms: 5_400_000,
            video_codec: Some("HEVC 10-bit".to_string()),
            audio_codec: Some("DTS-HD MA 5.1".to_string()),
        }
    }

    #[test]
    fn test_library_sync_and_offline_preservation() {
        let core = ViviCore::open_in_memory().unwrap();
        let src = core
            .register_source(
                "WD_Elements_4TB".to_string(),
                SourceKind::UsbDrive,
                "content://com.android.externalstorage.documents/tree/WD4TB".to_string(),
            )
            .unwrap();

        let report = core
            .sync_source_files(
                src.id.clone(),
                vec![
                    sample_entry("Movies/Dune.Part.Two.mkv", "/Movies", "Dune.Part.Two.mkv", MediaType::Video),
                    sample_entry("Music/Track01.flac", "/Music", "Track01.flac", MediaType::Audio),
                ],
            )
            .unwrap();
        assert_eq!(report.added, 2);
        assert_eq!(report.updated, 0);
        assert_eq!(report.marked_offline, 0);

        let all = core.list_media(None, None).unwrap();
        assert_eq!(all.len(), 2);

        // Create playlist and add Dune
        let pl = core.create_playlist("Friday Night".to_string()).unwrap();
        let dune = all.iter().find(|m| m.filename == "Dune.Part.Two.mkv").unwrap();
        core.add_to_playlist(pl.id.clone(), dune.id.clone()).unwrap();

        // Simulate unplugging the USB drive
        core.set_source_online(src.id.clone(), false).unwrap();
        let detail = core.get_playlist_detail(pl.id.clone()).unwrap();
        assert_eq!(detail.items.len(), 1);
        assert!(!detail.items[0].is_available);

        // Reconnect USB drive -> item becomes available again
        core.set_source_online(src.id.clone(), true).unwrap();
        let detail = core.get_playlist_detail(pl.id).unwrap();
        assert!(detail.items[0].is_available);
    }

    #[test]
    fn test_playlist_reorder_and_remove() {
        let core = ViviCore::open_in_memory().unwrap();
        let src = core
            .register_source("USB".to_string(), SourceKind::UsbDrive, "content://usb".to_string())
            .unwrap();
        core.sync_source_files(
            src.id,
            vec![
                sample_entry("a.mkv", "/", "a.mkv", MediaType::Video),
                sample_entry("b.mkv", "/", "b.mkv", MediaType::Video),
                sample_entry("c.mkv", "/", "c.mkv", MediaType::Video),
            ],
        )
        .unwrap();

        let items = core.list_media(None, None).unwrap();
        let pl = core.create_playlist("Queue".to_string()).unwrap();
        for item in &items {
            core.add_to_playlist(pl.id.clone(), item.id.clone()).unwrap();
        }

        // Move index 2 ("c") to index 0
        core.reorder_playlist_item(pl.id.clone(), 2, 0).unwrap();
        let detail = core.get_playlist_detail(pl.id.clone()).unwrap();
        assert_eq!(detail.items[0].filename, "c.mkv");
        assert_eq!(detail.items[1].filename, "a.mkv");
        assert_eq!(detail.items[2].filename, "b.mkv");

        // Remove middle item ("a")
        core.remove_from_playlist(pl.id.clone(), detail.items[1].id.clone())
            .unwrap();
        let detail = core.get_playlist_detail(pl.id).unwrap();
        assert_eq!(detail.items.len(), 2);
        assert_eq!(detail.items[0].filename, "c.mkv");
        assert_eq!(detail.items[1].filename, "b.mkv");
    }

    #[test]
    fn test_resume_and_watched_progress() {
        let core = ViviCore::open_in_memory().unwrap();
        let src = core
            .register_source("USB".to_string(), SourceKind::UsbDrive, "content://usb".to_string())
            .unwrap();
        core.sync_source_files(
            src.id,
            vec![sample_entry("movie.mkv", "/", "movie.mkv", MediaType::Video)],
        )
        .unwrap();

        let movie = &core.list_media(None, None).unwrap()[0];
        core.update_playback_progress(movie.id.clone(), 1_200_000, 5_000_000, None, None)
            .unwrap();
        let cw = core.list_continue_watching(10).unwrap();
        assert_eq!(cw.len(), 1);
        assert_eq!(cw[0].position_ms, 1_200_000);
        assert!(!cw[0].watched);

        // Past 92% marks watched and removes from continue watching
        core.update_playback_progress(movie.id.clone(), 4_700_000, 5_000_000, None, None)
            .unwrap();
        assert_eq!(core.list_continue_watching(10).unwrap().len(), 0);
    }
}
