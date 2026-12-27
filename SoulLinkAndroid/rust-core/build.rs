use std::{env, fs, path::PathBuf};

fn format_byte_slice(bytes: &[u8]) -> String {
    let mut out = String::from("&[");
    for (idx, b) in bytes.iter().enumerate() {
        if idx > 0 {
            out.push_str(", ");
        }
        out.push_str(&format!("0x{b:02X}"));
    }
    out.push(']');
    out
}

fn generate_mask(secret: &[u8]) -> Vec<u8> {
    // Derive a deterministic, non-trivial per-byte XOR mask from the secret length and content
    // using a splitmix64 PRNG so no plaintext bytes of SOULLINK_HMAC_SECRET appear in `.rodata`.
    let mut state: u64 =
        0x9E37_79B9_7F4A_7C15 ^ (secret.len() as u64).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    for (i, &b) in secret.iter().enumerate() {
        state ^= u64::from(b).wrapping_shl(((i % 8) * 8) as u32);
        state = state.wrapping_mul(0x94D0_49BB_1331_11EB).rotate_left(27);
    }
    let mut mask = Vec::with_capacity(secret.len());
    for i in 0..secret.len() {
        state = state.wrapping_add(0x9E37_79B9_7F4A_7C15 ^ (i as u64));
        let mut z = state;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        z ^= z >> 31;
        let byte = (z & 0xFF) as u8;
        mask.push(if byte == 0 { 0xA5 } else { byte });
    }
    mask
}

fn resolve_compile_hmac_secret(env_path: &PathBuf) -> Option<String> {
    if let Ok(val) = env::var("SOULLINK_HMAC_SECRET") {
        let trimmed = val.trim();
        if !trimmed.is_empty() {
            return Some(trimmed.to_string());
        }
    }
    if let Ok(contents) = fs::read_to_string(env_path) {
        for line in contents.lines() {
            let line = line.trim();
            if line.is_empty() || line.starts_with('#') {
                continue;
            }
            if let Some(rest) = line.strip_prefix("SOULLINK_HMAC_SECRET=") {
                let val = rest.trim().trim_matches('"').trim_matches('\'');
                if !val.is_empty() {
                    return Some(val.to_string());
                }
            }
        }
    }
    None
}

fn main() {
    println!("cargo:rerun-if-env-changed=SOULLINK_HMAC_SECRET");

    let manifest_dir = PathBuf::from(env::var("CARGO_MANIFEST_DIR").unwrap_or_default());
    let env_path = manifest_dir.join("..").join("..").join(".env");
    println!("cargo:rerun-if-changed={}", env_path.display());

    let out_dir = PathBuf::from(env::var("OUT_DIR").expect("OUT_DIR must be set by Cargo"));
    let dest_path = out_dir.join("vault_hmac.rs");

    let generated = match resolve_compile_hmac_secret(&env_path) {
        Some(secret) => {
            let secret_bytes = secret.as_bytes();
            let mask = generate_mask(secret_bytes);
            let obf: Vec<u8> = secret_bytes
                .iter()
                .zip(mask.iter())
                .map(|(s, m)| s ^ m)
                .collect();
            format!(
                "pub const HAS_COMPILE_HMAC_SECRET: bool = true;\n\
                 pub const HMAC_OBF: &[u8] = {};\n\
                 pub const HMAC_MASK: &[u8] = {};\n",
                format_byte_slice(&obf),
                format_byte_slice(&mask),
            )
        }
        None => {
            if env::var("PROFILE").as_deref() == Ok("release") {
                println!(
                    "cargo:warning=Meyin: SOULLINK_HMAC_SECRET is not set for release build; VaultProvider will refuse mock fallback."
                );
            }
            String::from(
                "pub const HAS_COMPILE_HMAC_SECRET: bool = false;\n\
                 pub const HMAC_OBF: &[u8] = &[];\n\
                 pub const HMAC_MASK: &[u8] = &[];\n\
                 #[cfg(not(debug_assertions))]\n\
                 compile_error!(\"Meyin: SOULLINK_HMAC_SECRET must be set at compile time for release builds\");\n",
            )
        }
    };

    fs::write(&dest_path, generated).expect("failed to write OUT_DIR/vault_hmac.rs");
}
