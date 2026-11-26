import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import { useVirtualizer } from '@tanstack/react-virtual'
import { Users, UserPlus } from 'lucide-react'
import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ChangeEvent,
  type FormEvent,
} from 'react'
import {
  connectChatWs,
  getCoupleStatus,
  listConversations,
  listFriendRequests,
  markMessagesRead,
  openConversation,
  searchUsers,
  sendImageMessage,
  sendTextMessage,
  sendTyping,
} from '../lib/tauriApi'
import { AnniversaryWidget } from '../components/AnniversaryWidget'
import { MoodPickerBar, PartnerMoodBubble } from '../components/MoodStatus'
import { FriendsModal, type FriendsTab } from '../components/FriendsModal'
import { ProfilePage } from '../components/ProfilePage'
import type { ClientCoupleStatus } from '../types/couple'
import type {
  ConversationSummary,
  LocalMessage,
  MessagesReadUiEvent,
  OutboxReconciledUiEvent,
  PresenceUiEvent,
  TypingUiEvent,
  UserContactDto,
  WsStatusUiEvent,
} from '../types/chat'
import type { UserProfile } from '../types/session'

interface ChatScreenProps {
  currentUser: UserProfile
  isLowEnd?: boolean
  onLogout: () => Promise<void>
  onNavigateToCouple?: () => void
}

type PendingSensitivePayload =
  | { kind: 'TEXT'; text: string; reason?: string }
  | { kind: 'IMAGE'; bytes: number[]; reason?: string; compressedBytes?: number }

function formatTime(iso: string): string {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  return date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
}

