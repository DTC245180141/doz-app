fn main() {
    // Ensure Cargo recompiles `sqlx::migrate!("./migrations")` whenever migration files change.
    println!("cargo:rerun-if-changed=migrations");
}
