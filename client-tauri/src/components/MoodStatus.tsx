import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import {
  ChevronDown,
  ChevronUp,
  Clock,
  Edit3,
  Heart,
  Send,
  Smile,
  Sparkles,
  X,
} from 'lucide-react'
import {
  memo,
  useCallback,
  useEffect,
  useState,
  type FormEvent,
} from 'react'
import { getUserMood, updateUserMood } from '../lib/tauriApi'
import type { MoodUpdatedUiEvent, UserMoodDto } from '../types/chat'

const MOOD_PRESETS: Array<{ emoji: string; text: string }> = [
  { emoji: '💕', text: 'Đang nhớ người yêu' },
  { emoji: '📚', text: 'Đang bận học' },
  { emoji: '💼', text: 'Đang làm việc' },
  { emoji: '🍚', text: 'Đang ăn cơm' },
  { emoji: '😴', text: 'Đi ngủ rồi' },
  { emoji: '☕', text: 'Đang cà phê' },
  { emoji: '🎮', text: 'Đang chơi game' },
  { emoji: '🚗', text: 'Đang trên đường' },
  { emoji: '🤒', text: 'Đang mệt mỏi' },
  { emoji: '✨', text: 'Tâm trạng vui vẻ' },
]

const COMMON_EMOJIS = ['💕', '💖', '🥰', '😴', '🍚', '📚', '💼', '☕', '🎮', '🚗', '🤒', '✨', '🎧', '🎬', '💪', '🥳']

function formatMoodTime(iso?: string): string {
  if (!iso) return ''
  const date = new Date(iso)
  const diffSecs = Math.floor((Date.now() - date.getTime()) / 1000)
  if (Number.isNaN(diffSecs) || diffSecs < 10) return 'Vừa xong'
  if (diffSecs < 60) return `${diffSecs} giây trước`
  const diffMins = Math.floor(diffSecs / 60)
  if (diffMins < 60) return `${diffMins} phút trước`
  const diffHours = Math.floor(diffMins / 60)
  if (diffHours < 24) return `${diffHours} giờ trước`
  const diffDays = Math.floor(diffHours / 24)
  return `${diffDays} ngày trước`
}

// ==========================================
// 1. PARTNER MOOD BUBBLE (REAL-TIME WEBSOCKET)
// ==========================================

interface PartnerMoodBubbleProps {
  partnerId: string
  partnerName?: string
  initialMood?: UserMoodDto | null
  size?: 'compact' | 'normal' | 'card'
  className?: string
}

