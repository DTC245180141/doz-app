import {
  Cake,
  Calendar,
  ChevronRight,
  Gift,
  Heart,
  Plane,
  Plus,
  Sparkles,
  Star,
  Trash2,
  X,
} from 'lucide-react'
import {
  memo,
  useCallback,
  useEffect,
  useMemo,
  useState,
  type FormEvent,
} from 'react'
import {
  createCoupleAnniversary,
  deleteCoupleAnniversary,
  listCoupleAnniversaries,
  updateCoupleAnniveDate,
} from '../lib/tauriApi'
import type { AnniversaryDto, CoupleInfoDto } from '../types/couple'

const MILESTONES = [100, 200, 300, 365, 500, 730, 1000, 1500, 2000, 2500, 3000, 3650, 5000]

const AVAILABLE_ICONS: Array<{
  id: string
  label: string
  icon: typeof Heart
  color: string
}> = [
  { id: 'heart', label: 'Yêu thương', icon: Heart, color: 'text-rose-400' },
  { id: 'cake', label: 'Sinh nhật', icon: Cake, color: 'text-amber-400' },
  { id: 'gift', label: 'Kỷ niệm', icon: Gift, color: 'text-emerald-400' },
  { id: 'sparkles', label: 'Đặc biệt', icon: Sparkles, color: 'text-purple-400' },
  { id: 'star', label: 'Cột mốc', icon: Star, color: 'text-yellow-400' },
  { id: 'plane', label: 'Du lịch', icon: Plane, color: 'text-cyan-400' },
]

function renderAnniversaryIcon(iconName: string, className = 'w-4 h-4') {
  const found = AVAILABLE_ICONS.find((i) => i.id === iconName)
  const IconComp = found ? found.icon : Heart
  const color = found ? found.color : 'text-rose-400'
  return <IconComp className={`${className} ${color} shrink-0`} />
}

interface LoveBreakdown {
  totalDays: number
  years: number
  months: number
  days: number
  hours: number
  minutes: number
  seconds: number
}

function computeLoveBreakdown(loveStartDateIso: string, nowMs: number): LoveBreakdown {
  const start = new Date(loveStartDateIso)
  const startMs = start.getTime()
  if (Number.isNaN(startMs) || nowMs <= startMs) {
    return {
      totalDays: 0,
      years: 0,
      months: 0,
      days: 0,
      hours: 0,
      minutes: 0,
      seconds: 0,
    }
  }

  const diffSecs = Math.floor((nowMs - startMs) / 1000)
  const totalDays = Math.floor(diffSecs / 86400)
  const seconds = diffSecs % 60
  const minutes = Math.floor(diffSecs / 60) % 60
  const hours = Math.floor(diffSecs / 3600) % 24

  const now = new Date(nowMs)
  let years = now.getUTCFullYear() - start.getUTCFullYear()
  let months = now.getUTCMonth() - start.getUTCMonth()
  let days = now.getUTCDate() - start.getUTCDate()

  if (days < 0) {
    const prevMonthLastDay = new Date(
      Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), 0),
    ).getUTCDate()
    days += prevMonthLastDay
    months -= 1
  }
  if (months < 0) {
    months += 12
    years -= 1
  }
  if (years < 0) {
    years = 0
  }

  return { totalDays, years, months, days, hours, minutes, seconds }
}

function computeNextMilestone(totalDays: number) {
  let target = MILESTONES.find((m) => m > totalDays)
  if (!target) {
    target = Math.ceil((totalDays + 1) / 500) * 500
  }
  const prevIndex = MILESTONES.findIndex((m) => m === target) - 1
  const prev = prevIndex >= 0 ? MILESTONES[prevIndex] : 0
  const span = Math.max(1, target - prev)
  const pct = Math.min(100, Math.max(0, Math.round(((totalDays - prev) / span) * 100)))
  return { prev, target, remaining: Math.max(0, target - totalDays), pct }
}

export interface UpcomingItem {
  id: string
  title: string
  daysLeft: number
  eventDateFormatted: string
  isRecurring: boolean
  icon: string
  isMilestone?: boolean
}

