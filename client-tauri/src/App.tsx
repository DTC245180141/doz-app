import { useEffect, useState } from 'react'
import { BottomNav, type MainTab } from './components/BottomNav'
import { CoupleScreen } from './components/CoupleScreen'
import { DebugPill } from './components/DebugPill'
import { FeedScreen } from './components/FeedScreen'
import { connectChatWs, getSessionState, logoutSession } from './lib/tauriApi'
import { getApiBaseUrl, setApiBaseUrl, hasPinLock } from './lib/appSettings'
import { PinLockScreen } from './components/PinLockScreen'
import { useTheme } from './lib/theme'
import { AuthScreen } from './screens/AuthScreen'
import { ChatScreen } from './screens/ChatScreen'
import { GateScreen } from './screens/GateScreen'
import { MenuScreen } from './screens/MenuScreen'
import type { ClientSessionSnapshot, UserProfile } from './types/session'

export function App() {
  useTheme()
  const [session, setSession] = useState<ClientSessionSnapshot | null>(null)
  const [bootError, setBootError] = useState<string | null>(null)
  const [activeTab, setActiveTab] = useState<MainTab>('chat')
  const [isLocked, setIsLocked] = useState(() => hasPinLock())

  // Sync lock state if PIN is removed in Settings
  useEffect(() => {
    function onPinStatusChanged() {
      if (!hasPinLock()) {
        setIsLocked(false)
      }
    }
    window.addEventListener('soullink:pin-status-changed', onPinStatusChanged)
    return () =>
      window.removeEventListener('soullink:pin-status-changed', onPinStatusChanged)
  }, [])

  // Sync user profile updates app-wide
  useEffect(() => {
    function onProfileUpdated(e: Event) {
      const customEvent = e as CustomEvent<UserProfile>
      if (customEvent.detail) {
        setSession((prev) => (prev ? { ...prev, user: customEvent.detail } : prev))
      }
    }
    window.addEventListener('soullink:user-profile-updated', onProfileUpdated)
    return () =>
      window.removeEventListener('soullink:user-profile-updated', onProfileUpdated)
  }, [])

  // Lock app when returning from background
  useEffect(() => {
    let hiddenAt = 0
    function onVisibilityChange() {
      if (document.visibilityState === 'hidden') {
        hiddenAt = Date.now()
      } else if (document.visibilityState === 'visible') {
        if (hasPinLock() && hiddenAt > 0 && Date.now() - hiddenAt > 1500) {
          setIsLocked(true)
        }
      }
    }
    document.addEventListener('visibilitychange', onVisibilityChange)
    return () =>
      document.removeEventListener('visibilitychange', onVisibilityChange)
  }, [])

  async function refreshSession() {
    setBootError(null)
    try {
      const response = await getSessionState()
      if (response.success && response.data) {
        setSession(response.data)
      } else {
        setBootError(response.message || 'Không thể khởi tạo phiên cục bộ.')
      }
    } catch {
      setBootError('Không thể kết nối tới Tauri Rust core.')
    }
  }

  useEffect(() => {
    let active = true
    void (async () => {
      try {
        setApiBaseUrl(getApiBaseUrl())
        const response = await getSessionState()
        if (!active) return
        if (response.success && response.data) {
          setSession(response.data)
        } else {
          setBootError(response.message || 'Không thể khởi tạo phiên cục bộ.')
        }
      } catch {
        if (active) {
          setBootError('Không thể kết nối tới Tauri Rust core.')
        }
      }
    })()
    return () => {
      active = false
    }
  }, [])

  // Apply server-assigned performance tier theme to DOM root (disables backdrop-blur & animations on LOW_END)
  useEffect(() => {
    const tier = session?.optimization?.tier ?? 'MID_RANGE'
    document.documentElement.dataset.perfTier = tier
  }, [session?.optimization?.tier])

  useEffect(() => {
    if (session?.stage === 'MAIN' && session.user) {
      void connectChatWs()
    }
  }, [session?.stage, session?.user])

  async function handleLogout() {
    const response = await logoutSession()
    if (response.success && response.data) {
      setSession(response.data)
      setActiveTab('chat')
    }
  }

  if (isLocked && hasPinLock()) {
    return <PinLockScreen onUnlock={() => setIsLocked(false)} />
  }

  if (bootError) {
    return (
      <main className="min-h-screen bg-slate-950 text-slate-100 flex items-center justify-center p-5">
        <section className="w-full max-w-sm rounded-2xl border border-rose-500/30 bg-slate-900 p-6 text-center">
          <p className="text-sm font-medium text-rose-300">{bootError}</p>
          <button
            type="button"
            onClick={() => void refreshSession()}
            className="mt-4 rounded-lg bg-slate-800 px-4 py-2 text-xs font-semibold text-white hover:bg-slate-700 transition-colors"
          >
            Thử lại
          </button>
        </section>
      </main>
    )
  }

  if (!session) {
    return (
      <main className="min-h-screen bg-slate-950 text-slate-400 flex items-center justify-center p-5">
        <p className="text-sm">Đang khởi tạo danh tính thiết bị...</p>
      </main>
    )
  }

  const isLowEnd = session.optimization.tier === 'LOW_END'

  if (session.stage === 'GATE') {
    return (
      <>
        <GateScreen
          deviceId={session.device_id}
          apiBaseUrl={session.api_base_url}
          onUnlocked={(next) => setSession(next)}
        />
        <DebugPill />
      </>
    )
  }

  if (session.stage === 'AUTH' || !session.user) {
    return (
      <>
        <AuthScreen
          publicKeyX25519={session.public_key_x25519}
          onAuthenticated={(next) => setSession(next)}
          onGateExpired={() => void refreshSession()}
        />
        <DebugPill />
      </>
    )
  }

  return (
    <div className="h-screen w-screen overflow-hidden bg-slate-950 flex flex-col">
      <div className="flex-1 min-h-0 overflow-hidden">
        {activeTab === 'chat' && (
          <ChatScreen
            currentUser={session.user}
            isLowEnd={isLowEnd}
            onLogout={handleLogout}
            onNavigateToCouple={() => setActiveTab('couple')}
          />
        )}
        {activeTab === 'couple' && (
          <CoupleScreen currentUser={session.user} isLowEnd={isLowEnd} />
        )}
        {activeTab === 'feed' && (
          <FeedScreen currentUser={session.user} isLowEnd={isLowEnd} />
        )}
        {activeTab === 'menu' && (
          <MenuScreen
            currentUser={session.user}
            isLowEnd={isLowEnd}
            onLogout={handleLogout}
            onSwitchTab={(tab) => setActiveTab(tab)}
            onUserUpdated={(updatedUser: UserProfile) => {
              setSession((prev) =>
                prev ? { ...prev, user: updatedUser } : prev,
              )
            }}
          />
        )}
      </div>

      <BottomNav activeTab={activeTab} onSelect={setActiveTab} />
      <DebugPill hasBottomNav />
    </div>
  )
}

export default App