export const PartnerMoodBubble = memo(function PartnerMoodBubble({
  partnerId,
  partnerName,
  initialMood,
  size = 'normal',
  className = '',
}: PartnerMoodBubbleProps) {
  const [mood, setMood] = useState<UserMoodDto | null>(initialMood ?? null)
  const [isRecentUpdate, setIsRecentUpdate] = useState(false)

  // Listen to real-time MOOD_UPDATED event via Tauri/WebSocket
  useEffect(() => {
    let unlisten: UnlistenFn | undefined

    void listen<MoodUpdatedUiEvent>('user://mood-updated', (event) => {
      const payload = event.payload
      if (payload && payload.user_id === partnerId) {
        setMood({
          user_id: payload.user_id,
          emoji: payload.emoji,
          status_text: payload.status_text,
          updated_at: payload.updated_at,
        })
        setIsRecentUpdate(true)
        window.setTimeout(() => setIsRecentUpdate(false), 2500)
      }
    }).then((fn) => {
      unlisten = fn
    })

    return () => {
      if (unlisten) unlisten()
    }
  }, [partnerId])

  // Fetch initial mood if not provided
  useEffect(() => {
    if (initialMood !== undefined) return
    let active = true
    void getUserMood(partnerId).then((resp) => {
      if (active && resp.success && resp.data) {
        setMood(resp.data)
      }
    })
    return () => {
      active = false
    }
  }, [partnerId, initialMood])

  if (!mood || (!mood.emoji && !mood.status_text)) {
    return null
  }

  // COMPACT VARIANT (Chat Header)
  if (size === 'compact') {
    return (
      <div
        className={`inline-flex items-center gap-1.5 rounded-full border border-rose-500/25 bg-rose-500/10 px-2.5 py-0.5 text-xs text-rose-200 transition-all ${
          isRecentUpdate ? 'animate-pulse ring-2 ring-rose-400/50' : ''
        } ${className}`}
        title={`Cập nhật: ${formatMoodTime(mood.updated_at)}`}
      >
        <span className="text-sm select-none">{mood.emoji}</span>
        <span className="truncate max-w-[130px] font-medium text-[11px] text-white">
          {mood.status_text}
        </span>
        <span className="text-[9px] text-rose-300/80 font-mono">
          {formatMoodTime(mood.updated_at)}
        </span>
      </div>
    )
  }

  // CARD VARIANT (Couple Screen Hero / Profile)
  if (size === 'card') {
    return (
      <div
        className={`relative overflow-hidden rounded-2xl border border-rose-500/30 bg-gradient-to-r from-rose-950/60 via-slate-900 to-slate-950 p-3.5 shadow-lg shadow-rose-950/30 transition-all ${
          isRecentUpdate ? 'ring-2 ring-rose-400/60' : ''
        } ${className}`}
      >
        <div className="flex items-start justify-between gap-2">
          <div className="flex items-center gap-2.5 min-w-0">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl border border-rose-500/30 bg-rose-500/20 text-xl shadow-inner">
              {mood.emoji}
            </div>
            <div className="min-w-0">
              <p className="text-[10px] font-semibold uppercase tracking-wider text-rose-300/90">
                Tâm trạng của {partnerName || 'người ấy'}
              </p>
              <p className="truncate text-sm font-bold text-white mt-0.5">
                {mood.status_text}
              </p>
            </div>
          </div>

          <span className="shrink-0 text-[10px] text-slate-400 font-mono flex items-center gap-1 pt-0.5">
            <Clock className="w-3 h-3 text-rose-400/80" />
            {formatMoodTime(mood.updated_at)}
          </span>
        </div>
      </div>
    )
  }

  // NORMAL VARIANT (Floating Speech Bubble)
  return (
    <div
      className={`inline-flex items-center gap-2 rounded-2xl border border-rose-500/30 bg-slate-900/95 px-3 py-1.5 shadow-md shadow-rose-950/20 transition-all ${
        isRecentUpdate ? 'scale-105 ring-2 ring-rose-400' : ''
      } ${className}`}
    >
      <span className="text-base select-none">{mood.emoji}</span>
      <div className="min-w-0">
        <p className="text-xs font-semibold text-white truncate max-w-[180px]">
          {mood.status_text}
        </p>
        <p className="text-[9px] text-rose-300/70 font-mono">
          {formatMoodTime(mood.updated_at)}
        </p>
      </div>
    </div>
  )
})

// ==========================================
// 2. QUICK MOOD PICKER BAR (1-TOUCH BUTTONS)
// ==========================================

interface MoodPickerBarProps {
  currentUserId?: string
  initialMood?: UserMoodDto | null
  onMoodChanged?: (mood: UserMoodDto) => void
  compact?: boolean
  className?: string
}