function computeUpcomingEvents(
  loveStartDateIso: string,
  anniversaries: AnniversaryDto[],
  nowMs: number,
): UpcomingItem[] {
  const items: UpcomingItem[] = []
  const nowDate = new Date(nowMs)
  const currentYear = nowDate.getUTCFullYear()
  const todayZero = Date.UTC(
    nowDate.getUTCFullYear(),
    nowDate.getUTCMonth(),
    nowDate.getUTCDate(),
  )

  // 1. Next round day milestone
  const start = new Date(loveStartDateIso)
  const startMs = start.getTime()
  if (!Number.isNaN(startMs) && nowMs > startMs) {
    const totalDays = Math.floor((nowMs - startMs) / 86400000)
    const milestone = computeNextMilestone(totalDays)
    items.push({
      id: `milestone-${milestone.target}`,
      title: `Cột mốc ${milestone.target} ngày`,
      daysLeft: milestone.remaining,
      eventDateFormatted: `Mốc ${milestone.target} ngày`,
      isRecurring: false,
      icon: 'star',
      isMilestone: true,
    })

    // Next yearly love anniversary
    const nextYearAnnivDate = new Date(startMs)
    let nextYear = currentYear
    nextYearAnnivDate.setUTCFullYear(nextYear)
    if (nextYearAnnivDate.getTime() < todayZero) {
      nextYear += 1
      nextYearAnnivDate.setUTCFullYear(nextYear)
    }
    const yearsTogether = nextYear - start.getUTCFullYear()
    if (yearsTogether > 0) {
      const daysLeftAnniv = Math.ceil(
        (nextYearAnnivDate.getTime() - todayZero) / 86400000,
      )
      items.push({
        id: `love-yearly-${yearsTogether}`,
        title: `Kỷ niệm ${yearsTogether} năm yêu nhau`,
        daysLeft: Math.max(0, daysLeftAnniv),
        eventDateFormatted: nextYearAnnivDate.toLocaleDateString('vi-VN', {
          day: '2-digit',
          month: '2-digit',
        }),
        isRecurring: true,
        icon: 'heart',
      })
    }
  }

  // 2. Custom anniversaries
  for (const ann of anniversaries) {
    const d = new Date(ann.event_date)
    if (Number.isNaN(d.getTime())) continue

    let targetDateMs: number
    if (ann.is_recurring) {
      // Find next occurrence in this year or next
      const occ = new Date(
        Date.UTC(currentYear, d.getUTCMonth(), d.getUTCDate()),
      )
      if (occ.getTime() < todayZero) {
        occ.setUTCFullYear(currentYear + 1)
      }
      targetDateMs = occ.getTime()
    } else {
      targetDateMs = Date.UTC(
        d.getUTCFullYear(),
        d.getUTCMonth(),
        d.getUTCDate(),
      )
    }

    const diffDays = Math.ceil((targetDateMs - todayZero) / 86400000)
    items.push({
      id: ann.id,
      title: ann.title,
      daysLeft: diffDays,
      eventDateFormatted: new Date(targetDateMs).toLocaleDateString('vi-VN', {
        day: '2-digit',
        month: '2-digit',
        year: ann.is_recurring ? undefined : 'numeric',
      }),
      isRecurring: ann.is_recurring,
      icon: ann.icon || 'heart',
    })
  }

  // Sort upcoming events by daysLeft ascending (positive first, then past)
  items.sort((a, b) => {
    if (a.daysLeft >= 0 && b.daysLeft >= 0) {
      return a.daysLeft - b.daysLeft
    }
    if (a.daysLeft >= 0 && b.daysLeft < 0) return -1
    if (a.daysLeft < 0 && b.daysLeft >= 0) return 1
    return b.daysLeft - a.daysLeft
  })

  return items
}

interface AnniversaryWidgetProps {
  couple: CoupleInfoDto
  variant?: 'full' | 'banner'
  onCoupleUpdated?: (couple: CoupleInfoDto) => void
  onNavigateToCouple?: () => void
}

