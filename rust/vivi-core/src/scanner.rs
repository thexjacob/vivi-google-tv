use std::collections::HashSet;
use std::path::Path;
use std::time::{SystemTime, UNIX_EPOCH};

use rusqlite::{params, Connection, OptionalExtension};
use uuid::Uuid;

use crate::error::ViviError;
use crate::models::{MediaType, ScannedFileEntry, SyncReport};

/// Pluggable trait for media sources (External USB drive via SAF, local filesystem,
/// and future SMB/NFS/WebDAV NAS backends).
pub trait MediaSourceBackend: Send + Sync {
    fn source_id(&self) -> &str;
    fn scan(&self) -> Result<Vec<ScannedFileEntry>, ViviError>;
}

pub const VIDEO_EXTENSIONS: &[&str] = &[
    "mkv", "mp4", "m4v", "avi", "mov", "webm", "flv", "wmv", "ts", "m2ts", "mpg", "mpeg", "ogv",
    "3gp",
];

pub const AUDIO_EXTENSIONS: &[&str] = &[
    "flac", "mp3", "m4a", "aac", "ogg", "opus", "wav", "alac", "aiff", "wma", "wv", "dsf",
];

pub fn classify_extension(filename: &str) -> Option<MediaType> {
    let ext = Path::new(filename)
        .extension()
        .and_then(|e| e.to_str())
        .map(|s| s.to_ascii_lowercase())?;

    if VIDEO_EXTENSIONS.contains(&ext.as_str()) {
        Some(MediaType::Video)
    } else if AUDIO_EXTENSIONS.contains(&ext.as_str()) {
        Some(MediaType::Audio)
    } else {
        None
    }
}

/// Cleans a media filename into a readable display title.
pub fn clean_title_from_filename(filename: &str) -> String {
    let stem = Path::new(filename)
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or(filename);

    let replaced = stem.replace(['.', '_'], " ");
    let collapsed = replaced
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ");

    if collapsed.is_empty() {
        filename.to_string()
    } else {
        collapsed
    }
}

pub fn now_epoch() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

/// Synchronizes a scanned list of entries for `source_id` into SQLite.
/// Any previously indexed item from `source_id` that is missing from `entries`
/// is marked `is_available = 0` rather than deleted, preserving user playlists
/// and resume positions across drive unplugs/replugs.
pub fn sync_scanned_entries(
    conn: &mut Connection,
    source_id: &str,
    entries: &[ScannedFileEntry],
) -> Result<SyncReport, ViviError> {
    let now = now_epoch();
    let tx = conn.transaction()?;

    let mut seen_paths: HashSet<&str> = HashSet::with_capacity(entries.len());
    let mut added: u32 = 0;
    let mut updated: u32 = 0;

    for entry in entries {
        seen_paths.insert(entry.relative_path.as_str());

        let existing_id: Option<String> = tx
            .query_row(
                "SELECT id FROM media_items WHERE source_id = ?1 AND relative_path = ?2",
                params![source_id, entry.relative_path],
                |row| row.get(0),
            )
            .optional()?;

        if let Some(id) = existing_id {
            tx.execute(
                r#"
                UPDATE media_items
                SET uri = ?1,
                    folder_path = ?2,
                    filename = ?3,
                    title = ?4,
                    media_type = ?5,
                    size_bytes = ?6,
                    duration_ms = CASE WHEN ?7 > 0 THEN ?7 ELSE duration_ms END,
                    video_codec = COALESCE(?8, video_codec),
                    audio_codec = COALESCE(?9, audio_codec),
                    is_available = 1,
                    updated_at_epoch = ?10
                WHERE id = ?11
                "#,
                params![
                    entry.uri,
                    entry.folder_path,
                    entry.filename,
                    entry.title,
                    entry.media_type.as_str(),
                    entry.size_bytes,
                    entry.duration_ms,
                    entry.video_codec,
                    entry.audio_codec,
                    now,
                    id,
                ],
            )?;
            updated += 1;
        } else {
            let new_id = Uuid::new_v4().to_string();
            tx.execute(
                r#"
                INSERT INTO media_items (
                    id, source_id, uri, relative_path, folder_path, filename, title,
                    media_type, size_bytes, duration_ms, position_ms, watched,
                    is_available, video_codec, audio_codec, updated_at_epoch
                ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, 0, 0, 1, ?11, ?12, ?13)
                "#,
                params![
                    new_id,
                    source_id,
                    entry.uri,
                    entry.relative_path,
                    entry.folder_path,
                    entry.filename,
                    entry.title,
                    entry.media_type.as_str(),
                    entry.size_bytes,
                    entry.duration_ms,
                    entry.video_codec,
                    entry.audio_codec,
                    now,
                ],
            )?;
            added += 1;
        }
    }

    // Mark items from this source that were not seen in this scan as offline (not deleted)
    let mut existing_paths: Vec<(String, String)> = Vec::new();
    {
        let mut stmt = tx.prepare(
            "SELECT id, relative_path FROM media_items WHERE source_id = ?1 AND is_available = 1",
        )?;
        let rows = stmt.query_map(params![source_id], |row| {
            Ok((row.get::<_, String>(0)?, row.get::<_, String>(1)?))
        })?;
        for row in rows {
            existing_paths.push(row?);
        }
    }

    let mut marked_offline: u32 = 0;
    for (id, rel_path) in existing_paths {
        if !seen_paths.contains(rel_path.as_str()) {
            tx.execute(
                "UPDATE media_items SET is_available = 0, updated_at_epoch = ?1 WHERE id = ?2",
                params![now, id],
            )?;
            marked_offline += 1;
        }
    }

    tx.execute(
        "UPDATE media_sources SET is_online = 1, last_scanned_epoch = ?1 WHERE id = ?2",
        params![now, source_id],
    )?;

    tx.commit()?;

    Ok(SyncReport {
        added,
        updated,
        marked_offline,
    })
}

