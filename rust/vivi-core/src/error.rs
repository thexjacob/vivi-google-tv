use thiserror::Error;

#[derive(Debug, Error, uniffi::Error)]
#[uniffi(flat_error)]
pub enum ViviError {
    #[error("Database error: {0}")]
    Database(String),
    #[error("Not found: {0}")]
    NotFound(String),
    #[error("Invalid input: {0}")]
    InvalidInput(String),
    #[error("Internal lock error: {0}")]
    Lock(String),
}

impl From<rusqlite::Error> for ViviError {
    fn from(err: rusqlite::Error) -> Self {
        ViviError::Database(err.to_string())
    }
}
