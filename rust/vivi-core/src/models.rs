use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum SourceKind {
    UsbDrive,
    LocalFolder,
    SmbNas,
    WebDav,
}

impl SourceKind {
    pub fn as_str(&self) -> &'static str {
        match self {
            SourceKind::UsbDrive => "usb_drive",
            SourceKind::LocalFolder => "local_folder",
            SourceKind::SmbNas => "smb_nas",
            SourceKind::WebDav => "webdav",
        }
    }

    pub fn from_str(s: &str) -> Self {
        match s {
            "usb_drive" => SourceKind::UsbDrive,
            "local_folder" => SourceKind::LocalFolder,
            "smb_nas" => SourceKind::SmbNas,
            "webdav" => SourceKind::WebDav,
            _ => SourceKind::UsbDrive,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum MediaType {
    Video,
    Audio,
}

impl MediaType {
    pub fn as_str(&self) -> &'static str {
        match self {
            MediaType::Video => "video",
            MediaType::Audio => "audio",
        }
    }

    pub fn from_str(s: &str) -> Self {
        match s {
            "audio" => MediaType::Audio,
            _ => MediaType::Video,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct MediaSourceRecord {
    pub id: String,
    pub label: String,
    pub kind: SourceKind,
    pub root_uri: String,
    pub is_online: bool,
    pub item_count: u32,
    pub last_scanned_epoch: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ScannedFileEntry {
    pub uri: String,
    pub relative_path: String,
    pub folder_path: String,
    pub filename: String,
    pub title: String,
    pub media_type: MediaType,
    pub size_bytes: i64,
    pub duration_ms: i64,
    pub video_codec: Option<String>,
    pub audio_codec: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct MediaItem {
    pub id: String,
    pub source_id: String,
    pub uri: String,
    pub relative_path: String,
    pub folder_path: String,
    pub filename: String,
    pub title: String,
    pub media_type: MediaType,
    pub size_bytes: i64,
    pub duration_ms: i64,
    pub position_ms: i64,
    pub watched: bool,
    pub is_available: bool,
    pub video_codec: Option<String>,
    pub audio_codec: Option<String>,
    pub updated_at_epoch: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct PlaylistSummary {
    pub id: String,
    pub name: String,
    pub item_count: u32,
    pub created_at_epoch: i64,
    pub updated_at_epoch: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct PlaylistDetail {
    pub id: String,
    pub name: String,
    pub items: Vec<MediaItem>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct SyncReport {
    pub added: u32,
    pub updated: u32,
    pub marked_offline: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct PinnedFolder {
    pub id: String,
    pub path: String,
    pub label: String,
    pub created_at_epoch: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct VideoBookmark {
    pub id: String,
    pub media_id: String,
    pub position_ms: i64,
    pub label: String,
    pub created_at_epoch: i64,
}
