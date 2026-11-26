import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import { useVirtualizer } from '@tanstack/react-virtual'
import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ChangeEvent,
  type FormEvent,
} from 'react'
import {
  breakupCouple,
  createCouple,
  createCoupleMemory,
  deleteSharedMemory,
  getCoupleStatus,
  joinCouple,
  listCoupleMemories,
  updateCoupleSettings,
} from '../lib/tauriApi'
import type {
  ClientCoupleStatus,
  DecryptedCoupleMemory,
} from '../types/couple'
import type { UserProfile } from '../types/session'
import { CachedMediaImage } from './CachedMediaImage'
import { AnniversaryWidget } from './AnniversaryWidget'
import { MoodPickerBar, PartnerMoodBubble } from './MoodStatus'

interface CoupleScreenProps {
  currentUser: UserProfile
  isLowEnd?: boolean
}

function getInitials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean)
  if (parts.length === 0) return '?'
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase()
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase()
}

function toLocalDateInputValue(iso: string): string {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) {
    return new Date().toISOString().slice(0, 10)
  }
  return date.toISOString().slice(0, 10)
}

export function CoupleScreen({
  currentUser,
  isLowEnd = false,
}: CoupleScreenProps) {
  const [status, setStatus] = useState<ClientCoupleStatus | null>(null)
  const [loading, setLoading] = useState(true)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  // Create / Join forms (State 1)
  const [createTitle, setCreateTitle] = useState('Bên nhau')
  const [createDate, setCreateDate] = useState(() =>
    new Date().toISOString().slice(0, 10),
  )
  const [joinCode, setJoinCode] = useState('')
  const [copiedCode, setCopiedCode] = useState(false)
  const [submitting, setSubmitting] = useState(false)

  // Memories & Album (State 2)
  const [memories, setMemories] = useState<DecryptedCoupleMemory[]>([])
  const [nextBeforeDate, setNextBeforeDate] = useState<string | undefined>(
    undefined,
  )
  const [nextBefore, setNextBefore] = useState<string | undefined>(undefined)
  const [hasMore, setHasMore] = useState(false)
  const [loadingMemories, setLoadingMemories] = useState(false)
  const [revealedIds, setRevealedIds] = useState<Record<string, boolean>>({})

  // View mode, filter & Lightbox
  const [viewMode, setViewMode] = useState<'grid' | 'timeline'>('grid')
  const [filter, setFilter] = useState<'all' | 'photos' | 'notes'>('all')
  const [selectedMemory, setSelectedMemory] = useState<DecryptedCoupleMemory | null>(null)

  // Modals (Add Memory, Settings, Breakup, Sensitive confirm)
  const [showMemoryModal, setShowMemoryModal] = useState(false)
  const [memTitle, setMemTitle] = useState('')
  const [memNote, setMemNote] = useState('')
  const [memDate, setMemDate] = useState(() =>
    new Date().toISOString().slice(0, 10),
  )
  const [memImageBytes, setMemImageBytes] = useState<number[] | undefined>(
    undefined,
  )
  const [memImageName, setMemImageName] = useState<string | null>(null)
  const [memPreviewUrl, setMemPreviewUrl] = useState<string | null>(null)
  const [pendingSensitiveReason, setPendingSensitiveReason] = useState<
    string | null
  >(null)

  const [showSettingsModal, setShowSettingsModal] = useState(false)
  const [editTitle, setEditTitle] = useState('')
  const [editDate, setEditDate] = useState('')
  const [showBreakupConfirm, setShowBreakupConfirm] = useState(false)

  const timelineParentRef = useRef<HTMLDivElement | null>(null)
  const fileInputRef = useRef<HTMLInputElement | null>(null)

  const loadMemories = useCallback(
    async (
      partnerPubKey: string,
      cursor?: { beforeDate?: string; before?: string },
      append = false,
    ) => {
      setLoadingMemories(true)
      try {
        const resp = await listCoupleMemories({
          partnerPublicKeyX25519: partnerPubKey,
          beforeDate: cursor?.beforeDate,
          before: cursor?.before,
          limit: 30,
        })
        if (resp.success && resp.data) {
          const page = resp.data
          setMemories((prev) => {
            if (!append) return page.memories
            const seen = new Set(prev.map((m) => m.id))
            const fresh = page.memories.filter((m) => !seen.has(m.id))
            return [...prev, ...fresh]
          })
          setNextBeforeDate(page.next_before_date)
          setNextBefore(page.next_before)
          setHasMore(page.has_more)
        }
      } finally {
        setLoadingMemories(false)
      }
    },
    [],
  )

  const loadStatus = useCallback(async () => {
    setLoading(true)
    setErrorMsg(null)
    try {
      const resp = await getCoupleStatus()
      if (resp.success && resp.data) {
        setStatus(resp.data)
        if (resp.data.state === 'ACTIVE' && resp.data.partner) {
          void loadMemories(resp.data.partner.public_key_x25519)
        } else {
          setMemories([])
        }
      } else {
        setErrorMsg(resp.message || 'Không thể tải trạng thái cặp đôi.')
      }
    } finally {
      setLoading(false)
    }
  }, [loadMemories])

  useEffect(() => {
    void loadStatus()
  }, [loadStatus])

  // Real-time WebSocket updates for pairing / settings / breakup
  useEffect(() => {
    let mounted = true
    const unlisteners: UnlistenFn[] = []

    async function subscribe() {
      const u1 = await listen('couple://paired', () => {
        if (mounted) void loadStatus()
      })
      const u2 = await listen('couple://updated', () => {
        if (mounted) void loadStatus()
      })
      const u3 = await listen('couple://broken', () => {
        if (mounted) void loadStatus()
      })
      unlisteners.push(u1, u2, u3)
    }

    void subscribe()
    return () => {
      mounted = false
      for (const fn of unlisteners) fn()
    }
  }, [loadStatus])

  const filteredMemories = useMemo(() => {
    return memories.filter((m) => {
      if (filter === 'photos') return Boolean(m.image_url)
      if (filter === 'notes') return !m.image_url
      return true
    })
  }, [memories, filter])

  const virtualizer = useVirtualizer({
    count: filteredMemories.length,
    getScrollElement: () => timelineParentRef.current,
    estimateSize: () => 220,
    overscan: isLowEnd ? 2 : 5,
  })

  async function handleCreateCouple(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setSubmitting(true)
    setErrorMsg(null)
    try {
      const isoDate = new Date(`${createDate}T00:00:00.000Z`).toISOString()
      const resp = await createCouple({
        coupleTitle: createTitle.trim() || 'Bên nhau',
        anniversaryDate: isoDate,
      })
      if (resp.success && resp.data) {
        setStatus(resp.data)
      } else {
        setErrorMsg(resp.message || 'Không thể tạo mã ghép đôi.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  async function handleJoinCouple(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const cleanCode = joinCode.trim().toUpperCase()
    if (cleanCode.length !== 6) {
      setErrorMsg('Mã ghép đôi phải gồm đúng 6 ký tự.')
      return
    }

    setSubmitting(true)
    setErrorMsg(null)
    try {
      const resp = await joinCouple(cleanCode)
      if (resp.success && resp.data) {
        setStatus(resp.data)
        setJoinCode('')
        if (resp.data.partner) {
          void loadMemories(resp.data.partner.public_key_x25519)
        }
      } else {
        setErrorMsg(resp.message || 'Mã ghép đôi không hợp lệ hoặc đã sử dụng.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  async function handleCopyInviteCode(code: string) {
    try {
      await navigator.clipboard.writeText(code)
      setCopiedCode(true)
      window.setTimeout(() => setCopiedCode(false), 2000)
    } catch {
      setErrorMsg('Không thể sao chép tự động, vui lòng chép thủ công mã mời.')
    }
  }

  async function handleSaveSettings(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setSubmitting(true)
    setErrorMsg(null)
    try {
      const isoDate = new Date(`${editDate}T00:00:00.000Z`).toISOString()
      const resp = await updateCoupleSettings({
        coupleTitle: editTitle.trim() || undefined,
        anniversaryDate: isoDate,
      })
      if (resp.success && resp.data) {
        setStatus((prev) => (prev ? { ...prev, couple: resp.data } : prev))
        setShowSettingsModal(false)
      } else {
        setErrorMsg(resp.message || 'Không thể cập nhật thông tin cặp đôi.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  async function handleBreakup() {
    setSubmitting(true)
    setErrorMsg(null)
    try {
      const resp = await breakupCouple()
      if (resp.success && resp.data) {
        setStatus(resp.data)
        setMemories([])
        setShowBreakupConfirm(false)
      } else {
        setErrorMsg(resp.message || 'Không thể ngắt kết nối cặp đôi.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  const resetMemoryModal = useCallback(() => {
    setShowMemoryModal(false)
    setMemTitle('')
    setMemNote('')
    setMemImageBytes(undefined)
    setMemImageName(null)
    setPendingSensitiveReason(null)
    if (memPreviewUrl) {
      URL.revokeObjectURL(memPreviewUrl)
      setMemPreviewUrl(null)
    }
  }, [memPreviewUrl])

  async function handlePickMemoryPhoto(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) return
    if (memPreviewUrl) {
      URL.revokeObjectURL(memPreviewUrl)
    }
    const preview = URL.createObjectURL(file)
    setMemPreviewUrl(preview)
    const buf = await file.arrayBuffer()
    setMemImageBytes(Array.from(new Uint8Array(buf)))
    setMemImageName(file.name)
  }

  async function handleDeleteMemory(id: string) {
    if (!window.confirm('Bạn có chắc chắn muốn xóa kỷ niệm này?')) return
    setSubmitting(true)
    setErrorMsg(null)
    try {
      const resp = await deleteSharedMemory(id)
      if (resp.success) {
        setMemories((prev) => prev.filter((m) => m.id !== id))
        if (selectedMemory?.id === id) {
          setSelectedMemory(null)
        }
      } else {
        setErrorMsg(resp.message || 'Không thể xóa kỷ niệm.')
      }
    } catch (err) {
      setErrorMsg('Lỗi khi xóa kỷ niệm: ' + String(err))
    } finally {
      setSubmitting(false)
    }
  }

  async function submitMemory(forceSend: boolean) {
    if (!status?.partner) return
    const cleanTitle = memTitle.trim()
    const cleanNote = memNote.trim()
    if (!cleanTitle || !cleanNote) {
      setErrorMsg('Vui lòng nhập tiêu đề và nội dung kỷ niệm.')
      return
    }

    setSubmitting(true)
    setErrorMsg(null)
    try {
      const resp = await createCoupleMemory({
        partnerPublicKeyX25519: status.partner.public_key_x25519,
        title: cleanTitle,
        note: cleanNote,
        memoryDate: memDate,
        imageBytes: memImageBytes,
        forceSend,
      })

      if (!resp.success || !resp.data) {
        setErrorMsg(resp.message || 'Không thể lưu kỷ niệm mã hóa.')
        return
      }

      if (resp.data.requires_confirmation) {
        setPendingSensitiveReason(
          resp.data.moderation?.reason ||
            'Nội dung có dấu hiệu nhạy cảm theo AI kiểm duyệt cục bộ.',
        )
        return
      }

      if (resp.data.memory) {
        const saved = resp.data.memory
        setMemories((prev) => [saved, ...prev.filter((m) => m.id !== saved.id)])
      }
      resetMemoryModal()
    } finally {
      setSubmitting(false)
    }
  }

  const resolvedApiBase = useMemo(
    () => status?.api_base_url?.replace(/\/$/, '') ?? '',
    [status?.api_base_url],
  )

  if (loading && !status) {
    return (
      <div className="h-full flex items-center justify-center bg-slate-950 text-slate-400 text-sm">
        Đang tải không gian Tình yêu...
      </div>
    )
  }

  // ==========================================
  // STATE 1: CHƯA GHÉP ĐÔI (NONE / PENDING)
  // ==========================================
  if (!status || status.state !== 'ACTIVE' || !status.couple || !status.partner) {
    const pendingCouple = status?.state === 'PENDING' ? status.couple : undefined

    return (
      <div className="h-full overflow-y-auto bg-slate-950 text-slate-100 p-4">
        <div className="mx-auto max-w-md space-y-4">
          <header className="text-center pt-2">
            <span className="inline-block rounded-full border border-rose-500/30 bg-rose-500/10 px-3 py-0.5 text-[11px] font-semibold uppercase tracking-wider text-rose-300">
              InLove Couple Mode
            </span>
            <h1 className="mt-2 text-2xl font-bold text-white">
              Kết nối không gian hai người
            </h1>
            <p className="mt-1 text-xs text-slate-400">
              Đếm ngày yêu theo thời gian thực và lưu trữ kỷ niệm chung mã hóa đầu cuối E2EE.
            </p>
          </header>

          {errorMsg && (
            <div className="rounded-xl border border-rose-500/40 bg-rose-500/10 px-3.5 py-2.5 text-xs text-rose-200">
              {errorMsg}
            </div>
          )}

          {/* Option 1: Create Invite Code or Show Pending Invite Code */}
          <section className="rounded-2xl border border-slate-800 bg-slate-900 p-5">
            <h2 className="text-sm font-bold text-white">
              1. Tạo mã mời cho người ấy
            </h2>

            {pendingCouple ? (
              <div className="mt-4 text-center">
                <p className="text-xs text-slate-400">
                  Gửi mã 6 ký tự này cho người ấy. Màn hình sẽ tự động mở khóa ngay khi ghép đôi!
                </p>
                <div className="mt-3 rounded-xl border border-rose-500/40 bg-slate-950 py-4 px-3">
                  <p className="font-mono text-3xl font-extrabold tracking-[0.35em] text-rose-400">
                    {pendingCouple.invite_code}
                  </p>
                </div>
                <div className="mt-3 flex gap-2">
                  <button
                    type="button"
                    onClick={() => void handleCopyInviteCode(pendingCouple.invite_code)}
                    className="flex-1 rounded-lg bg-rose-600 py-2 text-xs font-semibold text-white hover:bg-rose-500 transition-colors"
                  >
                    {copiedCode ? 'Đã sao chép mã!' : 'Sao chép mã 1 chạm'}
                  </button>
                  <button
                    type="button"
                    disabled={submitting}
                    onClick={() => void handleBreakup()}
                    className="rounded-lg border border-slate-700 bg-slate-800 px-3 py-2 text-xs font-semibold text-slate-300 hover:bg-slate-700 transition-colors"
                  >
                    Hủy mã
                  </button>
                </div>
              </div>
            ) : (
              <form onSubmit={handleCreateCouple} className="mt-3 space-y-3">
                <div>
                  <label className="mb-1 block text-[11px] uppercase tracking-wider text-slate-400">
                    Tên không gian cặp đôi
                  </label>
                  <input
                    type="text"
                    maxLength={64}
                    value={createTitle}
                    onChange={(e) => setCreateTitle(e.target.value)}
                    placeholder="Bên nhau"
                    className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3 py-2 text-sm text-white focus:border-rose-500 focus:outline-none"
                  />
                </div>
                <div>
                  <label className="mb-1 block text-[11px] uppercase tracking-wider text-slate-400">
                    Ngày bắt đầu yêu
                  </label>
                  <input
                    type="date"
                    value={createDate}
                    onChange={(e) => setCreateDate(e.target.value)}
                    className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3 py-2 text-sm text-white focus:border-rose-500 focus:outline-none"
                  />
                </div>
                <button
                  type="submit"
                  disabled={submitting}
                  className="w-full rounded-lg bg-rose-600 py-2.5 text-sm font-semibold text-white hover:bg-rose-500 transition-colors disabled:opacity-50"
                >
                  {submitting ? 'Đang tạo mã...' : 'Tạo mã mời 6 ký tự'}
                </button>
              </form>
            )}
          </section>

          {/* Option 2: Enter Partner's 6-Char Invite Code */}
          {!pendingCouple && (
            <section className="rounded-2xl border border-slate-800 bg-slate-900 p-5">
              <h2 className="text-sm font-bold text-white">
                2. Nhập mã 6 ký tự từ người ấy
              </h2>
              <form onSubmit={handleJoinCouple} className="mt-3 space-y-3">
                <input
                  type="text"
                  maxLength={6}
                  autoCapitalize="characters"
                  spellCheck={false}
                  value={joinCode}
                  onChange={(e) => setJoinCode(e.target.value.toUpperCase())}
                  placeholder="VD: K8P4M2"
                  className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3 py-2.5 text-center font-mono text-lg font-bold tracking-[0.25em] text-white placeholder-slate-600 focus:border-indigo-500 focus:outline-none"
                />
                <button
                  type="submit"
                  disabled={submitting || joinCode.trim().length !== 6}
                  className="w-full rounded-lg bg-indigo-600 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500 transition-colors disabled:opacity-50"
                >
                  {submitting ? 'Đang ghép đôi...' : 'Kết nối ngay'}
                </button>
              </form>
            </section>
          )}
        </div>
      </div>
    )
  }

  // ==========================================
  // STATE 2: ĐÃ GHÉP ĐÔI (INLOVE STYLE)
  // ==========================================
  const { couple, partner } = status

  return (
    <div className="h-full flex flex-col bg-slate-950 text-slate-100 overflow-hidden">
      {/* Top InLove Hero Card */}
      <div className="shrink-0 border-b border-slate-800 bg-slate-900/95 px-4 py-4">
        <div className="mx-auto max-w-xl">
          <div className="flex items-center justify-between gap-2">
            <h1 className="text-sm font-bold text-white truncate">
              {couple.couple_title}
            </h1>
            <div className="flex items-center gap-1.5">
              <button
                type="button"
                onClick={() => {
                  setEditTitle(couple.couple_title)
                  setEditDate(toLocalDateInputValue(couple.anniversary_date))
                  setShowSettingsModal(true)
                }}
                className="rounded-lg border border-slate-700 bg-slate-800 px-2.5 py-1 text-[11px] font-semibold text-slate-200 hover:bg-slate-700 transition-colors"
              >
                Chỉnh sửa
              </button>
              <button
                type="button"
                onClick={() => setShowBreakupConfirm(true)}
                className="rounded-lg border border-rose-500/30 bg-rose-500/10 px-2.5 py-1 text-[11px] font-semibold text-rose-300 hover:bg-rose-500/20 transition-colors"
              >
                Ngắt kết nối
              </button>
            </div>
          </div>

          {/* Avatars Pair */}
          <div className="mt-3 flex items-center justify-center gap-5">
            <div className="flex flex-col items-center">
              <div className="h-12 w-12 rounded-full border-2 border-indigo-400 bg-indigo-500/20 flex items-center justify-center text-sm font-bold text-indigo-200">
                {getInitials(currentUser.display_name)}
              </div>
              <p className="mt-1 max-w-[96px] truncate text-xs font-medium text-slate-200">
                {currentUser.display_name}
              </p>
            </div>

            <span className="text-xl text-rose-400" aria-hidden="true">
              ♥
            </span>

            <div className="flex flex-col items-center">
              <div className="relative h-12 w-12 rounded-full border-2 border-rose-400 bg-rose-500/20 flex items-center justify-center text-sm font-bold text-rose-200">
                {getInitials(partner.display_name)}
                <span
                  className={`absolute -bottom-0.5 -right-0.5 h-3 w-3 rounded-full border-2 border-slate-900 ${
                    partner.is_online ? 'bg-emerald-400' : 'bg-slate-500'
                  }`}
                />
              </div>
              <p className="mt-1 max-w-[96px] truncate text-xs font-medium text-slate-200">
                {partner.display_name}
              </p>
            </div>
          </div>

          {/* Real-time Partner Mood Card */}
          <PartnerMoodBubble
            partnerId={partner.id}
            partnerName={partner.display_name}
            size="card"
            className="mt-3.5"
          />

          {/* Quick Mood Picker Bar */}
          <MoodPickerBar
            currentUserId={currentUser.id}
            className="mt-3"
          />

          {/* Isolated real-time love counter, milestones & anniversaries */}
          <AnniversaryWidget
            couple={couple}
            variant="full"
            onCoupleUpdated={(updated) => {
              setStatus((prev) => (prev ? { ...prev, couple: updated } : prev))
            }}
          />
        </div>
      </div>

      {/* Memories Header Bar */}
      <div className="shrink-0 px-4 py-2.5 border-b border-slate-800/80 bg-slate-950 flex items-center justify-between">
        <div>
          <h2 className="text-xs font-bold uppercase tracking-wider text-slate-300">
            Kỷ niệm chung (E2EE)
          </h2>
          <p className="text-[11px] text-slate-500">
            Album ảnh & nhật ký mã hóa bằng khóa X25519 của riêng hai bạn
          </p>
        </div>
        <button
          type="button"
          onClick={() => {
            setErrorMsg(null)
            setShowMemoryModal(true)
          }}
          className="rounded-lg bg-rose-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-rose-500 transition-colors"
        >
          + Thêm kỷ niệm
        </button>
      </div>

      {/* Filter & View Mode Bar */}
      <div className="shrink-0 px-4 py-2 border-b border-slate-800/60 bg-slate-950/90 flex flex-wrap items-center justify-between gap-2">
        {/* Filter Pills */}
        <div className="flex items-center gap-1 bg-slate-900 p-0.5 rounded-lg border border-slate-800">
          <button
            type="button"
            onClick={() => setFilter('all')}
            className={`px-2.5 py-1 rounded-md text-xs font-medium transition-colors ${
              filter === 'all'
                ? 'bg-rose-600 text-white'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            Tất cả ({memories.length})
          </button>
          <button
            type="button"
            onClick={() => setFilter('photos')}
            className={`px-2.5 py-1 rounded-md text-xs font-medium transition-colors ${
              filter === 'photos'
                ? 'bg-rose-600 text-white'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            📷 Album ({memories.filter((m) => Boolean(m.image_url)).length})
          </button>
          <button
            type="button"
            onClick={() => setFilter('notes')}
            className={`px-2.5 py-1 rounded-md text-xs font-medium transition-colors ${
              filter === 'notes'
                ? 'bg-rose-600 text-white'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            📝 Nhật ký ({memories.filter((m) => !m.image_url).length})
          </button>
        </div>

        {/* View Mode Toggle: Grid vs Timeline */}
        <div className="flex items-center gap-1 bg-slate-900 p-0.5 rounded-lg border border-slate-800">
          <button
            type="button"
            onClick={() => setViewMode('grid')}
            title="Xem dạng Lưới Album"
            className={`flex items-center gap-1 px-2.5 py-1 rounded-md text-xs font-medium transition-colors ${
              viewMode === 'grid'
                ? 'bg-slate-800 text-rose-300 font-semibold'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            <svg className="w-3.5 h-3.5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M4 6a2 2 0 012-2h2a2 2 0 012 2v2a2 2 0 01-2 2H6a2 2 0 01-2-2V6zM14 6a2 2 0 012-2h2a2 2 0 012 2v2a2 2 0 01-2 2h-2a2 2 0 01-2-2V6zM4 16a2 2 0 012-2h2a2 2 0 012 2v2a2 2 0 01-2 2H6a2 2 0 01-2-2v-2zM14 16a2 2 0 012-2h2a2 2 0 012 2v2a2 2 0 01-2 2h-2a2 2 0 01-2-2v-2z" />
            </svg>
            Lưới
          </button>
          <button
            type="button"
            onClick={() => setViewMode('timeline')}
            title="Xem dạng Dòng thời gian"
            className={`flex items-center gap-1 px-2.5 py-1 rounded-md text-xs font-medium transition-colors ${
              viewMode === 'timeline'
                ? 'bg-slate-800 text-rose-300 font-semibold'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            <svg className="w-3.5 h-3.5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M4 6h16M4 12h16M4 18h7" />
            </svg>
            Dòng thời gian
          </button>
        </div>
      </div>

      {errorMsg && (
        <div className="mx-4 mt-2 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-200">
          {errorMsg}
        </div>
      )}

      {/* Main Scrollable Content */}
      <div ref={timelineParentRef} className="flex-1 overflow-y-auto px-4 py-3">
        <div className="mx-auto max-w-xl">
          {loadingMemories && memories.length === 0 ? (
            <p className="py-8 text-center text-xs text-slate-500">
              Đang giải mã kỷ niệm chung...
            </p>
          ) : memories.length === 0 ? (
            <div className="py-12 text-center space-y-2">
              <div className="inline-flex h-12 w-12 items-center justify-center rounded-full bg-rose-500/10 text-rose-400 text-2xl">
                ♥
              </div>
              <p className="text-xs text-slate-400">
                Chưa có kỷ niệm nào. Hãy lưu lại khoảnh khắc đầu tiên của hai bạn!
              </p>
              <button
                type="button"
                onClick={() => setShowMemoryModal(true)}
                className="mt-2 inline-flex items-center rounded-lg bg-rose-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-rose-500 transition-colors"
              >
                + Thêm kỷ niệm ngay
              </button>
            </div>
          ) : filteredMemories.length === 0 ? (
            <p className="py-10 text-center text-xs text-slate-500">
              Không tìm thấy kỷ niệm nào theo bộ lọc này.
            </p>
          ) : viewMode === 'grid' ? (
            /* ==========================================
               GRID VIEW (MASONRY / PHOTO ALBUM)
               ========================================== */
            <div className="grid grid-cols-2 sm:grid-cols-3 gap-3">
              {filteredMemories.map((mem) => {
                const isBlurred = mem.is_sensitive && !revealedIds[mem.id]
                const hasImage = Boolean(mem.image_url)

                return (
                  <article
                    key={mem.id}
                    onClick={() => setSelectedMemory(mem)}
                    className="group relative cursor-pointer rounded-2xl border border-slate-800 bg-slate-900 overflow-hidden hover:border-rose-500/40 hover:shadow-lg hover:shadow-rose-500/5 transition-all flex flex-col"
                  >
                    {hasImage ? (
                      <div className="relative aspect-[4/5] w-full overflow-hidden bg-slate-950">
                        <CachedMediaImage
                          relativeUrl={mem.image_url!}
                          apiBaseUrl={resolvedApiBase}
                          alt={mem.title}
                          className={`h-full w-full object-cover transition-transform duration-300 group-hover:scale-105 ${
                            isBlurred ? 'blur-md' : ''
                          }`}
                        />
                        <div className="absolute inset-0 bg-gradient-to-t from-slate-950 via-slate-950/20 to-transparent opacity-90 p-2.5 flex flex-col justify-end">
                          <span className="font-mono text-[10px] text-rose-300">
                            {mem.memory_date}
                          </span>
                          <h4 className="text-xs font-bold text-white line-clamp-1">
                            {mem.title}
                          </h4>
                          <p className="text-[11px] text-slate-300 line-clamp-1 mt-0.5 opacity-90">
                            {mem.note}
                          </p>
                        </div>
                        <span className="absolute top-2 right-2 rounded-full bg-slate-900/80 px-1.5 py-0.5 text-[10px] text-slate-300 backdrop-blur-xs">
                          📷
                        </span>
                      </div>
                    ) : (
                      <div className="aspect-[4/5] w-full p-3 bg-gradient-to-br from-slate-900 to-slate-950 flex flex-col justify-between">
                        <div>
                          <div className="flex items-center justify-between text-[10px] text-slate-400">
                            <span>📝 Nhật ký</span>
                            <span className="font-mono text-rose-300">{mem.memory_date}</span>
                          </div>
                          <h4 className="text-xs font-bold text-white mt-2 line-clamp-2">
                            {mem.title}
                          </h4>
                          <p
                            className={`text-[11px] text-slate-400 mt-1 line-clamp-5 ${
                              isBlurred ? 'blur-xs select-none' : ''
                            }`}
                          >
                            {mem.note}
                          </p>
                        </div>
                        <div className="pt-2 border-t border-slate-800/60 text-[10px] text-slate-500 truncate">
                          {mem.author_id === currentUser.id
                            ? 'Bạn'
                            : partner.display_name}
                        </div>
                      </div>
                    )}
                  </article>
                )
              })}
            </div>
          ) : (
            /* ==========================================
               TIMELINE VIEW (VIRTUALIZED)
               ========================================== */
            <div
              style={{
                height: `${virtualizer.getTotalSize()}px`,
                width: '100%',
                position: 'relative',
              }}
            >
              {virtualizer.getVirtualItems().map((row) => {
                const mem = filteredMemories[row.index]
                if (!mem) return null
                const isBlurred = mem.is_sensitive && !revealedIds[mem.id]

                return (
                  <div
                    key={mem.id}
                    data-index={row.index}
                    ref={virtualizer.measureElement}
                    style={{
                      position: 'absolute',
                      top: 0,
                      left: 0,
                      width: '100%',
                      transform: `translateY(${row.start}px)`,
                    }}
                    className="pb-3"
                  >
                    <article className="relative rounded-2xl border border-slate-800 bg-slate-900 p-4">
                      <div className="flex items-center justify-between gap-2">
                        <h3 className="text-sm font-bold text-white">
                          {mem.title}
                        </h3>
                        <div className="flex items-center gap-1.5 shrink-0">
                          <span className="rounded-md bg-rose-500/10 px-2 py-0.5 font-mono text-[11px] text-rose-300">
                            {mem.memory_date}
                          </span>
                          <button
                            type="button"
                            title="Xóa kỷ niệm"
                            onClick={() => void handleDeleteMemory(mem.id)}
                            className="p-1 rounded-md text-slate-500 hover:text-rose-400 hover:bg-rose-500/10 transition-colors"
                          >
                            <svg className="w-3.5 h-3.5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                              <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M19 7l-.867 12.142A2 2 0 0116.138 21H7.862a2 2 0 01-1.995-1.858L5 7m5 4v6m4-6v6m1-10V4a1 1 0 00-1-1h-4a1 1 0 00-1 1v3M4 7h16" />
                            </svg>
                          </button>
                        </div>
                      </div>

                      <div className="relative mt-2">
                        <p
                          className={`whitespace-pre-wrap break-words text-sm text-slate-300 ${
                            isBlurred ? 'blur-md select-none' : ''
                          }`}
                        >
                          {mem.note}
                        </p>

                        {isBlurred && (
                          <div className="absolute inset-0 rounded-lg bg-slate-950/75 backdrop-blur-md flex flex-col items-center justify-center p-2 text-center">
                            <p className="text-[11px] text-amber-300">
                              {mem.warning_reason || 'Nội dung nhạy cảm'}
                            </p>
                            <button
                              type="button"
                              onClick={() =>
                                setRevealedIds((prev) => ({
                                  ...prev,
                                  [mem.id]: true,
                                }))
                              }
                              className="mt-1 rounded bg-amber-500/20 px-2 py-1 text-[11px] font-semibold text-amber-200"
                            >
                              Bấm để hiển thị
                            </button>
                          </div>
                        )}
                      </div>

                      {mem.image_url && (
                        <div
                          className="mt-3 cursor-pointer overflow-hidden rounded-xl border border-slate-800"
                          onClick={() => setSelectedMemory(mem)}
                        >
                          <CachedMediaImage
                            relativeUrl={mem.image_url}
                            apiBaseUrl={resolvedApiBase}
                            alt={mem.title}
                            className="max-h-64 w-full object-cover hover:scale-102 transition-transform duration-200"
                          />
                        </div>
                      )}
                    </article>
                  </div>
                )
              })}
            </div>
          )}

          {hasMore && nextBefore && (
            <div className="pt-2 pb-4 text-center">
              <button
                type="button"
                disabled={loadingMemories}
                onClick={() =>
                  void loadMemories(
                    partner.public_key_x25519,
                    { beforeDate: nextBeforeDate, before: nextBefore },
                    true,
                  )
                }
                className="rounded-lg border border-slate-700 bg-slate-900 px-4 py-2 text-xs font-semibold text-slate-300 hover:bg-slate-800"
              >
                {loadingMemories ? 'Đang tải...' : 'Tải thêm kỷ niệm cũ'}
              </button>
            </div>
          )}
        </div>
      </div>

      {/* Add Memory Modal */}
      {showMemoryModal && (
        <div className="fixed inset-0 z-40 bg-slate-950/80 backdrop-blur-sm flex items-center justify-center p-4">
          <form
            onSubmit={(e) => {
              e.preventDefault()
              void submitMemory(false)
            }}
            className="w-full max-w-md rounded-2xl border border-slate-800 bg-slate-900 p-5 space-y-3.5 shadow-2xl"
          >
            <h3 className="text-base font-bold text-white">
              Thêm kỷ niệm chung (E2EE)
            </h3>

            <div>
              <label className="mb-1 block text-[11px] uppercase tracking-wider text-slate-400">
                Tiêu đề
              </label>
              <input
                type="text"
                maxLength={120}
                required
                value={memTitle}
                onChange={(e) => setMemTitle(e.target.value)}
                placeholder="Chuyến đi Đà Lạt đầu tiên"
                className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3 py-2 text-sm text-white focus:border-rose-500 focus:outline-none"
              />
            </div>

            <div>
              <label className="mb-1 block text-[11px] uppercase tracking-wider text-slate-400">
                Ngày kỷ niệm
              </label>
              <input
                type="date"
                required
                value={memDate}
                onChange={(e) => setMemDate(e.target.value)}
                className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3 py-2 text-sm text-white focus:border-rose-500 focus:outline-none"
              />
            </div>

            <div>
              <label className="mb-1 block text-[11px] uppercase tracking-wider text-slate-400">
                Nhật ký (sẽ mã hóa E2EE trên thiết bị)
              </label>
              <textarea
                rows={4}
                required
                value={memNote}
                onChange={(e) => setMemNote(e.target.value)}
                placeholder="Viết lại cảm xúc của hai bạn..."
                className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3 py-2 text-sm text-white focus:border-rose-500 focus:outline-none"
              />
            </div>

            <div className="space-y-2">
              <input
                ref={fileInputRef}
                type="file"
                accept="image/png,image/jpeg,image/webp"
                onChange={(e) => void handlePickMemoryPhoto(e)}
                className="hidden"
              />
              <div className="flex items-center justify-between gap-2">
                <button
                  type="button"
                  onClick={() => fileInputRef.current?.click()}
                  className="rounded-lg border border-slate-700 bg-slate-800 px-3 py-1.5 text-xs font-semibold text-slate-200 hover:bg-slate-700"
                >
                  {memImageName ? `Đổi ảnh: ${memImageName}` : '+ Đính kèm ảnh (WebP < 300KB)'}
                </button>
                {memImageBytes && (
                  <button
                    type="button"
                    onClick={() => {
                      if (memPreviewUrl) URL.revokeObjectURL(memPreviewUrl)
                      setMemPreviewUrl(null)
                      setMemImageBytes(undefined)
                      setMemImageName(null)
                    }}
                    className="text-xs text-rose-400 hover:underline"
                  >
                    Bỏ ảnh
                  </button>
                )}
              </div>

              {memPreviewUrl && (
                <div className="relative mt-2 rounded-xl overflow-hidden border border-slate-800 max-h-44 bg-black flex items-center justify-center">
                  <img
                    src={memPreviewUrl}
                    alt="Xem trước ảnh"
                    className="max-h-44 w-full object-contain"
                  />
                  <button
                    type="button"
                    onClick={() => {
                      if (memPreviewUrl) URL.revokeObjectURL(memPreviewUrl)
                      setMemPreviewUrl(null)
                      setMemImageBytes(undefined)
                      setMemImageName(null)
                    }}
                    className="absolute top-2 right-2 rounded-full bg-slate-900/80 p-1.5 text-white hover:bg-rose-600 transition-colors"
                    title="Bỏ ảnh"
                  >
                    <svg className="w-3.5 h-3.5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                      <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M6 18L18 6M6 6l12 12" />
                    </svg>
                  </button>
                </div>
              )}
            </div>

            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                disabled={submitting}
                onClick={resetMemoryModal}
                className="rounded-lg border border-slate-700 bg-slate-800 px-3.5 py-2 text-xs font-semibold text-slate-300"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={submitting}
                className="rounded-lg bg-rose-600 px-4 py-2 text-xs font-semibold text-white hover:bg-rose-500 disabled:opacity-50"
              >
                {submitting ? 'Đang mã hóa & lưu...' : 'Lưu kỷ niệm'}
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Sensitive Confirmation Modal */}
      {pendingSensitiveReason && (
        <div className="fixed inset-0 z-50 bg-slate-950/85 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl border border-amber-500/40 bg-slate-900 p-5 shadow-2xl">
            <h3 className="text-base font-bold text-amber-300">
              Cảnh báo kiểm duyệt AI cục bộ
            </h3>
            <p className="mt-2 text-sm text-slate-200">
              Nội dung kỷ niệm có dấu hiệu nhạy cảm, bạn vẫn muốn lưu?
            </p>
            <p className="mt-2 rounded-lg bg-amber-500/10 px-3 py-2 text-xs text-amber-200">
              {pendingSensitiveReason}
            </p>
            <div className="mt-4 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setPendingSensitiveReason(null)}
                className="rounded-lg border border-slate-700 bg-slate-800 px-3.5 py-2 text-xs font-semibold text-slate-300"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={submitting}
                onClick={() => void submitMemory(true)}
                className="rounded-lg bg-amber-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-amber-500"
              >
                Vẫn lưu
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Edit Couple Settings Modal */}
      {showSettingsModal && (
        <div className="fixed inset-0 z-40 bg-slate-950/80 backdrop-blur-sm flex items-center justify-center p-4">
          <form
            onSubmit={handleSaveSettings}
            className="w-full max-w-sm rounded-2xl border border-slate-800 bg-slate-900 p-5 space-y-3.5 shadow-2xl"
          >
            <h3 className="text-base font-bold text-white">
              Cài đặt không gian cặp đôi
            </h3>
            <div>
              <label className="mb-1 block text-[11px] uppercase tracking-wider text-slate-400">
                Tên cặp đôi
              </label>
              <input
                type="text"
                maxLength={64}
                required
                value={editTitle}
                onChange={(e) => setEditTitle(e.target.value)}
                className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3 py-2 text-sm text-white focus:border-rose-500 focus:outline-none"
              />
            </div>
            <div>
              <label className="mb-1 block text-[11px] uppercase tracking-wider text-slate-400">
                Ngày bắt đầu yêu
              </label>
              <input
                type="date"
                required
                value={editDate}
                onChange={(e) => setEditDate(e.target.value)}
                className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3 py-2 text-sm text-white focus:border-rose-500 focus:outline-none"
              />
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setShowSettingsModal(false)}
                className="rounded-lg border border-slate-700 bg-slate-800 px-3.5 py-2 text-xs font-semibold text-slate-300"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={submitting}
                className="rounded-lg bg-rose-600 px-4 py-2 text-xs font-semibold text-white hover:bg-rose-500"
              >
                Lưu thay đổi
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Memory Detail / Lightbox Modal */}
      {selectedMemory && (
        <div
          className="fixed inset-0 z-50 bg-slate-950/90 backdrop-blur-md flex items-center justify-center p-4"
          onClick={() => setSelectedMemory(null)}
        >
          <div
            className="w-full max-w-lg rounded-2xl border border-slate-800 bg-slate-900 shadow-2xl overflow-hidden max-h-[90vh] flex flex-col"
            onClick={(e) => e.stopPropagation()}
          >
            {/* Header */}
            <div className="flex items-center justify-between px-4 py-3 border-b border-slate-800 bg-slate-950/60">
              <div className="flex items-center gap-2 truncate">
                <span className="text-rose-400">♥</span>
                <h3 className="text-sm font-bold text-white truncate">
                  {selectedMemory.title}
                </h3>
              </div>
              <button
                type="button"
                onClick={() => setSelectedMemory(null)}
                className="rounded-lg p-1 text-slate-400 hover:text-white hover:bg-slate-800 transition-colors"
              >
                <svg className="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                  <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M6 18L18 6M6 6l12 12" />
                </svg>
              </button>
            </div>

            {/* Body */}
            <div className="flex-1 overflow-y-auto p-4 space-y-3">
              {selectedMemory.image_url && (
                <div className="rounded-xl overflow-hidden border border-slate-800 bg-black flex items-center justify-center">
                  <CachedMediaImage
                    relativeUrl={selectedMemory.image_url}
                    apiBaseUrl={resolvedApiBase}
                    alt={selectedMemory.title}
                    className="max-h-[50vh] w-full object-contain"
                  />
                </div>
              )}

              <div className="flex items-center justify-between text-xs text-slate-400 px-0.5">
                <span className="font-mono text-rose-300 bg-rose-500/10 px-2 py-0.5 rounded-md">
                  📅 {selectedMemory.memory_date}
                </span>
                <span>
                  {selectedMemory.author_id === currentUser.id
                    ? '👤 Bạn đã lưu'
                    : `❤️ ${partner.display_name} đã lưu`}
                </span>
              </div>

              <div className="relative rounded-xl border border-slate-800/80 bg-slate-950/80 p-3.5">
                <p
                  className={`whitespace-pre-wrap break-words text-sm text-slate-200 leading-relaxed ${
                    selectedMemory.is_sensitive && !revealedIds[selectedMemory.id]
                      ? 'blur-md select-none'
                      : ''
                  }`}
                >
                  {selectedMemory.note}
                </p>
                {selectedMemory.is_sensitive && !revealedIds[selectedMemory.id] && (
                  <div className="absolute inset-0 rounded-xl bg-slate-950/80 backdrop-blur-md flex flex-col items-center justify-center p-3 text-center">
                    <p className="text-xs text-amber-300">
                      {selectedMemory.warning_reason || 'Nội dung nhạy cảm'}
                    </p>
                    <button
                      type="button"
                      onClick={() =>
                        setRevealedIds((prev) => ({
                          ...prev,
                          [selectedMemory.id]: true,
                        }))
                      }
                      className="mt-2 rounded-lg bg-amber-500/20 px-3 py-1 text-xs font-semibold text-amber-200 hover:bg-amber-500/30 transition-colors"
                    >
                      Bấm để hiển thị
                    </button>
                  </div>
                )}
              </div>
            </div>

            {/* Footer */}
            <div className="flex items-center justify-between px-4 py-3 border-t border-slate-800 bg-slate-950/60">
              <button
                type="button"
                disabled={submitting}
                onClick={() => void handleDeleteMemory(selectedMemory.id)}
                className="flex items-center gap-1.5 text-xs text-rose-400 hover:text-rose-300 px-2.5 py-1.5 rounded-lg hover:bg-rose-500/10 transition-colors disabled:opacity-50"
              >
                <svg className="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                  <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M19 7l-.867 12.142A2 2 0 0116.138 21H7.862a2 2 0 01-1.995-1.858L5 7m5 4v6m4-6v6m1-10V4a1 1 0 00-1-1h-4a1 1 0 00-1 1v3M4 7h16" />
                </svg>
                Xóa kỷ niệm
              </button>
              <button
                type="button"
                onClick={() => setSelectedMemory(null)}
                className="rounded-lg border border-slate-700 bg-slate-800 px-4 py-1.5 text-xs font-semibold text-slate-200 hover:bg-slate-700 transition-colors"
              >
                Đóng
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Breakup Confirmation Modal */}
      {showBreakupConfirm && (
        <div className="fixed inset-0 z-50 bg-slate-950/85 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl border border-rose-500/40 bg-slate-900 p-5 shadow-2xl">
            <h3 className="text-base font-bold text-rose-300">
              Xác nhận ngắt kết nối cặp đôi?
            </h3>
            <p className="mt-2 text-xs text-slate-300">
              Trạng thái cặp đôi sẽ chuyển sang BROKEN và gửi thông báo ngay tới người ấy. Sau đó hai bạn có thể ghép đôi mới nếu muốn.
            </p>
            <div className="mt-4 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setShowBreakupConfirm(false)}
                className="rounded-lg border border-slate-700 bg-slate-800 px-3.5 py-2 text-xs font-semibold text-slate-300"
              >
                Giữ lại
              </button>
              <button
                type="button"
                disabled={submitting}
                onClick={() => void handleBreakup()}
                className="rounded-lg bg-rose-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-rose-500"
              >
                Ngắt kết nối
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}
