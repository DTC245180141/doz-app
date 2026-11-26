use std::sync::OnceLock;

use crate::error::AppError;

static GLOBAL_RUNTIME: OnceLock<Result<tokio::runtime::Runtime, String>> = OnceLock::new();

/// Returns a reference to the process-wide Tokio multi-thread runtime for `soullink_core`.
///
/// Sizing is tuned for mobile baseline devices (Snapdragon 855 / 6GB RAM / <= 150MB budget):
/// - 2..=4 async worker threads for HTTP/WebSocket/E2EE tasks
/// - max 8 blocking threads for SQLite WAL & image decoding/downsampling
pub fn core_runtime() -> Result<&'static tokio::runtime::Runtime, AppError> {
    let result = GLOBAL_RUNTIME.get_or_init(|| {
        let workers = std::thread::available_parallelism()
            .map(|n| n.get().clamp(2, 4))
            .unwrap_or(2);

        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(workers)
            .max_blocking_threads(8)
            .thread_name("soullink-core")
            .enable_all()
            .build()
            .map_err(|err| err.to_string())
    });

    match result {
        Ok(rt) => Ok(rt),
        Err(reason) => {
            tracing::error!("Failed to initialize global SoulLink Tokio runtime: {reason}");
            Err(AppError::Storage {
                reason: format!("Không thể khởi tạo Tokio runtime toàn cục: {reason}"),
            })
        }
    }
}

/// Returns a `Handle` to the global Tokio runtime (falling back to current handle if inside a test runtime).
pub fn runtime_handle() -> Result<tokio::runtime::Handle, AppError> {
    if let Ok(rt) = core_runtime() {
        return Ok(rt.handle().clone());
    }
    tokio::runtime::Handle::try_current().map_err(|err| AppError::Storage {
        reason: format!("Không có Tokio runtime handle khả dụng: {err}"),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn global_runtime_initializes_once_and_runs_async_tasks() {
        let rt1 = core_runtime().expect("init runtime 1");
        let rt2 = core_runtime().expect("init runtime 2");
        assert!(std::ptr::eq(rt1, rt2));

        let value = rt1.block_on(async { 40 + 2 });
        assert_eq!(value, 42);
    }
}
