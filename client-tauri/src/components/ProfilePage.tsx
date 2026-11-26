import { useState, useEffect, useRef, type ChangeEvent } from 'react'
import {
  ArrowLeft,
  Camera,
  Calendar,
  User,
  Heart,
  Sparkles,
  Check,
  Edit3,
  X,
  Loader2,
  Share2,
  MessageCircle,
  AlertCircle,
  Palette,
  Clock,
  Shield,
  ThumbsUp,
  MessageSquare,
} from 'lucide-react'
import type { UserProfile, UpdateProfileRequest } from '../types/session'
import type { FeedPostDto } from '../types/feed'
import type { ClientCoupleStatus } from '../types/couple'
import {
  getMyProfile,
  getUserProfile,
  updateMyProfile,
  uploadAvatar,
  uploadCover,
  getUserPosts,
  getCoupleStatus,
  reactFeedPost,
  unreactFeedPost,
} from '../lib/tauriApi'
import { getApiBaseUrl } from '../lib/appSettings'

export const PROFILE_THEMES: Record<
  string,
  {
    name: string
    color: string
    badgeClass: string
    bannerGradient: string
    accentColor: string
    ringColor: string
    activeTabClass: string
  }
> = {
  indigo: {
    name: 'Chàm Huyền Bí',
    color: '#6366f1',
    badgeClass: 'bg-indigo-500/20 text-indigo-300 border-indigo-500/30',
    bannerGradient: 'from-indigo-900 via-indigo-950 to-slate-950',
    accentColor: 'text-indigo-400',
    ringColor: 'ring-indigo-500',
    activeTabClass: 'text-indigo-400 border-indigo-500',
  },
  rose: {
    name: 'Hồng Ngọt Ngào',
    color: '#f43f5e',
    badgeClass: 'bg-rose-500/20 text-rose-300 border-rose-500/30',
    bannerGradient: 'from-rose-900 via-pink-950 to-slate-950',
    accentColor: 'text-rose-400',
    ringColor: 'ring-rose-500',
    activeTabClass: 'text-rose-400 border-rose-500',
  },
  violet: {
    name: 'Tím Mộng Mơ',
    color: '#8b5cf6',
    badgeClass: 'bg-violet-500/20 text-violet-300 border-violet-500/30',
    bannerGradient: 'from-violet-900 via-purple-950 to-slate-950',
    accentColor: 'text-violet-400',
    ringColor: 'ring-violet-500',
    activeTabClass: 'text-violet-400 border-violet-500',
  },
  emerald: {
    name: 'Xanh Lục Bảo',
    color: '#10b981',
    badgeClass: 'bg-emerald-500/20 text-emerald-300 border-emerald-500/30',
    bannerGradient: 'from-emerald-900 via-teal-950 to-slate-950',
    accentColor: 'text-emerald-400',
    ringColor: 'ring-emerald-500',
    activeTabClass: 'text-emerald-400 border-emerald-500',
  },
  amber: {
    name: 'Hổ Phách Ấm',
    color: '#f59e0b',
    badgeClass: 'bg-amber-500/20 text-amber-300 border-amber-500/30',
    bannerGradient: 'from-amber-900 via-orange-950 to-slate-950',
    accentColor: 'text-amber-400',
    ringColor: 'ring-amber-500',
    activeTabClass: 'text-amber-400 border-amber-500',
  },
  cyan: {
    name: 'Xanh Biển Sâu',
    color: '#06b6d4',
    badgeClass: 'bg-cyan-500/20 text-cyan-300 border-cyan-500/30',
    bannerGradient: 'from-cyan-900 via-sky-950 to-slate-950',
    accentColor: 'text-cyan-400',
    ringColor: 'ring-cyan-500',
    activeTabClass: 'text-cyan-400 border-cyan-500',
  },
  blue: {
    name: 'Xanh Lam Cổ Điển',
    color: '#3b82f6',
    badgeClass: 'bg-blue-500/20 text-blue-300 border-blue-500/30',
    bannerGradient: 'from-blue-900 via-sky-950 to-slate-950',
    accentColor: 'text-blue-400',
    ringColor: 'ring-blue-500',
    activeTabClass: 'text-blue-400 border-blue-500',
  },
}

interface ProfilePageProps {
  userId?: string
  currentUser: UserProfile
  isLowEnd?: boolean
  onClose: () => void
  onUserUpdated?: (updated: UserProfile) => void
  onOpenChatWithUser?: (userId: string) => void
}

function resolveMediaUrl(url: string | null | undefined, apiBaseUrl: string): string {
  if (!url) return ''
  if (
    url.startsWith('http://') ||
    url.startsWith('https://') ||
    url.startsWith('blob:') ||
    url.startsWith('data:')
  ) {
    return url
  }
  const base = apiBaseUrl.replace(/\/+$/, '')
  const path = url.startsWith('/') ? url : `/${url}`
  return `${base}${path}`
}

