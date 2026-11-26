import { useEffect, useState, type FormEvent } from 'react'
import { resolveDisplayServerUrl } from '../lib/config'
import { scanDeviceTelemetry, verifyGateWithTelemetry } from '../lib/tauriApi'
import type {
  ClientSessionSnapshot,
  DeviceTelemetrySnapshot,
  PerformanceTier,
} from '../types/session'

interface GateScreenProps {
  deviceId: string
  apiBaseUrl: string
  onUnlocked: (snapshot: ClientSessionSnapshot) => void
}

function formatGateError(errorCode?: string, fallback?: string): string {
  switch (errorCode) {
    case 'ERR_DEVICE_MISMATCH':
      return 'Thiết bị không khớp: Access Key này đã được gắn cứng cho một thiết bị khác.'
    case 'ERR_UNAUTHORIZED':
      return 'Access Key không hợp lệ. Vui lòng kiểm tra lại mã mở khóa.'
    case 'ERR_FORBIDDEN':
      return fallback || 'Access Key đã bị vô hiệu hóa hoặc hết hạn.'
    case 'ERR_BAD_REQUEST':
      if (fallback?.includes('Missing Hardware Telemetry')) {
        return 'Thiếu thông số phần cứng thiết bị. Vui lòng bấm Quét lại cấu hình.'
      }
      return fallback || 'Yêu cầu xác thực không hợp lệ.'
    case 'ERR_TIMESTAMP_EXPIRED':
      return 'Đồng hồ thiết bị lệch quá 30 giây so với máy chủ. Hãy bật giờ tự động.'
    case 'ERR_NETWORK':
      return 'Không thể kết nối tới máy chủ online. Vui lòng kiểm tra Wi-Fi/4G.'
    default:
      return fallback || 'Xác thực Access Key thất bại.'
  }
}

function tierBadgeMeta(tier: PerformanceTier): {
  label: string
  hint: string
  badgeClass: string
} {
  switch (tier) {
    case 'LOW_END':
      return {
        label: 'LOW_END',
        hint: 'Chế độ máy yếu: Tắt blur, Cache ảnh 50MB, giảm pre-render',
        badgeClass:
          'border-amber-500/40 bg-amber-500/15 text-amber-300',
      }
    case 'MID_RANGE':
      return {
        label: 'MID_RANGE',
        hint: 'Chế độ cân bằng: 60 FPS, Cache ảnh 150MB, Zstd Level 3',
        badgeClass:
          'border-sky-500/40 bg-sky-500/15 text-sky-300',
      }
    case 'HIGH_END':
      return {
        label: 'HIGH_END',
        hint: 'Chế độ tối đa: 60 FPS đầy đủ hiệu ứng, Cache ảnh 150MB',
        badgeClass:
          'border-emerald-500/40 bg-emerald-500/15 text-emerald-300',
      }
  }
}

