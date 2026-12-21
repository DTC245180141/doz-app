use std::sync::Arc;

use obfstr::obfstr;

/// Context-isolated secret & endpoint provider per AGENTS.md.
/// Production builds inject a concrete implementation offline so real HMAC
/// secrets, production endpoints, and SPKI SSL pins never enter source control.
pub trait VaultProvider: Send + Sync {
    fn hmac_secret(&self) -> String;
    fn api_base_url(&self) -> String;
    fn ssl_pin_sha256(&self) -> String;
    fn ssl_pins_sha256(&self) -> Vec<String> {
        vec![self.ssl_pin_sha256()]
    }
}

#[derive(Debug, Default, Clone, Copy)]
pub struct DevMockVault;

impl VaultProvider for DevMockVault {
    fn hmac_secret(&self) -> String {
        #[cfg(debug_assertions)]
        {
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
        #[cfg(not(debug_assertions))]
        {
            let compile_secret = env!(
                "SOULLINK_HMAC_SECRET",
                "Meyin: SOULLINK_HMAC_SECRET must be set at compile time for release builds"
            )
            .trim();
            if compile_secret.is_empty() {
                tracing::error!(
                    "Meyin: SOULLINK_HMAC_SECRET is empty in release build; signing will fail closed"
                );
            }
            compile_secret.to_string()
        }
    }

    fn api_base_url(&self) -> String {
        #[cfg(debug_assertions)]
        if let Ok(runtime_url) = std::env::var("SOULLINK_API_URL") {
            let trimmed = runtime_url.trim().trim_end_matches('/');
            if !trimmed.is_empty() {
                return trimmed.to_string();
            }
        }
        if let Some(compile_url) = option_env!("SOULLINK_API_URL")
            .map(|s| s.trim().trim_end_matches('/'))
            .filter(|s| !s.is_empty())
        {
            return compile_url.to_string();
        }
        obfstr!("https://api.duanlqd.tech").to_string()
    }

    fn ssl_pin_sha256(&self) -> String {
        obfstr!("sha256/WfbtOtNis8IOJS1OWOODAnqYC2+/mjl10psbAPqoNB8=").to_string()
    }

    fn ssl_pins_sha256(&self) -> Vec<String> {
        vec![
            // Primary pin: Leaf certificate CN=duanlqd.tech
            obfstr!("sha256/WfbtOtNis8IOJS1OWOODAnqYC2+/mjl10psbAPqoNB8=").to_string(),
            // Backup pin 1: Intermediate Let's Encrypt YE1
            obfstr!("sha256/brzvtCELCIZUo4sD/qPX0ccRtPsd3DY6RfmxpOU9oB4=").to_string(),
            // Backup pin 2: ISRG Root YE
            obfstr!("sha256/sCkq5UWXjg+7mKu9lMhhYF5bGLsy7VI/UNW3tccdR7w=").to_string(),
            // Backup pin 3: ISRG Root X2
            obfstr!("sha256/diGVwiVYbubAI3RW4hB9xU8e/CH2GnkuvVFZE8zmgzI=").to_string(),
        ]
    }
}

pub type SharedVault = Arc<dyn VaultProvider>;

pub fn build_vault() -> SharedVault {
    Arc::new(DevMockVault)
}
