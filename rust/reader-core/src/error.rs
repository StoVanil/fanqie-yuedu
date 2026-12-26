use thiserror::Error;

#[derive(Debug, Error, uniffi::Error)]
pub enum ReaderError {
    #[error("数据库错误: {detail}")]
    Database { detail: String },

    #[error("IO 错误: {detail}")]
    Io { detail: String },

    #[error("解析错误: {detail}")]
    Parse { detail: String },

    #[error("未找到资源: {detail}")]
    NotFound { detail: String },

    #[error("参数无效: {detail}")]
    InvalidInput { detail: String },

    #[error("正则错误: {detail}")]
    Regex { detail: String },

    #[error("内部错误: {detail}")]
    Internal { detail: String },
}

impl From<rusqlite::Error> for ReaderError {
    fn from(e: rusqlite::Error) -> Self {
        Self::Database {
            detail: e.to_string(),
        }
    }
}

impl From<std::io::Error> for ReaderError {
    fn from(e: std::io::Error) -> Self {
        Self::Io {
            detail: e.to_string(),
        }
    }
}

impl From<serde_json::Error> for ReaderError {
    fn from(e: serde_json::Error) -> Self {
        Self::Parse {
            detail: e.to_string(),
        }
    }
}

impl From<regex::Error> for ReaderError {
    fn from(e: regex::Error) -> Self {
        Self::Regex {
            detail: e.to_string(),
        }
    }
}

impl From<zip::result::ZipError> for ReaderError {
    fn from(e: zip::result::ZipError) -> Self {
        Self::Parse {
            detail: format!("ZIP 解析失败: {e}"),
        }
    }
}

pub type ReaderResult<T> = Result<T, ReaderError>;
