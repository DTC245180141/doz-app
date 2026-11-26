import { useState, useEffect } from 'react'
import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import {
  Heart,
  FileText,
  ShieldAlert,
  QrCode,
  KeyRound,
  Lock,
  Smartphone,
  Globe,
  HardDrive,
  Moon,
  Sun,
  Server,
  RotateCcw,
  Activity,
  WifiOff,
  CheckCircle2,
  LogOut,
  ChevronRight,
  ChevronDown,
  Copy,
  Check,
  Edit3,
  X,
  RefreshCw,
  Eye,
  EyeOff,
  AlertTriangle,
  Download,
  Upload,
  ShieldCheck,
  Users,
} from 'lucide-react'
import { FriendsModal } from '../components/FriendsModal'
import { ProfilePage } from '../components/ProfilePage'
import type {
  UserProfile,
  UserSessionDto,
  BlockedUserDto,
} from '../types/session'
import {
  clearImageCache,
  getMyProfile,
  updateMyProfile,
  changePassword,
  listSessions,
  revokeSession,
  listBlockedUsers,
  unblockUser,
  deleteAccount,
  getDiagnosticsSnapshot,
  listFriendRequests,
} from '../lib/tauriApi'
import {
  formatKeyFingerprint,
  createE2eeBackupPayload,
  parseE2eeBackupPayload,
  getActiveE2eeBundle,
  applyRestoredE2eeKey,
  type KeyFingerprint,
} from '../lib/e2eeBackup'
import {
  DEFAULT_API_BASE_URL,
  getApiBaseUrl,
  setApiBaseUrl,
  resetApiBaseUrl,
  pingServerHealth,
  hasPinLock,
  setAppPin,
  verifyAppPin,
  removeAppPin,
  type ServerHealthCheckResult,
} from '../lib/appSettings'
import { getCustomServerUrl } from '../lib/config'
import { useTheme } from '../lib/theme'

interface MenuScreenProps {
  currentUser: UserProfile
  isLowEnd?: boolean
  onLogout: () => Promise<void>
  onSwitchTab: (tab: 'chat' | 'couple' | 'feed') => void
  onUserUpdated?: (user: UserProfile) => void
}