/// Recursively walks a mounted filesystem directory (e.g. `/storage/102D-0904`)
/// directly in Rust and returns all discovered media files.
pub fn walk_local_directory(root_path: &Path) -> Result<Vec<ScannedFileEntry>, ViviError> {
    if !root_path.exists() {
        return Err(ViviError::NotFound(format!(
            "Directory does not exist: {}",
            root_path.display()
        )));
    }
    let mut entries = Vec::new();
    walk_dir_recursive(root_path, root_path, &mut entries);
    Ok(entries)
}

fn walk_dir_recursive(root: &Path, current: &Path, out: &mut Vec<ScannedFileEntry>) {
    let read_dir = match std::fs::read_dir(current) {
        Ok(rd) => rd,
        Err(_) => return,
    };

    for entry in read_dir.flatten() {
        let path = entry.path();
        let name = match entry.file_name().into_string() {
            Ok(n) => n,
            Err(_) => continue,
        };
        if name.starts_with('.') || name == "Android" || name == "LOST.DIR" || name == "$RECYCLE.BIN" || name == "System Volume Information" {
            continue;
        }

        let meta = match entry.metadata() {
            Ok(m) => m,
            Err(_) => continue,
        };

        if meta.is_dir() {
            walk_dir_recursive(root, &path, out);
        } else if meta.is_file() {
            let media_type = match classify_extension(&name) {
                Some(mt) => mt,
                None => continue,
            };

            let rel = path
                .strip_prefix(root)
                .ok()
                .map(|p| p.to_string_lossy().replace('\\', "/"))
                .unwrap_or_else(|| name.clone());

            let folder = Path::new(&rel)
                .parent()
                .map(|p| {
                    let s = p.to_string_lossy().replace('\\', "/");
                    if s.is_empty() { "/".to_string() } else { format!("/{s}") }
                })
                .unwrap_or_else(|| "/".to_string());

            out.push(ScannedFileEntry {
                uri: path.to_string_lossy().to_string(),
                relative_path: rel,
                folder_path: folder,
                filename: name.clone(),
                title: clean_title_from_filename(&name),
                media_type,
                size_bytes: meta.len() as i64,
                duration_ms: 0,
                video_codec: None,
                audio_codec: None,
            });
        }
    }
}
