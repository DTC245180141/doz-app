import {
  DEFAULT_API_BASE_URL,
  getApiBaseUrl,
  getWsBaseUrl,
  resetApiBaseUrl,
  setApiBaseUrl,
  SERVER_URL_STORAGE_KEY,
} from './appSettings'

export {
  DEFAULT_API_BASE_URL,
  getApiBaseUrl,
  getWsBaseUrl,
  resetApiBaseUrl,
  setApiBaseUrl,
  SERVER_URL_STORAGE_KEY,
}

/**
 * Build-time online server URL injected via `VITE_API_BASE_URL`.
 */
export const BUILD_API_BASE_URL: string = DEFAULT_API_BASE_URL

export function getCustomServerUrl(): string | null {
  try {
    const val = localStorage.getItem(SERVER_URL_STORAGE_KEY)
    return val && val.trim() ? val.trim().replace(/\/+$/, '') : null
  } catch {
    return null
  }
}

export function setCustomServerUrl(url: string | null): void {
  setApiBaseUrl(url)
}

export function resolveDisplayServerUrl(rustApiBaseUrl?: string): string {
  const dynamic = getApiBaseUrl()
  if (dynamic && dynamic !== 'http://localhost:8080') return dynamic
  const fromRust = rustApiBaseUrl?.trim().replace(/\/+$/, '')
  if (fromRust) return fromRust
  return dynamic
}
