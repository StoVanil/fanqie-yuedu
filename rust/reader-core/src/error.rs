use thiserror::Error;

#[derive(Debug, Error, uniffi::Error)]
pub enum ReaderError {
    #[error("数据库错误: {message}")]
    Database { message: String },

    #[error("IO 错误: {message}")]
    Io { message: String },

    #[error("解析错误: {message}")]
    Parse { message: String },

    #[error("未找到资源: {message}")]
    NotFound { message: String },

    #[error("参数无效: {message}")]
    InvalidInput { message: String },

    #[error("正则错误: {message}")]
    Regex { message: String },

    #[error("内部错误: {message}")]
    Internal { message: String },
}

impl From<rusqlite::Error> for ReaderError {
    fn from(e: rusqlite::Error) -> Self {
        Self::Database {
            message: e.to_string(),
        }
    }
}

impl From<std::io::Error> for ReaderError {
    fn from(e: std::io::Error) -> Self {
        Self::Io {
            message: e.to_string(),
        }
    }
}

impl From<serde_json::Error> for ReaderError {
    fn from(e: serde_json::Error) -> Self {
        Self::Parse {
            message: e.to_string(),
        }
    }
}

impl From<regex::Error> for ReaderError {
    fn from(e: regex::Error) -> Self {
        Self::Regex {
            message: e.to_string(),
        }
    }
}

impl From<zip::result::ZipError> for ReaderError {
    fn from(e: zip::result::ZipError) -> Self {
        Self::Parse {
            message: format!("ZIP 解析失败: {e}"),
        }
    }
}

pub type ReaderResult<T> = Result<T, ReaderError>;
