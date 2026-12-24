use rusqlite::{params, Connection, OptionalExtension};
use uuid::Uuid;

use crate::error::ViviError;
use crate::models::{MediaItem, MediaType, PlaylistDetail, PlaylistSummary};
use crate::scanner::now_epoch;

pub fn create_playlist(conn: &Connection, name: &str) -> Result<PlaylistSummary, ViviError> {
    let trimmed = name.trim();
    if trimmed.is_empty() {
        return Err(ViviError::InvalidInput(
            "Playlist name cannot be empty".to_string(),
        ));
    }
    let id = Uuid::new_v4().to_string();
    let now = now_epoch();
    conn.execute(
        "INSERT INTO playlists (id, name, created_at_epoch, updated_at_epoch) VALUES (?1, ?2, ?3, ?4)",
        params![id, trimmed, now, now],
    )?;
    Ok(PlaylistSummary {
        id,
        name: trimmed.to_string(),
        item_count: 0,
        created_at_epoch: now,
        updated_at_epoch: now,
    })
}

pub fn rename_playlist(conn: &Connection, playlist_id: &str, new_name: &str) -> Result<(), ViviError> {
    let trimmed = new_name.trim();
    if trimmed.is_empty() {
        return Err(ViviError::InvalidInput(
            "Playlist name cannot be empty".to_string(),
        ));
    }
    let now = now_epoch();
    let changed = conn.execute(
        "UPDATE playlists SET name = ?1, updated_at_epoch = ?2 WHERE id = ?3",
        params![trimmed, now, playlist_id],
    )?;
    if changed == 0 {
        return Err(ViviError::NotFound(format!("Playlist {playlist_id}")));
    }
    Ok(())
}

pub fn delete_playlist(conn: &Connection, playlist_id: &str) -> Result<(), ViviError> {
    let changed = conn.execute("DELETE FROM playlists WHERE id = ?1", params![playlist_id])?;
    if changed == 0 {
        return Err(ViviError::NotFound(format!("Playlist {playlist_id}")));
    }
    Ok(())
}

pub fn list_playlists(conn: &Connection) -> Result<Vec<PlaylistSummary>, ViviError> {
    let mut stmt = conn.prepare(
        r#"
        SELECT p.id, p.name, p.created_at_epoch, p.updated_at_epoch,
               COUNT(pi.media_id) as item_count
        FROM playlists p
        LEFT JOIN playlist_items pi ON pi.playlist_id = p.id
        GROUP BY p.id
        ORDER BY p.updated_at_epoch DESC, p.name ASC
        "#,
    )?;
    let rows = stmt.query_map([], |row| {
        Ok(PlaylistSummary {
            id: row.get(0)?,
            name: row.get(1)?,
            created_at_epoch: row.get(2)?,
            updated_at_epoch: row.get(3)?,
            item_count: row.get::<_, i64>(4)? as u32,
        })
    })?;

    let mut out = Vec::new();
    for r in rows {
        out.push(r?);
    }
    Ok(out)
}

pub fn get_playlist_detail(conn: &Connection, playlist_id: &str) -> Result<PlaylistDetail, ViviError> {
    let name: Option<String> = conn
        .query_row(
            "SELECT name FROM playlists WHERE id = ?1",
            params![playlist_id],
            |row| row.get(0),
        )
        .optional()?;

    let name = name.ok_or_else(|| ViviError::NotFound(format!("Playlist {playlist_id}")))?;

    let mut stmt = conn.prepare(
        r#"
        SELECT m.id, m.source_id, m.uri, m.relative_path, m.folder_path, m.filename, m.title,
               m.media_type, m.size_bytes, m.duration_ms, m.position_ms, m.watched,
               m.is_available, m.video_codec, m.audio_codec, m.updated_at_epoch
        FROM playlist_items pi
        JOIN media_items m ON m.id = pi.media_id
        WHERE pi.playlist_id = ?1
        ORDER BY pi.position ASC
        "#,
    )?;

    let rows = stmt.query_map(params![playlist_id], row_to_media_item)?;
    let mut items = Vec::new();
    for r in rows {
        items.push(r?);
    }

    Ok(PlaylistDetail {
        id: playlist_id.to_string(),
        name,
        items,
    })
}