export const AnniversaryWidget = memo(function AnniversaryWidget({
  couple,
  variant = 'full',
  onCoupleUpdated,
  onNavigateToCouple,
}: AnniversaryWidgetProps) {
  const [nowMs, setNowMs] = useState(() => Date.now())
  const [anniversaries, setAnniversaries] = useState<AnniversaryDto[]>([])
  const [showModal, setShowModal] = useState(false)
  const [loading, setLoading] = useState(false)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  // Anniversary Modal forms
  const [newTitle, setNewTitle] = useState('')
  const [newDate, setNewDate] = useState(() =>
    new Date().toISOString().slice(0, 10),
  )
  const [newRecurring, setNewRecurring] = useState(true)
  const [newIcon, setNewIcon] = useState('heart')
  const [loveStartDateInput, setLoveStartDateInput] = useState(() => {
    const raw = couple.love_start_date || couple.anniversary_date
    return raw ? raw.slice(0, 10) : new Date().toISOString().slice(0, 10)
  })
  const [submittingAnniv, setSubmittingAnniv] = useState(false)
  const [submittingDate, setSubmittingDate] = useState(false)

  // 1-second isolated timer
  useEffect(() => {
    const timer = window.setInterval(() => {
      setNowMs(Date.now())
    }, 1000)
    return () => window.clearInterval(timer)
  }, [])

  const effectiveLoveDate = couple.love_start_date || couple.anniversary_date

  const loadAnniversaries = useCallback(async () => {
    setLoading(true)
    try {
      const resp = await listCoupleAnniversaries()
      if (resp.success && resp.data) {
        setAnniversaries(resp.data)
      }
    } catch {
      // Ignored or handled gracefully
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    void loadAnniversaries()
  }, [loadAnniversaries])

  const breakdown = useMemo(
    () => computeLoveBreakdown(effectiveLoveDate, nowMs),
    [effectiveLoveDate, nowMs],
  )

  const milestone = useMemo(
    () => computeNextMilestone(breakdown.totalDays),
    [breakdown.totalDays],
  )

  const upcomingList = useMemo(
    () => computeUpcomingEvents(effectiveLoveDate, anniversaries, nowMs),
    [effectiveLoveDate, anniversaries, nowMs],
  )

  const closestUpcoming = upcomingList.find((i) => i.daysLeft >= 0)

  // Handle create anniversary
  async function handleCreateAnniversary(e: FormEvent) {
    e.preventDefault()
    const cleanTitle = newTitle.trim()
    if (!cleanTitle) {
      setErrorMsg('Vui lòng nhập tên ngày kỷ niệm')
      return
    }

    setSubmittingAnniv(true)
    setErrorMsg(null)
    try {
      const isoDate = new Date(`${newDate}T00:00:00.000Z`).toISOString()
      const resp = await createCoupleAnniversary({
        title: cleanTitle,
        event_date: isoDate,
        is_recurring: newRecurring,
        icon: newIcon,
      })
      if (resp.success && resp.data) {
        setAnniversaries((prev) => [...prev, resp.data!])
        setNewTitle('')
        setNewIcon('heart')
      } else {
        setErrorMsg(resp.message || 'Không thể tạo kỷ niệm mới.')
      }
    } catch {
      setErrorMsg('Lỗi khi gửi yêu cầu tới server.')
    } finally {
      setSubmittingAnniv(false)
    }
  }

  // Handle delete anniversary
  async function handleDeleteAnniversary(id: string) {
    setErrorMsg(null)
    try {
      const resp = await deleteCoupleAnniversary(id)
      if (resp.success) {
        setAnniversaries((prev) => prev.filter((a) => a.id !== id))
      } else {
        setErrorMsg(resp.message || 'Không thể xóa ngày kỷ niệm.')
      }
    } catch {
      setErrorMsg('Lỗi khi xóa ngày kỷ niệm.')
    }
  }

  // Handle update love start date
  async function handleUpdateLoveDate(e: FormEvent) {
    e.preventDefault()
    setSubmittingDate(true)
    setErrorMsg(null)
    try {
      const iso = new Date(`${loveStartDateInput}T00:00:00.000Z`).toISOString()
      const resp = await updateCoupleAnniveDate({ love_start_date: iso })
      if (resp.success && resp.data) {
        if (onCoupleUpdated) {
          onCoupleUpdated(resp.data)
        }
      } else {
        setErrorMsg(resp.message || 'Không thể cập nhật ngày bắt đầu yêu.')
      }
    } catch {
      setErrorMsg('Lỗi khi cập nhật ngày bắt đầu yêu.')
    } finally {
      setSubmittingDate(false)
    }
  }

  // ==========================================
  // COMPACT / BANNER VARIANT (For Chat Screen)
  // ==========================================
  if (variant === 'banner') {
    return (
      <>
        <div
          role="button"
          tabIndex={0}
          onClick={() => {
            if (onNavigateToCouple) {
              onNavigateToCouple()
            } else {
              setShowModal(true)
            }
          }}
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ' ') {
              if (onNavigateToCouple) {
                onNavigateToCouple()
              } else {
                setShowModal(true)
              }
            }
          }}
          className="mx-3 my-2 cursor-pointer select-none rounded-2xl border border-rose-500/25 bg-gradient-to-r from-rose-950/40 via-slate-900/90 to-purple-950/40 p-3.5 shadow-lg shadow-rose-950/20 transition-all active:scale-[0.99] hover:border-rose-500/40"
        >
          <div className="flex items-center justify-between gap-3">
            <div className="flex items-center gap-3 min-w-0">
              <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl border border-rose-500/30 bg-rose-500/15 text-rose-400">
                <Heart className="h-6 w-6 animate-pulse" />
              </div>
              <div className="min-w-0">
                <div className="flex items-baseline gap-1.5">
                  <span className="text-xl font-black tracking-tight text-white font-mono">
                    {breakdown.totalDays}
                  </span>
                  <span className="text-xs font-semibold text-rose-300">
                    ngày bên nhau
                  </span>
                </div>
                {closestUpcoming ? (
                  <p className="truncate text-[11px] text-slate-300">
                    {closestUpcoming.daysLeft === 0 ? (
                      <span className="font-semibold text-rose-400">
                        🎉 Hôm nay: {closestUpcoming.title}
                      </span>
                    ) : (
                      <span>
                        Sắp tới: {closestUpcoming.title} (còn{' '}
                        <strong className="text-rose-400 font-mono">
                          {closestUpcoming.daysLeft}
                        </strong>{' '}
                        ngày)
                      </span>
                    )}
                  </p>
                ) : (
                  <p className="text-[11px] text-slate-400">
                    Chạm để xem kỷ niệm & đếm ngược
                  </p>
                )}
              </div>
            </div>

            <div className="flex items-center gap-1 shrink-0 text-slate-400">
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation()
                  setShowModal(true)
                }}
                className="rounded-lg border border-slate-700/60 bg-slate-800/80 px-2.5 py-1 text-[11px] font-medium text-rose-200 hover:bg-slate-700 transition-colors"
              >
                Kỷ niệm
              </button>
              <ChevronRight className="h-4 w-4" />
            </div>
          </div>
        </div>

        {showModal && renderManagementModal()}
      </>
    )
  }

  // ==========================================
  // FULL VARIANT (For CoupleScreen Hero)
  // ==========================================
  return (
    <div className="mt-4">
      {/* Main Counter Display */}
      <div className="relative text-center">
        <div className="inline-flex items-center justify-center gap-2">
          <Heart className="h-6 w-6 fill-rose-500 text-rose-500 animate-pulse" />
          <p className="text-5xl font-extrabold tracking-tight text-rose-400 font-mono">
            {breakdown.totalDays}
          </p>
          <Heart className="h-6 w-6 fill-rose-500 text-rose-500 animate-pulse" />
        </div>
        <p className="mt-1 text-xs font-bold uppercase tracking-widest text-rose-200/90">
          Ngày bên nhau
        </p>
      </div>

      {/* 6-Grid Real-Time Clock */}
      <div className="mt-4 grid grid-cols-6 gap-1.5 text-center">
        {[
          { label: 'Năm', val: breakdown.years },
          { label: 'Tháng', val: breakdown.months },
          { label: 'Ngày', val: breakdown.days },
          { label: 'Giờ', val: breakdown.hours },
          { label: 'Phút', val: breakdown.minutes },
          { label: 'Giây', val: breakdown.seconds },
        ].map((unit) => (
          <div
            key={unit.label}
            className="rounded-lg border border-rose-500/20 bg-slate-950/80 py-1.5 shadow-inner"
          >
            <p className="font-mono text-sm font-bold text-white">
              {String(unit.val).padStart(2, '0')}
            </p>
            <p className="text-[10px] text-slate-400">{unit.label}</p>
          </div>
        ))}
      </div>

      {/* Milestone Progress Bar */}
      <div className="mt-3.5 rounded-xl border border-slate-800 bg-slate-950/90 p-3">
        <div className="flex items-center justify-between text-xs">
          <span className="font-medium text-slate-300 flex items-center gap-1.5">
            <Star className="h-3.5 w-3.5 text-yellow-400" />
            Cột mốc {milestone.target} ngày
          </span>
          <span className="font-mono text-rose-300">
            Còn {milestone.remaining} ngày ({milestone.pct}%)
          </span>
        </div>
        <div className="mt-2 h-2 w-full overflow-hidden rounded-full bg-slate-800">
          <div
            className="h-full rounded-full bg-gradient-to-r from-rose-500 to-pink-500 transition-[width] duration-300"
            style={{ width: `${milestone.pct}%` }}
          />
        </div>
      </div>

      {/* Upcoming Anniversaries Horizontal Cards */}
      <div className="mt-3.5">
        <div className="flex items-center justify-between mb-2">
          <span className="text-[11px] font-bold uppercase tracking-wider text-slate-400 flex items-center gap-1">
            <Calendar className="h-3.5 w-3.5 text-rose-400" />
            Kỷ niệm sắp tới
          </span>
          <button
            type="button"
            onClick={() => setShowModal(true)}
            className="rounded-md border border-slate-700 bg-slate-800/80 px-2 py-0.5 text-[11px] font-semibold text-rose-300 hover:bg-slate-700 transition-colors"
          >
            + Quản lý kỷ niệm
          </button>
        </div>

        {upcomingList.length === 0 ? (
          <div className="rounded-xl border border-slate-800/80 bg-slate-950/60 p-3 text-center text-xs text-slate-500">
            Chưa có ngày kỷ niệm nào. Bấm &quot;Quản lý kỷ niệm&quot; để thêm sinh nhật hoặc ngày hẹn hò!
          </div>
        ) : (
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
            {upcomingList.slice(0, 4).map((item) => (
              <div
                key={item.id}
                className="flex items-center justify-between gap-2 rounded-xl border border-slate-800 bg-slate-950/70 p-2.5 transition-colors hover:border-slate-700"
              >
                <div className="flex items-center gap-2 min-w-0">
                  <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-slate-800 bg-slate-900">
                    {renderAnniversaryIcon(item.icon, 'w-4 h-4')}
                  </div>
                  <div className="min-w-0">
                    <p className="truncate text-xs font-semibold text-white">
                      {item.title}
                    </p>
                    <p className="text-[10px] text-slate-400">
                      {item.eventDateFormatted}{' '}
                      {item.isRecurring ? '• Hàng năm' : ''}
                    </p>
                  </div>
                </div>

                <div className="shrink-0 text-right">
                  {item.daysLeft === 0 ? (
                    <span className="rounded-md bg-rose-500/20 px-2 py-0.5 text-[11px] font-bold text-rose-300">
                      Hôm nay!
                    </span>
                  ) : item.daysLeft > 0 ? (
                    <div className="font-mono text-xs font-bold text-rose-400">
                      Còn {item.daysLeft} ngày
                    </div>
                  ) : (
                    <div className="font-mono text-[10px] text-slate-500">
                      Đã qua {Math.abs(item.daysLeft)} ngày
                    </div>
                  )}
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {showModal && renderManagementModal()}
    </div>
  )

  // ==========================================
  // MANAGEMENT MODAL (Create, Edit Date, Delete)
  // ==========================================
  function renderManagementModal() {
    return (
      <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/85 p-4 backdrop-blur-sm">
        <div className="w-full max-w-lg max-h-[90vh] overflow-y-auto rounded-2xl border border-slate-800 bg-slate-950 p-5 shadow-2xl">
          {/* Modal Header */}
          <div className="flex items-center justify-between border-b border-slate-800/80 pb-3">
            <div className="flex items-center gap-2">
              <Calendar className="h-5 w-5 text-rose-400" />
              <h3 className="text-base font-bold text-white">
                Đếm ngày yêu & Kỷ niệm
              </h3>
            </div>
            <button
              type="button"
              onClick={() => {
                setShowModal(false)
                setErrorMsg(null)
              }}
              className="flex h-11 w-11 items-center justify-center rounded-xl text-slate-400 hover:bg-slate-900 hover:text-white transition-colors"
              aria-label="Đóng"
            >
              <X className="h-5 w-5" />
            </button>
          </div>

          {errorMsg && (
            <div className="mt-3 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-200">
              {errorMsg}
            </div>
          )}

          {/* Section 1: Update Love Start Date */}
          <div className="mt-4 rounded-xl border border-slate-800/80 bg-slate-900/60 p-3.5">
            <h4 className="text-xs font-bold uppercase tracking-wider text-slate-300">
              1. Ngày bắt đầu yêu nhau
            </h4>
            <p className="mt-0.5 text-[11px] text-slate-400">
              Mốc thời gian dùng để đếm số ngày bên nhau của hai bạn.
            </p>
            <form onSubmit={handleUpdateLoveDate} className="mt-3 flex gap-2">
              <input
                type="date"
                value={loveStartDateInput}
                onChange={(e) => setLoveStartDateInput(e.target.value)}
                className="flex-1 rounded-xl border border-slate-800 bg-slate-950 px-3 py-2 text-sm text-white focus:border-rose-500 focus:outline-none min-h-[44px]"
              />
              <button
                type="submit"
                disabled={submittingDate}
                className="min-h-[44px] rounded-xl bg-slate-800 px-4 text-xs font-semibold text-rose-300 hover:bg-slate-700 disabled:opacity-50 transition-colors"
              >
                {submittingDate ? 'Đang lưu...' : 'Lưu ngày'}
              </button>
            </form>
          </div>

          {/* Section 2: Add New Anniversary */}
          <div className="mt-4 rounded-xl border border-slate-800/80 bg-slate-900/60 p-3.5">
            <h4 className="text-xs font-bold uppercase tracking-wider text-slate-300">
              2. Thêm ngày kỷ niệm mới
            </h4>
            <form onSubmit={handleCreateAnniversary} className="mt-3 space-y-3">
              <div>
                <label className="block text-[11px] uppercase tracking-wider text-slate-400 mb-1">
                  Tên kỷ niệm
                </label>
                <input
                  type="text"
                  maxLength={128}
                  placeholder="VD: Sinh nhật em, Ngày hẹn hò đầu tiên..."
                  value={newTitle}
                  onChange={(e) => setNewTitle(e.target.value)}
                  className="w-full rounded-xl border border-slate-800 bg-slate-950 px-3 py-2.5 text-sm text-white placeholder-slate-600 focus:border-rose-500 focus:outline-none min-h-[44px]"
                />
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                <div>
                  <label className="block text-[11px] uppercase tracking-wider text-slate-400 mb-1">
                    Ngày diễn ra
                  </label>
                  <input
                    type="date"
                    value={newDate}
                    onChange={(e) => setNewDate(e.target.value)}
                    className="w-full rounded-xl border border-slate-800 bg-slate-950 px-3 py-2 text-sm text-white focus:border-rose-500 focus:outline-none min-h-[44px]"
                  />
                </div>

                <div>
                  <label className="block text-[11px] uppercase tracking-wider text-slate-400 mb-1">
                    Biểu tượng
                  </label>
                  <div className="grid grid-cols-6 gap-1">
                    {AVAILABLE_ICONS.map((item) => {
                      const IconComp = item.icon
                      const isSelected = newIcon === item.id
                      return (
                        <button
                          key={item.id}
                          type="button"
                          onClick={() => setNewIcon(item.id)}
                          className={`flex h-11 items-center justify-center rounded-lg border transition-all ${
                            isSelected
                              ? 'border-rose-500 bg-rose-500/20'
                              : 'border-slate-800 bg-slate-950 hover:border-slate-700'
                          }`}
                          title={item.label}
                        >
                          <IconComp className={`h-4 w-4 ${item.color}`} />
                        </button>
                      )
                    })}
                  </div>
                </div>
              </div>

              <div className="flex items-center gap-2 pt-1">
                <input
                  type="checkbox"
                  id="anniv-recurring"
                  checked={newRecurring}
                  onChange={(e) => setNewRecurring(e.target.checked)}
                  className="h-4 w-4 rounded border-slate-700 bg-slate-950 text-rose-600 focus:ring-rose-500"
                />
                <label
                  htmlFor="anniv-recurring"
                  className="text-xs text-slate-300 select-none cursor-pointer"
                >
                  Lặp lại hàng năm (như sinh nhật, ngày kỷ niệm)
                </label>
              </div>

              <button
                type="submit"
                disabled={submittingAnniv || !newTitle.trim()}
                className="w-full min-h-[44px] flex items-center justify-center gap-1.5 rounded-xl bg-rose-600 font-semibold text-sm text-white hover:bg-rose-500 disabled:opacity-50 transition-colors"
              >
                <Plus className="h-4 w-4" />
                {submittingAnniv ? 'Đang lưu...' : 'Lưu ngày kỷ niệm'}
              </button>
            </form>
          </div>

          {/* Section 3: Anniversaries List */}
          <div className="mt-4">
            <h4 className="text-xs font-bold uppercase tracking-wider text-slate-400 mb-2">
              Danh sách kỷ niệm ({anniversaries.length})
            </h4>

            {loading ? (
              <p className="py-4 text-center text-xs text-slate-500">
                Đang tải danh sách kỷ niệm...
              </p>
            ) : anniversaries.length === 0 ? (
              <p className="py-4 text-center text-xs text-slate-500">
                Chưa có ngày kỷ niệm riêng.
              </p>
            ) : (
              <div className="space-y-2">
                {anniversaries.map((ann) => (
                  <div
                    key={ann.id}
                    className="flex items-center justify-between gap-2 rounded-xl border border-slate-800 bg-slate-900/50 p-3"
                  >
                    <div className="flex items-center gap-3 min-w-0">
                      <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl border border-slate-800 bg-slate-950">
                        {renderAnniversaryIcon(ann.icon, 'w-5 h-5')}
                      </div>
                      <div className="min-w-0">
                        <p className="text-sm font-semibold text-white truncate">
                          {ann.title}
                        </p>
                        <p className="text-xs text-slate-400">
                          {new Date(ann.event_date).toLocaleDateString('vi-VN')}{' '}
                          {ann.is_recurring ? '• Lặp lại hàng năm' : ''}
                        </p>
                      </div>
                    </div>

                    <button
                      type="button"
                      onClick={() => void handleDeleteAnniversary(ann.id)}
                      className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl text-rose-400 hover:bg-rose-500/10 transition-colors"
                      title="Xóa kỷ niệm"
                      aria-label="Xóa kỷ niệm"
                    >
                      <Trash2 className="h-4 w-4" />
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      </div>
    )
  }
})
