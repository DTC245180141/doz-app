import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import { useEffect, useState } from 'react'
import {
  clearImageCache,
  getDiagnosticsSnapshot,
  sendDeviceDiagnosticReport,
} from '../lib/tauriApi'
import type { DiagnosticsSnapshot, WsStatusUiEvent } from '../types/chat'

interface DebugPillProps {
  hasBottomNav?: boolean
}

export function DebugPill({ hasBottomNav = false }: DebugPillProps) {
  const [hidden, setHidden] = useState(false)
  const [expanded, setExpanded] = useState(false)
  const [diag, setDiag] = useState<DiagnosticsSnapshot | null>(null)
  const [wsLive, setWsLive] = useState<WsStatusUiEvent | null>(null)
  const [reportNote, setReportNote] = useState('')
  const [sendingReport, setSendingReport] = useState(false)
  const [reportFeedback, setReportFeedback] = useState<string | null>(null)
  const [clearingCache, setClearingCache] = useState(false)

  useEffect(() => {
    let active = true
    async function poll() {
      try {
        const resp = await getDiagnosticsSnapshot()
        if (active && resp.success && resp.data) {
          setDiag(resp.data)
          setWsLive(resp.data.ws)
        }
      } catch {
        // Ignore transient IPC errors during boot
      }
    }

    if (!hidden) {
      void poll()
    }
    const interval = window.setInterval(() => {
      if (!hidden) {
        void poll()
      }
    }, expanded ? 3000 : 8000)

    return () => {
      active = false
      window.clearInterval(interval)
    }
  }, [expanded, hidden])

  useEffect(() => {
    let active = true
    let unlisten: UnlistenFn | null = null

    void listen<WsStatusUiEvent>('chat://ws-status', (event) => {
      if (active) {
        setWsLive(event.payload)
      }
    }).then((fn) => {
      if (active) {
        unlisten = fn
      } else {
        fn()
      }
    })

    return () => {
      active = false
      if (unlisten) unlisten()
    }
  }, [])

  async function handleSendReport() {
    setSendingReport(true)
    setReportFeedback(null)
    try {
      const note =
        reportNote.trim() || 'Manual telemetry & performance snapshot from tester'
      const resp = await sendDeviceDiagnosticReport(note)
      if (resp.success) {
        setReportNote('')
        setReportFeedback('Đã gửi log cấu hình & hiệu năng lên máy chủ!')
      } else {
        setReportFeedback(resp.message || 'Gửi log thất bại (mạng không ổn định).')
      }
    } catch {
      setReportFeedback('Không thể gửi báo cáo lên máy chủ.')
    } finally {
      setSendingReport(false)
    }
  }

  async function handleClearCache() {
    setClearingCache(true)
    try {
      const resp = await clearImageCache()
      if (resp.success && resp.data) {
        const nextStats = resp.data
        setDiag((prev) => (prev ? { ...prev, image_cache: nextStats } : prev))
      }
    } finally {
      setClearingCache(false)
    }
  }

  const posClass = hasBottomNav ? 'bottom-16 right-3' : 'bottom-3 right-3'

  if (hidden) {
    return (
      <button
        type="button"
        onClick={() => setHidden(false)}
        className={`fixed ${posClass} z-50 rounded-full border border-slate-700 bg-slate-900/95 px-2 py-1 text-[10px] font-mono text-slate-400 shadow-lg hover:text-white`}
        title="Hiện bảng chẩn đoán"
      >
        DBG
      </button>
    )
  }

  const statusText = wsLive?.status ?? diag?.ws.status ?? 'OFFLINE'
  const isOnline = wsLive?.connected ?? diag?.ws.connected ?? false
  const latencyMs = wsLive?.latency_ms ?? diag?.ws.latency_ms
  const outboxPending = wsLive?.outbox_pending ?? diag?.ws.outbox_pending ?? 0
  const ramMb = diag?.memory.process_ram_mb ?? 0

  const dotColor = isOnline
    ? 'bg-emerald-400'
    : statusText === 'RECONNECTING'
      ? 'bg-amber-400'
      : 'bg-rose-400'

  const shortStatus = isOnline
    ? 'Online'
    : statusText === 'RECONNECTING'
      ? 'Reconnecting'
      : 'Offline'

  return (
    <div className={`fixed ${posClass} z-50 flex flex-col items-end gap-2`}>
      {expanded && diag && (
        <section className="w-72 rounded-2xl border border-slate-700 bg-slate-900 p-3.5 text-xs text-slate-200 shadow-2xl">
          <header className="flex items-center justify-between gap-2 border-b border-slate-800 pb-2">
            <div>
              <p className="font-bold text-white">Chẩn đoán hiệu năng</p>
              <p className="font-mono text-[10px] text-slate-400 truncate max-w-[180px]">
                {diag.api_base_url}
              </p>
            </div>
            <div className="flex items-center gap-1.5">
              <button
                type="button"
                onClick={() => {
                  setExpanded(false)
                  setHidden(true)
                }}
                className="rounded border border-slate-700 px-1.5 py-0.5 text-[10px] text-slate-400 hover:text-white"
              >
                Ẩn
              </button>
              <button
                type="button"
                onClick={() => setExpanded(false)}
                className="rounded border border-slate-700 px-1.5 py-0.5 text-[10px] text-slate-300 hover:text-white"
              >
                ×
              </button>
            </div>
          </header>

          <div className="mt-2.5 grid grid-cols-2 gap-1.5 text-[11px]">
            <div className="rounded-lg border border-slate-800 bg-slate-950 px-2 py-1.5">
              <p className="text-[10px] text-slate-500">Mạng / Ping</p>
              <p className="font-mono font-semibold text-white">
                {shortStatus}
                {typeof latencyMs === 'number' ? ` · ${latencyMs}ms` : ''}
              </p>
            </div>
            <div className="rounded-lg border border-slate-800 bg-slate-950 px-2 py-1.5">
              <p className="text-[10px] text-slate-500">RAM App / Trống</p>
              <p className="font-mono font-semibold text-white">
                {diag.memory.process_ram_mb}MB / {diag.memory.available_ram_mb}MB
              </p>
            </div>
            <div className="rounded-lg border border-slate-800 bg-slate-950 px-2 py-1.5">
              <p className="text-[10px] text-slate-500">Hạng / Outbox</p>
              <p className="font-mono font-semibold text-indigo-300">
                {diag.optimization.tier} · Q:{outboxPending}
              </p>
            </div>
            <div className="rounded-lg border border-slate-800 bg-slate-950 px-2 py-1.5">
              <div className="flex items-center justify-between">
                <p className="text-[10px] text-slate-500">Disk Cache</p>
                <button
                  type="button"
                  disabled={clearingCache}
                  onClick={() => void handleClearCache()}
                  className="text-[9px] text-amber-400 hover:underline"
                >
                  Xóa
                </button>
              </div>
              <p className="font-mono font-semibold text-slate-200">
                {diag.image_cache.used_mb}/{diag.image_cache.max_mb}MB (
                {diag.image_cache.entry_count})
              </p>
            </div>
          </div>

          <div className="mt-2.5 space-y-2 border-t border-slate-800 pt-2.5">
            <input
              type="text"
              value={reportNote}
              onChange={(e) => setReportNote(e.target.value)}
              placeholder="Mô tả ngắn nếu bị lag / lỗi..."
              className="w-full rounded-lg border border-slate-800 bg-slate-950 px-2.5 py-1.5 text-[11px] text-white placeholder-slate-500 focus:border-indigo-500 focus:outline-none"
            />

            {reportFeedback && (
              <p className="text-[11px] text-emerald-300">{reportFeedback}</p>
            )}

            <button
              type="button"
              disabled={sendingReport}
              onClick={() => void handleSendReport()}
              className="w-full rounded-lg bg-indigo-600 px-3 py-1.5 text-[11px] font-semibold text-white hover:bg-indigo-500 disabled:opacity-60"
            >
              {sendingReport
                ? 'Đang gửi telemetry...'
                : 'Báo lỗi / Gửi log thiết bị'}
            </button>
          </div>
        </section>
      )}

      {/* Compact Floating Pill */}
      <button
        type="button"
        onClick={() => {
          setExpanded((prev) => !prev)
          setReportFeedback(null)
        }}
        className="flex items-center gap-2 rounded-full border border-slate-700 bg-slate-900/95 px-3 py-1.5 font-mono text-[11px] text-slate-200 shadow-lg hover:border-indigo-500/60"
      >
        <span className={`h-2 w-2 rounded-full ${dotColor}`} />
        <span>
          {shortStatus}
          {isOnline && typeof latencyMs === 'number' ? ` ${latencyMs}ms` : ''}
        </span>
        <span className="text-slate-600">|</span>
        <span className="text-slate-300">{ramMb}MB</span>
        {outboxPending > 0 && (
          <span className="rounded-full bg-amber-500/20 px-1.5 py-0.5 text-[10px] text-amber-300">
            ⏳{outboxPending}
          </span>
        )}
      </button>
    </div>
  )
}
