use std::sync::RwLock;

use serde::{Deserialize, Serialize};
use sysinfo::{MemoryRefreshKind, Pid, ProcessRefreshKind, ProcessesToUpdate, RefreshKind, System};

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "snake_case")]
pub enum PerformanceTier {
    Low,
    #[default]
    Balanced,
    High,
}

impl PerformanceTier {
    pub fn from_total_ram_mb(total_ram_mb: i64) -> Self {
        if total_ram_mb <= 4096 {
            Self::Low
        } else if total_ram_mb <= 6144 {
            Self::Balanced
        } else {
            Self::High
        }
    }

    pub fn optimization_config(self) -> DeviceOptimizationConfig {
        match self {
            Self::Low => DeviceOptimizationConfig {
                tier: self,
                max_image_cache_mb: 32,
                enable_animations: false,
            },
            Self::Balanced => DeviceOptimizationConfig {
                tier: self,
                max_image_cache_mb: 64,
                enable_animations: true,
            },
            Self::High => DeviceOptimizationConfig {
                tier: self,
                max_image_cache_mb: 128,
                enable_animations: true,
            },
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct DeviceOptimizationConfig {
    pub tier: PerformanceTier,
    pub max_image_cache_mb: u32,
    pub enable_animations: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct HardwareTelemetry {
    pub device_model: String,
    pub manufacturer: String,
    pub android_sdk: i32,
    pub total_ram_mb: i64,
    pub available_ram_mb: i64,
    pub cpu_cores: i32,
    pub cpu_arch: String,
    pub app_version: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VerifyKeyRequest {
    pub access_key: String,
    pub device_id: String,
    pub hardware_info: Option<HardwareTelemetry>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VerifyKeyResponse {
    pub gate_token: String,
    pub expires_at: chrono::DateTime<chrono::Utc>,
    pub tier: PerformanceTier,
    pub max_image_cache_mb: u32,
    pub enable_animations: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TelemetryPingRequest {
    pub hardware_info: HardwareTelemetry,
    pub diagnostic_note: Option<String>,
    pub ws_latency_ms: Option<u64>,
    pub ws_connected: bool,
    pub outbox_pending: u32,
    pub image_cache_mb: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TelemetryPingResponse {
    pub ok: bool,
}

const BYTES_PER_MIB: u64 = 1024 * 1024;

#[derive(Debug, Clone, Serialize)]
pub struct DeviceTelemetrySnapshot {
    pub hardware: HardwareTelemetry,
    pub tier: PerformanceTier,
    pub optimization: DeviceOptimizationConfig,
    pub process_ram_mb: u64,
}

#[derive(Debug, Clone, Serialize)]
pub struct LiveMemorySnapshot {
    pub process_ram_mb: u64,
    pub available_ram_mb: i64,
    pub total_ram_mb: i64,
}

pub struct DeviceProfilerState {
    optimization: RwLock<DeviceOptimizationConfig>,
    last_hardware: RwLock<HardwareTelemetry>,
}

impl DeviceProfilerState {
    pub fn new(initial_opt: Option<DeviceOptimizationConfig>) -> Self {
        let hw = collect_hardware_telemetry();
        let opt = initial_opt.unwrap_or_else(|| {
            PerformanceTier::from_total_ram_mb(hw.total_ram_mb).optimization_config()
        });
        Self {
            optimization: RwLock::new(opt),
            last_hardware: RwLock::new(hw),
        }
    }

    pub fn optimization(&self) -> DeviceOptimizationConfig {
        self.optimization
            .read()
            .map(|guard| guard.clone())
            .unwrap_or_default()
    }

    pub fn set_optimization(&self, config: DeviceOptimizationConfig) {
        if let Ok(mut guard) = self.optimization.write() {
            *guard = config;
        }
    }

    pub fn refresh_telemetry(&self) -> DeviceTelemetrySnapshot {
        let hardware = collect_hardware_telemetry();
        let detected_tier = PerformanceTier::from_total_ram_mb(hardware.total_ram_mb);
        if let Ok(mut guard) = self.last_hardware.write() {
            *guard = hardware.clone();
        }

        let current_opt = self.optimization();
        let effective_opt = if current_opt.tier == detected_tier {
            current_opt
        } else {
            detected_tier.optimization_config()
        };

        let live = collect_live_memory(&hardware);

        DeviceTelemetrySnapshot {
            hardware,
            tier: effective_opt.tier,
            optimization: effective_opt,
            process_ram_mb: live.process_ram_mb,
        }
    }

    pub fn cached_or_fresh_hardware(&self) -> HardwareTelemetry {
        let fresh = collect_hardware_telemetry();
        if let Ok(mut guard) = self.last_hardware.write() {
            *guard = fresh.clone();
        }
        fresh
    }
}

/// Collects real hardware telemetry from the host device.
/// On Android, invokes `getprop` for exact `ro.product.model`, `ro.product.manufacturer`,
/// and `ro.build.version.sdk`, falling back safely on Windows/Desktop environments.
pub fn collect_hardware_telemetry() -> HardwareTelemetry {
    let mem_refresh = RefreshKind::nothing().with_memory(MemoryRefreshKind::everything());
    let sys = System::new_with_specifics(mem_refresh);

    let (mut total_ram_mb, mut available_ram_mb) = read_sysinfo_memory_mb(&sys);

    if total_ram_mb <= 0
        && let Some((proc_total, proc_avail)) = read_proc_meminfo_mb()
    {
        total_ram_mb = proc_total;
        available_ram_mb = proc_avail;
    }

    if total_ram_mb <= 0 {
        // Ultimate safe fallback if OS blocks memory inspection
        total_ram_mb = 4096;
        available_ram_mb = 1536;
    }

    let cpu_cores = std::thread::available_parallelism()
        .ok()
        .and_then(|n| i32::try_from(n.get()).ok())
        .unwrap_or(4)
        .max(1);

    let cpu_arch = std::env::consts::ARCH.to_string();
    let (device_model, manufacturer, android_sdk) = read_device_identity();

    HardwareTelemetry {
        device_model,
        manufacturer,
        android_sdk,
        total_ram_mb,
        available_ram_mb: available_ram_mb.clamp(0, total_ram_mb),
        cpu_cores,
        cpu_arch,
        app_version: env!("CARGO_PKG_VERSION").to_string(),
    }
}

pub fn collect_live_memory_snapshot() -> LiveMemorySnapshot {
    let hw = collect_hardware_telemetry();
    collect_live_memory(&hw)
}

fn collect_live_memory(hw: &HardwareTelemetry) -> LiveMemorySnapshot {
    let process_ram_mb = read_current_process_ram_mb();
    LiveMemorySnapshot {
        process_ram_mb,
        available_ram_mb: hw.available_ram_mb,
        total_ram_mb: hw.total_ram_mb,
    }
}

fn read_sysinfo_memory_mb(sys: &System) -> (i64, i64) {
    let total_bytes = sys.total_memory();
    let avail_bytes = if sys.available_memory() > 0 {
        sys.available_memory()
    } else {
        total_bytes.saturating_sub(sys.used_memory())
    };

    let total_mb = i64::try_from(total_bytes / BYTES_PER_MIB).unwrap_or(0);
    let avail_mb = i64::try_from(avail_bytes / BYTES_PER_MIB).unwrap_or(0);
    (total_mb, avail_mb)
}

fn read_current_process_ram_mb() -> u64 {
    #[cfg(any(target_os = "android", target_os = "linux"))]
    {
        if let Some(kb) = read_proc_self_vmrss_kb() {
            return kb / 1024;
        }
    }

    let pid = Pid::from_u32(std::process::id());
    let mut sys = System::new();
    sys.refresh_processes_specifics(
        ProcessesToUpdate::Some(&[pid]),
        true,
        ProcessRefreshKind::nothing().with_memory(),
    );
    sys.process(pid)
        .map(|p| p.memory() / BYTES_PER_MIB)
        .unwrap_or(0)
}

#[cfg(any(target_os = "android", target_os = "linux"))]
fn read_proc_self_vmrss_kb() -> Option<u64> {
    let content = std::fs::read_to_string("/proc/self/status").ok()?;
    for line in content.lines() {
        if let Some(rest) = line.strip_prefix("VmRSS:") {
            let kb_str = rest.split_whitespace().next()?;
            return kb_str.parse::<u64>().ok();
        }
    }
    None
}

fn read_proc_meminfo_mb() -> Option<(i64, i64)> {
    let content = std::fs::read_to_string("/proc/meminfo").ok()?;
    let mut total_kb: Option<u64> = None;
    let mut avail_kb: Option<u64> = None;
    let mut free_kb: Option<u64> = None;

    for line in content.lines() {
        if let Some(rest) = line.strip_prefix("MemTotal:") {
            total_kb = rest.split_whitespace().next().and_then(|v| v.parse().ok());
        } else if let Some(rest) = line.strip_prefix("MemAvailable:") {
            avail_kb = rest.split_whitespace().next().and_then(|v| v.parse().ok());
        } else if let Some(rest) = line.strip_prefix("MemFree:") {
            free_kb = rest.split_whitespace().next().and_then(|v| v.parse().ok());
        }
    }

    let total = i64::try_from(total_kb? / 1024).ok()?;
    let avail = i64::try_from(avail_kb.or(free_kb).unwrap_or(0) / 1024).unwrap_or(0);
    Some((total, avail))
}

#[cfg(target_os = "android")]
fn read_android_prop(key: &str) -> Option<String> {
    let output = std::process::Command::new("getprop").arg(key).output().ok()?;
    if !output.status.success() {
        return None;
    }
    let val = String::from_utf8_lossy(&output.stdout).trim().to_string();
    if val.is_empty() {
        None
    } else {
        Some(val)
    }
}

#[cfg(target_os = "android")]
fn read_device_identity() -> (String, String, i32) {
    let model = read_android_prop("ro.product.model")
        .or_else(|| read_android_prop("ro.product.marketname"))
        .unwrap_or_else(|| "Android Device".to_string());
    let manufacturer = read_android_prop("ro.product.manufacturer")
        .or_else(|| read_android_prop("ro.product.brand"))
        .unwrap_or_else(|| "Android".to_string());
    let sdk = read_android_prop("ro.build.version.sdk")
        .and_then(|raw| raw.parse::<i32>().ok())
        .unwrap_or(33);
    (model, manufacturer, sdk)
}

#[cfg(not(target_os = "android"))]
fn read_device_identity() -> (String, String, i32) {
    let host = System::host_name().unwrap_or_else(|| "Desktop-Host".to_string());
    let os_name = System::name().unwrap_or_else(|| std::env::consts::OS.to_string());
    let os_ver = System::os_version().unwrap_or_default();

    let model = if os_ver.is_empty() {
        format!("{host} ({os_name})")
    } else {
        format!("{host} ({os_name} {os_ver})")
    };

    let manufacturer = match std::env::consts::OS {
        "windows" => "Microsoft Windows".to_string(),
        "macos" => "Apple".to_string(),
        "linux" => "Linux".to_string(),
        other => other.to_string(),
    };

    (model, manufacturer, 0)
}
