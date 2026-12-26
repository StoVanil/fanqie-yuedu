use crate::error::ReaderResult;
use crate::model::{ChapterBlock, OriginType, ProviderConfigInfo};

/// Round-2 online provider contract.
/// Planned implementations:
/// - `fanqie_api`: fanqie-mcp-server compatible HTTP gateway (novel + audiobook + tone_id)
/// - `legado`: Legado 3.x JSON book sources (CSS/JSONPath/Regex/XPath/lightweight Rust JS sandbox)
/// - `wasm_plugin`: novel-sound v1.0 compatible ZIP WASM plugins (wasmi interpreter + isolated KV)
pub trait BookProvider: Send + Sync {
    fn provider_id(&self) -> &str;
    fn origin_type(&self) -> OriginType;
    fn display_name(&self) -> &str;
    fn fetch_chapter_blocks(&self, remote_book_id: &str, chapter_id: &str) -> ReaderResult<Vec<ChapterBlock>>;
}

pub fn default_provider_configs() -> Vec<ProviderConfigInfo> {
    vec![
        ProviderConfigInfo {
            provider_id: "fanqie_http".into(),
            display_name: "番茄兼容 HTTP 网关".into(),
            endpoint_url: "http://103.236.91.147:9999".into(),
            enabled: true,
            status_label: "第二轮接入".into(),
        },
        ProviderConfigInfo {
            provider_id: "legado_json".into(),
            display_name: "Legado JSON 书源引擎".into(),
            endpoint_url: "".into(),
            enabled: false,
            status_label: "第二轮接入（含轻量 JS 沙箱）".into(),
        },
        ProviderConfigInfo {
            provider_id: "wasm_plugin".into(),
            display_name: "ZIP WASM 插件宿主 (wasmi)".into(),
            endpoint_url: "".into(),
            enabled: false,
            status_label: "第二轮接入（兼容 novel-sound v1.0）".into(),
        },
    ]
}