export function GateScreen({
  deviceId,
  apiBaseUrl,
  onUnlocked,
}: GateScreenProps) {
  const [accessKey, setAccessKey] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const [telemetry, setTelemetry] = useState<DeviceTelemetrySnapshot | null>(
    null,
  )
  const [scanning, setScanning] = useState(true)

  async function runHardwareScan() {
    setScanning(true)
    try {
      const resp = await scanDeviceTelemetry()
      if (resp.success && resp.data) {
        setTelemetry(resp.data)
      }
    } finally {
      setScanning(false)
    }
  }

  useEffect(() => {
    let active = true
    void (async () => {
      setScanning(true)
      try {
        const resp = await scanDeviceTelemetry()
        if (active && resp.success && resp.data) {
          setTelemetry(resp.data)
        }
      } finally {
        if (active) setScanning(false)
      }
    })()
    return () => {
      active = false
    }
  }, [])

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const trimmed = accessKey.trim().toUpperCase()
    if (!trimmed) {
      setErrorMessage('Vui lòng nhập mã mở khóa (Access Key) để tiếp tục.')
      return
    }

    setSubmitting(true)
    setErrorMessage(null)

    try {
      const response = await verifyGateWithTelemetry(trimmed)
      if (response.success && response.data) {
        onUnlocked(response.data)
      } else {
        setErrorMessage(formatGateError(response.error_code, response.message))
      }
    } catch {
      setErrorMessage('Lỗi giao tiếp lõi bảo mật cục bộ. Vui lòng thử lại.')
    } finally {
      setSubmitting(false)
    }
  }

  const hw = telemetry?.hardware
  const tierMeta = telemetry ? tierBadgeMeta(telemetry.tier) : null
  const ramUsedPercent =
    hw && hw.total_ram_mb > 0
      ? Math.min(
          100,
          Math.max(
            5,
            Math.round(
              ((hw.total_ram_mb - hw.available_ram_mb) / hw.total_ram_mb) * 100,
            ),
          ),
        )
      : 0
  const displayServerUrl = resolveDisplayServerUrl(apiBaseUrl)

  return (
    <main className="min-h-screen bg-slate-950 text-slate-100 flex items-center justify-center p-4 overflow-y-auto">
      <section className="w-full max-w-md rounded-2xl border border-slate-800 bg-slate-900 p-5 shadow-xl my-4">
        <header className="mb-4">
          <div className="flex items-center justify-between gap-2">
            <span className="inline-block rounded-full border border-indigo-500/30 bg-indigo-500/10 px-2.5 py-0.5 text-[11px] font-semibold uppercase tracking-wider text-indigo-300">
              Zero-Trust Online Gate
            </span>
            <span className="truncate max-w-[190px] font-mono text-[10px] text-slate-500">
              {displayServerUrl}
            </span>
          </div>
          <h1 className="mt-2.5 text-xl font-bold tracking-tight text-white">
            Soul-Link Demo Access
          </h1>
          <p className="mt-1 text-xs text-slate-400">
            Hệ thống tự động quét cấu hình phần cứng để tối ưu RAM &amp; FPS cho
            máy của bạn trước khi mở khóa.
          </p>
        </header>

        {/* Scanned Hardware Telemetry Card */}
        <div className="mb-4 rounded-xl border border-slate-800 bg-slate-950 p-3.5">
          <div className="flex items-center justify-between gap-2 mb-2.5">
            <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">
              Cấu hình thiết bị vừa quét
            </p>
            <div className="flex items-center gap-2">
              {tierMeta && (
                <span
                  className={`rounded-full border px-2 py-0.5 text-[10px] font-bold tracking-wide ${tierMeta.badgeClass}`}
                >
                  {tierMeta.label}
                </span>
              )}
              <button
                type="button"
                disabled={scanning}
                onClick={() => void runHardwareScan()}
                className="text-[11px] text-indigo-400 hover:text-indigo-300 disabled:opacity-50"
              >
                {scanning ? 'Đang quét...' : 'Quét lại'}
              </button>
            </div>
          </div>

          {hw ? (
            <div className="space-y-2">
              <div className="grid grid-cols-2 gap-2 text-xs">
                <div className="rounded-lg border border-slate-800/80 bg-slate-900/70 px-2.5 py-1.5">
                  <p className="text-[10px] text-slate-500">Thiết bị</p>
                  <p className="truncate font-semibold text-white">
                    {hw.device_model}
                  </p>
                </div>
                <div className="rounded-lg border border-slate-800/80 bg-slate-900/70 px-2.5 py-1.5">
                  <p className="text-[10px] text-slate-500">Hãng &amp; Android</p>
                  <p className="truncate font-semibold text-slate-200">
                    {hw.manufacturer}{' '}
                    {hw.android_sdk > 0 ? `· API ${hw.android_sdk}` : '· Desktop'}
                  </p>
                </div>
                <div className="rounded-lg border border-slate-800/80 bg-slate-900/70 px-2.5 py-1.5">
                  <p className="text-[10px] text-slate-500">CPU</p>
                  <p className="truncate font-mono text-[11px] text-slate-200">
                    {hw.cpu_cores} nhân · {hw.cpu_arch}
                  </p>
                </div>
                <div className="rounded-lg border border-slate-800/80 bg-slate-900/70 px-2.5 py-1.5">
                  <p className="text-[10px] text-slate-500">RAM trống / Tổng</p>
                  <p className="truncate font-mono text-[11px] text-slate-200">
                    {hw.available_ram_mb} / {hw.total_ram_mb} MB
                  </p>
                </div>
              </div>

              <div>
                <div className="h-1.5 w-full overflow-hidden rounded-full bg-slate-800">
                  <div
                    className={`h-full rounded-full ${
                      telemetry.tier === 'LOW_END'
                        ? 'bg-amber-500'
                        : telemetry.tier === 'MID_RANGE'
                          ? 'bg-sky-500'
                          : 'bg-emerald-500'
                    }`}
                    style={{ width: `${ramUsedPercent}%` }}
                  />
                </div>
                {tierMeta && (
                  <p className="mt-1.5 text-[11px] text-slate-400">
                    {tierMeta.hint}
                  </p>
                )}
              </div>
            </div>
          ) : (
            <p className="py-3 text-center text-xs text-slate-500">
              Đang đọc cảm biến phần cứng native...
            </p>
          )}

          <div className="mt-2.5 pt-2 border-t border-slate-800/80 flex items-center justify-between gap-2">
            <span className="text-[10px] uppercase tracking-wider text-slate-500">
              Device ID
            </span>
            <span className="truncate font-mono text-[11px] text-slate-400">
              {deviceId}
            </span>
          </div>
        </div>

        {/* Access Key Form */}
        <form onSubmit={handleSubmit} className="space-y-3.5">
          <div>
            <label
              htmlFor="access-key-input"
              className="mb-1.5 block text-xs font-medium uppercase tracking-wider text-slate-400"
            >
              Access Key (Mã mở khóa)
            </label>
            <input
              id="access-key-input"
              type="text"
              autoComplete="off"
              autoCapitalize="characters"
              spellCheck={false}
              disabled={submitting}
              value={accessKey}
              onChange={(e) => setAccessKey(e.target.value.toUpperCase())}
              placeholder="SLK-XXXX-XXXX-XXXX"
              className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3.5 py-2.5 font-mono text-sm text-white placeholder-slate-600 focus:border-indigo-500 focus:outline-none disabled:opacity-60"
            />
            <p className="mt-1.5 text-[11px] text-slate-500">
              Mỗi mã chỉ gắn cố định cho 1 thiết bị sau khi kích hoạt thành công.
            </p>
          </div>

          {errorMessage && (
            <div
              role="alert"
              className="rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2.5 text-xs text-rose-200"
            >
              {errorMessage}
            </div>
          )}

          <button
            type="submit"
            disabled={submitting || scanning}
            className="w-full rounded-lg bg-indigo-600 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500 active:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-60"
          >
            {submitting
              ? 'Đang gửi cấu hình & xác thực...'
              : 'Xác thực Key & Tối ưu thiết bị'}
          </button>
        </form>
      </section>
    </main>
  )
}