async function resizeAndCompressImage(
  file: File,
  maxWidth: number,
  maxHeight: number,
): Promise<{ previewUrl: string; bytes: number[] }> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = (e) => {
      const img = new Image()
      img.onload = () => {
        let { width, height } = img
        if (width > maxWidth || height > maxHeight) {
          const ratio = Math.min(maxWidth / width, maxHeight / height)
          width = Math.round(width * ratio)
          height = Math.round(height * ratio)
        }
        const canvas = document.createElement('canvas')
        canvas.width = width
        canvas.height = height
        const ctx = canvas.getContext('2d')
        if (!ctx) {
          reject(new Error('Canvas context unavailable'))
          return
        }
        ctx.drawImage(img, 0, 0, width, height)
        canvas.toBlob(
          (blob) => {
            if (!blob) {
              reject(new Error('Canvas blob generation failed'))
              return
            }
            blob
              .arrayBuffer()
              .then((buf) => {
                const bytes = Array.from(new Uint8Array(buf))
                const previewUrl = URL.createObjectURL(blob)
                resolve({ previewUrl, bytes })
              })
              .catch(reject)
          },
          'image/webp',
          0.85,
        )
      }
      img.onerror = () => reject(new Error('Khong the doc file anh'))
      img.src = e.target?.result as string
    }
    reader.onerror = () => reject(new Error('Loi doc tep'))
    reader.readAsDataURL(file)
  })
}