pub fn add_to_playlist(
    conn: &Connection,
    playlist_id: &str,
    media_id: &str,
) -> Result<(), ViviError> {
    let max_pos: i64 = conn
        .query_row(
            "SELECT COALESCE(MAX(position), -1) FROM playlist_items WHERE playlist_id = ?1",
            params![playlist_id],
            |row| row.get(0),
        )?;

    conn.execute(
        "INSERT OR IGNORE INTO playlist_items (playlist_id, media_id, position) VALUES (?1, ?2, ?3)",
        params![playlist_id, media_id, max_pos + 1],
    )?;

    conn.execute(
        "UPDATE playlists SET updated_at_epoch = ?1 WHERE id = ?2",
        params![now_epoch(), playlist_id],
    )?;
    Ok(())
}

pub fn remove_from_playlist(
    conn: &mut Connection,
    playlist_id: &str,
    media_id: &str,
) -> Result<(), ViviError> {
    let tx = conn.transaction()?;
    tx.execute(
        "DELETE FROM playlist_items WHERE playlist_id = ?1 AND media_id = ?2",
        params![playlist_id, media_id],
    )?;
    compact_positions(&tx, playlist_id)?;
    tx.execute(
        "UPDATE playlists SET updated_at_epoch = ?1 WHERE id = ?2",
        params![now_epoch(), playlist_id],
    )?;
    tx.commit()?;
    Ok(())
}

pub fn reorder_playlist_item(
    conn: &mut Connection,
    playlist_id: &str,
    from_index: u32,
    to_index: u32,
) -> Result<(), ViviError> {
    let tx = conn.transaction()?;
    let mut ids: Vec<String> = Vec::new();
    {
        let mut stmt = tx.prepare(
            "SELECT media_id FROM playlist_items WHERE playlist_id = ?1 ORDER BY position ASC",
        )?;
        let rows = stmt.query_map(params![playlist_id], |row| row.get::<_, String>(0))?;
        for r in rows {
            ids.push(r?);
        }
    }

    let from = from_index as usize;
    let to = to_index as usize;
    if from >= ids.len() || to >= ids.len() {
        return Err(ViviError::InvalidInput(format!(
            "Index out of bounds: from={from}, to={to}, len={}",
            ids.len()
        )));
    }

    let item = ids.remove(from);
    ids.insert(to, item);

    for (idx, media_id) in ids.iter().enumerate() {
        tx.execute(
            "UPDATE playlist_items SET position = ?1 WHERE playlist_id = ?2 AND media_id = ?3",
            params![idx as i64, playlist_id, media_id],
        )?;
    }

    tx.execute(
        "UPDATE playlists SET updated_at_epoch = ?1 WHERE id = ?2",
        params![now_epoch(), playlist_id],
    )?;
    tx.commit()?;
    Ok(())
}

fn compact_positions(tx: &Connection, playlist_id: &str) -> Result<(), ViviError> {
    let mut ids: Vec<String> = Vec::new();
    {
        let mut stmt = tx.prepare(
            "SELECT media_id FROM playlist_items WHERE playlist_id = ?1 ORDER BY position ASC",
        )?;
        let rows = stmt.query_map(params![playlist_id], |row| row.get::<_, String>(0))?;
        for r in rows {
            ids.push(r?);
        }
    }
    for (idx, media_id) in ids.iter().enumerate() {
        tx.execute(
            "UPDATE playlist_items SET position = ?1 WHERE playlist_id = ?2 AND media_id = ?3",
            params![idx as i64, playlist_id, media_id],
        )?;
    }
    Ok(())
}

pub fn row_to_media_item(row: &rusqlite::Row<'_>) -> rusqlite::Result<MediaItem> {
    let media_type_str: String = row.get(7)?;
    Ok(MediaItem {
        id: row.get(0)?,
        source_id: row.get(1)?,
        uri: row.get(2)?,
        relative_path: row.get(3)?,
        folder_path: row.get(4)?,
        filename: row.get(5)?,
        title: row.get(6)?,
        media_type: MediaType::from_str(&media_type_str),
        size_bytes: row.get(8)?,
        duration_ms: row.get(9)?,
        position_ms: row.get(10)?,
        watched: row.get::<_, i64>(11)? != 0,
        is_available: row.get::<_, i64>(12)? != 0,
        video_codec: row.get(13)?,
        audio_codec: row.get(14)?,
        updated_at_epoch: row.get(15)?,
    })
}
