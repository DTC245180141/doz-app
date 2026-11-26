use std::sync::Arc;

use obfstr::obfstr;

/// Context-isolated secret & endpoint provider.
///
/// Production builds inject a concrete implementation offline so real HMAC
/// secrets, production endpoints, and SPKI SSL pins never enter source control.
pub trait VaultProvider: Send + Sync {
    fn hmac_secret(&self) -> String;
    fn api_base_url(&self) -> String;
    fn ssl_pin_sha256(&self) -> String;
}

/// Safe local development / online demo vault.
/// Resolves build-time `SOULLINK_API_URL` or `VITE_API_BASE_URL` (e.g. Cloudflare Tunnel domain)
/// so compiled APKs connect straight to the online backend without manual IP entry.
#[derive(Debug, Default, Clone, Copy)]
pub struct DevMockVault;

impl VaultProvider for DevMockVault {
    fn hmac_secret(&self) -> String {
        if let Ok(runtime_secret) = std::env::var("SOULLINK_HMAC_SECRET") {
            let trimmed = runtime_secret.trim();
            if !trimmed.is_empty() {
                return trimmed.to_string();
            }
        }
        if let Some(compile_secret) = option_env!("SOULLINK_HMAC_SECRET") {
            let trimmed = compile_secret.trim();
            if !trimmed.is_empty() {
                return trimmed.to_string();
            }
        }
        // Synchronized 1:1 with backend-rust::config::DEFAULT_DEV_HMAC_SECRET
        obfstr!("dev-mock-hmac-secret-do-not-use-in-prod").to_string()
    }

    fn api_base_url(&self) -> String {
        if let Ok(runtime_url) = std::env::var("SOULLINK_API_URL") {
            let trimmed = runtime_url.trim().trim_end_matches('/');
            if !trimmed.is_empty() {
                return trimmed.to_string();
            }
        }

        if let Some(compile_url) = option_env!("SOULLINK_API_URL")
            .or(option_env!("VITE_API_BASE_URL"))
            .map(|s| s.trim().trim_end_matches('/'))
            .filter(|s| !s.is_empty())
        {
            return compile_url.to_string();
        }

        obfstr!("http://127.0.0.1:8080").to_string()
    }

    fn ssl_pin_sha256(&self) -> String {
        obfstr!("sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=").to_string()
    }
}

pub type SharedVault = Arc<dyn VaultProvider>;

pub fn build_vault() -> SharedVault {
    Arc::new(DevMockVault)
}
