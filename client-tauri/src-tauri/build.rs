fn main() {
    println!("cargo:rerun-if-env-changed=SOULLINK_API_URL");
    println!("cargo:rerun-if-env-changed=VITE_API_BASE_URL");
    tauri_build::build()
}