export function ProfilePage({
  userId,
  currentUser,
  isLowEnd: _isLowEnd,
  onClose,
  onUserUpdated,
  onOpenChatWithUser,
}: ProfilePageProps) {
  const isSelf = !userId || userId === currentUser.id
  const targetId = userId || currentUser.id

  const [profile, setProfile] = useState<UserProfile>(
    isSelf ? currentUser : { ...currentUser, id: targetId },
  )
  const [loadingProfile, setLoadingProfile] = useState(!isSelf)
  const [activeTab, setActiveTab] = useState<'posts' | 'about'>('posts')

  // Couple status (if self)
  const [coupleStatus, setCoupleStatus] = useState<ClientCoupleStatus | null>(null)

  // Posts timeline
  const [userPosts, setUserPosts] = useState<FeedPostDto[]>([])
  const [loadingPosts, setLoadingPosts] = useState(true)

  // Edit Modal State
  const [editOpen, setEditOpen] = useState(false)
  const [editDisplayName, setEditDisplayName] = useState(profile.display_name)
  const [editBio, setEditBio] = useState(profile.bio || '')
  const [editBirthday, setEditBirthday] = useState(profile.birthday || '')
  const [editGender, setEditGender] = useState(profile.gender || '')
  const [editNickname, setEditNickname] = useState(profile.nickname_for_partner || '')
  const [editTheme, setEditTheme] = useState(profile.profile_theme || 'indigo')

  // Image upload states in modal
  const [pendingAvatar, setPendingAvatar] = useState<{
    previewUrl: string
    bytes: number[]
  } | null>(null)
  const [pendingCover, setPendingCover] = useState<{
    previewUrl: string
    bytes: number[]
  } | null>(null)

  const [savingProfile, setSavingProfile] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [saveSuccess, setSaveSuccess] = useState<string | null>(null)
  const [copiedLink, setCopiedLink] = useState(false)

  const avatarInputRef = useRef<HTMLInputElement>(null)
  const coverInputRef = useRef<HTMLInputElement>(null)

  const apiBaseUrl = getApiBaseUrl()
  const currentTheme = PROFILE_THEMES[profile.profile_theme || 'indigo'] || PROFILE_THEMES.indigo

  // Load target user profile
  useEffect(() => {
    let active = true
    async function loadData() {
      if (isSelf) {
        setProfile(currentUser)
        // Refresh own profile in background
        const res = await getMyProfile()
        if (active && res.success && res.data) {
          setProfile(res.data)
        }
        const cRes = await getCoupleStatus()
        if (active && cRes.success && cRes.data) {
          setCoupleStatus(cRes.data)
        }
      } else {
        setLoadingProfile(true)
        const res = await getUserProfile(targetId)
        if (active && res.success && res.data) {
          setProfile(res.data)
        }
        setLoadingProfile(false)
      }

      // Load user posts
      setLoadingPosts(true)
      const postsRes = await getUserPosts({ authorId: targetId, limit: 30 })
      if (active && postsRes.success && postsRes.data) {
        setUserPosts(postsRes.data.posts)
      }
      if (active) setLoadingPosts(false)
    }

    void loadData()
    return () => {
      active = false
    }
  }, [targetId, isSelf, currentUser])

  // Reset edit state when opening modal
  function openEditModal() {
    setEditDisplayName(profile.display_name)
    setEditBio(profile.bio || '')
    setEditBirthday(profile.birthday || '')
    setEditGender(profile.gender || '')
    setEditNickname(profile.nickname_for_partner || '')
    setEditTheme(profile.profile_theme || 'indigo')
    setPendingAvatar(null)
    setPendingCover(null)
    setSaveError(null)
    setSaveSuccess(null)
    setEditOpen(true)
  }

  // Handle avatar file selection
  async function handleSelectAvatarFile(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]
    e.target.value = ''
    if (!file) return
    try {
      const processed = await resizeAndCompressImage(file, 480, 480)
      setPendingAvatar(processed)
    } catch {
      setSaveError('Không thể xử lý ảnh đại diện. Vui lòng chọn ảnh khác.')
    }
  }

  // Handle cover file selection
  async function handleSelectCoverFile(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]
    e.target.value = ''
    if (!file) return
    try {
      const processed = await resizeAndCompressImage(file, 1200, 600)
      setPendingCover(processed)
    } catch {
      setSaveError('Không thể xử lý ảnh bìa. Vui lòng chọn ảnh khác.')
    }
  }

  // Submit profile changes
  async function handleSaveProfile() {
    const cleanName = editDisplayName.trim()
    if (!cleanName) {
      setSaveError('Tên hiển thị không được để trống')
      return
    }
    if (editBio.length > 160) {
      setSaveError('Tiểu sử không được vượt quá 160 ký tự')
      return
    }

    setSavingProfile(true)
    setSaveError(null)

    try {
      // 1. Upload new avatar if picked
      if (pendingAvatar) {
        const avRes = await uploadAvatar(pendingAvatar.bytes)
        if (!avRes.success) {
          setSaveError(avRes.message || 'Lỗi khi tải ảnh đại diện lên')
          setSavingProfile(false)
          return
        }
      }

      // 2. Upload new cover if picked
      if (pendingCover) {
        const covRes = await uploadCover(pendingCover.bytes)
        if (!covRes.success) {
          setSaveError(covRes.message || 'Lỗi khi tải ảnh bìa lên')
          setSavingProfile(false)
          return
        }
      }

      // 3. Update profile fields
      const updateReq: UpdateProfileRequest = {
        display_name: cleanName,
        bio: editBio.trim() || undefined,
        birthday: editBirthday || undefined,
        gender: editGender || undefined,
        nickname_for_partner: editNickname.trim() || undefined,
        profile_theme: editTheme,
      }

      const updateRes = await updateMyProfile(updateReq)
      if (!updateRes.success || !updateRes.data) {
        setSaveError(updateRes.message || 'Lỗi khi cập nhật hồ sơ')
        setSavingProfile(false)
        return
      }

      const updated = updateRes.data
      setProfile(updated)
      onUserUpdated?.(updated)

      // Broadcast profile update event app-wide
      window.dispatchEvent(
        new CustomEvent('soullink:user-profile-updated', { detail: updated }),
      )

      setSaveSuccess('Cập nhật hồ sơ thành công!')
      setTimeout(() => {
        setEditOpen(false)
        setSaveSuccess(null)
      }, 1000)
    } catch {
      setSaveError('Đã xảy ra lỗi không xác định')
    } finally {
      setSavingProfile(false)
    }
  }

  // Handle post reaction
  async function handleToggleReaction(post: FeedPostDto) {
    const isLiked = post.my_reaction === 'LIKE'
    try {
      if (isLiked) {
        await unreactFeedPost(post.id)
        setUserPosts((prev) =>
          prev.map((p) =>
            p.id === post.id
              ? {
                  ...p,
                  my_reaction: undefined,
                  reactions: {
                    ...p.reactions,
                    like: Math.max(0, p.reactions.like - 1),
                    total: Math.max(0, p.reactions.total - 1),
                  },
                }
              : p,
          ),
        )
      } else {
        await reactFeedPost(post.id, 'LIKE')
        setUserPosts((prev) =>
          prev.map((p) =>
            p.id === post.id
              ? {
                  ...p,
                  my_reaction: 'LIKE',
                  reactions: {
                    ...p.reactions,
                    like: p.reactions.like + 1,
                    total: p.reactions.total + 1,
                  },
                }
              : p,
          ),
        )
      }
    } catch {
      // ignore
    }
  }

  function handleCopyProfileLink() {
    const link = `soullink://user/${profile.username}`
    navigator.clipboard.writeText(link).catch(() => {})
    setCopiedLink(true)
    setTimeout(() => setCopiedLink(false), 2000)
  }

  // Format date helper
  function formatDate(dStr?: string | null) {
    if (!dStr) return 'Chưa cập nhật'
    try {
      const d = new Date(dStr)
      return d.toLocaleDateString('vi-VN', {
        day: '2-digit',
        month: '2-digit',
        year: 'numeric',
      })
    } catch {
      return dStr
    }
  }

  // Couple days calculation
  const coupleDays =
    coupleStatus?.couple?.anniversary_date
      ? Math.max(
          1,
          Math.floor(
            (Date.now() - new Date(coupleStatus.couple.anniversary_date).getTime()) /
              (1000 * 60 * 60 * 24),
          ),
        )
      : null

  if (loadingProfile) {
    return (
      <div className="fixed inset-0 z-50 bg-slate-950 flex flex-col items-center justify-center text-slate-400">
        <Loader2 className="w-8 h-8 animate-spin text-indigo-500 mb-2" />
        <p className="text-sm">Đang tải hồ sơ...</p>
      </div>
    )
  }

  return (
    <div className="fixed inset-0 z-50 bg-slate-950 flex flex-col overflow-y-auto">
      {/* 1. TOP APP BAR */}
      <header className="sticky top-0 z-30 flex items-center justify-between px-4 py-3 bg-slate-950/80 backdrop-blur border-b border-slate-800/80">
        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={onClose}
            className="p-2 rounded-xl bg-slate-900/90 text-slate-300 hover:text-white hover:bg-slate-800 transition-colors"
            aria-label="Quay lại"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <div>
            <h1 className="text-base font-bold text-white truncate max-w-[200px]">
              {profile.display_name}
            </h1>
            <p className="text-[11px] text-slate-400">
              {userPosts.length} bài viết
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={handleCopyProfileLink}
          className="p-2 rounded-xl bg-slate-900/90 text-slate-300 hover:text-white hover:bg-slate-800 transition-colors flex items-center gap-1.5 text-xs"
          title="Chia sẻ liên kết hồ sơ"
        >
          {copiedLink ? (
            <Check className="w-4 h-4 text-emerald-400" />
          ) : (
            <Share2 className="w-4 h-4" />
          )}
        </button>
      </header>

      {/* 2. COVER PHOTO CONTAINER */}
      <div className="relative w-full h-44 sm:h-56 bg-slate-900 overflow-hidden">
        {profile.cover_url ? (
          <img
            src={resolveMediaUrl(profile.cover_url, apiBaseUrl)}
            alt="Ảnh bìa"
            className="w-full h-full object-cover"
          />
        ) : (
          <div
            className={`w-full h-full bg-gradient-to-r ${currentTheme.bannerGradient} flex items-center justify-center opacity-90`}
          >
            <Sparkles className="w-12 h-12 text-white/10" />
          </div>
        )}

        {/* Cover camera button (self only) */}
        {isSelf && (
          <button
            type="button"
            onClick={openEditModal}
            className="absolute bottom-3 right-3 px-3 py-1.5 rounded-xl bg-slate-950/70 hover:bg-slate-900/90 text-white text-xs font-semibold backdrop-blur border border-white/10 flex items-center gap-1.5 shadow-lg transition-transform active:scale-95"
          >
            <Camera className="w-3.5 h-3.5" />
            <span>Đổi ảnh bìa</span>
          </button>
        )}
      </div>

      {/* 3. PROFILE HEADER INFO & OVERLAPPING AVATAR */}
      <div className="px-4 pb-4 border-b border-slate-900 bg-slate-950">
        <div className="flex justify-between items-end -mt-14 mb-3">
          {/* Overlapping rounded avatar */}
          <div className="relative">
            <div className="w-24 h-24 rounded-full p-1 bg-slate-950 shadow-xl">
              <div className="w-full h-full rounded-full bg-slate-800 overflow-hidden border-2 border-slate-900 flex items-center justify-center">
                {profile.avatar_url ? (
                  <img
                    src={resolveMediaUrl(profile.avatar_url, apiBaseUrl)}
                    alt={profile.display_name}
                    className="w-full h-full object-cover"
                  />
                ) : (
                  <span className="text-2xl font-bold text-white">
                    {profile.display_name.charAt(0).toUpperCase()}
                  </span>
                )}
              </div>
            </div>

            {/* Online indicator */}
            <span
              className={`absolute bottom-2 right-2 w-4 h-4 rounded-full border-2 border-slate-950 ${
                profile.is_online !== false ? 'bg-emerald-500' : 'bg-slate-600'
              }`}
              title={profile.is_online !== false ? 'Trực tuyến' : 'Ngoại tuyến'}
            />

            {/* Avatar camera badge (self only) */}
            {isSelf && (
              <button
                type="button"
                onClick={openEditModal}
                className="absolute bottom-0 right-0 p-1.5 rounded-full bg-indigo-600 hover:bg-indigo-500 text-white border-2 border-slate-950 shadow-md transition-transform active:scale-90"
                title="Đổi ảnh đại diện"
              >
                <Camera className="w-3.5 h-3.5" />
              </button>
            )}
          </div>

          {/* Action buttons (Edit Profile or Chat) */}
          <div className="flex items-center gap-2">
            {isSelf ? (
              <button
                type="button"
                onClick={openEditModal}
                className="px-4 py-2 rounded-xl text-xs font-semibold bg-slate-800 hover:bg-slate-700 text-white border border-slate-700 shadow-sm flex items-center gap-1.5 transition-colors"
              >
                <Edit3 className="w-3.5 h-3.5 text-indigo-400" />
                <span>Chỉnh sửa hồ sơ</span>
              </button>
            ) : (
              <button
                type="button"
                onClick={() => {
                  onClose()
                  onOpenChatWithUser?.(profile.id)
                }}
                className="px-4 py-2 rounded-xl text-xs font-semibold bg-indigo-600 hover:bg-indigo-500 text-white shadow-sm flex items-center gap-1.5 transition-colors"
              >
                <MessageCircle className="w-3.5 h-3.5" />
                <span>Nhắn tin</span>
              </button>
            )}
          </div>
        </div>

        {/* Name, Username & Couple Badge */}
        <div>
          <div className="flex items-center gap-2 flex-wrap">
            <h2 className="text-xl font-bold text-white tracking-tight">
              {profile.display_name}
            </h2>
            {profile.profile_theme && (
              <span
                className={`text-[10px] font-semibold px-2 py-0.5 rounded-full border ${currentTheme.badgeClass}`}
              >
                {currentTheme.name}
              </span>
            )}
          </div>
          <p className="text-xs text-slate-400 font-mono mt-0.5">
            @{profile.username}
          </p>

          {/* Couple Relationship Badge (if paired) */}
          {coupleStatus && coupleStatus.state === 'ACTIVE' && coupleStatus.partner && (
            <div className="mt-2.5 inline-flex items-center gap-2 px-3 py-1 rounded-full bg-rose-500/15 border border-rose-500/30 text-rose-300 text-xs font-medium">
              <Heart className="w-3.5 h-3.5 fill-rose-500 text-rose-500 animate-pulse" />
              <span>
                Hẹn hò cùng{' '}
                <strong className="text-white">
                  {profile.nickname_for_partner || coupleStatus.partner.display_name}
                </strong>
                {coupleDays ? ` · ${coupleDays} ngày yêu` : ''}
              </span>
            </div>
          )}

          {/* Bio section */}
          {profile.bio ? (
            <p className="mt-3 text-sm text-slate-200 leading-relaxed italic bg-slate-900/40 p-3 rounded-xl border border-slate-800/60">
              "{profile.bio}"
            </p>
          ) : (
            <p className="mt-2 text-xs text-slate-500 italic">
              {isSelf
                ? 'Chưa có tiểu sử. Hãy nhấn "Chỉnh sửa hồ sơ" để giới thiệu bản thân!'
                : 'Chưa có tiểu sử.'}
            </p>
          )}

          {/* Quick meta details */}
          <div className="mt-3 flex flex-wrap gap-y-1.5 gap-x-4 text-xs text-slate-400">
            {profile.birthday && (
              <div className="flex items-center gap-1.5">
                <Calendar className="w-3.5 h-3.5 text-indigo-400" />
                <span>Sinh ngày: {formatDate(profile.birthday)}</span>
              </div>
            )}
            {profile.gender && (
              <div className="flex items-center gap-1.5">
                <User className="w-3.5 h-3.5 text-indigo-400" />
                <span>Giới tính: {profile.gender}</span>
              </div>
            )}
            <div className="flex items-center gap-1.5">
              <Clock className="w-3.5 h-3.5 text-slate-500" />
              <span>Tham gia {formatDate(profile.created_at)}</span>
            </div>
          </div>
        </div>
      </div>

      {/* 4. TABS NAVIGATION */}
      <div className="flex border-b border-slate-900 bg-slate-950/60 sticky top-[57px] z-20 backdrop-blur">
        <button
          type="button"
          onClick={() => setActiveTab('posts')}
          className={`flex-1 py-3 text-xs font-semibold text-center border-b-2 transition-colors ${
            activeTab === 'posts'
              ? currentTheme.activeTabClass
              : 'text-slate-400 border-transparent hover:text-slate-200'
          }`}
        >
          Bài viết ({userPosts.length})
        </button>
        <button
          type="button"
          onClick={() => setActiveTab('about')}
          className={`flex-1 py-3 text-xs font-semibold text-center border-b-2 transition-colors ${
            activeTab === 'about'
              ? currentTheme.activeTabClass
              : 'text-slate-400 border-transparent hover:text-slate-200'
          }`}
        >
          Giới thiệu & Kỷ niệm
        </button>
      </div>

      {/* 5. TAB CONTENT */}
      <div className="flex-1 p-4 max-w-2xl mx-auto w-full">
        {activeTab === 'posts' && (
          <div className="space-y-4">
            {loadingPosts ? (
              <div className="py-12 flex flex-col items-center justify-center text-slate-400">
                <Loader2 className="w-6 h-6 animate-spin text-indigo-500 mb-2" />
                <p className="text-xs">Đang tải bài viết...</p>
              </div>
            ) : userPosts.length === 0 ? (
              <div className="py-12 text-center text-slate-500 bg-slate-900/30 rounded-2xl border border-slate-800/40">
                <p className="text-sm">Chưa có bài viết nào được đăng tải.</p>
                {isSelf && (
                  <p className="text-xs text-slate-400 mt-1">
                    Hãy vào tab Bảng tin để chia sẻ khoảnh khắc đầu tiên của bạn!
                  </p>
                )}
              </div>
            ) : (
              userPosts.map((post) => (
                <article
                  key={post.id}
                  className="rounded-2xl border border-slate-800/80 bg-slate-900/70 p-4 shadow-sm"
                >
                  <div className="flex items-center gap-2.5 mb-2.5">
                    <div className="w-8 h-8 rounded-full bg-slate-800 border border-slate-700 flex items-center justify-center overflow-hidden">
                      {profile.avatar_url ? (
                        <img
                          src={resolveMediaUrl(profile.avatar_url, apiBaseUrl)}
                          alt={profile.display_name}
                          className="w-full h-full object-cover"
                        />
                      ) : (
                        <span className="text-xs font-bold text-white">
                          {profile.display_name.charAt(0).toUpperCase()}
                        </span>
                      )}
                    </div>
                    <div>
                      <p className="text-xs font-bold text-white">
                        {profile.display_name}
                      </p>
                      <p className="text-[10px] text-slate-400">
                        {formatDate(post.created_at)}
                      </p>
                    </div>
                  </div>

                  {post.content && (
                    <p className="text-xs text-slate-200 leading-relaxed mb-3 whitespace-pre-wrap">
                      {post.content}
                    </p>
                  )}

                  {post.image_urls.length > 0 && (
                    <div
                      className={`grid gap-2 mb-3 rounded-xl overflow-hidden ${
                        post.image_urls.length === 1
                          ? 'grid-cols-1'
                          : post.image_urls.length === 2
                            ? 'grid-cols-2'
                            : 'grid-cols-2'
                      }`}
                    >
                      {post.image_urls.map((imgUrl, idx) => (
                        <img
                          key={idx}
                          src={resolveMediaUrl(imgUrl, apiBaseUrl)}
                          alt="Ảnh đính kèm"
                          className="w-full h-44 object-cover rounded-lg bg-slate-950"
                        />
                      ))}
                    </div>
                  )}

                  <div className="flex items-center justify-between pt-2 border-t border-slate-800/60 text-xs text-slate-400">
                    <button
                      type="button"
                      onClick={() => void handleToggleReaction(post)}
                      className={`flex items-center gap-1.5 px-2.5 py-1 rounded-lg transition-colors ${
                        post.my_reaction === 'LIKE'
                          ? 'text-indigo-400 bg-indigo-500/10'
                          : 'hover:text-white hover:bg-slate-800'
                      }`}
                    >
                      <ThumbsUp className="w-3.5 h-3.5" />
                      <span>{post.reactions.total || 0}</span>
                    </button>

                    <div className="flex items-center gap-1.5 text-slate-400">
                      <MessageSquare className="w-3.5 h-3.5" />
                      <span>{post.comments_count || 0} bình luận</span>
                    </div>
                  </div>
                </article>
              ))
            )}
          </div>
        )}

        {activeTab === 'about' && (
          <div className="space-y-4">
            {/* Identity Card */}
            <div className="rounded-2xl border border-slate-800/80 bg-slate-900/60 p-4 space-y-3">
              <h3 className="text-xs font-bold uppercase tracking-wider text-slate-400 flex items-center gap-1.5">
                <Shield className="w-4 h-4 text-indigo-400" />
                <span>Thông tin cá nhân & Bảo mật</span>
              </h3>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
                <div className="p-3 rounded-xl bg-slate-950/60 border border-slate-800/60">
                  <span className="text-slate-400 block text-[11px]">
                    Tên hiển thị
                  </span>
                  <span className="font-semibold text-white mt-0.5 block">
                    {profile.display_name}
                  </span>
                </div>

                <div className="p-3 rounded-xl bg-slate-950/60 border border-slate-800/60">
                  <span className="text-slate-400 block text-[11px]">
                    Tên người dùng
                  </span>
                  <span className="font-mono text-indigo-300 mt-0.5 block">
                    @{profile.username}
                  </span>
                </div>

                <div className="p-3 rounded-xl bg-slate-950/60 border border-slate-800/60">
                  <span className="text-slate-400 block text-[11px]">
                    Ngày sinh
                  </span>
                  <span className="font-semibold text-white mt-0.5 block">
                    {formatDate(profile.birthday)}
                  </span>
                </div>

                <div className="p-3 rounded-xl bg-slate-950/60 border border-slate-800/60">
                  <span className="text-slate-400 block text-[11px]">
                    Giới tính
                  </span>
                  <span className="font-semibold text-white mt-0.5 block">
                    {profile.gender || 'Chưa cập nhật'}
                  </span>
                </div>
              </div>

              {profile.nickname_for_partner && (
                <div className="p-3 rounded-xl bg-rose-500/10 border border-rose-500/20 text-xs">
                  <span className="text-rose-400 block text-[11px]">
                    Biệt danh cho người yêu
                  </span>
                  <span className="font-semibold text-rose-200 mt-0.5 block">
                    {profile.nickname_for_partner}
                  </span>
                </div>
              )}

              {/* Public key fingerprint */}
              <div className="p-3 rounded-xl bg-slate-950/60 border border-slate-800/60">
                <span className="text-slate-400 block text-[11px]">
                  Khóa công khai X25519 (E2EE)
                </span>
                <p className="font-mono text-[10px] text-slate-300 break-all mt-1">
                  {profile.public_key_x25519}
                </p>
              </div>
            </div>
          </div>
        )}
      </div>

      {/* 6. EDIT PROFILE MODAL / SHEET */}
      {editOpen && (
        <div className="fixed inset-0 z-50 bg-black/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="w-full max-w-lg max-h-[90vh] bg-slate-950 border border-slate-800 rounded-3xl flex flex-col overflow-hidden shadow-2xl animate-in fade-in zoom-in-95 duration-150">
            {/* Modal Header */}
            <div className="px-5 py-4 border-b border-slate-800/80 flex items-center justify-between">
              <h3 className="text-base font-bold text-white flex items-center gap-2">
                <Edit3 className="w-4 h-4 text-indigo-400" />
                <span>Chỉnh sửa trang cá nhân</span>
              </h3>
              <button
                type="button"
                onClick={() => setEditOpen(false)}
                className="p-1.5 rounded-xl hover:bg-slate-800 text-slate-400 hover:text-white transition-colors"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {/* Modal Form Scrollable Body */}
            <div className="flex-1 overflow-y-auto p-5 space-y-5 text-xs">
              {saveError && (
                <div className="p-3 rounded-xl bg-rose-500/10 border border-rose-500/30 text-rose-300 flex items-center gap-2">
                  <AlertCircle className="w-4 h-4 shrink-0" />
                  <span>{saveError}</span>
                </div>
              )}

              {saveSuccess && (
                <div className="p-3 rounded-xl bg-emerald-500/10 border border-emerald-500/30 text-emerald-300 flex items-center gap-2">
                  <Check className="w-4 h-4 shrink-0" />
                  <span>{saveSuccess}</span>
                </div>
              )}

              {/* Cover Preview & Change */}
              <div>
                <label className="block text-slate-300 font-semibold mb-1.5">
                  Ảnh bìa
                </label>
                <div className="relative w-full h-32 rounded-2xl bg-slate-900 overflow-hidden border border-slate-800">
                  {pendingCover ? (
                    <img
                      src={pendingCover.previewUrl}
                      alt="Ảnh bìa mới"
                      className="w-full h-full object-cover"
                    />
                  ) : profile.cover_url ? (
                    <img
                      src={resolveMediaUrl(profile.cover_url, apiBaseUrl)}
                      alt="Ảnh bìa hiện tại"
                      className="w-full h-full object-cover"
                    />
                  ) : (
                    <div className="w-full h-full bg-gradient-to-r from-indigo-900 to-slate-900 flex items-center justify-center opacity-70" />
                  )}

                  <button
                    type="button"
                    onClick={() => coverInputRef.current?.click()}
                    className="absolute inset-0 bg-black/40 hover:bg-black/60 flex items-center justify-center text-white font-semibold gap-1.5 transition-colors"
                  >
                    <Camera className="w-4 h-4" />
                    <span>Chọn ảnh bìa mới</span>
                  </button>
                  <input
                    ref={coverInputRef}
                    type="file"
                    accept="image/png,image/jpeg,image/webp"
                    className="hidden"
                    onChange={(e) => void handleSelectCoverFile(e)}
                  />
                </div>
              </div>

              {/* Avatar Preview & Change */}
              <div>
                <label className="block text-slate-300 font-semibold mb-1.5">
                  Ảnh đại diện
                </label>
                <div className="flex items-center gap-4">
                  <div className="relative w-20 h-20 rounded-full bg-slate-900 overflow-hidden border-2 border-indigo-500/40 shrink-0">
                    {pendingAvatar ? (
                      <img
                        src={pendingAvatar.previewUrl}
                        alt="Avatar mới"
                        className="w-full h-full object-cover"
                      />
                    ) : profile.avatar_url ? (
                      <img
                        src={resolveMediaUrl(profile.avatar_url, apiBaseUrl)}
                        alt="Avatar hiện tại"
                        className="w-full h-full object-cover"
                      />
                    ) : (
                      <div className="w-full h-full flex items-center justify-center text-xl font-bold text-white bg-slate-800">
                        {profile.display_name.charAt(0).toUpperCase()}
                      </div>
                    )}
                  </div>

                  <div className="flex-1">
                    <button
                      type="button"
                      onClick={() => avatarInputRef.current?.click()}
                      className="px-3.5 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-white font-semibold flex items-center gap-1.5 border border-slate-700 transition-colors"
                    >
                      <Camera className="w-3.5 h-3.5 text-indigo-400" />
                      <span>Đổi ảnh đại diện</span>
                    </button>
                    <p className="text-[11px] text-slate-500 mt-1">
                      Tự động nén WebP &lt; 300KB chuẩn Android/Tauri.
                    </p>
                    <input
                      ref={avatarInputRef}
                      type="file"
                      accept="image/png,image/jpeg,image/webp"
                      className="hidden"
                      onChange={(e) => void handleSelectAvatarFile(e)}
                    />
                  </div>
                </div>
              </div>

              {/* Display Name Input */}
              <div>
                <label className="block text-slate-300 font-semibold mb-1">
                  Tên hiển thị <span className="text-rose-400">*</span>
                </label>
                <input
                  type="text"
                  maxLength={64}
                  value={editDisplayName}
                  onChange={(e) => setEditDisplayName(e.target.value)}
                  placeholder="Nhập tên hiển thị..."
                  className="w-full px-3.5 py-2.5 rounded-xl bg-slate-900 border border-slate-800 text-white focus:outline-none focus:border-indigo-500"
                />
              </div>

              {/* Bio with live counter 0/160 */}
              <div>
                <div className="flex justify-between items-center mb-1">
                  <label className="text-slate-300 font-semibold">
                    Tiểu sử ngắn
                  </label>
                  <span
                    className={`text-[11px] font-mono ${
                      editBio.length > 150
                        ? 'text-amber-400'
                        : editBio.length > 160
                          ? 'text-rose-400 font-bold'
                          : 'text-slate-400'
                    }`}
                  >
                    {editBio.length}/160
                  </span>
                </div>
                <textarea
                  rows={3}
                  maxLength={160}
                  value={editBio}
                  onChange={(e) => setEditBio(e.target.value)}
                  placeholder="Giới thiệu đôi nét về bản thân (tối đa 160 ký tự)..."
                  className="w-full px-3.5 py-2.5 rounded-xl bg-slate-900 border border-slate-800 text-white focus:outline-none focus:border-indigo-500 resize-none"
                />
              </div>

              {/* Birthday and Gender */}
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label className="block text-slate-300 font-semibold mb-1">
                    Ngày sinh
                  </label>
                  <input
                    type="date"
                    value={editBirthday}
                    onChange={(e) => setEditBirthday(e.target.value)}
                    className="w-full px-3.5 py-2.5 rounded-xl bg-slate-900 border border-slate-800 text-white focus:outline-none focus:border-indigo-500"
                  />
                </div>

                <div>
                  <label className="block text-slate-300 font-semibold mb-1">
                    Giới tính
                  </label>
                  <select
                    value={editGender}
                    onChange={(e) => setEditGender(e.target.value)}
                    className="w-full px-3.5 py-2.5 rounded-xl bg-slate-900 border border-slate-800 text-white focus:outline-none focus:border-indigo-500"
                  >
                    <option value="">Chưa chọn</option>
                    <option value="Nam">Nam</option>
                    <option value="Nữ">Nữ</option>
                    <option value="Khác">Khác</option>
                    <option value="Bí mật">Bí mật</option>
                  </select>
                </div>
              </div>

              {/* Nickname for Partner */}
              <div>
                <label className="block text-slate-300 font-semibold mb-1">
                  Biệt danh riêng cho người yêu (Couple Mode)
                </label>
                <input
                  type="text"
                  maxLength={64}
                  value={editNickname}
                  onChange={(e) => setEditNickname(e.target.value)}
                  placeholder="Ví dụ: Bé iu, Chồng yêu, Cục cưng..."
                  className="w-full px-3.5 py-2.5 rounded-xl bg-slate-900 border border-slate-800 text-white focus:outline-none focus:border-indigo-500"
                />
              </div>

              {/* Profile Theme Picker */}
              <div>
                <label className="block text-slate-300 font-semibold mb-2 flex items-center gap-1.5">
                  <Palette className="w-3.5 h-3.5 text-indigo-400" />
                  <span>Tông màu chủ đạo trang cá nhân</span>
                </label>
                <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
                  {Object.entries(PROFILE_THEMES).map(([key, themeObj]) => (
                    <button
                      key={key}
                      type="button"
                      onClick={() => setEditTheme(key)}
                      className={`p-2 rounded-xl border flex items-center gap-2 text-left transition-all ${
                        editTheme === key
                          ? 'border-white bg-slate-800/90 shadow-md ring-2 ring-indigo-500/50'
                          : 'border-slate-800/60 bg-slate-900/40 hover:bg-slate-800/50'
                      }`}
                    >
                      <span
                        className="w-4 h-4 rounded-full shrink-0 shadow-inner"
                        style={{ backgroundColor: themeObj.color }}
                      />
                      <span className="text-[11px] text-slate-200 truncate">
                        {themeObj.name}
                      </span>
                    </button>
                  ))}
                </div>
              </div>
            </div>

            {/* Modal Actions Footer */}
            <div className="px-5 py-4 border-t border-slate-800/80 flex items-center justify-end gap-2.5 bg-slate-950/80">
              <button
                type="button"
                disabled={savingProfile}
                onClick={() => setEditOpen(false)}
                className="px-4 py-2 rounded-xl text-xs font-semibold text-slate-300 hover:text-white hover:bg-slate-800 transition-colors"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={savingProfile}
                onClick={() => void handleSaveProfile()}
                className="px-5 py-2 rounded-xl text-xs font-semibold bg-indigo-600 hover:bg-indigo-500 text-white transition-colors flex items-center gap-1.5 shadow-lg shadow-indigo-600/20 disabled:opacity-50"
              >
                {savingProfile ? (
                  <>
                    <Loader2 className="w-3.5 h-3.5 animate-spin" />
                    <span>Đang lưu...</span>
                  </>
                ) : (
                  <>
                    <Check className="w-3.5 h-3.5" />
                    <span>Lưu thay đổi</span>
                  </>
                )}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}
