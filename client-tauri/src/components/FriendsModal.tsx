import { useEffect, useRef, useState, useCallback } from 'react'
import {
  Users,
  UserPlus,
  Heart,
  Search,
  Check,
  X,
  Clock,
  MessageCircle,
  MoreVertical,
  UserX,
  Sparkles,
  Loader2,
  Inbox,
  AlertCircle,
} from 'lucide-react'
import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import {
  searchFriends,
  sendFriendRequest,
  listFriendRequests,
  respondFriendRequest,
  listFriends,
  deleteFriend,
} from '../lib/tauriApi'
import type {
  FriendItemDto,
  FriendRequestItemDto,
  UserSearchResultDto,
  FriendRequestReceivedUiEvent,
  FriendRequestAcceptedUiEvent,
} from '../types/friends'
import type { UserContactDto, PresenceUiEvent } from '../types/chat'

export type FriendsTab = 'search' | 'requests' | 'friends'

interface FriendsModalProps {
  isOpen: boolean
  onClose: () => void
  currentUserId: string
  initialTab?: FriendsTab
  onOpenChat?: (peer: UserContactDto) => void
  isLowEnd?: boolean
}

export function FriendsModal({
  isOpen,
  onClose,
  currentUserId: _currentUserId,
  initialTab = 'search',
  onOpenChat,
  isLowEnd: _isLowEnd,
}: FriendsModalProps) {
  const [activeTab, setActiveTab] = useState<FriendsTab>(initialTab)

  // 1. Search state
  const [searchQuery, setSearchQuery] = useState('')
  const [searchResults, setSearchResults] = useState<UserSearchResultDto[]>([])
  const [searching, setSearching] = useState(false)
  const [searchActionLoading, setSearchActionLoading] = useState<Record<string, boolean>>({})

  // 2. Requests state
  const [incomingRequests, setIncomingRequests] = useState<FriendRequestItemDto[]>([])
  const [outgoingRequests, setOutgoingRequests] = useState<FriendRequestItemDto[]>([])
  const [loadingRequests, setLoadingRequests] = useState(false)
  const [respondActionLoading, setRespondActionLoading] = useState<Record<string, boolean>>({})

  // 3. Friends state
  const [friendsList, setFriendsList] = useState<FriendItemDto[]>([])
  const [loadingFriends, setLoadingFriends] = useState(false)
  const [friendsFilter, setFriendsFilter] = useState('')
  const [menuFriendId, setMenuFriendId] = useState<string | null>(null)
  const [deletingFriendId, setDeletingFriendId] = useState<string | null>(null)

  // Feedback notifications
  const [toastMsg, setToastMsg] = useState<{ text: string; isError?: boolean } | null>(null)
  const searchTimeoutRef = useRef<number | null>(null)

  const showToast = useCallback((text: string, isError = false) => {
    setToastMsg({ text, isError })
    window.setTimeout(() => {
      setToastMsg((prev) => (prev?.text === text ? null : prev))
    }, 3500)
  }, [])

  // Sync tab with initialTab when opened
  useEffect(() => {
    if (isOpen) {
      setActiveTab(initialTab)
    }
  }, [isOpen, initialTab])

  // Load friend requests
  const refreshRequests = useCallback(async () => {
    setLoadingRequests(true)
    try {
      const res = await listFriendRequests()
      if (res.success && res.data) {
        setIncomingRequests(res.data.incoming)
        setOutgoingRequests(res.data.outgoing)
      }
    } catch {
      // Ignored
    } finally {
      setLoadingRequests(false)
    }
  }, [])

  // Load friends list
  const refreshFriends = useCallback(async () => {
    setLoadingFriends(true)
    try {
      const res = await listFriends()
      if (res.success && res.data) {
        setFriendsList(res.data)
      }
    } catch {
      // Ignored
    } finally {
      setLoadingFriends(false)
    }
  }, [])

  // Initial fetch on open
  useEffect(() => {
    if (isOpen) {
      void refreshRequests()
      void refreshFriends()
    }
  }, [isOpen, refreshRequests, refreshFriends])

  // Real-time WebSocket Listeners
  useEffect(() => {
    if (!isOpen) return
    let active = true
    const unlisteners: UnlistenFn[] = []

    async function setupListeners() {
      // Friend request received
      const u1 = await listen<FriendRequestReceivedUiEvent>(
        'friends://request-received',
        (event) => {
          if (!active) return
          showToast(`Bạn có lời mời ${event.payload.relation_type === 'couple' ? 'ghép đôi' : 'kết bạn'} mới từ ${event.payload.requester.display_name}!`)
          void refreshRequests()
        },
      )
      unlisteners.push(u1)

      // Friend request accepted
      const u2 = await listen<FriendRequestAcceptedUiEvent>(
        'friends://request-accepted',
        (event) => {
          if (!active) return
          showToast(`${event.payload.friend.display_name} đã chấp nhận lời mời ${event.payload.relation_type === 'couple' ? 'ghép đôi' : 'kết bạn'}!`)
          void refreshRequests()
          void refreshFriends()
        },
      )
      unlisteners.push(u2)

      // Online status changed
      const u3 = await listen<PresenceUiEvent>('chat://presence', (event) => {
        if (!active) return
        const { user_id, is_online, last_seen_at } = event.payload
        setFriendsList((prev) =>
          prev.map((f) =>
            f.user_id === user_id ? { ...f, is_online, last_seen_at } : f,
          ),
        )
        setSearchResults((prev) =>
          prev.map((u) => (u.id === user_id ? { ...u, is_online } : u)),
        )
      })
      unlisteners.push(u3)
    }

    void setupListeners()

    return () => {
      active = false
      for (const u of unlisteners) {
        u()
      }
    }
  }, [isOpen, refreshRequests, refreshFriends, showToast])

  // Debounced Search Handler
  const handleSearchChange = (query: string) => {
    setSearchQuery(query)
    if (searchTimeoutRef.current !== null) {
      window.clearTimeout(searchTimeoutRef.current)
    }

    const trimmed = query.trim()
    if (!trimmed) {
      setSearchResults([])
      setSearching(false)
      return
    }

    setSearching(true)
    searchTimeoutRef.current = window.setTimeout(async () => {
      try {
        const res = await searchFriends(trimmed)
        if (res.success && res.data) {
          setSearchResults(res.data)
        } else {
          setSearchResults([])
        }
      } catch {
        setSearchResults([])
      } finally {
        setSearching(false)
      }
    }, 280)
  }

  // Handle Send Friend / Couple Request
  const handleSendRequest = async (targetUser: UserSearchResultDto, relationType: 'friend' | 'couple') => {
    const key = `${targetUser.id}-${relationType}`
    setSearchActionLoading((prev) => ({ ...prev, [key]: true }))
    try {
      const res = await sendFriendRequest({
        targetUserId: targetUser.id,
        relationType,
      })
      if (res.success) {
        showToast(
          relationType === 'couple'
            ? `Đã gửi lời mời ghép đôi tới ${targetUser.display_name}!`
            : `Đã gửi lời mời kết bạn tới ${targetUser.display_name}!`,
        )
        setSearchResults((prev) =>
          prev.map((u) =>
            u.id === targetUser.id
              ? { ...u, relation_status: 'pending_sent', relation_type: relationType }
              : u,
          ),
        )
        void refreshRequests()
      } else {
        showToast(res.message || 'Không thể gửi lời mời.', true)
      }
    } catch {
      showToast('Lỗi khi gửi lời mời kết bạn.', true)
    } finally {
      setSearchActionLoading((prev) => ({ ...prev, [key]: false }))
    }
  }

  // Handle Respond to Request (Accept / Reject)
  const handleRespondRequest = async (requestId: string, action: 'accept' | 'reject') => {
    setRespondActionLoading((prev) => ({ ...prev, [requestId]: true }))
    try {
      const res = await respondFriendRequest({ requestId, action })
      if (res.success) {
        if (action === 'accept') {
          showToast(
            res.data?.couple_paired
              ? 'Đã đồng ý kết đôi! Không gian Tình yêu đã được kích hoạt!'
              : 'Đã chấp nhận lời mời kết bạn!',
          )
        } else {
          showToast('Đã từ chối lời mời kết bạn.')
        }
        setIncomingRequests((prev) => prev.filter((r) => r.id !== requestId))
        void refreshFriends()
      } else {
        showToast(res.message || 'Thao tác không thành công.', true)
      }
    } catch {
      showToast('Lỗi khi xử lý lời mời.', true)
    } finally {
      setRespondActionLoading((prev) => ({ ...prev, [requestId]: false }))
    }
  }

  // Handle Delete / Unfriend
  const handleDeleteFriend = async (friend: FriendItemDto) => {
    if (!window.confirm(`Bạn có chắc chắn muốn hủy kết bạn với "${friend.display_name}"?`)) {
      return
    }

    setDeletingFriendId(friend.user_id)
    try {
      const res = await deleteFriend(friend.user_id)
      if (res.success) {
        showToast(`Đã hủy kết bạn với ${friend.display_name}.`)
        setFriendsList((prev) => prev.filter((f) => f.user_id !== friend.user_id))
        setMenuFriendId(null)
      } else {
        showToast(res.message || 'Không thể hủy kết bạn.', true)
      }
    } catch {
      showToast('Lỗi khi hủy kết bạn.', true)
    } finally {
      setDeletingFriendId(null)
    }
  }

  // Handle Quick Chat Click
  const handleQuickChat = (friend: FriendItemDto | UserSearchResultDto) => {
    if (onOpenChat) {
      const friendId = 'user_id' in friend ? friend.user_id : friend.id
      const lastSeen = 'last_seen_at' in friend ? friend.last_seen_at : new Date().toISOString()
      onOpenChat({
        id: friendId,
        username: friend.username,
        display_name: friend.display_name,
        public_key_x25519: friend.public_key_x25519,
        avatar_url: friend.avatar_url ?? undefined,
        is_online: friend.is_online,
        last_seen_at: lastSeen,
      })
      onClose()
    }
  }

  if (!isOpen) return null

  const filteredFriends = friendsList.filter(
    (f) =>
      f.display_name.toLowerCase().includes(friendsFilter.toLowerCase()) ||
      f.username.toLowerCase().includes(friendsFilter.toLowerCase()),
  )

  const pendingIncomingCount = incomingRequests.length

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-3 sm:p-4 bg-black/80 backdrop-blur-sm animate-in fade-in duration-150">
      <div className="w-full max-w-lg h-[90vh] max-h-[720px] rounded-3xl border border-slate-800 bg-slate-950 flex flex-col overflow-hidden shadow-2xl shadow-indigo-950/20">
        
        {/* MODAL HEADER */}
        <div className="p-4 border-b border-slate-800/80 flex items-center justify-between shrink-0 bg-slate-900/40">
          <div className="flex items-center gap-2.5">
            <div className="p-2 rounded-xl bg-indigo-600/20 text-indigo-400">
              <Users className="w-5 h-5" />
            </div>
            <div>
              <h2 className="text-base font-bold text-white tracking-tight">
                Bạn bè & Kết nối
              </h2>
              <p className="text-xs text-slate-400">
                Tìm bạn, ghép đôi & kết nối bảo mật
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="p-2 rounded-xl text-slate-400 hover:text-white hover:bg-slate-800 transition-colors"
            title="Đóng"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* TAB NAVIGATION */}
        <div className="flex border-b border-slate-800/80 bg-slate-900/30 px-3 pt-2 gap-2 shrink-0">
          <button
            type="button"
            onClick={() => setActiveTab('search')}
            className={`flex-1 pb-2.5 pt-1.5 px-2 text-xs font-semibold rounded-t-xl transition-all flex items-center justify-center gap-1.5 border-b-2 ${
              activeTab === 'search'
                ? 'border-indigo-500 text-indigo-400 bg-indigo-500/10'
                : 'border-transparent text-slate-400 hover:text-slate-200 hover:bg-slate-800/30'
            }`}
          >
            <Search className="w-4 h-4" />
            <span>Tìm kiếm</span>
          </button>

          <button
            type="button"
            onClick={() => setActiveTab('requests')}
            className={`flex-1 pb-2.5 pt-1.5 px-2 text-xs font-semibold rounded-t-xl transition-all flex items-center justify-center gap-1.5 border-b-2 relative ${
              activeTab === 'requests'
                ? 'border-pink-500 text-pink-400 bg-pink-500/10'
                : 'border-transparent text-slate-400 hover:text-slate-200 hover:bg-slate-800/30'
            }`}
          >
            <Inbox className="w-4 h-4" />
            <span>Lời mời</span>
            {pendingIncomingCount > 0 && (
              <span className="ml-1 px-1.5 py-0.2 rounded-full text-[10px] font-bold bg-pink-500 text-white animate-pulse">
                {pendingIncomingCount}
              </span>
            )}
          </button>

          <button
            type="button"
            onClick={() => setActiveTab('friends')}
            className={`flex-1 pb-2.5 pt-1.5 px-2 text-xs font-semibold rounded-t-xl transition-all flex items-center justify-center gap-1.5 border-b-2 ${
              activeTab === 'friends'
                ? 'border-emerald-500 text-emerald-400 bg-emerald-500/10'
                : 'border-transparent text-slate-400 hover:text-slate-200 hover:bg-slate-800/30'
            }`}
          >
            <Users className="w-4 h-4" />
            <span>Bạn bè</span>
            <span className="text-[10px] text-slate-500">({friendsList.length})</span>
          </button>
        </div>

        {/* TOAST NOTIFICATION */}
        {toastMsg && (
          <div
            className={`mx-4 mt-3 px-3 py-2 rounded-xl text-xs flex items-center gap-2 border animate-in slide-in-from-top-2 duration-150 shrink-0 ${
              toastMsg.isError
                ? 'bg-rose-950/60 border-rose-800/60 text-rose-300'
                : 'bg-emerald-950/60 border-emerald-800/60 text-emerald-300'
            }`}
          >
            {toastMsg.isError ? (
              <AlertCircle className="w-4 h-4 shrink-0" />
            ) : (
              <Check className="w-4 h-4 shrink-0" />
            )}
            <span className="flex-1 truncate">{toastMsg.text}</span>
          </div>
        )}

        {/* TAB CONTENTS */}
        <div className="flex-1 min-h-0 overflow-y-auto p-4 space-y-3">
          {/* ========================================================= */}
          {/* TAB 1: TÌM KIẾM NGƯỜI DÙNG */}
          {/* ========================================================= */}
          {activeTab === 'search' && (
            <div className="space-y-3">
              {/* Search bar */}
              <div className="relative">
                <Search className="w-4 h-4 absolute left-3 top-3.5 text-slate-400 pointer-events-none" />
                <input
                  type="search"
                  value={searchQuery}
                  onChange={(e) => handleSearchChange(e.target.value)}
                  placeholder="Nhập username, tên hiển thị hoặc ID ngắn..."
                  className="w-full rounded-xl border border-slate-800 bg-slate-900/80 pl-9 pr-8 py-2.5 text-xs text-white placeholder-slate-500 focus:border-indigo-500 focus:outline-none transition-colors"
                />
                {searching && (
                  <Loader2 className="w-4 h-4 absolute right-3 top-3.5 text-indigo-400 animate-spin" />
                )}
              </div>

              {/* Suggestions / Prompt if empty */}
              {!searchQuery.trim() && (
                <div className="text-center py-10 px-4 space-y-2 text-slate-400">
                  <div className="w-12 h-12 rounded-2xl bg-indigo-500/10 text-indigo-400 mx-auto flex items-center justify-center">
                    <UserPlus className="w-6 h-6" />
                  </div>
                  <h4 className="text-sm font-semibold text-slate-200">
                    Tìm kiếm bạn bè & Ghép đôi
                  </h4>
                  <p className="text-xs max-w-xs mx-auto text-slate-500 leading-relaxed">
                    Nhập tên người dùng hoặc ID để gửi lời mời kết bạn hoặc mời ghép đôi vào Không gian Tình yêu.
                  </p>
                </div>
              )}

              {/* No results */}
              {searchQuery.trim() && !searching && searchResults.length === 0 && (
                <div className="text-center py-10 px-4 text-slate-400">
                  <p className="text-xs text-slate-500">
                    Không tìm thấy người dùng nào phù hợp với "{searchQuery}".
                  </p>
                </div>
              )}

              {/* Results List */}
              {searchResults.length > 0 && (
                <div className="space-y-2">
                  <p className="text-[11px] font-semibold text-slate-500 uppercase tracking-wider px-1">
                    Kết quả tìm kiếm ({searchResults.length})
                  </p>
                  {searchResults.map((user) => {
                    const friendLoading = searchActionLoading[`${user.id}-friend`]
                    const coupleLoading = searchActionLoading[`${user.id}-couple`]

                    return (
                      <div
                        key={user.id}
                        className="p-3 rounded-2xl border border-slate-800/80 bg-slate-900/60 hover:bg-slate-900 transition-colors flex flex-col sm:flex-row sm:items-center justify-between gap-3"
                      >
                        {/* User Info */}
                        <div className="flex items-center gap-3 min-w-0">
                          <div className="relative shrink-0">
                            <div className="w-11 h-11 rounded-xl bg-gradient-to-tr from-indigo-600 to-violet-600 p-0.5">
                              <div className="w-full h-full rounded-[10px] bg-slate-950 flex items-center justify-center overflow-hidden">
                                {user.avatar_url ? (
                                  <img
                                    src={user.avatar_url}
                                    alt={user.display_name}
                                    className="w-full h-full object-cover"
                                  />
                                ) : (
                                  <span className="text-sm font-bold text-indigo-300">
                                    {user.display_name.charAt(0).toUpperCase()}
                                  </span>
                                )}
                              </div>
                            </div>
                            <span
                              className={`absolute -bottom-0.5 -right-0.5 w-3 h-3 rounded-full border-2 border-slate-950 ${
                                user.is_online ? 'bg-emerald-400' : 'bg-slate-600'
                              }`}
                            />
                          </div>

                          <div className="min-w-0 flex-1">
                            <div className="flex items-center gap-1.5 flex-wrap">
                              <span className="text-sm font-bold text-white truncate">
                                {user.display_name}
                              </span>
                              <span className="text-xs text-indigo-400 font-mono truncate">
                                @{user.username}
                              </span>
                            </div>
                            {user.bio ? (
                              <p className="text-[11px] text-slate-400 truncate mt-0.5">
                                {user.bio}
                              </p>
                            ) : null}
                            {user.mood_emoji || user.mood_text ? (
                              <div className="flex items-center gap-1 text-[11px] text-amber-300/90 mt-0.5">
                                <span>{user.mood_emoji}</span>
                                <span className="truncate italic">"{user.mood_text}"</span>
                              </div>
                            ) : null}
                          </div>
                        </div>

                        {/* Actions based on relationship */}
                        <div className="flex items-center gap-2 shrink-0 self-end sm:self-center">
                          {user.relation_status === 'accepted' ? (
                            <button
                              type="button"
                              onClick={() => handleQuickChat(user)}
                              className="px-3 py-1.5 rounded-xl bg-indigo-600/20 text-indigo-300 hover:bg-indigo-600/30 border border-indigo-500/30 text-xs font-semibold flex items-center gap-1.5 transition-colors"
                            >
                              <MessageCircle className="w-3.5 h-3.5" />
                              <span>Nhắn tin</span>
                            </button>
                          ) : user.relation_status === 'pending_sent' ? (
                            <span className="px-2.5 py-1 rounded-xl bg-amber-500/15 border border-amber-500/30 text-amber-300 text-[11px] font-medium flex items-center gap-1">
                              <Clock className="w-3 h-3" />
                              <span>Đã gửi lời mời</span>
                            </span>
                          ) : user.relation_status === 'pending_received' ? (
                            <button
                              type="button"
                              onClick={() => setActiveTab('requests')}
                              className="px-3 py-1.5 rounded-xl bg-pink-500/20 text-pink-300 hover:bg-pink-500/30 border border-pink-500/40 text-xs font-semibold flex items-center gap-1.5 transition-colors"
                            >
                              <Check className="w-3.5 h-3.5" />
                              <span>Phản hồi lời mời</span>
                            </button>
                          ) : (
                            <>
                              <button
                                type="button"
                                disabled={friendLoading || coupleLoading}
                                onClick={() => void handleSendRequest(user, 'friend')}
                                className="px-2.5 py-1.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold flex items-center gap-1 transition-all disabled:opacity-50"
                              >
                                {friendLoading ? (
                                  <Loader2 className="w-3.5 h-3.5 animate-spin" />
                                ) : (
                                  <UserPlus className="w-3.5 h-3.5" />
                                )}
                                <span>Thêm bạn</span>
                              </button>

                              <button
                                type="button"
                                disabled={friendLoading || coupleLoading}
                                onClick={() => void handleSendRequest(user, 'couple')}
                                className="px-2.5 py-1.5 rounded-xl bg-rose-600 hover:bg-rose-500 text-white text-xs font-semibold flex items-center gap-1 transition-all disabled:opacity-50"
                                title="Gửi lời mời ghép đôi vào widget Đếm ngày yêu"
                              >
                                {coupleLoading ? (
                                  <Loader2 className="w-3.5 h-3.5 animate-spin" />
                                ) : (
                                  <Heart className="w-3.5 h-3.5 fill-current" />
                                )}
                                <span>Ghép đôi</span>
                              </button>
                            </>
                          )}
                        </div>
                      </div>
                    )
                  })}
                </div>
              )}
            </div>
          )}

          {/* ========================================================= */}
          {/* TAB 2: LỜI MỜI KẾT BẠN & GHÉP ĐÔI */}
          {/* ========================================================= */}
          {activeTab === 'requests' && (
            <div className="space-y-4">
              {loadingRequests ? (
                <div className="flex items-center justify-center py-12 text-slate-400">
                  <Loader2 className="w-6 h-6 animate-spin text-indigo-500" />
                </div>
              ) : (
                <>
                  {/* Incoming Requests */}
                  <div className="space-y-2">
                    <div className="flex items-center justify-between">
                      <p className="text-[11px] font-semibold text-slate-500 uppercase tracking-wider">
                        Lời mời đã nhận ({incomingRequests.length})
                      </p>
                    </div>

                    {incomingRequests.length === 0 ? (
                      <div className="text-center py-6 px-4 rounded-2xl border border-dashed border-slate-800 bg-slate-900/30 text-slate-500 text-xs">
                        Không có lời mời kết bạn nào đang chờ.
                      </div>
                    ) : (
                      incomingRequests.map((req) => {
                        const isLoading = respondActionLoading[req.id]
                        const isCouple = req.relation_type === 'couple'

                        return (
                          <div
                            key={req.id}
                            className={`p-3 rounded-2xl border transition-all ${
                              isCouple
                                ? 'border-pink-500/30 bg-pink-950/20'
                                : 'border-slate-800/80 bg-slate-900/60'
                            } flex flex-col sm:flex-row sm:items-center justify-between gap-3`}
                          >
                            <div className="flex items-center gap-3 min-w-0">
                              <div className="w-10 h-10 rounded-xl bg-gradient-to-tr from-pink-500 to-indigo-600 p-0.5 shrink-0">
                                <div className="w-full h-full rounded-[10px] bg-slate-950 flex items-center justify-center overflow-hidden">
                                  {req.user.avatar_url ? (
                                    <img
                                      src={req.user.avatar_url}
                                      alt={req.user.display_name}
                                      className="w-full h-full object-cover"
                                    />
                                  ) : (
                                    <span className="text-sm font-bold text-pink-300">
                                      {req.user.display_name.charAt(0).toUpperCase()}
                                    </span>
                                  )}
                                </div>
                              </div>

                              <div className="min-w-0 flex-1">
                                <div className="flex items-center gap-1.5 flex-wrap">
                                  <span className="text-sm font-bold text-white truncate">
                                    {req.user.display_name}
                                  </span>
                                  <span className="text-xs text-indigo-400 font-mono truncate">
                                    @{req.user.username}
                                  </span>
                                </div>
                                <div className="flex items-center gap-2 mt-0.5">
                                  <span
                                    className={`px-1.5 py-0.5 rounded text-[10px] font-semibold flex items-center gap-1 ${
                                      isCouple
                                        ? 'bg-rose-500/20 text-rose-300 border border-rose-500/40'
                                        : 'bg-indigo-500/20 text-indigo-300 border border-indigo-500/40'
                                    }`}
                                  >
                                    {isCouple ? (
                                      <>
                                        <Heart className="w-2.5 h-2.5 fill-current" />
                                        <span>Lời mời ghép đôi</span>
                                      </>
                                    ) : (
                                      <>
                                        <UserPlus className="w-2.5 h-2.5" />
                                        <span>Lời mời kết bạn</span>
                                      </>
                                    )}
                                  </span>
                                  <span className="text-[10px] text-slate-500">
                                    {new Date(req.created_at).toLocaleDateString()}
                                  </span>
                                </div>
                              </div>
                            </div>

                            <div className="flex items-center gap-2 shrink-0 self-end sm:self-center">
                              <button
                                type="button"
                                disabled={isLoading}
                                onClick={() => void handleRespondRequest(req.id, 'accept')}
                                className="px-3 py-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold flex items-center gap-1 transition-all disabled:opacity-50"
                              >
                                {isLoading ? (
                                  <Loader2 className="w-3.5 h-3.5 animate-spin" />
                                ) : (
                                  <Check className="w-3.5 h-3.5" />
                                )}
                                <span>Chấp nhận</span>
                              </button>

                              <button
                                type="button"
                                disabled={isLoading}
                                onClick={() => void handleRespondRequest(req.id, 'reject')}
                                className="px-3 py-1.5 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-300 text-xs font-semibold flex items-center gap-1 transition-all disabled:opacity-50"
                              >
                                <X className="w-3.5 h-3.5" />
                                <span>Xóa</span>
                              </button>
                            </div>
                          </div>
                        )
                      })
                    )}
                  </div>

                  {/* Outgoing Requests */}
                  {outgoingRequests.length > 0 && (
                    <div className="space-y-2 pt-2 border-t border-slate-800/80">
                      <p className="text-[11px] font-semibold text-slate-500 uppercase tracking-wider">
                        Lời mời đã gửi ({outgoingRequests.length})
                      </p>
                      {outgoingRequests.map((req) => (
                        <div
                          key={req.id}
                          className="p-3 rounded-2xl border border-slate-800/60 bg-slate-900/40 flex items-center justify-between gap-3"
                        >
                          <div className="flex items-center gap-2.5 min-w-0">
                            <div className="w-9 h-9 rounded-xl bg-slate-800 flex items-center justify-center text-xs font-bold text-slate-300">
                              {req.user.display_name.charAt(0).toUpperCase()}
                            </div>
                            <div className="min-w-0">
                              <p className="text-xs font-semibold text-white truncate">
                                {req.user.display_name}
                              </p>
                              <p className="text-[10px] text-slate-400 font-mono truncate">
                                @{req.user.username} • {req.relation_type === 'couple' ? 'Ghép đôi' : 'Kết bạn'}
                              </p>
                            </div>
                          </div>
                          <span className="text-[11px] text-slate-400 font-medium px-2 py-0.5 rounded-lg bg-slate-800 flex items-center gap-1">
                            <Clock className="w-3 h-3 text-amber-400" />
                            <span>Đang chờ</span>
                          </span>
                        </div>
                      ))}
                    </div>
                  )}
                </>
              )}
            </div>
          )}

          {/* ========================================================= */}
          {/* TAB 3: DANH SÁCH BẠN BÈ */}
          {/* ========================================================= */}
          {activeTab === 'friends' && (
            <div className="space-y-3">
              {/* Filter */}
              <div className="relative">
                <Search className="w-4 h-4 absolute left-3 top-3.5 text-slate-400 pointer-events-none" />
                <input
                  type="search"
                  value={friendsFilter}
                  onChange={(e) => setFriendsFilter(e.target.value)}
                  placeholder="Lọc danh sách bạn bè..."
                  className="w-full rounded-xl border border-slate-800 bg-slate-900/80 pl-9 pr-3 py-2 text-xs text-white placeholder-slate-500 focus:border-indigo-500 focus:outline-none transition-colors"
                />
              </div>

              {loadingFriends ? (
                <div className="flex items-center justify-center py-12 text-slate-400">
                  <Loader2 className="w-6 h-6 animate-spin text-indigo-500" />
                </div>
              ) : friendsList.length === 0 ? (
                <div className="text-center py-12 px-4 rounded-2xl border border-dashed border-slate-800 bg-slate-900/30 space-y-2">
                  <Users className="w-8 h-8 text-slate-600 mx-auto" />
                  <p className="text-sm font-semibold text-slate-300">Chưa có bạn bè nào</p>
                  <p className="text-xs text-slate-500 max-w-xs mx-auto">
                    Hãy chuyển sang tab "Tìm kiếm" để tìm bạn bè hoặc gửi lời mời kết đôi.
                  </p>
                  <button
                    type="button"
                    onClick={() => setActiveTab('search')}
                    className="mt-2 px-3 py-1.5 rounded-xl bg-indigo-600 text-xs font-semibold text-white hover:bg-indigo-500 transition-colors"
                  >
                    Tìm bạn ngay
                  </button>
                </div>
              ) : filteredFriends.length === 0 ? (
                <div className="text-center py-8 text-xs text-slate-500">
                  Không tìm thấy bạn bè phù hợp với bộ lọc.
                </div>
              ) : (
                <div className="space-y-2">
                  {filteredFriends.map((friend) => {
                    const isCouple = friend.relation_type === 'couple'
                    const isMenuOpen = menuFriendId === friend.user_id
                    const isDeleting = deletingFriendId === friend.user_id

                    return (
                      <div
                        key={friend.friendship_id}
                        className="p-3 rounded-2xl border border-slate-800/80 bg-slate-900/60 hover:bg-slate-900 transition-colors flex items-center justify-between gap-3 relative"
                      >
                        {/* Info */}
                        <div className="flex items-center gap-3 min-w-0 flex-1">
                          <div className="relative shrink-0">
                            <div className="w-11 h-11 rounded-xl bg-gradient-to-tr from-indigo-600 to-emerald-500 p-0.5">
                              <div className="w-full h-full rounded-[10px] bg-slate-950 flex items-center justify-center overflow-hidden">
                                {friend.avatar_url ? (
                                  <img
                                    src={friend.avatar_url}
                                    alt={friend.display_name}
                                    className="w-full h-full object-cover"
                                  />
                                ) : (
                                  <span className="text-sm font-bold text-emerald-300">
                                    {friend.display_name.charAt(0).toUpperCase()}
                                  </span>
                                )}
                              </div>
                            </div>
                            <span
                              className={`absolute -bottom-0.5 -right-0.5 w-3 h-3 rounded-full border-2 border-slate-950 ${
                                friend.is_online ? 'bg-emerald-400' : 'bg-slate-600'
                              }`}
                              title={friend.is_online ? 'Trực tuyến' : 'Ngoại tuyến'}
                            />
                          </div>

                          <div className="min-w-0 flex-1">
                            <div className="flex items-center gap-1.5 flex-wrap">
                              <span className="text-sm font-bold text-white truncate">
                                {friend.display_name}
                              </span>
                              <span className="text-xs text-indigo-400 font-mono truncate">
                                @{friend.username}
                              </span>
                              {isCouple && (
                                <span className="px-1.5 py-0.2 rounded text-[9px] font-bold bg-pink-500/20 text-pink-300 border border-pink-500/30 flex items-center gap-0.5">
                                  <Heart className="w-2.5 h-2.5 fill-current" />
                                  <span>Cặp đôi</span>
                                </span>
                              )}
                            </div>

                            {/* Mood or Bio */}
                            {friend.mood_emoji || friend.mood_text ? (
                              <div className="flex items-center gap-1 text-[11px] text-amber-300/90 mt-0.5 truncate">
                                <span>{friend.mood_emoji || '💬'}</span>
                                <span className="truncate italic">"{friend.mood_text}"</span>
                              </div>
                            ) : friend.bio ? (
                              <p className="text-[11px] text-slate-400 truncate mt-0.5">
                                {friend.bio}
                              </p>
                            ) : (
                              <p className="text-[10px] text-slate-500 mt-0.5">
                                {friend.is_online ? 'Đang hoạt động' : 'Ngoại tuyến'}
                              </p>
                            )}
                          </div>
                        </div>

                        {/* Actions */}
                        <div className="flex items-center gap-1.5 shrink-0">
                          <button
                            type="button"
                            onClick={() => handleQuickChat(friend)}
                            className="p-2 rounded-xl bg-indigo-600/20 text-indigo-300 hover:bg-indigo-600/30 border border-indigo-500/30 transition-colors"
                            title="Nhắn tin E2EE"
                          >
                            <MessageCircle className="w-4 h-4" />
                          </button>

                          <div className="relative">
                            <button
                              type="button"
                              onClick={() => setMenuFriendId((prev) => (prev === friend.user_id ? null : friend.user_id))}
                              className="p-2 rounded-xl text-slate-400 hover:text-white hover:bg-slate-800 transition-colors"
                              title="Tùy chọn"
                            >
                              <MoreVertical className="w-4 h-4" />
                            </button>

                            {/* Dropdown Menu */}
                            {isMenuOpen && (
                              <div className="absolute right-0 top-10 z-20 w-36 rounded-xl border border-slate-800 bg-slate-900 shadow-xl py-1 text-xs animate-in fade-in duration-100">
                                <button
                                  type="button"
                                  disabled={isDeleting}
                                  onClick={() => void handleDeleteFriend(friend)}
                                  className="w-full px-3 py-2 text-left text-rose-400 hover:bg-rose-950/40 flex items-center gap-2 transition-colors disabled:opacity-50"
                                >
                                  {isDeleting ? (
                                    <Loader2 className="w-3.5 h-3.5 animate-spin" />
                                  ) : (
                                    <UserX className="w-3.5 h-3.5" />
                                  )}
                                  <span>Hủy kết bạn</span>
                                </button>
                              </div>
                            )}
                          </div>
                        </div>
                      </div>
                    )
                  })}
                </div>
              )}
            </div>
          )}
        </div>

        {/* MODAL FOOTER */}
        <div className="p-3 border-t border-slate-800/80 bg-slate-900/30 flex items-center justify-between shrink-0 text-xs text-slate-500">
          <span className="flex items-center gap-1">
            <Sparkles className="w-3.5 h-3.5 text-indigo-400" />
            <span>Mã hóa E2EE X25519</span>
          </span>
          <button
            type="button"
            onClick={onClose}
            className="px-3 py-1.5 rounded-xl bg-slate-800 text-slate-300 hover:text-white hover:bg-slate-700 text-xs font-semibold transition-colors"
          >
            Đóng
          </button>
        </div>

      </div>
    </div>
  )
}
