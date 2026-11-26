import { invoke } from '@tauri-apps/api/core'

/**
 * Storage key used to persist the custom server base URL across app restarts.
 */
export const SERVER_URL_STORAGE_KEY = 'soullink_custom_server_url'

/**
 * Default fallback server base URL injected via build environment or localhost:8080.
 */
export const DEFAULT_API_BASE_URL: string = (
  import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080'
)
  .trim()
  .replace(/\/+$/, '')

/**
 * Returns the active server API Base URL.
 * Prioritizes the user-saved URL in localStorage, falling back to DEFAULT_API_BASE_URL.
 */
export function getApiBaseUrl(): string {
  if (typeof window === 'undefined') return DEFAULT_API_BASE_URL
  try {
    const saved = localStorage.getItem(SERVER_URL_STORAGE_KEY)
    if (saved && saved.trim()) {
      return saved.trim().replace(/\/+$/, '')
    }
  } catch {
    // Ignore restricted storage errors
  }
  return DEFAULT_API_BASE_URL
}

/**
 * Converts the active API Base URL to its corresponding WebSocket base URL:
 * - http://... -> ws://...
 * - https://... -> wss://...
 */
export function getWsBaseUrl(overrideUrl?: string): string {
  const base = (overrideUrl ?? getApiBaseUrl()).trim().replace(/\/+$/, '')
  if (base.startsWith('https://')) {
    return `wss://${base.slice(8)}`
  }
  if (base.startsWith('http://')) {
    return `ws://${base.slice(7)}`
  }
  if (base.startsWith('wss://') || base.startsWith('ws://')) {
    return base
  }
  // Default to ws
  return `ws://${base}`
}

/**
 * Persists a new custom server Base URL in localStorage and synchronizes with Tauri Rust core.
 * Passing `null` or empty string resets to the default URL.
 */
export function setApiBaseUrl(url: string | null): void {
  if (typeof window === 'undefined') return
  const cleanUrl = url && url.trim() ? url.trim().replace(/\/+$/, '') : null

  try {
    if (cleanUrl) {
      localStorage.setItem(SERVER_URL_STORAGE_KEY, cleanUrl)
    } else {
      localStorage.removeItem(SERVER_URL_STORAGE_KEY)
    }
  } catch {
    // Ignore storage errors
  }

  // Synchronize with native Tauri Rust core if running in Tauri environment
  try {
    void invoke('set_custom_server_url', { url: cleanUrl }).catch(() => {
      // Ignore if running in pure browser preview without Tauri core
    })
  } catch {
    // Ignore IPC errors
  }

  // Notify components across window/tabs
  try {
    window.dispatchEvent(
      new CustomEvent('soullink:server-url-changed', {
        detail: { url: cleanUrl ?? DEFAULT_API_BASE_URL },
      }),
    )
  } catch {
    // Ignore event dispatch errors
  }
}

/**
 * Resets the server API base URL back to default build-time/localhost configuration.
 */
export function resetApiBaseUrl(): void {
  setApiBaseUrl(null)
}

export interface ServerHealthCheckResult {
  ok: boolean
  latencyMs: number
  status?: number
  message?: string
  data?: unknown
  error?: string
}

/**
 * Performs a lightweight health ping to the server endpoint `/health`.
 * Works with both the current dynamic base URL or a candidate URL being tested.
 */
export async function pingServerHealth(
  candidateUrl?: string,
): Promise<ServerHealthCheckResult> {
  const baseUrl = (candidateUrl ? candidateUrl.trim() : getApiBaseUrl()).replace(
    /\/+$/,
    '',
  )
  const target = `${baseUrl}/health`
  const startTime = Date.now()

  try {
    const controller = new AbortController()
    const timer = setTimeout(() => controller.abort(), 6000)

    const response = await fetch(target, {
      method: 'GET',
      signal: controller.signal,
      headers: {
        Accept: 'application/json',
      },
    })
    clearTimeout(timer)

    const latencyMs = Math.max(1, Date.now() - startTime)

    if (response.ok) {
      let data: unknown
      try {
        data = await response.json()
      } catch {
        // Fallback for non-json 200
      }
      return {
        ok: true,
        latencyMs,
        status: response.status,
        message: 'Máy chủ phản hồi tốt',
        data,
      }
    }

    return {
      ok: false,
      latencyMs,
      status: response.status,
      error: `Máy chủ trả về HTTP ${response.status}`,
    }
  } catch (err: unknown) {
    const latencyMs = Math.max(1, Date.now() - startTime)
    const errText = err instanceof Error ? err.message : String(err)
    const isTimeout =
      errText.toLowerCase().includes('abort') ||
      errText.toLowerCase().includes('timeout')

    return {
      ok: false,
      latencyMs,
      error: isTimeout
        ? 'Hết thời gian chờ (Timeout > 6s)'
        : 'Không thể kết nối tới máy chủ',
    }
  }
}

/* ==========================================================================
 * APP PIN LOCK (4-6 DIGITS)
 * Uses Web Crypto API SHA-256 with static application salt.
 * ========================================================================== */

export const PIN_HASH_STORAGE_KEY = 'soullink_pin_lock_hash'
export const PIN_ENABLED_STORAGE_KEY = 'soullink_pin_lock_enabled'
const PIN_SALT = 'soullink-app-pin-salt-v1-k9@7'

/**
 * Computes SHA-256 hash of (salt + pin) using standard Web Crypto API.
 */
async function hashPin(pin: string): Promise<string> {
  const enc = new TextEncoder()
  const data = enc.encode(`${PIN_SALT}:${pin.trim()}`)
  const digest = await crypto.subtle.digest('SHA-256', data)
  const bytes = new Uint8Array(digest)
  return Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('')
}

/**
 * Returns true if an application PIN lock is configured and active.
 */
export function hasPinLock(): boolean {
  if (typeof window === 'undefined') return false
  try {
    const hash = localStorage.getItem(PIN_HASH_STORAGE_KEY)
    return Boolean(hash && hash.trim().length > 0)
  } catch {
    return false
  }
}

/**
 * Configures or changes the application PIN lock (must be 4 to 6 digits).
 * Returns true on success, false if PIN is invalid or hashing fails.
 */
export async function setAppPin(pin: string): Promise<boolean> {
  const cleanPin = pin.trim()
  if (!/^\d{4,6}$/.test(cleanPin)) {
    return false
  }
  try {
    const hash = await hashPin(cleanPin)
    localStorage.setItem(PIN_HASH_STORAGE_KEY, hash)
    localStorage.setItem(PIN_ENABLED_STORAGE_KEY, 'true')
    window.dispatchEvent(new Event('soullink:pin-status-changed'))
    return true
  } catch {
    return false
  }
}

/**
 * Verifies if the provided PIN matches the stored hash.
 */
export async function verifyAppPin(pin: string): Promise<boolean> {
  if (typeof window === 'undefined') return false
  const cleanPin = pin.trim()
  if (!cleanPin) return false
  try {
    const storedHash = localStorage.getItem(PIN_HASH_STORAGE_KEY)
    if (!storedHash) return false
    const computed = await hashPin(cleanPin)
    return computed === storedHash
  } catch {
    return false
  }
}

/**
 * Completely removes the stored PIN lock and disables the feature.
 */
export function removeAppPin(): void {
  if (typeof window === 'undefined') return
  try {
    localStorage.removeItem(PIN_HASH_STORAGE_KEY)
    localStorage.setItem(PIN_ENABLED_STORAGE_KEY, 'false')
    window.dispatchEvent(new Event('soullink:pin-status-changed'))
  } catch {
    // Ignore storage errors
  }
}