export function ChatScreen({
  currentUser,
  isLowEnd = false,
  onLogout,
  onNavigateToCouple,
}: ChatScreenProps) {
  const [coupleStatus, setCoupleStatus] = useState<ClientCoupleStatus | null>(null)
  const [wsConnected, setWsConnected] = useState(false)
  const [wsLatencyMs, setWsLatencyMs] = useState<number | undefined>(undefined)
  const [outboxPending, setOutboxPending] = useState(0)
  const [conversations, setConversations] = useState<ConversationSummary[]>([])
  const [searchQuery, setSearchQuery] = useState('')
  const [searchResults, setSearchResults] = useState<UserContactDto[]>([])
  const [searching, setSearching] = useState(false)

  const [activePeer, setActivePeer] = useState<UserContactDto | null>(null)
  const [messages, setMessages] = useState<LocalMessage[]>([])
  const [loadingMessages, setLoadingMessages] = useState(false)
  const [peerTyping, setPeerTyping] = useState(false)

  const [draft, setDraft] = useState('')
  const [sending, setSending] = useState(false)
  const [chatError, setChatError] = useState<string | null>(null)
  const [revealedIds, setRevealedIds] = useState<Record<string, boolean>>({})
  const [pendingSensitive, setPendingSensitive] =
    useState<PendingSensitivePayload | null>(null)

  // Friends & Pairing Modal state
  const [friendsModalOpen, setFriendsModalOpen] = useState(false)
  const [friendsModalTab, setFriendsModalTab] = useState<FriendsTab>('search')
  const [pendingRequestsCount, setPendingRequestsCount] = useState(0)
  const [viewProfileUserId, setViewProfileUserId] = useState<string | null>(null)

  const listParentRef = useRef<HTMLDivElement | null>(null)
  const convParentRef = useRef<HTMLDivElement | null>(null)
  const fileInputRef = useRef<HTMLInputElement | null>(null)
  const activePeerRef = useRef<UserContactDto | null>(null)
  const typingTimerRef = useRef<number | null>(null)
  const peerTypingTimerRef = useRef<number | null>(null)

  useEffect(() => {
    activePeerRef.current = activePeer
  }, [activePeer])

  const rowVirtualizer = useVirtualizer({
    count: messages.length,
    getScrollElement: () => listParentRef.current,
    estimateSize: () => 84,
    overscan: isLowEnd ? 2 : 8,
  })

  const convVirtualizer = useVirtualizer({
    count: conversations.length,
    getScrollElement: () => convParentRef.current,
    estimateSize: () => 68,
    overscan: isLowEnd ? 2 : 6,
  })

  const refreshConversations = useCallback(async () => {
    const resp = await listConversations()
    if (resp.success && resp.data) {
      setConversations(resp.data)
    }
  }, [])

  useEffect(() => {
    let active = true
    void connectChatWs().then((resp) => {
      if (active && resp.success && typeof resp.data === 'boolean') {
        setWsConnected(resp.data)
      }
    })
    void refreshConversations()
    void (async () => {
      try {
        const resp = await getCoupleStatus()
        if (active && resp.success && resp.data) {
          setCoupleStatus(resp.data)
        }
      } catch {
        // Ignored
      }
    })()
    void (async () => {
      try {
        const resp = await listFriendRequests()
        if (active && resp.success && resp.data) {
          setPendingRequestsCount(resp.data.incoming.length)
        }
      } catch {
        // Ignored
      }
    })()
    return () => {
      active = false
    }
  }, [refreshConversations])

  useEffect(() => {
    let active = true
    const unlisteners: UnlistenFn[] = []

    async function subscribe() {
      const u1 = await listen<LocalMessage>('chat://new-message', (event) => {
        if (!active) return
        const incoming = event.payload
        const currentPeer = activePeerRef.current

        if (currentPeer && incoming.peer_id === currentPeer.id) {
          setMessages((prev) => {
            if (prev.some((m) => m.id === incoming.id)) return prev
            return [...prev, incoming]
          })
          setPeerTyping(false)
          if (incoming.sender_id === currentPeer.id) {
            void markMessagesRead(currentPeer.id)
          }
        }
        void refreshConversations()
      })

      const u2 = await listen<TypingUiEvent>('chat://typing', (event) => {
        if (!active) return
        const currentPeer = activePeerRef.current
        if (!currentPeer || event.payload.sender_id !== currentPeer.id) return

        setPeerTyping(event.payload.is_typing)
        if (peerTypingTimerRef.current !== null) {
          window.clearTimeout(peerTypingTimerRef.current)
        }
        if (event.payload.is_typing) {
          peerTypingTimerRef.current = window.setTimeout(() => {
            setPeerTyping(false)
          }, 3500)
        }
      })

      const u3 = await listen<PresenceUiEvent>('chat://presence', (event) => {
        if (!active) return
        const { user_id, is_online, last_seen_at } = event.payload

        setConversations((prev) =>
          prev.map((c) =>
            c.peer.id === user_id
              ? { ...c, peer: { ...c.peer, is_online, last_seen_at } }
              : c,
          ),
        )
        setActivePeer((prev) =>
          prev && prev.id === user_id
            ? { ...prev, is_online, last_seen_at }
            : prev,
        )
      })

      const u4 = await listen<WsStatusUiEvent>('chat://ws-status', (event) => {
        if (!active) return
        setWsConnected(event.payload.connected)
        setWsLatencyMs(event.payload.latency_ms)
        setOutboxPending(event.payload.outbox_pending ?? 0)
      })

      const u5 = await listen<OutboxReconciledUiEvent>(
        'chat://outbox-reconciled',
        (event) => {
          if (!active) return
          const { replaced_local_id, message } = event.payload
          const currentPeer = activePeerRef.current
          if (currentPeer && message.peer_id === currentPeer.id) {
            setMessages((prev) => {
              const filtered = prev.filter(
                (m) => m.id !== replaced_local_id && m.id !== message.id,
              )
              return [...filtered, message]
            })
          }
          void refreshConversations()
        },
      )

      const u6 = await listen<MessagesReadUiEvent>(
        'chat://messages-read',
        (event) => {
          if (!active) return
          const { reader_id, peer_id } = event.payload
          const currentPeer = activePeerRef.current
          if (!currentPeer) return
          if (
            (reader_id === currentPeer.id && peer_id === currentUser.id) ||
            (reader_id === currentUser.id && peer_id === currentPeer.id)
          ) {
            setMessages((prev) =>
              prev.map((m) =>
                m.sender_id === peer_id ? { ...m, is_read: true } : m,
              ),
            )
          }
        },
      )

      const u7 = await listen('friends://request-received', () => {
        if (!active) return
        setPendingRequestsCount((prev) => prev + 1)
        void refreshConversations()
      })

      const u8 = await listen('friends://request-accepted', () => {
        if (!active) return
        setPendingRequestsCount((prev) => Math.max(0, prev - 1))
        void refreshConversations()
      })

      unlisteners.push(u1, u2, u3, u4, u5, u6, u7, u8)
    }

    void subscribe()

    return () => {
      active = false
      for (const unlisten of unlisteners) {
        unlisten()
      }
      if (typingTimerRef.current !== null) {
        window.clearTimeout(typingTimerRef.current)
      }
      if (peerTypingTimerRef.current !== null) {
        window.clearTimeout(peerTypingTimerRef.current)
      }
    }
  }, [currentUser.id, refreshConversations])

  useEffect(() => {
    if (messages.length === 0) return
    const timer = window.requestAnimationFrame(() => {
      rowVirtualizer.scrollToIndex(messages.length - 1, { align: 'end' })
    })
    return () => window.cancelAnimationFrame(timer)
  }, [messages.length, rowVirtualizer])

  useEffect(() => {
    const trimmed = searchQuery.trim()
    if (!trimmed) {
      setSearchResults([])
      setSearching(false)
      return
    }

    setSearching(true)
    const timer = window.setTimeout(async () => {
      try {
        const resp = await searchUsers(trimmed)
        if (resp.success && resp.data) {
          setSearchResults(resp.data)
        }
      } finally {
        setSearching(false)
      }
    }, 220)

    return () => window.clearTimeout(timer)
  }, [searchQuery])

  async function selectPeer(peer: UserContactDto) {
    setActivePeer(peer)
    setPeerTyping(false)
    setChatError(null)
    setPendingSensitive(null)
    setLoadingMessages(true)

    try {
      // Load cached decrypted messages from SQLite immediately, then sync remote
      const cached = await openConversation(peer, false)
      if (cached.success && cached.data) {
        setMessages(cached.data)
      }

      const synced = await openConversation(peer, true)
      if (synced.success && synced.data) {
        setMessages(synced.data)
      }
      void refreshConversations()
    } finally {
      setLoadingMessages(false)
    }
  }

  function handleDraftChange(nextValue: string) {
    setDraft(nextValue)
    if (!activePeer) return

    void sendTyping(activePeer.id, nextValue.trim().length > 0)
    if (typingTimerRef.current !== null) {
      window.clearTimeout(typingTimerRef.current)
    }
    typingTimerRef.current = window.setTimeout(() => {
      if (activePeerRef.current) {
        void sendTyping(activePeerRef.current.id, false)
      }
    }, 2000)
  }

  async function executeSendText(text: string, forceSend: boolean) {
    if (!activePeer) return
    setSending(true)
    setChatError(null)

    try {
      const resp = await sendTextMessage({
        peerId: activePeer.id,
        text,
        forceSend,
      })

      if (!resp.success || !resp.data) {
        setChatError(resp.message || 'Không thể gửi tin nhắn mã hóa.')
        return
      }

      if (resp.data.requires_confirmation) {
        setPendingSensitive({
          kind: 'TEXT',
          text,
          reason: resp.data.moderation?.reason,
        })
        return
      }

      setDraft('')
      setPendingSensitive(null)
      void sendTyping(activePeer.id, false)
    } finally {
      setSending(false)
    }
  }

  async function handleSubmitText(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const trimmed = draft.trim()
    if (!trimmed || sending || !activePeer) return
    await executeSendText(trimmed, false)
  }

  async function executeSendImage(bytes: number[], forceSend: boolean) {
    if (!activePeer) return
    setSending(true)
    setChatError(null)

    try {
      const resp = await sendImageMessage({
        peerId: activePeer.id,
        imageBytes: bytes,
        forceSend,
      })

      if (!resp.success || !resp.data) {
        setChatError(resp.message || 'Không thể nén và gửi ảnh mã hóa.')
        return
      }

      if (resp.data.requires_confirmation) {
        setPendingSensitive({
          kind: 'IMAGE',
          bytes,
          reason: resp.data.moderation?.reason,
          compressedBytes: resp.data.compressed_bytes,
        })
        return
      }

      setPendingSensitive(null)
    } finally {
      setSending(false)
    }
  }

  async function handleFileSelected(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file || !activePeer) return

    const buffer = await file.arrayBuffer()
    const bytes = Array.from(new Uint8Array(buffer))
    await executeSendImage(bytes, false)
  }

  async function handleConfirmSensitiveSend() {
    if (!pendingSensitive) return
    if (pendingSensitive.kind === 'TEXT') {
      await executeSendText(pendingSensitive.text, true)
    } else {
      await executeSendImage(pendingSensitive.bytes, true)
    }
  }

  function toggleRevealMessage(messageId: string) {
    setRevealedIds((prev) => ({ ...prev, [messageId]: !prev[messageId] }))
  }

  return (
    <div className="h-full w-full overflow-hidden bg-slate-950 text-slate-100 flex">
      {/* Sidebar: Conversations + User Search */}
      <aside
        className={`w-full md:w-80 border-r border-slate-800 bg-slate-900 flex-col shrink-0 ${activePeer ? 'hidden md:flex' : 'flex'
          }`}
      >
        <header className="px-4 py-3 border-b border-slate-800 flex items-center justify-between gap-2">
          <div
            onClick={() => setViewProfileUserId(currentUser.id)}
            className="min-w-0 cursor-pointer group"
            title="Xem hồ sơ của tôi"
          >
            <h1 className="text-sm font-bold text-white truncate group-hover:text-indigo-400 transition-colors">
              {currentUser.display_name}
            </h1>
            <div className="flex items-center gap-1.5 text-[11px] text-slate-400">
              <span
                className={`h-2 w-2 rounded-full ${wsConnected ? 'bg-emerald-400' : 'bg-amber-400'
                  }`}
              />
              <span>
                {wsConnected
                  ? `E2EE Online${typeof wsLatencyMs === 'number' ? ` · ${wsLatencyMs}ms` : ''}`
                  : 'Đang nối lại mạng...'}
              </span>
              {outboxPending > 0 && (
                <span className="rounded bg-amber-500/20 px-1 text-[10px] text-amber-300">
                  ⏳ {outboxPending}
                </span>
              )}
            </div>
          </div>
          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={() => {
                setFriendsModalTab('friends')
                setFriendsModalOpen(true)
              }}
              className="relative p-1.5 rounded-lg border border-slate-700 bg-slate-900/60 hover:bg-slate-800 text-slate-300 hover:text-white transition-colors"
              title="Bạn bè & Kết nối"
            >
              <Users className="w-4 h-4 text-indigo-400" />
              {pendingRequestsCount > 0 && (
                <span className="absolute -top-1 -right-1 w-4 h-4 rounded-full bg-pink-500 text-white text-[9px] font-bold flex items-center justify-center animate-pulse">
                  {pendingRequestsCount}
                </span>
              )}
            </button>
            <button
              type="button"
              onClick={() => void onLogout()}
              className="rounded-lg border border-slate-700 px-2.5 py-1 text-xs font-medium text-slate-300 hover:bg-slate-800 transition-colors"
            >
              Đăng xuất
            </button>
          </div>
        </header>

        <div className="p-3 border-b border-slate-800 flex items-center gap-2">
          <input
            type="search"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Tìm username hoặc tên..."
            className="flex-1 rounded-lg border border-slate-800 bg-slate-950 px-3 py-2 text-xs text-white placeholder-slate-500 focus:border-indigo-500 focus:outline-none transition-colors"
          />
          <button
            type="button"
            onClick={() => {
              setFriendsModalTab('search')
              setFriendsModalOpen(true)
            }}
            className="px-2.5 py-2 rounded-lg bg-indigo-600/20 text-indigo-300 hover:bg-indigo-600/30 border border-indigo-500/30 text-xs font-medium flex items-center gap-1.5 transition-colors shrink-0"
            title="Mở Tìm kiếm & Kết bạn"
          >
            <UserPlus className="w-3.5 h-3.5" />
            <span className="hidden sm:inline">Kết bạn</span>
          </button>
        </div>

        <div ref={convParentRef} className="flex-1 overflow-y-auto">
          {/* Active Couple Anniversary Banner & Partner Mood Bubble */}
          {!searchQuery.trim() && coupleStatus?.state === 'ACTIVE' && coupleStatus.couple && (
            <>
              <AnniversaryWidget
                couple={coupleStatus.couple}
                variant="banner"
                onCoupleUpdated={(updated) => {
                  setCoupleStatus((prev) => (prev ? { ...prev, couple: updated } : prev))
                }}
                onNavigateToCouple={onNavigateToCouple}
              />
              {coupleStatus.partner && (
                <div className="mx-3 my-1">
                  <PartnerMoodBubble
                    partnerId={coupleStatus.partner.id}
                    partnerName={coupleStatus.partner.display_name}
                    size="normal"
                  />
                </div>
              )}
            </>
          )}

          {/* Quick Mood Picker Bar for Current User */}
          {!searchQuery.trim() && (
            <MoodPickerBar
              currentUserId={currentUser.id}
              compact
              className="mx-3 my-1.5"
            />
          )}

          {searchQuery.trim() ? (
            <div className="p-2 space-y-1">
              <p className="px-2 py-1 text-[11px] uppercase tracking-wider text-slate-500">
                {searching ? 'Đang tìm kiếm...' : 'Kết quả tìm kiếm'}
              </p>
              {!searching && searchResults.length === 0 && (
                <p className="px-2 py-4 text-xs text-slate-500">
                  Không tìm thấy người dùng phù hợp.
                </p>
              )}
              {searchResults.map((user) => (
                <button
                  key={user.id}
                  type="button"
                  onClick={() => {
                    setSearchQuery('')
                    void selectPeer(user)
                  }}
                  className="w-full rounded-xl px-3 py-2.5 text-left hover:bg-slate-800/80 transition-colors flex items-center justify-between gap-2"
                >
                  <div className="min-w-0">
                    <p className="text-sm font-semibold text-white truncate">
                      {user.display_name}
                    </p>
                    <p className="text-xs text-slate-400 truncate">
                      @{user.username}
                    </p>
                  </div>
                  <span
                    className={`h-2.5 w-2.5 rounded-full shrink-0 ${user.is_online ? 'bg-emerald-400' : 'bg-slate-600'
                      }`}
                  />
                </button>
              ))}
            </div>
          ) : (
            <div className="p-2">
              <p className="px-2 py-1 text-[11px] uppercase tracking-wider text-slate-500">
                Hội thoại E2EE
              </p>
              {conversations.length === 0 ? (
                <p className="px-2 py-6 text-xs text-slate-500 text-center">
                  Chưa có cuộc trò chuyện nào. Hãy tìm kiếm người dùng để bắt đầu
                  chat mã hóa đầu cuối.
                </p>
              ) : (
                <div
                  style={{
                    height: `${convVirtualizer.getTotalSize()}px`,
                    width: '100%',
                    position: 'relative',
                  }}
                >
                  {convVirtualizer.getVirtualItems().map((virtualRow) => {
                    const item = conversations[virtualRow.index]
                    const selected = activePeer?.id === item.peer.id
                    return (
                      <div
                        key={item.peer.id}
                        data-index={virtualRow.index}
                        ref={convVirtualizer.measureElement}
                        style={{
                          position: 'absolute',
                          top: 0,
                          left: 0,
                          width: '100%',
                          transform: `translateY(${virtualRow.start}px)`,
                        }}
                        className="pb-1"
                      >
                        <button
                          type="button"
                          onClick={() => void selectPeer(item.peer)}
                          className={`w-full rounded-xl px-3 py-2.5 text-left transition-colors ${selected
                              ? 'bg-indigo-600/20 border border-indigo-500/40'
                              : 'hover:bg-slate-800/70 border border-transparent'
                            }`}
                        >
                          <div className="flex items-center justify-between gap-2">
                            <div className="flex items-center gap-2 min-w-0">
                              <span
                                className={`h-2 w-2 rounded-full shrink-0 ${item.peer.is_online ? 'bg-emerald-400' : 'bg-slate-600'
                                  }`}
                              />
                              <p className="text-sm font-semibold text-white truncate">
                                {item.peer.display_name}
                              </p>
                            </div>
                            {item.last_message_at && (
                              <span className="text-[10px] text-slate-500 shrink-0">
                                {formatTime(item.last_message_at)}
                              </span>
                            )}
                          </div>
                          <p className="mt-1 truncate text-xs text-slate-400">
                            {item.last_message_preview || `@${item.peer.username}`}
                          </p>
                        </button>
                      </div>
                    )
                  })}
                </div>
              )}
            </div>
          )}
        </div>
      </aside>

      {/* Main Chat Pane */}
      <section
        className={`flex-1 flex-col min-w-0 bg-slate-950 ${activePeer ? 'flex' : 'hidden md:flex'
          }`}
      >
        {!activePeer ? (
          <div className="flex-1 flex items-center justify-center p-6 text-center">
            <div className="max-w-xs">
              <p className="text-xs font-semibold uppercase tracking-widest text-indigo-400">
                ChaCha20-Poly1305 E2EE
              </p>
              <h2 className="mt-2 text-lg font-bold text-white">
                Chọn một hội thoại để bắt đầu
              </h2>
              <p className="mt-1 text-xs text-slate-400">
                Mọi tin nhắn và hình ảnh đều được mã hóa trên thiết bị và kiểm
                duyệt AI cục bộ trước khi truyền đi.
              </p>
            </div>
          </div>
        ) : (
          <>
            <header className="px-4 py-3 border-b border-slate-800 bg-slate-900/90 flex items-center justify-between gap-3">
              <div className="flex items-center gap-3 min-w-0">
                <button
                  type="button"
                  onClick={() => setActivePeer(null)}
                  className="md:hidden rounded-lg border border-slate-700 px-2 py-1 text-xs text-slate-300"
                >
                  ←
                </button>
                <div
                  onClick={() => setViewProfileUserId(activePeer.id)}
                  className="min-w-0 cursor-pointer group"
                  title="Xem hồ sơ cá nhân"
                >
                  <div className="flex items-center gap-2">
                    <h2 className="text-sm font-bold text-white truncate group-hover:text-indigo-400 transition-colors">
                      {activePeer.display_name}
                    </h2>
                    <span className="rounded border border-emerald-500/30 bg-emerald-500/10 px-1.5 py-0.5 text-[10px] font-mono text-emerald-300">
                      E2EE
                    </span>
                  </div>
                  <div className="flex items-center gap-2 flex-wrap">
                    <p className="text-[11px] text-slate-400">
                      {peerTyping
                        ? 'Đang nhập...'
                        : activePeer.is_online
                          ? 'Đang trực tuyến'
                          : `@${activePeer.username}`}
                    </p>
                    <PartnerMoodBubble
                      partnerId={activePeer.id}
                      partnerName={activePeer.display_name}
                      size="compact"
                    />
                  </div>
                </div>
              </div>
            </header>

            {/* Virtualized 60 FPS Message List */}
            <div
              ref={listParentRef}
              className="flex-1 overflow-y-auto px-4 py-3"
            >
              {loadingMessages && messages.length === 0 ? (
                <p className="text-center text-xs text-slate-500 py-8">
                  Đang giải mã lịch sử tin nhắn cục bộ...
                </p>
              ) : messages.length === 0 ? (
                <p className="text-center text-xs text-slate-500 py-8">
                  Bắt đầu cuộc trò chuyện mã hóa đầu cuối với{' '}
                  {activePeer.display_name}.
                </p>
              ) : (
                <div
                  style={{
                    height: `${rowVirtualizer.getTotalSize()}px`,
                    width: '100%',
                    position: 'relative',
                  }}
                >
                  {rowVirtualizer.getVirtualItems().map((virtualRow) => {
                    const msg = messages[virtualRow.index]
                    const isMine = msg.sender_id === currentUser.id
                    const isBlurred =
                      msg.is_sensitive && !revealedIds[msg.id]

                    return (
                      <div
                        key={msg.id}
                        data-index={virtualRow.index}
                        ref={rowVirtualizer.measureElement}
                        style={{
                          position: 'absolute',
                          top: 0,
                          left: 0,
                          width: '100%',
                          transform: `translateY(${virtualRow.start}px)`,
                        }}
                        className={`pb-2.5 flex ${isMine ? 'justify-end' : 'justify-start'
                          }`}
                      >
                        <div
                          className={`relative max-w-[78%] rounded-2xl px-3.5 py-2.5 text-sm ${isMine
                              ? 'bg-indigo-600 text-white'
                              : 'bg-slate-800 text-slate-100'
                            }`}
                        >
                          <div
                            className={
                              isBlurred
                                ? 'blur-md select-none pointer-events-none'
                                : ''
                            }
                          >
                            {msg.msg_type === 'IMAGE' ? (
                              <img
                                src={msg.plaintext}
                                alt="Encrypted media"
                                loading="lazy"
                                decoding="async"
                                className="max-h-64 rounded-lg object-contain"
                              />
                            ) : (
                              <p className="whitespace-pre-wrap break-words">
                                {msg.plaintext}
                              </p>
                            )}
                          </div>

                          {isBlurred && (
                            <div
                              className={`absolute inset-0 rounded-2xl bg-slate-950/85 ${isLowEnd ? '' : 'backdrop-blur-md'
                                } flex flex-col items-center justify-center p-3 text-center`}
                            >
                              <p className="text-[11px] font-medium text-amber-300">
                                {msg.warning_reason || 'Nội dung nhạy cảm'}
                              </p>
                              <button
                                type="button"
                                onClick={() => toggleRevealMessage(msg.id)}
                                className="mt-1.5 rounded-lg border border-amber-400/50 bg-amber-500/20 px-2.5 py-1 text-[11px] font-semibold text-amber-100 hover:bg-amber-500/30 transition-colors"
                              >
                                Nội dung nhạy cảm - Bấm để hiển thị
                              </button>
                            </div>
                          )}

                          <div className="mt-1 flex items-center justify-end gap-2 text-[10px] opacity-75">
                            {msg.is_sensitive && !isBlurred && (
                              <button
                                type="button"
                                onClick={() => toggleRevealMessage(msg.id)}
                                className="underline"
                              >
                                Ẩn lại
                              </button>
                            )}
                            {msg.delivery_status === 'PENDING' ? (
                              <span className="font-medium text-amber-200">
                                ⏳ Đang chờ mạng...
                              </span>
                            ) : (
                              <span>{formatTime(msg.created_at)}</span>
                            )}
                          </div>
                        </div>
                      </div>
                    )
                  })}
                </div>
              )}
            </div>

            {chatError && (
              <div className="mx-4 mb-2 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-200">
                {chatError}
              </div>
            )}

            {/* Composer */}
            <form
              onSubmit={handleSubmitText}
              className="p-3 border-t border-slate-800 bg-slate-900/90 flex items-center gap-2"
            >
              <input
                ref={fileInputRef}
                type="file"
                accept="image/png,image/jpeg,image/webp"
                onChange={(e) => void handleFileSelected(e)}
                className="hidden"
              />
              <button
                type="button"
                disabled={sending}
                onClick={() => fileInputRef.current?.click()}
                className="rounded-lg border border-slate-700 bg-slate-800 px-3 py-2 text-xs font-semibold text-slate-200 hover:bg-slate-700 transition-colors disabled:opacity-50"
                title="Gửi ảnh (nén WebP < 300KB + E2EE)"
              >
                Ảnh
              </button>

              <input
                type="text"
                value={draft}
                disabled={sending}
                onChange={(e) => handleDraftChange(e.target.value)}
                placeholder="Nhập tin nhắn E2EE..."
                className="flex-1 rounded-lg border border-slate-800 bg-slate-950 px-3.5 py-2 text-sm text-white placeholder-slate-500 focus:border-indigo-500 focus:outline-none transition-colors disabled:opacity-60"
              />

              <button
                type="submit"
                disabled={sending || !draft.trim()}
                className="rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white hover:bg-indigo-500 transition-colors disabled:opacity-50"
              >
                {sending ? '...' : 'Gửi'}
              </button>
            </form>
          </>
        )}
      </section>

      {/* Sensitive Content Confirmation Modal (Before Sending) */}
      {pendingSensitive && (
        <div
          className={`fixed inset-0 z-50 bg-slate-950/85 ${isLowEnd ? '' : 'backdrop-blur-sm'
            } flex items-center justify-center p-5`}
        >
          <div className="w-full max-w-sm rounded-2xl border border-amber-500/40 bg-slate-900 p-5 shadow-2xl">
            <h3 className="text-base font-bold text-amber-300">
              Cảnh báo kiểm duyệt AI cục bộ
            </h3>
            <p className="mt-2 text-sm text-slate-200">
              Nội dung này có dấu hiệu nhạy cảm, bạn vẫn muốn gửi?
            </p>
            {pendingSensitive.reason && (
              <p className="mt-2 rounded-lg border border-amber-500/20 bg-amber-500/10 px-3 py-2 text-xs text-amber-200">
                {pendingSensitive.reason}
              </p>
            )}
            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                disabled={sending}
                onClick={() => setPendingSensitive(null)}
                className="rounded-lg border border-slate-700 bg-slate-800 px-3.5 py-2 text-xs font-semibold text-slate-200 hover:bg-slate-700 transition-colors"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={sending}
                onClick={() => void handleConfirmSensitiveSend()}
                className="rounded-lg bg-amber-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-amber-500 transition-colors disabled:opacity-50"
              >
                {sending ? 'Đang gửi...' : 'Vẫn gửi'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Friends & Pairing Modal */}
      <FriendsModal
        isOpen={friendsModalOpen}
        onClose={() => setFriendsModalOpen(false)}
        currentUserId={currentUser.id}
        initialTab={friendsModalTab}
        onOpenChat={(peer) => void selectPeer(peer)}
        isLowEnd={isLowEnd}
      />

      {/* Modern Profile Page */}
      {viewProfileUserId && (
        <ProfilePage
          userId={viewProfileUserId}
          currentUser={currentUser}
          onClose={() => setViewProfileUserId(null)}
          isLowEnd={isLowEnd}
          onOpenChatWithUser={async (targetUid) => {
            setViewProfileUserId(null)
            const existing = conversations.find((c) => c.peer.id === targetUid)
            if (existing) {
              await selectPeer(existing.peer)
            }
          }}
          onUserUpdated={(u) => {
            window.dispatchEvent(
              new CustomEvent('soullink:user-profile-updated', { detail: u }),
            )
          }}
        />
      )}
    </div>
  )
}