export const MoodPickerBar = memo(function MoodPickerBar({
  currentUserId,
  initialMood,
  onMoodChanged,
  compact = false,
  className = '',
}: MoodPickerBarProps) {
  const [currentMood, setCurrentMood] = useState<UserMoodDto | null>(initialMood ?? null)
  const [isExpanded, setIsExpanded] = useState(!compact)
  const [showCustomModal, setShowCustomModal] = useState(false)
  const [customEmoji, setCustomEmoji] = useState('💕')
  const [customText, setCustomText] = useState('')
  const [updating, setUpdating] = useState(false)
  const [activeSuccessMsg, setActiveSuccessMsg] = useState<string | null>(null)

  // Fetch initial mood of current user
  useEffect(() => {
    if (initialMood !== undefined) return
    let active = true
    void getUserMood().then((resp) => {
      if (active && resp.success && resp.data) {
        setCurrentMood(resp.data)
      }
    })
    return () => {
      active = false
    }
  }, [initialMood])

  // Listen to own mood updates
  useEffect(() => {
    let unlisten: UnlistenFn | undefined

    void listen<MoodUpdatedUiEvent>('user://mood-updated', (event) => {
      const payload = event.payload
      if (payload && (!currentUserId || payload.user_id === currentUserId)) {
        const next: UserMoodDto = {
          user_id: payload.user_id,
          emoji: payload.emoji,
          status_text: payload.status_text,
          updated_at: payload.updated_at,
        }
        setCurrentMood(next)
        if (onMoodChanged) onMoodChanged(next)
      }
    }).then((fn) => {
      unlisten = fn
    })

    return () => {
      if (unlisten) unlisten()
    }
  }, [currentUserId, onMoodChanged])

  // 1-touch preset update handler
  const handlePickPreset = useCallback(
    async (preset: { emoji: string; text: string }) => {
      setUpdating(true)
      setActiveSuccessMsg(null)
      try {
        const resp = await updateUserMood({
          emoji: preset.emoji,
          status_text: preset.text,
        })
        if (resp.success && resp.data) {
          setCurrentMood(resp.data)
          if (onMoodChanged) onMoodChanged(resp.data)
          setActiveSuccessMsg(`Đã cập nhật: ${preset.emoji} ${preset.text}`)
          window.setTimeout(() => setActiveSuccessMsg(null), 2000)
        }
      } finally {
        setUpdating(false)
      }
    },
    [onMoodChanged],
  )

  // Custom text update handler
  const handleSaveCustom = async (e: FormEvent) => {
    e.preventDefault()
    const cleanText = customText.trim()
    if (!cleanText) return

    setUpdating(true)
    try {
      const resp = await updateUserMood({
        emoji: customEmoji,
        status_text: cleanText,
      })
      if (resp.success && resp.data) {
        setCurrentMood(resp.data)
        if (onMoodChanged) onMoodChanged(resp.data)
        setShowCustomModal(false)
        setCustomText('')
        setActiveSuccessMsg(`Đã cập nhật: ${customEmoji} ${cleanText}`)
        window.setTimeout(() => setActiveSuccessMsg(null), 2000)
      }
    } finally {
      setUpdating(false)
    }
  }

  return (
    <div
      className={`rounded-2xl border border-slate-800 bg-slate-950 p-3 shadow-md ${className}`}
    >
      {/* Top Status Header */}
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2 min-w-0">
          <Smile className="w-4 h-4 text-rose-400 shrink-0" />
          <span className="text-xs font-bold uppercase tracking-wider text-slate-300">
            Tâm trạng của bạn
          </span>
          {currentMood && (
            <div className="flex items-center gap-1 truncate rounded-full border border-rose-500/20 bg-rose-500/10 px-2 py-0.5 text-xs text-rose-200">
              <span className="select-none">{currentMood.emoji}</span>
              <span className="truncate max-w-[120px] font-medium text-white">
                {currentMood.status_text}
              </span>
            </div>
          )}
        </div>

        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            onClick={() => setShowCustomModal(true)}
            className="flex h-8 items-center gap-1 rounded-lg border border-slate-700/80 bg-slate-800/80 px-2 text-[11px] font-semibold text-rose-200 hover:bg-slate-700 transition-colors"
          >
            <Edit3 className="w-3 h-3" />
            <span>Tự viết</span>
          </button>
          <button
            type="button"
            onClick={() => setIsExpanded((prev) => !prev)}
            className="flex h-8 w-8 items-center justify-center rounded-lg border border-slate-800 text-slate-400 hover:bg-slate-900 hover:text-white transition-colors"
            aria-label={isExpanded ? 'Thu gọn' : 'Mở rộng'}
          >
            {isExpanded ? (
              <ChevronUp className="w-4 h-4" />
            ) : (
              <ChevronDown className="w-4 h-4" />
            )}
          </button>
        </div>
      </div>

      {activeSuccessMsg && (
        <div className="mt-2 rounded-lg border border-emerald-500/30 bg-emerald-500/10 px-2.5 py-1 text-[11px] font-medium text-emerald-300 flex items-center gap-1.5 animate-fadeIn">
          <Sparkles className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
          <span className="truncate">{activeSuccessMsg}</span>
        </div>
      )}

      {/* 1-Touch Horizontal Preset Buttons */}
      {isExpanded && (
        <div className="mt-2.5 flex items-center gap-1.5 overflow-x-auto pb-1 scrollbar-none">
          {MOOD_PRESETS.map((preset) => {
            const isSelected =
              currentMood?.emoji === preset.emoji &&
              currentMood?.status_text === preset.text
            return (
              <button
                key={preset.text}
                type="button"
                disabled={updating}
                onClick={() => void handlePickPreset(preset)}
                className={`flex shrink-0 items-center gap-1.5 rounded-xl border px-3 py-2 text-xs font-semibold min-h-[44px] transition-all select-none active:scale-95 ${
                  isSelected
                    ? 'border-rose-500 bg-rose-500/25 text-white shadow-sm shadow-rose-950/40 ring-1 ring-rose-400'
                    : 'border-slate-800 bg-slate-900/90 text-slate-200 hover:border-slate-700 hover:bg-slate-800/80'
                } disabled:opacity-50`}
              >
                <span className="text-base">{preset.emoji}</span>
                <span className="whitespace-nowrap">{preset.text}</span>
              </button>
            )
          })}
        </div>
      )}

      {/* Custom Mood Text Modal */}
      {showCustomModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4 backdrop-blur-sm">
          <div className="w-full max-w-sm rounded-2xl border border-slate-800 bg-slate-950 p-5 shadow-2xl">
            <div className="flex items-center justify-between border-b border-slate-800 pb-3">
              <h3 className="text-sm font-bold text-white flex items-center gap-1.5">
                <Heart className="w-4 h-4 text-rose-400" />
                Viết trạng thái riêng
              </h3>
              <button
                type="button"
                onClick={() => setShowCustomModal(false)}
                className="flex h-11 w-11 items-center justify-center rounded-xl text-slate-400 hover:bg-slate-900 hover:text-white transition-colors"
                aria-label="Đóng"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <form onSubmit={handleSaveCustom} className="mt-4 space-y-3">
              <div>
                <label className="block text-[11px] uppercase tracking-wider text-slate-400 mb-1.5">
                  Chọn biểu tượng
                </label>
                <div className="grid grid-cols-8 gap-1">
                  {COMMON_EMOJIS.map((emoji) => (
                    <button
                      key={emoji}
                      type="button"
                      onClick={() => setCustomEmoji(emoji)}
                      className={`flex h-10 items-center justify-center rounded-lg border text-lg transition-all ${
                        customEmoji === emoji
                          ? 'border-rose-500 bg-rose-500/20 scale-105'
                          : 'border-slate-800 bg-slate-900 hover:border-slate-700'
                      }`}
                    >
                      {emoji}
                    </button>
                  ))}
                </div>
              </div>

              <div>
                <label className="block text-[11px] uppercase tracking-wider text-slate-400 mb-1.5">
                  Nội dung trạng thái (tối đa 64 ký tự)
                </label>
                <div className="relative">
                  <span className="absolute left-3 top-3 text-lg select-none">
                    {customEmoji}
                  </span>
                  <input
                    type="text"
                    maxLength={64}
                    value={customText}
                    onChange={(e) => setCustomText(e.target.value)}
                    placeholder="VD: Đang chuẩn bị đi ăn với người yêu..."
                    className="w-full rounded-xl border border-slate-800 bg-slate-900 pl-10 pr-3 py-2.5 text-sm text-white placeholder-slate-500 focus:border-rose-500 focus:outline-none min-h-[44px]"
                  />
                </div>
                <p className="mt-1 text-right text-[10px] text-slate-500 font-mono">
                  {customText.length}/64
                </p>
              </div>

              <button
                type="submit"
                disabled={updating || !customText.trim()}
                className="w-full min-h-[44px] flex items-center justify-center gap-1.5 rounded-xl bg-rose-600 font-semibold text-sm text-white hover:bg-rose-500 disabled:opacity-50 transition-colors"
              >
                <Send className="w-4 h-4" />
                {updating ? 'Đang cập nhật...' : 'Cập nhật trạng thái'}
              </button>
            </form>
          </div>
        </div>
      )}
    </div>
  )
})
