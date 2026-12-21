use std::env;
use std::fs;
use std::path::PathBuf;

fn main() {
    println!("cargo:rerun-if-env-changed=SOULLINK_HMAC_SECRET");

    let manifest_dir = PathBuf::from(env::var("CARGO_MANIFEST_DIR").unwrap_or_default());
    let env_path = manifest_dir.join("..").join("..").join(".env");
    println!("cargo:rerun-if-changed={}", env_path.display());

    if let Ok(val) = env::var("SOULLINK_HMAC_SECRET") {
        let trimmed = val.trim();
        if !trimmed.is_empty() {
            println!("cargo:rustc-env=SOULLINK_HMAC_SECRET={trimmed}");
            return;
        }
    }

    if let Ok(contents) = fs::read_to_string(&env_path) {
        for line in contents.lines() {
            let line = line.trim();
            if line.is_empty() || line.starts_with('#') {
                continue;
            }
            if let Some(rest) = line.strip_prefix("SOULLINK_HMAC_SECRET=") {
                let val = rest.trim().trim_matches('"').trim_matches('\'');
                if !val.is_empty() {
                    println!("cargo:rustc-env=SOULLINK_HMAC_SECRET={val}");
                    return;
                }
            }
        }
    }

    if env::var("PROFILE").as_deref() == Ok("release") {
        println!(
            "cargo:warning=SOULLINK_HMAC_SECRET is not set for release build; VaultProvider will refuse mock fallback."
        );
    }
}
