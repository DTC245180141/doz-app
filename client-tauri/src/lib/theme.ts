import { useEffect, useState, useSyncExternalStore } from 'react'

export type ThemeMode = 'auto' | 'dark' | 'light'
export type ResolvedTheme = 'dark' | 'light'

const STORAGE_KEY = 'soullink_theme_mode'
const LEGACY_STORAGE_KEY = 'soullink_pure_black_theme'

type ThemeListener = () => void
const listeners = new Set<ThemeListener>()

function emitChange() {
  listeners.forEach((listener) => listener())
}

/**
 * Returns the device's system theme preference (dark or light)
 */
export function getDeviceTheme(): ResolvedTheme {
  if (typeof window !== 'undefined' && window.matchMedia) {
    return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
  }
  return 'dark'
}

/**
 * Reads the user's saved theme mode preference ('auto' | 'dark' | 'light')
 */
export function getSavedThemeMode(): ThemeMode {
  if (typeof window === 'undefined') return 'auto'
  try {
    const saved = localStorage.getItem(STORAGE_KEY)
    if (saved === 'auto' || saved === 'dark' || saved === 'light') {
      return saved
    }
    // Backward compatibility with legacy pure-black flag
    const legacy = localStorage.getItem(LEGACY_STORAGE_KEY)
    if (legacy === 'true') {
      return 'dark'
    }
  } catch {
    // Ignore localStorage access errors
  }
  return 'auto'
}

/**
 * Resolves the effective theme ('dark' or 'light') given a mode
 */
export function resolveTheme(mode: ThemeMode): ResolvedTheme {
  if (mode === 'auto') {
    return getDeviceTheme()
  }
  return mode
}

/**
 * Applies the resolved theme to the DOM, including meta theme-color
 */
export function applyThemeToDom(resolved: ResolvedTheme): void {
  if (typeof document === 'undefined') return
  const root = document.documentElement

  if (resolved === 'dark') {
    root.setAttribute('data-theme', 'dark')
    root.classList.add('dark', 'oled-mode')
    root.classList.remove('light')
  } else {
    root.setAttribute('data-theme', 'light')
    root.classList.add('light')
    root.classList.remove('dark', 'oled-mode')
  }

  // Update meta theme-color for mobile status bar / navigation bar
  try {
    let meta = document.querySelector('meta[name="theme-color"]')
    if (!meta) {
      meta = document.createElement('meta')
      meta.setAttribute('name', 'theme-color')
      document.head.appendChild(meta)
    }
    meta.setAttribute('content', resolved === 'dark' ? '#000000' : '#f8fafc')
  } catch {
    // Ignore DOM head errors
  }
}

/**
 * Persists user theme choice and broadcasts change to all components
 */
export function setThemeMode(mode: ThemeMode): void {
  try {
    localStorage.setItem(STORAGE_KEY, mode)
    localStorage.setItem(LEGACY_STORAGE_KEY, mode === 'dark' ? 'true' : 'false')
  } catch {
    // Ignore localStorage errors
  }
  const resolved = resolveTheme(mode)
  applyThemeToDom(resolved)
  emitChange()
}

/**
 * React hook to access and control the theme state with automatic device detection
 */
export function useTheme() {
  const [deviceDark, setDeviceDark] = useState<boolean>(() => getDeviceTheme() === 'dark')
  
  // Subscribe to theme mode changes across the application
  const mode = useSyncExternalStore(
    (callback) => {
      listeners.add(callback)
      const onStorage = (e: StorageEvent) => {
        if (e.key === STORAGE_KEY || e.key === LEGACY_STORAGE_KEY) {
          callback()
        }
      }
      window.addEventListener('storage', onStorage)
      return () => {
        listeners.delete(callback)
        window.removeEventListener('storage', onStorage)
      }
    },
    getSavedThemeMode,
    () => 'auto' as ThemeMode,
  )

  // Listen to device system theme preference changes in real-time
  useEffect(() => {
    if (typeof window === 'undefined' || !window.matchMedia) return

    const mql = window.matchMedia('(prefers-color-scheme: dark)')
    const handleChange = (e: MediaQueryListEvent | MediaQueryList) => {
      const isDark = e.matches
      setDeviceDark(isDark)
      const currentMode = getSavedThemeMode()
      if (currentMode === 'auto') {
        applyThemeToDom(isDark ? 'dark' : 'light')
        emitChange()
      }
    }

    // Modern and fallback event listeners
    if (typeof mql.addEventListener === 'function') {
      mql.addEventListener('change', handleChange)
      return () => mql.removeEventListener('change', handleChange)
    } else if (typeof mql.addListener === 'function') {
      // Fallback for older WebViews
      mql.addListener(handleChange)
      return () => mql.removeListener(handleChange)
    }
  }, [])

  // Apply DOM attributes on mount and mode changes
  useEffect(() => {
    const resolved = resolveTheme(mode)
    applyThemeToDom(resolved)
  }, [mode, deviceDark])

  const resolvedTheme: ResolvedTheme = resolveTheme(mode)

  return {
    mode,
    resolvedTheme,
    isDeviceDark: deviceDark,
    setThemeMode,
  }
}