export function MenuScreen({
  currentUser,
  isLowEnd: _isLowEnd,
  onLogout,
  onSwitchTab,
  onUserUpdated,
}: MenuScreenProps) {
  const [profile, setProfile] = useState<UserProfile>(currentUser)
  const [copiedKey, setCopiedKey] = useState(false)
  const [copiedQr, setCopiedQr] = useState(false)
  const [profilePageOpen, setProfilePageOpen] = useState(false)

  useEffect(() => {
    setProfile(currentUser)
  }, [currentUser])

  useEffect(() => {
    function onProfileUpdated(e: Event) {
      const customEvent = e as CustomEvent<UserProfile>
      if (customEvent.detail) {
        setProfile(customEvent.detail)
      }
    }
    window.addEventListener('soullink:user-profile-updated', onProfileUpdated)
    return () =>
      window.removeEventListener('soullink:user-profile-updated', onProfileUpdated)
  }, [])

  // Accordion state
  const [openSecurity, setOpenSecurity] = useState(false)
  const [openSettings, setOpenSettings] = useState(true)

  // Modals state
  const [editProfileOpen, setEditProfileOpen] = useState(false)
  const [editDisplayName, setEditDisplayName] = useState(profile.display_name)
  const [editBio, setEditBio] = useState(profile.bio || '')
  const [editMood, setEditMood] = useState(profile.mood_status || '')
  const [profileSaving, setProfileSaving] = useState(false)

  const [qrModalOpen, setQrModalOpen] = useState(false)
  const [blockModalOpen, setBlockModalOpen] = useState(false)
  const [blockedUsers, setBlockedUsers] = useState<BlockedUserDto[]>([])
  const [loadingBlocks, setLoadingBlocks] = useState(false)

  // Sessions Modal
  const [sessionsModalOpen, setSessionsModalOpen] = useState(false)
  const [sessionsList, setSessionsList] = useState<UserSessionDto[]>([])
  const [loadingSessions, setLoadingSessions] = useState(false)

  // Password Modal
  const [passwordModalOpen, setPasswordModalOpen] = useState(false)
  const [oldPassword, setOldPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [passwordMsg, setPasswordMsg] = useState<{ text: string; isError: boolean } | null>(null)
  const [changingPass, setChangingPass] = useState(false)

  // Delete Account Modal
  const [deleteModalOpen, setDeleteModalOpen] = useState(false)
  const [deletePassword, setDeletePassword] = useState('')
  const [deleteError, setDeleteError] = useState<string | null>(null)
  const [deleting, setDeleting] = useState(false)

  // Friends & Pairing Modal state
  const [friendsModalOpen, setFriendsModalOpen] = useState(false)
  const [pendingRequestsCount, setPendingRequestsCount] = useState(0)

  // System Settings state
  const [serverUrlInput, setServerUrlInput] = useState(getCustomServerUrl() || '')
  const [serverUrlSaved, setServerUrlSaved] = useState(false)
  const [healthStatus, setHealthStatus] = useState<ServerHealthCheckResult | null>(null)
  const [pingingHealth, setPingingHealth] = useState(false)
  const [cacheSizeMb, setCacheSizeMb] = useState<number | null>(null)
  const [cacheClearing, setCacheClearing] = useState(false)

  // PIN Lock state (Web Crypto SHA-256)
  const [pinLockEnabled, setPinLockEnabled] = useState(() => hasPinLock())
  const [pinModalOpen, setPinModalOpen] = useState(false)
  const [pinModalMode, setPinModalMode] = useState<'setup' | 'change' | 'disable'>('setup')
  const [currentPinInput, setCurrentPinInput] = useState('')
  const [newPinInput, setNewPinInput] = useState('')
  const [confirmPinInput, setConfirmPinInput] = useState('')
  const [pinModalError, setPinModalError] = useState<string | null>(null)
  const [pinModalSuccess, setPinModalSuccess] = useState<string | null>(null)
  const [pinModalSaving, setPinModalSaving] = useState(false)

  // E2EE Key Fingerprint & Backup Management state
  const [keyFingerprint, setKeyFingerprint] = useState<KeyFingerprint>({
    full: '',
    short: '',
    safetyNumber: '',
  })
  const [showFullFingerprint, setShowFullFingerprint] = useState(false)
  const [copiedFingerprint, setCopiedFingerprint] = useState(false)

  // E2EE Export Modal state
  const [exportModalOpen, setExportModalOpen] = useState(false)
  const [exportProtectPassword, setExportProtectPassword] = useState(true)
  const [exportPassword, setExportPassword] = useState('')
  const [exportPayload, setExportPayload] = useState<string | null>(null)
  const [exportLoading, setExportLoading] = useState(false)
  const [exportCopied, setExportCopied] = useState(false)
  const [exportError, setExportError] = useState<string | null>(null)

  // E2EE Restore Modal state
  const [restoreModalOpen, setRestoreModalOpen] = useState(false)
  const [restoreInput, setRestoreInput] = useState('')
  const [restorePassword, setRestorePassword] = useState('')
  const [restoreRequiresPassword, setRestoreRequiresPassword] = useState(false)
  const [restoreLoading, setRestoreLoading] = useState(false)
  const [restoreError, setRestoreError] = useState<string | null>(null)
  const [restoreSuccess, setRestoreSuccess] = useState<string | null>(null)

  // Update key fingerprint whenever public key changes
  useEffect(() => {
    if (profile.public_key_x25519) {
      void formatKeyFingerprint(profile.public_key_x25519).then(setKeyFingerprint)
    }
  }, [profile.public_key_x25519])

  // Theme Mode: Auto (Device detection) / OLED Dark / Light
  const { mode: themeMode, resolvedTheme, setThemeMode } = useTheme()

  // Sync profile data on mount
  useEffect(() => {
    let mounted = true
    void (async () => {
      try {
        const res = await getMyProfile()
        if (mounted && res.success && res.data) {
          setProfile(res.data)
          setEditDisplayName(res.data.display_name)
          setEditBio(res.data.bio || '')
          setEditMood(res.data.mood_status || '')
        }
      } catch {
        // Fallback to initial currentUser
      }
    })()
    return () => {
      mounted = false
    }
  }, [])

  // Sync PIN status if changed
  useEffect(() => {
    function onPinStatusChanged() {
      setPinLockEnabled(hasPinLock())
    }
    window.addEventListener('soullink:pin-status-changed', onPinStatusChanged)
    return () =>
      window.removeEventListener('soullink:pin-status-changed', onPinStatusChanged)
  }, [])

  // Read cache stats & server health
  useEffect(() => {
    void (async () => {
      try {
        const diag = await getDiagnosticsSnapshot()
        if (diag.success && diag.data) {
          setCacheSizeMb(diag.data.image_cache.used_mb)
        }
      } catch {
        setCacheSizeMb(0)
      }
    })()
    void handleCheckHealth()
  }, [])

  // Sync friend requests count & listen to events
  useEffect(() => {
    let active = true
    void listFriendRequests().then((res) => {
      if (active && res.success && res.data) {
        setPendingRequestsCount(res.data.incoming.length)
      }
    })

    const unlisteners: UnlistenFn[] = []
    void listen('friends://request-received', () => {
      if (!active) return
      setPendingRequestsCount((prev) => prev + 1)
    }).then((u) => unlisteners.push(u))

    void listen('friends://request-accepted', () => {
      if (!active) return
      setPendingRequestsCount((prev) => Math.max(0, prev - 1))
    }).then((u) => unlisteners.push(u))

    return () => {
      active = false
      for (const u of unlisteners) u()
    }
  }, [])


  async function handleSaveProfile() {
    if (!editDisplayName.trim()) return
    setProfileSaving(true)
    try {
      const res = await updateMyProfile({
        display_name: editDisplayName.trim(),
        bio: editBio.trim(),
        mood_status: editMood.trim(),
      })
      if (res.success && res.data) {
        setProfile(res.data)
        if (onUserUpdated) onUserUpdated(res.data)
        setEditProfileOpen(false)
      }
    } finally {
      setProfileSaving(false)
    }
  }

  async function handleClearCache() {
    setCacheClearing(true)
    try {
      const res = await clearImageCache()
      if (res.success && res.data) {
        setCacheSizeMb(res.data.used_mb)
      }
    } finally {
      setCacheClearing(false)
    }
  }

  async function handleCheckHealth(targetUrl?: string) {
    setPingingHealth(true)
    try {
      const res = await pingServerHealth(targetUrl)
      setHealthStatus(res)
    } finally {
      setPingingHealth(false)
    }
  }

  async function handleSaveServerUrl() {
    const trimmed = serverUrlInput.trim()
    setApiBaseUrl(trimmed.length > 0 ? trimmed : null)
    setServerUrlSaved(true)
    setTimeout(() => setServerUrlSaved(false), 2500)
    await handleCheckHealth(trimmed.length > 0 ? trimmed : undefined)
  }

  async function handleResetServerUrl() {
    resetApiBaseUrl()
    setServerUrlInput('')
    setServerUrlSaved(true)
    setTimeout(() => setServerUrlSaved(false), 2500)
    await handleCheckHealth(DEFAULT_API_BASE_URL)
  }

  function openPinModal(mode: 'setup' | 'change' | 'disable') {
    setPinModalMode(mode)
    setCurrentPinInput('')
    setNewPinInput('')
    setConfirmPinInput('')
    setPinModalError(null)
    setPinModalSuccess(null)
    setPinModalOpen(true)
  }

  function handleTogglePinLock() {
    if (pinLockEnabled) {
      openPinModal('disable')
    } else {
      openPinModal('setup')
    }
  }

  async function handlePinModalSubmit() {
    setPinModalError(null)
    setPinModalSuccess(null)

    // Verification for 'disable' or 'change'
    if (pinModalMode === 'disable' || pinModalMode === 'change') {
      if (!currentPinInput || currentPinInput.length < 4) {
        setPinModalError('Vui lòng nhập mã PIN hiện tại (4-6 số)')
        return
      }
      setPinModalSaving(true)
      const isCorrect = await verifyAppPin(currentPinInput)
      if (!isCorrect) {
        setPinModalSaving(false)
        setPinModalError('Mã PIN hiện tại không chính xác')
        return
      }
      if (pinModalMode === 'disable') {
        removeAppPin()
        setPinModalSaving(false)
        setPinLockEnabled(false)
        setPinModalSuccess('Đã tắt khóa mã PIN ứng dụng')
        setTimeout(() => setPinModalOpen(false), 1200)
        return
      }
    }

    // Validation for 'setup' or 'change'
    if (pinModalMode === 'setup' || pinModalMode === 'change') {
      if (!/^\d{4,6}$/.test(newPinInput)) {
        setPinModalError('Mã PIN mới phải gồm 4 đến 6 chữ số')
        return
      }
      if (newPinInput !== confirmPinInput) {
        setPinModalError('Mã PIN xác nhận không trùng khớp')
        return
      }
      setPinModalSaving(true)
      const ok = await setAppPin(newPinInput)
      setPinModalSaving(false)
      if (ok) {
        setPinLockEnabled(true)
        setPinModalSuccess(
          pinModalMode === 'setup'
            ? 'Đã cài đặt mã PIN ứng dụng thành công!'
            : 'Đã đổi mã PIN ứng dụng thành công!',
        )
        setTimeout(() => setPinModalOpen(false), 1200)
      } else {
        setPinModalError('Lỗi khi lưu mã PIN')
      }
    }
  }

  async function openBlockList() {
    setBlockModalOpen(true)
    setLoadingBlocks(true)
    try {
      const res = await listBlockedUsers()
      if (res.success && res.data) {
        setBlockedUsers(res.data)
      }
    } finally {
      setLoadingBlocks(false)
    }
  }

  async function handleUnblock(userId: string) {
    try {
      const res = await unblockUser(userId)
      if (res.success) {
        setBlockedUsers((prev) => prev.filter((u) => u.id !== userId))
      }
    } catch {
      // Ignored
    }
  }

  async function openSessionsList() {
    setSessionsModalOpen(true)
    setLoadingSessions(true)
    try {
      const res = await listSessions()
      if (res.success && res.data) {
        setSessionsList(res.data)
      }
    } finally {
      setLoadingSessions(false)
    }
  }

  async function handleRevokeSession(sessionId: string) {
    try {
      const res = await revokeSession(sessionId)
      if (res.success) {
        setSessionsList((prev) => prev.filter((s) => s.id !== sessionId))
      }
    } catch {
      // Ignored
    }
  }

  async function handleChangePasswordSubmit() {
    if (!oldPassword || !newPassword) {
      setPasswordMsg({ text: 'Vui lòng điền đầy đủ mật khẩu', isError: true })
      return
    }
    if (newPassword !== confirmPassword) {
      setPasswordMsg({ text: 'Mật khẩu xác nhận không khớp', isError: true })
      return
    }
    if (newPassword.length < 8) {
      setPasswordMsg({ text: 'Mật khẩu mới tối thiểu 8 ký tự', isError: true })
      return
    }
    setChangingPass(true)
    setPasswordMsg(null)
    try {
      const res = await changePassword({
        current_password: oldPassword,
        new_password: newPassword,
      })
      if (res.success) {
        setPasswordMsg({ text: 'Đổi mật khẩu thành công!', isError: false })
        setOldPassword('')
        setNewPassword('')
        setConfirmPassword('')
        setTimeout(() => setPasswordModalOpen(false), 1500)
      } else {
        setPasswordMsg({ text: res.message || 'Mật khẩu hiện tại không đúng', isError: true })
      }
    } catch {
      setPasswordMsg({ text: 'Lỗi kết nối máy chủ', isError: true })
    } finally {
      setChangingPass(false)
    }
  }

  async function handleDeleteAccountSubmit() {
    if (!deletePassword) {
      setDeleteError('Vui lòng nhập mật khẩu xác nhận')
      return
    }
    setDeleting(true)
    setDeleteError(null)
    try {
      const res = await deleteAccount({ password: deletePassword })
      if (res.success) {
        setDeleteModalOpen(false)
        await onLogout()
      } else {
        setDeleteError(res.message || 'Mật khẩu xác nhận không chính xác')
      }
    } catch {
      setDeleteError('Lỗi kết nối máy chủ')
    } finally {
      setDeleting(false)
    }
  }

  function copyFingerprint() {
    if (!profile.public_key_x25519) return
    void navigator.clipboard.writeText(profile.public_key_x25519)
    setCopiedKey(true)
    setTimeout(() => setCopiedKey(false), 2000)
  }

  function copyFormattedFingerprint() {
    const textToCopy = showFullFingerprint
      ? keyFingerprint.full
      : `${keyFingerprint.short} (Mã an toàn: ${keyFingerprint.safetyNumber})`
    void navigator.clipboard.writeText(textToCopy)
    setCopiedFingerprint(true)
    setTimeout(() => setCopiedFingerprint(false), 2000)
  }

  async function handleOpenExportModal() {
    setExportModalOpen(true)
    setExportError(null)
    setExportCopied(false)
    setExportPayload(null)
    setExportPassword('')
    setExportLoading(true)
    try {
      const bundle = await getActiveE2eeBundle()
      const payload = await createE2eeBackupPayload(
        bundle,
        exportProtectPassword && exportPassword.trim() ? exportPassword.trim() : undefined,
      )
      setExportPayload(payload)
    } catch (err: unknown) {
      setExportError(err instanceof Error ? err.message : 'Không thể xuất khóa E2EE')
    } finally {
      setExportLoading(false)
    }
  }

  async function handleRegenerateExport() {
    setExportError(null)
    setExportCopied(false)
    setExportLoading(true)
    try {
      const bundle = await getActiveE2eeBundle()
      const payload = await createE2eeBackupPayload(
        bundle,
        exportProtectPassword && exportPassword.trim() ? exportPassword.trim() : undefined,
      )
      setExportPayload(payload)
    } catch (err: unknown) {
      setExportError(err instanceof Error ? err.message : 'Không thể xuất khóa E2EE')
    } finally {
      setExportLoading(false)
    }
  }

  function handleCopyExportPayload() {
    if (!exportPayload) return
    void navigator.clipboard.writeText(exportPayload)
    setExportCopied(true)
    setTimeout(() => setExportCopied(false), 2500)
  }

  function handleOpenRestoreModal() {
    setRestoreModalOpen(true)
    setRestoreInput('')
    setRestorePassword('')
    setRestoreRequiresPassword(false)
    setRestoreError(null)
    setRestoreSuccess(null)
  }

  async function handleRestoreSubmit() {
    const raw = restoreInput.trim()
    if (!raw) {
      setRestoreError('Vui lòng dán chuỗi mã sao lưu E2EE')
      return
    }

    setRestoreLoading(true)
    setRestoreError(null)
    setRestoreSuccess(null)

    try {
      const parseResult = await parseE2eeBackupPayload(raw, restorePassword)
      if (!parseResult.success) {
        if (parseResult.needsPassword) {
          setRestoreRequiresPassword(true)
        }
        setRestoreError(parseResult.error)
        setRestoreLoading(false)
        return
      }

      const applyRes = await applyRestoredE2eeKey(parseResult.bundle.private_key_x25519)
      if (!applyRes.success) {
        setRestoreError(applyRes.error || 'Lỗi khôi phục khóa')
        setRestoreLoading(false)
        return
      }

      // Refresh profile to reflect new public key
      try {
        const freshProfile = await getMyProfile()
        if (freshProfile.success && freshProfile.data) {
          setProfile(freshProfile.data)
          onUserUpdated?.(freshProfile.data)
        } else if (parseResult.bundle.public_key_x25519) {
          setProfile((prev) => ({
            ...prev,
            public_key_x25519: parseResult.bundle.public_key_x25519!,
          }))
        }
      } catch {
        if (parseResult.bundle.public_key_x25519) {
          setProfile((prev) => ({
            ...prev,
            public_key_x25519: parseResult.bundle.public_key_x25519!,
          }))
        }
      }

      setRestoreSuccess(
        'Khôi phục khóa E2EE thành công! Danh tính mã hóa trên thiết bị đã được đồng bộ.',
      )
      setTimeout(() => {
        setRestoreModalOpen(false)
      }, 1600)
    } catch (err: unknown) {
      setRestoreError(err instanceof Error ? err.message : 'Lỗi xử lý khôi phục khóa')
    } finally {
      setRestoreLoading(false)
    }
  }

  function copyProfileLink() {
    const link = `soullink://user/${profile.username}`
    void navigator.clipboard.writeText(link)
    setCopiedQr(true)
    setTimeout(() => setCopiedQr(false), 2000)
  }

  const cardTheme = 'bg-slate-900 border-slate-800'

  return (
    <div className="h-full w-full overflow-y-auto bg-slate-950 text-slate-100 flex flex-col p-4 pb-20">
      <div className="w-full max-w-md mx-auto space-y-4">
        
        {/* HEADER */}
        <div className="flex items-center justify-between pb-1">
          <h1 className="text-2xl font-bold tracking-tight text-white flex items-center gap-2">
            <span>Menu</span>
          </h1>
          <button
            type="button"
            onClick={() => setProfilePageOpen(true)}
            className="p-2 rounded-xl bg-slate-800/80 hover:bg-slate-700 text-slate-300 hover:text-white transition-colors"
            title="Trang cá nhân"
          >
            <Edit3 className="w-4 h-4" />
          </button>
        </div>

        {/* 1. TOP PROFILE CARD */}
        <section
          onClick={() => setProfilePageOpen(true)}
          className={`rounded-2xl border ${cardTheme} p-4 shadow-lg flex items-center gap-4 cursor-pointer hover:border-indigo-500/50 transition-colors`}
        >
          <div className="relative">
            <div className="w-16 h-16 rounded-2xl bg-gradient-to-tr from-violet-600 via-indigo-600 to-pink-500 p-0.5 shadow-inner">
              <div className="w-full h-full rounded-[14px] bg-slate-950 flex items-center justify-center overflow-hidden">
                {profile.avatar_url ? (
                  <img
                    src={profile.avatar_url}
                    alt={profile.display_name}
                    className="w-full h-full object-cover"
                  />
                ) : (
                  <span className="text-xl font-bold text-indigo-300">
                    {profile.display_name.charAt(0).toUpperCase()}
                  </span>
                )}
              </div>
            </div>
            <span className="absolute bottom-0 right-0 w-3.5 h-3.5 rounded-full bg-emerald-500 border-2 border-slate-950" />
          </div>

          <div className="flex-1 min-w-0">
            <h2 className="text-base font-bold text-white truncate">
              {profile.display_name}
            </h2>
            <p className="text-xs text-indigo-400 font-mono truncate">
              @{profile.username}
            </p>
            {profile.mood_status ? (
              <p className="text-xs text-slate-400 mt-0.5 truncate italic">
                "{profile.mood_status}"
              </p>
            ) : (
              <p className="text-xs text-slate-500 mt-0.5">Trực tuyến</p>
            )}
          </div>

          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation()
              setProfilePageOpen(true)
            }}
            className="px-3 py-1.5 rounded-xl text-xs font-semibold bg-indigo-600/30 text-indigo-300 hover:bg-indigo-600/50 border border-indigo-500/30 transition-all shrink-0"
          >
            Hồ sơ
          </button>
        </section>

        {/* 2A. FRIENDS & CONNECTIONS BANNER */}
        <button
          type="button"
          onClick={() => setFriendsModalOpen(true)}
          className={`w-full flex items-center justify-between p-3.5 rounded-2xl border ${cardTheme} hover:border-indigo-500/40 bg-gradient-to-r from-indigo-950/40 via-slate-900 to-slate-900 transition-all text-left group`}
        >
          <div className="flex items-center gap-3">
            <div className="p-2.5 rounded-xl bg-indigo-600/20 text-indigo-400 group-hover:scale-105 transition-transform">
              <Users className="w-5 h-5" />
            </div>
            <div>
              <div className="flex items-center gap-2">
                <span className="text-xs font-bold text-white">Bạn bè & Ghép đôi</span>
                {pendingRequestsCount > 0 && (
                  <span className="px-1.5 py-0.2 rounded-full text-[10px] font-bold bg-pink-500 text-white animate-pulse">
                    {pendingRequestsCount} lời mời
                  </span>
                )}
              </div>
              <p className="text-[10px] text-slate-400">Tìm kiếm bạn bè, lời mời kết đôi & trò chuyện E2EE</p>
            </div>
          </div>
          <ChevronRight className="w-4 h-4 text-slate-500 group-hover:text-white transition-colors" />
        </button>

        {/* 2. SHORTCUTS GRID (2 COLUMNS) */}
        <div className="grid grid-cols-2 gap-3">
          {/* Couple Shortcut */}
          <button
            type="button"
            onClick={() => onSwitchTab('couple')}
            className={`flex flex-col items-start p-3.5 rounded-2xl border ${cardTheme} hover:border-rose-500/40 transition-all text-left group`}
          >
            <div className="p-2 rounded-xl bg-rose-500/15 text-rose-400 mb-2 group-hover:scale-105 transition-transform">
              <Heart className="w-5 h-5 fill-rose-500/20" />
            </div>
            <span className="text-xs font-semibold text-white">Không gian cặp đôi</span>
            <span className="text-[10px] text-slate-400">Đếm ngày & Kỷ niệm</span>
          </button>

          {/* Feed Shortcut */}
          <button
            type="button"
            onClick={() => onSwitchTab('feed')}
            className={`flex flex-col items-start p-3.5 rounded-2xl border ${cardTheme} hover:border-blue-500/40 transition-all text-left group`}
          >
            <div className="p-2 rounded-xl bg-blue-500/15 text-blue-400 mb-2 group-hover:scale-105 transition-transform">
              <FileText className="w-5 h-5" />
            </div>
            <span className="text-xs font-semibold text-white">Bài viết của tôi</span>
            <span className="text-[10px] text-slate-400">Bảng tin mạng xã hội</span>
          </button>

          {/* Block list */}
          <button
            type="button"
            onClick={() => void openBlockList()}
            className={`flex flex-col items-start p-3.5 rounded-2xl border ${cardTheme} hover:border-amber-500/40 transition-all text-left group`}
          >
            <div className="p-2 rounded-xl bg-amber-500/15 text-amber-400 mb-2 group-hover:scale-105 transition-transform">
              <ShieldAlert className="w-5 h-5" />
            </div>
            <span className="text-xs font-semibold text-white">Danh sách chặn</span>
            <span className="text-[10px] text-slate-400">Quản lý tài khoản chặn</span>
          </button>

          {/* Personal QR */}
          <button
            type="button"
            onClick={() => setQrModalOpen(true)}
            className={`flex flex-col items-start p-3.5 rounded-2xl border ${cardTheme} hover:border-violet-500/40 transition-all text-left group`}
          >
            <div className="p-2 rounded-xl bg-violet-500/15 text-violet-400 mb-2 group-hover:scale-105 transition-transform">
              <QrCode className="w-5 h-5" />
            </div>
            <span className="text-xs font-semibold text-white">Mã QR cá nhân</span>
            <span className="text-[10px] text-slate-400">Chia sẻ kết nối nhanh</span>
          </button>
        </div>

        {/* 3. SECURITY & E2EE (ACCORDION) */}
        <section className={`rounded-2xl border ${cardTheme} overflow-hidden`}>
          <button
            type="button"
            onClick={() => setOpenSecurity(!openSecurity)}
            className="w-full flex items-center justify-between p-4 text-left hover:bg-slate-800/40 transition-colors"
          >
            <div className="flex items-center gap-3">
              <div className="p-2 rounded-xl bg-indigo-500/15 text-indigo-400">
                <Lock className="w-4 h-4" />
              </div>
              <div>
                <p className="text-xs font-semibold text-white">Bảo mật & Mã hóa E2EE</p>
                <p className="text-[10px] text-slate-400">Khóa X25519, PIN, Thiết bị đăng nhập</p>
              </div>
            </div>
            {openSecurity ? (
              <ChevronDown className="w-4 h-4 text-slate-400" />
            ) : (
              <ChevronRight className="w-4 h-4 text-slate-400" />
            )}
          </button>

          {openSecurity && (
            <div className="p-4 pt-1 border-t border-slate-800/60 space-y-3">
              {/* E2EE Public Key & Fingerprint Verification */}
              <div className="p-3.5 rounded-xl bg-slate-950/70 border border-slate-800/80 space-y-2.5">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold text-white flex items-center gap-2">
                    <KeyRound className="w-4 h-4 text-indigo-400" />
                    <span>Vân tay xác thực khóa E2EE</span>
                  </span>
                  <button
                    type="button"
                    onClick={copyFormattedFingerprint}
                    className="text-[10px] text-indigo-400 hover:text-indigo-200 flex items-center gap-1 bg-indigo-500/10 px-2 py-1 rounded-lg border border-indigo-500/20 transition-colors"
                  >
                    {copiedFingerprint ? (
                      <>
                        <Check className="w-3 h-3 text-emerald-400" />
                        <span className="text-emerald-400">Đã sao chép</span>
                      </>
                    ) : (
                      <>
                        <Copy className="w-3 h-3" />
                        <span>Sao chép vân tay</span>
                      </>
                    )}
                  </button>
                </div>

                {/* Short Fingerprint Badge */}
                <div className="p-2.5 rounded-xl bg-slate-900 border border-slate-800 text-center">
                  <p className="text-[10px] text-slate-400 uppercase tracking-wider mb-1 font-semibold">
                    Mã đối chiếu rút gọn (Short Fingerprint)
                  </p>
                  <p className="text-sm sm:text-base font-bold font-mono text-indigo-300 tracking-[0.2em]">
                    {keyFingerprint.short || 'ĐANG TẢI...'}
                  </p>
                </div>

                {/* Safety Number Row */}
                <div className="flex items-center justify-between px-3 py-2 rounded-xl bg-slate-900/60 border border-slate-800/60 text-xs">
                  <span className="text-[11px] text-slate-400 flex items-center gap-1.5">
                    <ShieldCheck className="w-3.5 h-3.5 text-emerald-400" />
                    <span>Mã an toàn đối chiếu:</span>
                  </span>
                  <span className="font-mono font-bold text-emerald-400 tracking-widest text-xs">
                    {keyFingerprint.safetyNumber || '--- --- --- ---'}
                  </span>
                </div>

                <p className="text-[10px] text-slate-500 leading-relaxed">
                  💡 Đối chiếu mã đối chiếu trên với người trò chuyện để xác thực danh tính và đảm bảo kênh E2EE không bị can thiệp.
                </p>

                {/* Toggle Full Base64 Key / Full Hex View */}
                <div className="pt-1">
                  <button
                    type="button"
                    onClick={() => setShowFullFingerprint(!showFullFingerprint)}
                    className="text-[10px] text-indigo-400 hover:text-indigo-300 flex items-center gap-1 font-medium transition-colors"
                  >
                    <span>{showFullFingerprint ? 'Thu gọn chi tiết khóa' : 'Xem chi tiết khóa công khai đầy đủ'}</span>
                    <ChevronDown
                      className={`w-3 h-3 transition-transform ${showFullFingerprint ? 'rotate-180' : ''}`}
                    />
                  </button>

                  {showFullFingerprint && (
                    <div className="mt-2 space-y-2 p-2.5 rounded-xl bg-slate-900/90 border border-slate-800 text-[10px]">
                      <div>
                        <div className="flex items-center justify-between text-slate-400 mb-0.5">
                          <span>Khóa công khai (Public Key Base64):</span>
                          <button
                            type="button"
                            onClick={copyFingerprint}
                            className="text-indigo-400 hover:underline flex items-center gap-1"
                          >
                            {copiedKey ? <Check className="w-3 h-3 text-emerald-400" /> : <Copy className="w-3 h-3" />}
                            <span>{copiedKey ? 'Đã chép' : 'Chép Base64'}</span>
                          </button>
                        </div>
                        <p className="font-mono text-slate-300 break-all bg-slate-950 p-1.5 rounded-lg border border-slate-800/60">
                          {profile.public_key_x25519 || 'Đang cập nhật...'}
                        </p>
                      </div>

                      <div>
                        <p className="text-slate-400 mb-0.5">Vân tay SHA-256 đầy đủ (64-hex):</p>
                        <p className="font-mono text-slate-400 break-all bg-slate-950 p-1.5 rounded-lg border border-slate-800/60 text-[9px]">
                          {keyFingerprint.full}
                        </p>
                      </div>
                    </div>
                  )}
                </div>
              </div>

              {/* E2EE Backup & Restore Actions Card */}
              <div className="p-3.5 rounded-xl bg-slate-950/70 border border-slate-800/80 space-y-2.5">
                <div>
                  <p className="text-xs font-semibold text-white flex items-center gap-1.5">
                    <ShieldCheck className="w-4 h-4 text-emerald-400" />
                    <span>Quản lý & Sao lưu khóa E2EE</span>
                  </p>
                  <p className="text-[10px] text-slate-400 mt-0.5 leading-relaxed">
                    Khóa giải mã E2EE nằm an toàn trên thiết bị của bạn. Hãy sao lưu để phục hồi lịch sử tin nhắn khi đổi máy.
                  </p>
                </div>

                <div className="grid grid-cols-2 gap-2 pt-1">
                  <button
                    type="button"
                    onClick={() => void handleOpenExportModal()}
                    className="py-2.5 px-3 rounded-xl bg-indigo-600/20 hover:bg-indigo-600/30 text-indigo-300 hover:text-white border border-indigo-500/30 text-xs font-semibold transition-all flex items-center justify-center gap-1.5"
                  >
                    <Download className="w-3.5 h-3.5 text-indigo-400" />
                    <span>Xuất sao lưu</span>
                  </button>

                  <button
                    type="button"
                    onClick={handleOpenRestoreModal}
                    className="py-2.5 px-3 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 hover:text-white border border-slate-700 text-xs font-semibold transition-all flex items-center justify-center gap-1.5"
                  >
                    <Upload className="w-3.5 h-3.5 text-slate-400" />
                    <span>Khôi phục khóa</span>
                  </button>
                </div>
              </div>

              {/* Local PIN Lock */}
              <div className="p-3 rounded-xl bg-slate-950/70 border border-slate-800/80 space-y-2">
                <div className="flex items-center justify-between">
                  <div>
                    <p className="text-xs font-semibold text-white flex items-center gap-1.5">
                      <Lock className="w-3.5 h-3.5 text-indigo-400" />
                      <span>Khóa ứng dụng bằng mã PIN</span>
                    </p>
                    <p className="text-[10px] text-slate-400 mt-0.5">
                      {pinLockEnabled
                        ? 'Đang bật · Khóa ngay khi mở app hoặc từ nền quay lại'
                        : 'Chưa kích hoạt · Bảo vệ quyền riêng tư cục bộ trên thiết bị'}
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={handleTogglePinLock}
                    className={`w-11 h-6 flex items-center rounded-full p-1 transition-colors ${
                      pinLockEnabled ? 'bg-indigo-600 justify-end' : 'bg-slate-700 justify-start'
                    }`}
                  >
                    <span className="w-4 h-4 rounded-full bg-white shadow-sm" />
                  </button>
                </div>

                {pinLockEnabled && (
                  <div className="pt-2 border-t border-slate-800/80 flex items-center justify-between">
                    <span className="text-[10px] text-emerald-400 font-medium flex items-center gap-1">
                      <Check className="w-3 h-3" /> Đã bảo vệ bằng PIN SHA-256
                    </span>
                    <button
                      type="button"
                      onClick={() => openPinModal('change')}
                      className="px-2.5 py-1 rounded-lg text-[10px] font-semibold bg-slate-800 hover:bg-slate-700 text-indigo-300 hover:text-white transition-colors"
                    >
                      Đổi mã PIN
                    </button>
                  </div>
                )}
              </div>

              {/* Sessions button */}
              <button
                type="button"
                onClick={() => void openSessionsList()}
                className="w-full flex items-center justify-between p-2.5 rounded-xl bg-slate-800/40 hover:bg-slate-800/70 text-xs text-white transition-colors"
              >
                <div className="flex items-center gap-2">
                  <Smartphone className="w-4 h-4 text-indigo-400" />
                  <span>Quản lý thiết bị đăng nhập</span>
                </div>
                <ChevronRight className="w-3.5 h-3.5 text-slate-400" />
              </button>

              {/* Change Password button */}
              <button
                type="button"
                onClick={() => setPasswordModalOpen(true)}
                className="w-full flex items-center justify-between p-2.5 rounded-xl bg-slate-800/40 hover:bg-slate-800/70 text-xs text-white transition-colors"
              >
                <div className="flex items-center gap-2">
                  <Lock className="w-4 h-4 text-indigo-400" />
                  <span>Đổi mật khẩu tài khoản</span>
                </div>
                <ChevronRight className="w-3.5 h-3.5 text-slate-400" />
              </button>
            </div>
          )}
        </section>

        {/* 4. SYSTEM SETTINGS (ACCORDION) */}
        <section className={`rounded-2xl border ${cardTheme} overflow-hidden`}>
          <button
            type="button"
            onClick={() => setOpenSettings(!openSettings)}
            className="w-full flex items-center justify-between p-4 text-left hover:bg-slate-800/40 transition-colors"
          >
            <div className="flex items-center gap-3">
              <div className="p-2 rounded-xl bg-violet-500/15 text-violet-400">
                <Globe className="w-4 h-4" />
              </div>
              <div>
                <p className="text-xs font-semibold text-white">Cài đặt hệ thống</p>
                <p className="text-[10px] text-slate-400">Server Tunnel, Bộ nhớ đệm, Giao diện</p>
              </div>
            </div>
            {openSettings ? (
              <ChevronDown className="w-4 h-4 text-slate-400" />
            ) : (
              <ChevronRight className="w-4 h-4 text-slate-400" />
            )}
          </button>

          {openSettings && (
            <div className="p-4 pt-1 border-t border-slate-800/60 space-y-4">
              
              {/* Dynamic Server URL Configuration Card */}
              <div className="p-3.5 rounded-xl bg-slate-950/70 border border-slate-800/80 space-y-3">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2">
                    <div className="p-1.5 rounded-lg bg-indigo-500/15 text-indigo-400">
                      <Server className="w-4 h-4" />
                    </div>
                    <div>
                      <p className="text-xs font-semibold text-white">Máy chủ kết nối (Server URL)</p>
                      <p className="text-[10px] text-slate-400">Đổi backend động (Cloudflare Tunnel / Localhost)</p>
                    </div>
                  </div>
                  <span
                    className={`text-[10px] font-semibold px-2 py-0.5 rounded-full border ${
                      getCustomServerUrl()
                        ? 'bg-amber-500/10 text-amber-400 border-amber-500/30'
                        : 'bg-indigo-500/10 text-indigo-300 border-indigo-500/30'
                    }`}
                  >
                    {getCustomServerUrl() ? 'Tùy chỉnh' : 'Mặc định'}
                  </span>
                </div>

                {/* Active URL Info & Ping Trigger */}
                <div className="p-2 rounded-lg bg-slate-900 border border-slate-800 flex items-center justify-between gap-2">
                  <div className="min-w-0 flex-1">
                    <span className="text-[10px] uppercase font-bold text-slate-500 block">Đang kết nối tới:</span>
                    <span className="text-xs font-mono font-medium text-indigo-300 truncate block">
                      {getApiBaseUrl()}
                    </span>
                  </div>
                  <button
                    type="button"
                    onClick={() => void handleCheckHealth()}
                    disabled={pingingHealth}
                    className="p-1.5 px-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-300 hover:text-white transition-colors shrink-0 flex items-center gap-1.5 text-[11px] font-medium"
                    title="Kiểm tra kết nối lại"
                  >
                    <RefreshCw className={`w-3.5 h-3.5 ${pingingHealth ? 'animate-spin text-indigo-400' : ''}`} />
                    <span>Ping</span>
                  </button>
                </div>

                {/* Ping / Health Status Feedback */}
                {pingingHealth ? (
                  <div className="p-2.5 rounded-xl bg-slate-900/60 border border-slate-800 flex items-center gap-2 text-slate-400 text-xs">
                    <Activity className="w-4 h-4 animate-spin text-indigo-400" />
                    <span className="text-[11px]">Đang kiểm tra kết nối tới /health...</span>
                  </div>
                ) : healthStatus ? (
                  <div
                    className={`p-2.5 rounded-xl border flex items-center justify-between gap-2 text-xs ${
                      healthStatus.ok
                        ? 'bg-emerald-500/10 border-emerald-500/30 text-emerald-300'
                        : 'bg-rose-500/10 border-rose-500/30 text-rose-300'
                    }`}
                  >
                    <div className="flex items-center gap-2 min-w-0">
                      {healthStatus.ok ? (
                        <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0" />
                      ) : (
                        <WifiOff className="w-4 h-4 text-rose-400 shrink-0" />
                      )}
                      <div className="min-w-0">
                        <p className="font-semibold text-[11px] truncate">
                          {healthStatus.ok ? 'Máy chủ phản hồi tốt (Healthy)' : 'Mất kết nối máy chủ'}
                        </p>
                        <p className="text-[10px] opacity-80 truncate">
                          {healthStatus.ok
                            ? `Phản hồi: ${healthStatus.latencyMs}ms · HTTP ${healthStatus.status || 200}`
                            : healthStatus.error || 'Không phản hồi'}
                        </p>
                      </div>
                    </div>
                    <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-black/20 shrink-0">
                      {healthStatus.latencyMs}ms
                    </span>
                  </div>
                ) : null}

                {/* Input Field */}
                <div className="space-y-1">
                  <label className="text-[10px] text-slate-400 font-medium">
                    Nhập địa chỉ máy chủ mới:
                  </label>
                  <input
                    type="url"
                    value={serverUrlInput}
                    onChange={(e) => setServerUrlInput(e.target.value)}
                    placeholder="https://your-tunnel.trycloudflare.com"
                    className="w-full rounded-xl bg-slate-900 border border-slate-800 px-3 py-2 text-xs text-white placeholder-slate-600 focus:outline-none focus:border-indigo-500 font-mono"
                  />
                </div>

                {/* Actions: Lưu & Kết nối / Reset về mặc định */}
                <div className="flex items-center gap-2 pt-1">
                  <button
                    type="button"
                    onClick={() => void handleSaveServerUrl()}
                    className="flex-1 py-2 px-3 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold transition-colors flex items-center justify-center gap-1.5 shadow-sm min-h-[40px]"
                  >
                    <Check className="w-3.5 h-3.5" />
                    <span>Lưu & Kết nối</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleResetServerUrl()}
                    className="py-2 px-3 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-300 hover:text-white text-xs font-semibold transition-colors flex items-center justify-center gap-1.5 border border-slate-700 min-h-[40px] shrink-0"
                    title="Khôi phục địa chỉ mặc định ban đầu"
                  >
                    <RotateCcw className="w-3.5 h-3.5" />
                    <span>Reset mặc định</span>
                  </button>
                </div>

                {serverUrlSaved && (
                  <p className="text-[11px] text-emerald-400 flex items-center gap-1 mt-1 font-medium">
                    <Check className="w-3.5 h-3.5" /> Đã lưu và đồng bộ cấu hình máy chủ!
                  </p>
                )}

                <p className="text-[10px] text-slate-500 leading-relaxed">
                  💡 Thay đổi link Cloudflare Tunnel ngay trong app mà không cần build lại APK. Tự động chuyển đổi HTTP/HTTPS và WebSocket (WS/WSS).
                </p>
              </div>

              {/* Cache Management */}
              <div className="flex items-center justify-between p-3 rounded-xl bg-slate-950/70 border border-slate-800/80">
                <div className="flex items-center gap-2.5">
                  <HardDrive className="w-4 h-4 text-indigo-400" />
                  <div>
                    <p className="text-xs font-semibold text-white">Bộ nhớ đệm ảnh</p>
                    <p className="text-[10px] text-slate-400">
                      {cacheSizeMb !== null ? `${cacheSizeMb} MB đang dùng` : 'Đang tính toán...'}
                    </p>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => void handleClearCache()}
                  disabled={cacheClearing}
                  className="px-3 py-1.5 rounded-lg text-xs font-semibold bg-slate-800 hover:bg-slate-700 text-slate-200 transition-colors flex items-center gap-1.5"
                >
                  <RefreshCw className={`w-3 h-3 ${cacheClearing ? 'animate-spin' : ''}`} />
                  <span>Xóa Cache</span>
                </button>
              </div>

              {/* Theme Mode Selector (Auto / OLED Dark / Light) */}
              <div className="p-3 rounded-xl bg-slate-950/70 border border-slate-800/80 space-y-2.5">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2.5">
                    <div className="p-1.5 rounded-lg bg-indigo-500/15 text-indigo-400">
                      {themeMode === 'auto' ? (
                        <Smartphone className="w-4 h-4" />
                      ) : themeMode === 'dark' ? (
                        <Moon className="w-4 h-4" />
                      ) : (
                        <Sun className="w-4 h-4 text-amber-400" />
                      )}
                    </div>
                    <div>
                      <p className="text-xs font-semibold text-white">Chế độ giao diện</p>
                      <p className="text-[10px] text-slate-400">
                        {themeMode === 'auto'
                          ? `Tự động theo thiết bị · Hiện tại: ${resolvedTheme === 'dark' ? 'Tối OLED 🌙' : 'Sáng ☀️'}`
                          : themeMode === 'dark'
                            ? 'Cố định: Tối OLED (Pitch Black tiết kiệm pin)'
                            : 'Cố định: Sáng (Light Theme)'}
                      </p>
                    </div>
                  </div>
                  {themeMode === 'auto' && (
                    <span className="text-[10px] font-semibold px-2 py-0.5 rounded-full bg-emerald-500/10 text-emerald-400 border border-emerald-500/20">
                      Auto
                    </span>
                  )}
                </div>

                {/* 3-Way Segmented Switch */}
                <div className="grid grid-cols-3 gap-1.5 p-1 rounded-xl bg-slate-900 border border-slate-800">
                  <button
                    type="button"
                    onClick={() => setThemeMode('auto')}
                    className={`py-2 px-1.5 rounded-lg text-xs font-medium flex flex-col items-center justify-center gap-1 transition-all ${
                      themeMode === 'auto'
                        ? 'bg-indigo-600 text-white shadow-sm'
                        : 'text-slate-400 hover:text-slate-200 hover:bg-slate-800/50'
                    }`}
                  >
                    <Smartphone className="w-3.5 h-3.5" />
                    <span className="text-[11px] leading-none">Tự động</span>
                    <span className="text-[9px] opacity-75">Hệ thống</span>
                  </button>

                  <button
                    type="button"
                    onClick={() => setThemeMode('dark')}
                    className={`py-2 px-1.5 rounded-lg text-xs font-medium flex flex-col items-center justify-center gap-1 transition-all ${
                      themeMode === 'dark'
                        ? 'bg-indigo-600 text-white shadow-sm'
                        : 'text-slate-400 hover:text-slate-200 hover:bg-slate-800/50'
                    }`}
                  >
                    <Moon className="w-3.5 h-3.5" />
                    <span className="text-[11px] leading-none">Tối OLED</span>
                    <span className="text-[9px] opacity-75">#000000</span>
                  </button>

                  <button
                    type="button"
                    onClick={() => setThemeMode('light')}
                    className={`py-2 px-1.5 rounded-lg text-xs font-medium flex flex-col items-center justify-center gap-1 transition-all ${
                      themeMode === 'light'
                        ? 'bg-indigo-600 text-white shadow-sm'
                        : 'text-slate-400 hover:text-slate-200 hover:bg-slate-800/50'
                    }`}
                  >
                    <Sun className="w-3.5 h-3.5" />
                    <span className="text-[11px] leading-none">Sáng</span>
                    <span className="text-[9px] opacity-75">Light</span>
                  </button>
                </div>

                <p className="text-[10px] text-slate-500 leading-relaxed">
                  {resolvedTheme === 'dark'
                    ? '💡 Chế độ Tối OLED sử dụng màu đen thuần túy (#000000), tắt hoàn toàn các bóng đèn LED trên màn hình AMOLED để tiết kiệm pin tối đa.'
                    : '☀️ Chế độ Sáng sử dụng nền trắng trang nhã và chữ tương phản cao, tối ưu khi dùng ngoài trời hoặc nơi nhiều ánh sáng.'}
                </p>
              </div>

            </div>
          )}
        </section>

        {/* 5. LOGOUT & DELETE ACCOUNT */}
        <div className="space-y-2 pt-2">
          <button
            type="button"
            onClick={() => void onLogout()}
            className="w-full py-3 px-4 rounded-2xl bg-rose-600/15 hover:bg-rose-600/25 border border-rose-500/30 text-rose-300 font-semibold text-xs transition-colors flex items-center justify-center gap-2"
          >
            <LogOut className="w-4 h-4" />
            <span>Đăng xuất khỏi thiết bị này</span>
          </button>

          <div className="text-center pt-1">
            <button
              type="button"
              onClick={() => setDeleteModalOpen(true)}
              className="text-[11px] text-slate-500 hover:text-rose-400 transition-colors"
            >
              Tùy chọn xóa vĩnh viễn tài khoản
            </button>
          </div>
        </div>

      </div>

      {/* ======================================================== */}
      {/* MODAL: EDIT PROFILE */}
      {/* ======================================================== */}
      {editProfileOpen && (
        <div className="fixed inset-0 z-50 bg-black/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl border border-slate-800 bg-slate-900 p-5 shadow-2xl space-y-4">
            <div className="flex items-center justify-between pb-2 border-b border-slate-800">
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <Edit3 className="w-4 h-4 text-indigo-400" />
                <span>Chỉnh sửa hồ sơ</span>
              </h3>
              <button
                type="button"
                onClick={() => setEditProfileOpen(false)}
                className="text-slate-400 hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="space-y-3">
              <div>
                <label className="text-[11px] font-semibold text-slate-300">Tên hiển thị</label>
                <input
                  type="text"
                  value={editDisplayName}
                  onChange={(e) => setEditDisplayName(e.target.value)}
                  maxLength={64}
                  className="w-full mt-1 rounded-xl bg-slate-950 border border-slate-800 px-3 py-2 text-xs text-white focus:outline-none focus:border-indigo-500"
                />
              </div>

              <div>
                <label className="text-[11px] font-semibold text-slate-300">Tâm trạng (Status)</label>
                <input
                  type="text"
                  value={editMood}
                  onChange={(e) => setEditMood(e.target.value)}
                  placeholder="Ví dụ: Đang bận, Hạnh phúc..."
                  maxLength={64}
                  className="w-full mt-1 rounded-xl bg-slate-950 border border-slate-800 px-3 py-2 text-xs text-white focus:outline-none focus:border-indigo-500"
                />
              </div>

              <div>
                <label className="text-[11px] font-semibold text-slate-300">Tiểu sử (Bio)</label>
                <textarea
                  value={editBio}
                  onChange={(e) => setEditBio(e.target.value)}
                  placeholder="Viết đôi dòng giới thiệu về bạn..."
                  rows={3}
                  maxLength={256}
                  className="w-full mt-1 rounded-xl bg-slate-950 border border-slate-800 px-3 py-2 text-xs text-white focus:outline-none focus:border-indigo-500"
                />
              </div>
            </div>

            <div className="flex gap-2 pt-2">
              <button
                type="button"
                onClick={() => setEditProfileOpen(false)}
                className="flex-1 py-2 rounded-xl bg-slate-800 text-xs font-semibold text-slate-300 hover:bg-slate-700 transition-colors"
              >
                Hủy
              </button>
              <button
                type="button"
                onClick={() => void handleSaveProfile()}
                disabled={profileSaving}
                className="flex-1 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-xs font-semibold text-white transition-colors"
              >
                {profileSaving ? 'Đang lưu...' : 'Lưu thay đổi'}
              </button>
            </div>
          </div>
        </div>
      )}


      {/* ======================================================== */}
      {/* MODAL: QR CODE CÁ NHÂN */}
      {/* ======================================================== */}
      {qrModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-xs rounded-2xl border border-slate-800 bg-slate-900 p-6 shadow-2xl text-center space-y-4">
            <div className="flex justify-end">
              <button
                type="button"
                onClick={() => setQrModalOpen(false)}
                className="text-slate-400 hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="w-20 h-20 mx-auto rounded-2xl bg-indigo-600/20 border border-indigo-500/30 flex items-center justify-center text-indigo-400">
              <QrCode className="w-12 h-12" />
            </div>

            <div>
              <h3 className="text-base font-bold text-white">{profile.display_name}</h3>
              <p className="text-xs text-indigo-400 font-mono">@{profile.username}</p>
            </div>

            <p className="text-[11px] text-slate-400 leading-relaxed">
              Quét mã hoặc chia sẻ liên kết trực tiếp để kết bạn và bắt đầu trò chuyện E2EE.
            </p>

            <button
              type="button"
              onClick={copyProfileLink}
              className="w-full py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-xs font-semibold text-white transition-colors flex items-center justify-center gap-1.5"
            >
              {copiedQr ? <Check className="w-4 h-4" /> : <Copy className="w-4 h-4" />}
              <span>{copiedQr ? 'Đã sao chép link' : 'Sao chép liên kết'}</span>
            </button>
          </div>
        </div>
      )}

      {/* ======================================================== */}
      {/* MODAL: DANH SÁCH CHẶN */}
      {/* ======================================================== */}
      {blockModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl border border-slate-800 bg-slate-900 p-5 shadow-2xl space-y-4 max-h-[80vh] flex flex-col">
            <div className="flex items-center justify-between pb-2 border-b border-slate-800">
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <ShieldAlert className="w-4 h-4 text-amber-400" />
                <span>Danh sách chặn</span>
              </h3>
              <button
                type="button"
                onClick={() => setBlockModalOpen(false)}
                className="text-slate-400 hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="flex-1 overflow-y-auto space-y-2 pr-1">
              {loadingBlocks ? (
                <p className="text-center text-xs text-slate-500 py-6">Đang tải danh sách...</p>
              ) : blockedUsers.length === 0 ? (
                <p className="text-center text-xs text-slate-500 py-6">Chưa có người dùng nào bị chặn</p>
              ) : (
                blockedUsers.map((u) => (
                  <div
                    key={u.id}
                    className="flex items-center justify-between p-2.5 rounded-xl bg-slate-950/70 border border-slate-800"
                  >
                    <div>
                      <p className="text-xs font-semibold text-white">{u.display_name}</p>
                      <p className="text-[10px] text-slate-400 font-mono">@{u.username}</p>
                    </div>
                    <button
                      type="button"
                      onClick={() => void handleUnblock(u.id)}
                      className="px-2.5 py-1 rounded-lg text-xs font-semibold bg-slate-800 hover:bg-slate-700 text-rose-300 transition-colors"
                    >
                      Bỏ chặn
                    </button>
                  </div>
                ))
              )}
            </div>
          </div>
        </div>
      )}


      {/* ======================================================== */}
      {/* MODAL: SESSIONS LIST */}
      {/* ======================================================== */}
      {sessionsModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl border border-slate-800 bg-slate-900 p-5 shadow-2xl space-y-4 max-h-[80vh] flex flex-col">
            <div className="flex items-center justify-between pb-2 border-b border-slate-800">
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <Smartphone className="w-4 h-4 text-indigo-400" />
                <span>Thiết bị đăng nhập</span>
              </h3>
              <button
                type="button"
                onClick={() => setSessionsModalOpen(false)}
                className="text-slate-400 hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="flex-1 overflow-y-auto space-y-2.5 pr-1">
              {loadingSessions ? (
                <p className="text-center text-xs text-slate-500 py-6">Đang tải thiết bị...</p>
              ) : sessionsList.length === 0 ? (
                <p className="text-center text-xs text-slate-500 py-6">Không có phiên nào</p>
              ) : (
                sessionsList.map((s) => (
                  <div
                    key={s.id}
                    className="p-3 rounded-xl bg-slate-950/70 border border-slate-800 space-y-1.5"
                  >
                    <div className="flex items-center justify-between">
                      <span className="text-xs font-semibold text-white flex items-center gap-1.5">
                        <Smartphone className="w-3.5 h-3.5 text-indigo-400" />
                        {s.device_model || 'Thiết bị di động'}
                      </span>
                      {s.is_current ? (
                        <span className="text-[10px] font-bold text-emerald-400 bg-emerald-500/10 px-2 py-0.5 rounded-full border border-emerald-500/20">
                          Thiết bị này
                        </span>
                      ) : (
                        <button
                          type="button"
                          onClick={() => void handleRevokeSession(s.id)}
                          className="text-[10px] font-semibold text-rose-400 hover:text-rose-300"
                        >
                          Thu hồi
                        </button>
                      )}
                    </div>
                    <p className="text-[10px] font-mono text-slate-500 truncate">
                      Device ID: {s.device_id}
                    </p>
                  </div>
                ))
              )}
            </div>
          </div>
        </div>
      )}


      {/* ======================================================== */}
      {/* MODAL: CHANGE PASSWORD */}
      {/* ======================================================== */}
      {passwordModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl border border-slate-800 bg-slate-900 p-5 shadow-2xl space-y-4">
            <div className="flex items-center justify-between pb-2 border-b border-slate-800">
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <Lock className="w-4 h-4 text-indigo-400" />
                <span>Đổi mật khẩu</span>
              </h3>
              <button
                type="button"
                onClick={() => setPasswordModalOpen(false)}
                className="text-slate-400 hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="space-y-3">
              <div>
                <label className="text-[11px] font-semibold text-slate-300">Mật khẩu hiện tại</label>
                <div className="relative mt-1">
                  <input
                    type={showPassword ? 'text' : 'password'}
                    value={oldPassword}
                    onChange={(e) => setOldPassword(e.target.value)}
                    className="w-full rounded-xl bg-slate-950 border border-slate-800 px-3 py-2 text-xs text-white focus:outline-none focus:border-indigo-500 pr-9"
                  />
                  <button
                    type="button"
                    onClick={() => setShowPassword(!showPassword)}
                    className="absolute right-2.5 top-2.5 text-slate-400"
                  >
                    {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                  </button>
                </div>
              </div>

              <div>
                <label className="text-[11px] font-semibold text-slate-300">Mật khẩu mới (Tối thiểu 8 ký tự)</label>
                <input
                  type={showPassword ? 'text' : 'password'}
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  className="w-full mt-1 rounded-xl bg-slate-950 border border-slate-800 px-3 py-2 text-xs text-white focus:outline-none focus:border-indigo-500"
                />
              </div>

              <div>
                <label className="text-[11px] font-semibold text-slate-300">Xác nhận mật khẩu mới</label>
                <input
                  type={showPassword ? 'text' : 'password'}
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  className="w-full mt-1 rounded-xl bg-slate-950 border border-slate-800 px-3 py-2 text-xs text-white focus:outline-none focus:border-indigo-500"
                />
              </div>

              {passwordMsg && (
                <p className={`text-xs ${passwordMsg.isError ? 'text-rose-400' : 'text-emerald-400'}`}>
                  {passwordMsg.text}
                </p>
              )}
            </div>

            <div className="flex gap-2 pt-2">
              <button
                type="button"
                onClick={() => setPasswordModalOpen(false)}
                className="flex-1 py-2 rounded-xl bg-slate-800 text-xs font-semibold text-slate-300 hover:bg-slate-700 transition-colors"
              >
                Hủy
              </button>
              <button
                type="button"
                onClick={() => void handleChangePasswordSubmit()}
                disabled={changingPass}
                className="flex-1 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-xs font-semibold text-white transition-colors"
              >
                {changingPass ? 'Đang lưu...' : 'Xác nhận'}
              </button>
            </div>
          </div>
        </div>
      )}


      {/* ======================================================== */}
      {/* MODAL: DELETE ACCOUNT */}
      {/* ======================================================== */}
      {deleteModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/85 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl border border-rose-500/40 bg-slate-900 p-5 shadow-2xl space-y-4">
            <div className="flex items-center gap-3 text-rose-400">
              <div className="p-2 rounded-xl bg-rose-500/15">
                <AlertTriangle className="w-6 h-6" />
              </div>
              <div>
                <h3 className="text-sm font-bold text-white">Xóa vĩnh viễn tài khoản</h3>
                <p className="text-[10px] text-rose-300">Hành động này không thể đảo ngược!</p>
              </div>
            </div>

            <p className="text-xs text-slate-300 leading-relaxed">
              Toàn bộ dữ liệu tin nhắn E2EE, không gian cặp đôi, bài viết mạng xã hội và khóa danh tính của bạn sẽ bị hủy vĩnh viễn trên máy chủ.
            </p>

            <div>
              <label className="text-[11px] font-semibold text-slate-300">Nhập mật khẩu của bạn để xác nhận</label>
              <input
                type="password"
                value={deletePassword}
                onChange={(e) => setDeletePassword(e.target.value)}
                placeholder="Mật khẩu tài khoản"
                className="w-full mt-1 rounded-xl bg-slate-950 border border-slate-800 px-3 py-2 text-xs text-white focus:outline-none focus:border-rose-500"
              />
              {deleteError && (
                <p className="text-xs text-rose-400 mt-1">{deleteError}</p>
              )}
            </div>

            <div className="flex gap-2 pt-2">
              <button
                type="button"
                onClick={() => setDeleteModalOpen(false)}
                className="flex-1 py-2 rounded-xl bg-slate-800 text-xs font-semibold text-slate-300 hover:bg-slate-700 transition-colors"
              >
                Hủy bỏ
              </button>
              <button
                type="button"
                onClick={() => void handleDeleteAccountSubmit()}
                disabled={deleting}
                className="flex-1 py-2 rounded-xl bg-rose-600 hover:bg-rose-500 text-xs font-semibold text-white transition-colors"
              >
                {deleting ? 'Đang xóa...' : 'Xóa vĩnh viễn'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* ======================================================== */}
      {/* MODAL: SETUP / CHANGE / DISABLE PIN LOCK */}
      {/* ======================================================== */}
      {pinModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl border border-slate-800 bg-slate-900 p-5 shadow-2xl space-y-4">
            <div className="flex items-center justify-between pb-2 border-b border-slate-800">
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <Lock className="w-4 h-4 text-indigo-400" />
                <span>
                  {pinModalMode === 'setup'
                    ? 'Thiết lập mã PIN ứng dụng'
                    : pinModalMode === 'change'
                      ? 'Đổi mã PIN ứng dụng'
                      : 'Tắt khóa mã PIN'}
                </span>
              </h3>
              <button
                type="button"
                onClick={() => setPinModalOpen(false)}
                className="text-slate-400 hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <p className="text-xs text-slate-400 leading-relaxed">
              {pinModalMode === 'setup'
                ? 'Nhập mã PIN từ 4 đến 6 chữ số để bảo vệ ứng dụng khi khởi động hoặc quay lại từ màn hình nền.'
                : pinModalMode === 'change'
                  ? 'Nhập mã PIN hiện tại của bạn và thiết lập mã PIN mới.'
                  : 'Vui lòng nhập mã PIN hiện tại để xác nhận tắt tính năng bảo vệ ứng dụng.'}
            </p>

            <div className="space-y-3">
              {(pinModalMode === 'change' || pinModalMode === 'disable') && (
                <div>
                  <label className="text-[11px] font-semibold text-slate-300">
                    Mã PIN hiện tại
                  </label>
                  <input
                    type="password"
                    inputMode="numeric"
                    pattern="[0-9]*"
                    maxLength={6}
                    value={currentPinInput}
                    onChange={(e) => setCurrentPinInput(e.target.value.replace(/\D/g, ''))}
                    placeholder="Nhập 4-6 chữ số"
                    className="w-full mt-1 rounded-xl bg-slate-950 border border-slate-800 px-3 py-2 text-xs text-white tracking-[0.25em] font-mono text-center focus:outline-none focus:border-indigo-500"
                  />
                </div>
              )}

              {(pinModalMode === 'setup' || pinModalMode === 'change') && (
                <>
                  <div>
                    <label className="text-[11px] font-semibold text-slate-300">
                      Mã PIN mới (4 - 6 số)
                    </label>
                    <input
                      type="password"
                      inputMode="numeric"
                      pattern="[0-9]*"
                      maxLength={6}
                      value={newPinInput}
                      onChange={(e) => setNewPinInput(e.target.value.replace(/\D/g, ''))}
                      placeholder="••••••"
                      className="w-full mt-1 rounded-xl bg-slate-950 border border-slate-800 px-3 py-2 text-xs text-white tracking-[0.25em] font-mono text-center focus:outline-none focus:border-indigo-500"
                    />
                  </div>

                  <div>
                    <label className="text-[11px] font-semibold text-slate-300">
                      Xác nhận mã PIN mới
                    </label>
                    <input
                      type="password"
                      inputMode="numeric"
                      pattern="[0-9]*"
                      maxLength={6}
                      value={confirmPinInput}
                      onChange={(e) => setConfirmPinInput(e.target.value.replace(/\D/g, ''))}
                      placeholder="••••••"
                      className="w-full mt-1 rounded-xl bg-slate-950 border border-slate-800 px-3 py-2 text-xs text-white tracking-[0.25em] font-mono text-center focus:outline-none focus:border-indigo-500"
                    />
                  </div>
                </>
              )}

              {pinModalError && (
                <p className="text-xs text-rose-400 font-medium">{pinModalError}</p>
              )}

              {pinModalSuccess && (
                <p className="text-xs text-emerald-400 font-medium flex items-center gap-1">
                  <Check className="w-3.5 h-3.5" />
                  <span>{pinModalSuccess}</span>
                </p>
              )}
            </div>

            <div className="flex gap-2 pt-2">
              <button
                type="button"
                onClick={() => setPinModalOpen(false)}
                className="flex-1 py-2 rounded-xl bg-slate-800 text-xs font-semibold text-slate-300 hover:bg-slate-700 transition-colors"
              >
                Hủy bỏ
              </button>
              <button
                type="button"
                onClick={() => void handlePinModalSubmit()}
                disabled={pinModalSaving}
                className={`flex-1 py-2 rounded-xl text-xs font-semibold text-white transition-colors flex items-center justify-center gap-1.5 ${
                  pinModalMode === 'disable'
                    ? 'bg-rose-600 hover:bg-rose-500'
                    : 'bg-indigo-600 hover:bg-indigo-500'
                } disabled:opacity-50`}
              >
                {pinModalSaving
                  ? 'Đang xử lý...'
                  : pinModalMode === 'disable'
                    ? 'Tắt mã PIN'
                    : 'Lưu mã PIN'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* ======================================================== */}
      {/* MODAL: EXPORT E2EE BACKUP */}
      {/* ======================================================== */}
      {exportModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl border border-slate-800 bg-slate-900 p-5 shadow-2xl space-y-4 max-h-[90vh] flex flex-col">
            <div className="flex items-center justify-between pb-2 border-b border-slate-800">
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <Download className="w-4 h-4 text-indigo-400" />
                <span>Xuất mã sao lưu khóa E2EE</span>
              </h3>
              <button
                type="button"
                onClick={() => setExportModalOpen(false)}
                className="text-slate-400 hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="overflow-y-auto space-y-3 pr-0.5">
              {/* Security Warning Alert */}
              <div className="p-3 rounded-xl bg-amber-500/10 border border-amber-500/30 text-amber-300 space-y-1">
                <div className="flex items-center gap-1.5 font-bold text-xs">
                  <AlertTriangle className="w-4 h-4 text-amber-400 shrink-0" />
                  <span>Cảnh báo bảo mật quan trọng</span>
                </div>
                <p className="text-[11px] text-amber-200/90 leading-relaxed">
                  Mã sao lưu này chứa khóa riêng tư (Private Key) dùng để giải mã mọi tin nhắn bí mật của bạn. Tuyệt đối không chia sẻ cho người khác.
                </p>
              </div>

              {/* Password Protection Option */}
              <div className="p-3 rounded-xl bg-slate-950/70 border border-slate-800/80 space-y-2">
                <label className="flex items-center justify-between cursor-pointer">
                  <span className="text-xs font-semibold text-white">
                    Mã hóa bằng mật khẩu (Khuyến nghị)
                  </span>
                  <input
                    type="checkbox"
                    checked={exportProtectPassword}
                    onChange={(e) => {
                      setExportProtectPassword(e.target.checked)
                      setExportPayload(null)
                    }}
                    className="w-4 h-4 rounded text-indigo-600 focus:ring-indigo-500"
                  />
                </label>

                {exportProtectPassword && (
                  <div className="space-y-1.5 pt-1">
                    <p className="text-[10px] text-slate-400">
                      Sử dụng chuẩn mã hóa AES-GCM 256-bit + PBKDF2 (100.000 vòng) để bảo vệ chuỗi sao lưu.
                    </p>
                    <div className="flex gap-2">
                      <input
                        type="password"
                        value={exportPassword}
                        onChange={(e) => {
                          setExportPassword(e.target.value)
                          setExportPayload(null)
                        }}
                        placeholder="Nhập mật khẩu sao lưu..."
                        className="flex-1 rounded-xl bg-slate-900 border border-slate-800 px-3 py-2 text-xs text-white focus:outline-none focus:border-indigo-500"
                      />
                      <button
                        type="button"
                        onClick={() => void handleRegenerateExport()}
                        disabled={exportLoading || (exportProtectPassword && !exportPassword.trim())}
                        className="px-3 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 text-xs font-semibold text-white transition-colors shrink-0"
                      >
                        Khóa
                      </button>
                    </div>
                  </div>
                )}
              </div>

              {/* Export Payload Output */}
              <div>
                <div className="flex items-center justify-between mb-1">
                  <label className="text-[11px] font-semibold text-slate-300">
                    Chuỗi mã sao lưu E2EE (Base64)
                  </label>
                  {exportPayload && (
                    <span className="text-[10px] text-emerald-400 flex items-center gap-1">
                      <Check className="w-3 h-3" /> Đã đóng gói
                    </span>
                  )}
                </div>

                {exportLoading ? (
                  <div className="p-6 rounded-xl bg-slate-950 border border-slate-800 text-center text-xs text-slate-400">
                    <RefreshCw className="w-4 h-4 animate-spin mx-auto mb-1 text-indigo-400" />
                    Đang trích xuất và mã hóa khóa an toàn...
                  </div>
                ) : exportPayload ? (
                  <textarea
                    readOnly
                    rows={4}
                    value={exportPayload}
                    onClick={(e) => (e.target as HTMLTextAreaElement).select()}
                    className="w-full rounded-xl bg-slate-950 border border-slate-800 p-2.5 text-[10px] font-mono text-indigo-300 focus:outline-none focus:border-indigo-500 break-all select-all resize-none"
                  />
                ) : (
                  <div className="p-4 rounded-xl bg-slate-950 border border-slate-800 text-center text-xs text-slate-500">
                    Bấm &quot;Tạo mã sao lưu&quot; bên dưới để tạo chuỗi xuất.
                  </div>
                )}
              </div>

              {exportError && (
                <p className="text-xs text-rose-400 font-medium">{exportError}</p>
              )}
            </div>

            <div className="flex gap-2 pt-2 border-t border-slate-800">
              <button
                type="button"
                onClick={() => setExportModalOpen(false)}
                className="flex-1 py-2.5 rounded-xl bg-slate-800 text-xs font-semibold text-slate-300 hover:bg-slate-700 transition-colors"
              >
                Đóng
              </button>
              {exportPayload ? (
                <button
                  type="button"
                  onClick={handleCopyExportPayload}
                  className="flex-1 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-xs font-semibold text-white transition-colors flex items-center justify-center gap-1.5"
                >
                  {exportCopied ? (
                    <>
                      <Check className="w-4 h-4 text-emerald-300" />
                      <span>Đã sao chép!</span>
                    </>
                  ) : (
                    <>
                      <Copy className="w-4 h-4" />
                      <span>Sao chép mã</span>
                    </>
                  )}
                </button>
              ) : (
                <button
                  type="button"
                  onClick={() => void handleRegenerateExport()}
                  disabled={exportLoading || (exportProtectPassword && !exportPassword.trim())}
                  className="flex-1 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 text-xs font-semibold text-white transition-colors"
                >
                  Tạo mã sao lưu
                </button>
              )}
            </div>
          </div>
        </div>
      )}

      {/* ======================================================== */}
      {/* MODAL: RESTORE E2EE KEY */}
      {/* ======================================================== */}
      {restoreModalOpen && (
        <div className="fixed inset-0 z-50 bg-black/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl border border-slate-800 bg-slate-900 p-5 shadow-2xl space-y-4 max-h-[90vh] flex flex-col">
            <div className="flex items-center justify-between pb-2 border-b border-slate-800">
              <h3 className="text-sm font-bold text-white flex items-center gap-2">
                <Upload className="w-4 h-4 text-indigo-400" />
                <span>Khôi phục khóa E2EE</span>
              </h3>
              <button
                type="button"
                onClick={() => setRestoreModalOpen(false)}
                className="text-slate-400 hover:text-white"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="overflow-y-auto space-y-3 pr-0.5">
              {/* Caution Notice */}
              <div className="p-3 rounded-xl bg-rose-500/10 border border-rose-500/30 text-rose-300 space-y-1">
                <div className="flex items-center gap-1.5 font-bold text-xs">
                  <AlertTriangle className="w-4 h-4 text-rose-400 shrink-0" />
                  <span>Lưu ý khi khôi phục</span>
                </div>
                <p className="text-[11px] text-rose-200/90 leading-relaxed">
                  Hành động này sẽ ghi đè khóa E2EE hiện tại trên thiết bị và đồng bộ danh tính mã hóa mới với máy chủ.
                </p>
              </div>

              {/* Input for Backup String */}
              <div>
                <label className="text-[11px] font-semibold text-slate-300">
                  Dán chuỗi mã sao lưu E2EE (SOULLINK:E2EE:v1:...)
                </label>
                <textarea
                  rows={4}
                  value={restoreInput}
                  onChange={(e) => {
                    setRestoreInput(e.target.value)
                    setRestoreError(null)
                  }}
                  placeholder="Dán chuỗi mã sao lưu hoặc chuỗi Base64 vào đây..."
                  className="w-full mt-1 rounded-xl bg-slate-950 border border-slate-800 p-2.5 text-xs font-mono text-white focus:outline-none focus:border-indigo-500 break-all resize-none"
                />
              </div>

              {/* Password Input for Encrypted Backup */}
              <div>
                <label className="text-[11px] font-semibold text-slate-300 flex items-center justify-between">
                  <span>Mật khẩu giải mã sao lưu</span>
                  <span className="text-[10px] text-slate-500">(nếu đã đặt mật khẩu)</span>
                </label>
                <input
                  type="password"
                  value={restorePassword}
                  onChange={(e) => {
                    setRestorePassword(e.target.value)
                    setRestoreError(null)
                  }}
                  placeholder="Nhập mật khẩu sao lưu đã tạo..."
                  className={`w-full mt-1 rounded-xl bg-slate-950 border px-3 py-2 text-xs text-white focus:outline-none ${
                    restoreRequiresPassword ? 'border-amber-500' : 'border-slate-800 focus:border-indigo-500'
                  }`}
                />
              </div>

              {restoreError && (
                <p className="text-xs text-rose-400 font-medium leading-relaxed bg-rose-500/10 p-2.5 rounded-xl border border-rose-500/20">
                  {restoreError}
                </p>
              )}

              {restoreSuccess && (
                <p className="text-xs text-emerald-400 font-medium leading-relaxed bg-emerald-500/10 p-2.5 rounded-xl border border-emerald-500/20 flex items-center gap-1.5">
                  <Check className="w-4 h-4 text-emerald-400 shrink-0" />
                  <span>{restoreSuccess}</span>
                </p>
              )}
            </div>

            <div className="flex gap-2 pt-2 border-t border-slate-800">
              <button
                type="button"
                onClick={() => setRestoreModalOpen(false)}
                className="flex-1 py-2.5 rounded-xl bg-slate-800 text-xs font-semibold text-slate-300 hover:bg-slate-700 transition-colors"
              >
                Hủy bỏ
              </button>
              <button
                type="button"
                onClick={() => void handleRestoreSubmit()}
                disabled={restoreLoading || !restoreInput.trim()}
                className="flex-1 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 text-xs font-semibold text-white transition-colors flex items-center justify-center gap-1.5"
              >
                {restoreLoading ? (
                  <>
                    <RefreshCw className="w-3.5 h-3.5 animate-spin" />
                    <span>Đang khôi phục...</span>
                  </>
                ) : (
                  <span>Khôi phục & Đồng bộ</span>
                )}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Friends & Pairing Modal */}
      <FriendsModal
        isOpen={friendsModalOpen}
        onClose={() => setFriendsModalOpen(false)}
        currentUserId={profile.id}
        initialTab="search"
        onOpenChat={(_peer) => {
          setFriendsModalOpen(false)
          onSwitchTab('chat')
        }}
        isLowEnd={_isLowEnd}
      />

      {/* Modern Profile Page */}
      {profilePageOpen && (
        <ProfilePage
          currentUser={profile}
          onClose={() => setProfilePageOpen(false)}
          onUserUpdated={(updated) => {
            setProfile(updated)
            onUserUpdated?.(updated)
          }}
          isLowEnd={_isLowEnd}
        />
      )}
    </div>
  )
}
export default MenuScreen
