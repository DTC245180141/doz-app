import { listen, type UnlistenFn } from '@tauri-apps/api/event'
import { useVirtualizer } from '@tanstack/react-virtual'
import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ChangeEvent,
  type FormEvent,
} from 'react'
import {
  createFeedPost,
  createPostComment,
  getFeedPosts,
  listPostComments,
  reactFeedPost,
  unreactFeedPost,
} from '../lib/tauriApi'
import type {
  FeedPostDto,
  FeedPostUpdatedEvent,
  FeedUploadProgressEvent,
  PostCommentDto,
  PostVisibility,
  ReactionType,
} from '../types/feed'
import type { UserProfile } from '../types/session'
import { CachedMediaImage } from './CachedMediaImage'
import { ProfilePage } from './ProfilePage'

interface FeedScreenProps {
  currentUser: UserProfile
  isLowEnd?: boolean
}

interface PendingImageItem {
  id: string
  previewUrl: string
  bytes: number[]
}

type SensitiveAction =
  | { kind: 'POST'; reason?: string }
  | { kind: 'COMMENT'; postId: string; content: string; reason?: string }

const REACTIONS: Array<{ type: ReactionType; emoji: string; label: string }> = [
  { type: 'LIKE', emoji: '👍', label: 'Thích' },
  { type: 'LOVE', emoji: '❤️', label: 'Yêu thích' },
  { type: 'HAHA', emoji: '😂', label: 'Haha' },
  { type: 'SAD', emoji: '😢', label: 'Buồn' },
  { type: 'ANGRY', emoji: '😡', label: 'Phẫn nộ' },
]

function reactionEmoji(type?: ReactionType): string {
  const found = REACTIONS.find((r) => r.type === type)
  return found ? found.emoji : '👍'
}

function reactionLabel(type?: ReactionType): string {
  const found = REACTIONS.find((r) => r.type === type)
  return found ? found.label : 'Thích'
}

function getInitials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean)
  if (parts.length === 0) return '?'
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase()
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase()
}

function formatRelativeTime(iso: string): string {
  const ts = new Date(iso).getTime()
  if (Number.isNaN(ts)) return ''
  const diffSec = Math.max(0, Math.floor((Date.now() - ts) / 1000))
  if (diffSec < 60) return 'Vừa xong'
  if (diffSec < 3600) return `${Math.floor(diffSec / 60)} phút trước`
  if (diffSec < 86400) return `${Math.floor(diffSec / 3600)} giờ trước`
  return new Date(iso).toLocaleDateString()
}

export function FeedScreen({
  currentUser,
  isLowEnd = false,
}: FeedScreenProps) {
  const [posts, setPosts] = useState<FeedPostDto[]>([])
  const [apiBaseUrl, setApiBaseUrl] = useState('')
  const [nextBeforeTs, setNextBeforeTs] = useState<string | undefined>(undefined)
  const [nextBeforeId, setNextBeforeId] = useState<string | undefined>(undefined)
  const [hasMore, setHasMore] = useState(false)
  const [loadingFeed, setLoadingFeed] = useState(true)
  const [feedError, setFeedError] = useState<string | null>(null)

  // Quick Post Composer
  const [postContent, setPostContent] = useState('')
  const [visibility, setVisibility] = useState<PostVisibility>('PUBLIC')
  const [pendingImages, setPendingImages] = useState<PendingImageItem[]>([])
  const [publishing, setPublishing] = useState(false)
  const [uploadProgress, setUploadProgress] =
    useState<FeedUploadProgressEvent | null>(null)

  // Reaction Picker popover per post
  const [openPickerPostId, setOpenPickerPostId] = useState<string | null>(null)

  // Comment Bottom Sheet
  const [commentPost, setCommentPost] = useState<FeedPostDto | null>(null)
  const [comments, setComments] = useState<PostCommentDto[]>([])
  const [loadingComments, setLoadingComments] = useState(false)
  const [commentDraft, setCommentDraft] = useState('')
  const [submittingComment, setSubmittingComment] = useState(false)

  // Local AI Moderation confirmation modal
  const [sensitiveAction, setSensitiveAction] =
    useState<SensitiveAction | null>(null)

  // Profile View modal
  const [viewProfileUserId, setViewProfileUserId] = useState<string | null>(null)

  const scrollParentRef = useRef<HTMLDivElement | null>(null)
  const commentsParentRef = useRef<HTMLDivElement | null>(null)
  const fileInputRef = useRef<HTMLInputElement | null>(null)
  const pendingImagesRef = useRef<PendingImageItem[]>([])
  const commentPostRef = useRef<FeedPostDto | null>(null)

  useEffect(() => {
    pendingImagesRef.current = pendingImages
  }, [pendingImages])

  useEffect(() => {
    commentPostRef.current = commentPost
  }, [commentPost])

  // Revoke object URLs on unmount to keep client RAM strictly < 150MB
  useEffect(() => {
    return () => {
      for (const img of pendingImagesRef.current) {
        URL.revokeObjectURL(img.previewUrl)
      }
    }
  }, [])

  const loadFeed = useCallback(
    async (cursor?: { ts?: string; id?: string }, append = false) => {
      setLoadingFeed(true)
      setFeedError(null)
      try {
        const resp = await getFeedPosts({
          beforeTs: cursor?.ts,
          beforeId: cursor?.id,
          limit: 15,
        })
        if (resp.success && resp.data) {
          const page = resp.data
          setApiBaseUrl(page.api_base_url.replace(/\/$/, ''))
          setPosts((prev) => (append ? [...prev, ...page.posts] : page.posts))
          setNextBeforeTs(page.next_before_ts)
          setNextBeforeId(page.next_before_id)
          setHasMore(page.has_more)
        } else {
          setFeedError(resp.message || 'Không thể tải bảng tin.')
        }
      } finally {
        setLoadingFeed(false)
      }
    },
    [],
  )

  useEffect(() => {
    void loadFeed()
  }, [loadFeed])

  const refreshCommentsForPost = useCallback(async (postId: string) => {
    const resp = await listPostComments(postId)
    if (resp.success && resp.data && commentPostRef.current?.id === postId) {
      setComments(resp.data)
    }
  }, [])

  // Listen for real-time POST_UPDATED & upload compression progress
  useEffect(() => {
    let mounted = true
    const unlisteners: UnlistenFn[] = []

    async function subscribe() {
      const u1 = await listen<FeedPostUpdatedEvent>(
        'feed://post-updated',
        (event) => {
          if (!mounted) return
          void loadFeed()
          const updatedPostId = event.payload?.post_id
          if (
            updatedPostId &&
            commentPostRef.current &&
            commentPostRef.current.id === updatedPostId
          ) {
            void refreshCommentsForPost(updatedPostId)
          }
        },
      )
      const u2 = await listen<FeedUploadProgressEvent>(
        'feed://upload-progress',
        (event) => {
          if (mounted) {
            setUploadProgress(event.payload)
          }
        },
      )
      unlisteners.push(u1, u2)
    }

    void subscribe()
    return () => {
      mounted = false
      for (const fn of unlisteners) fn()
    }
  }, [loadFeed, refreshCommentsForPost])

  const rowVirtualizer = useVirtualizer({
    count: posts.length,
    getScrollElement: () => scrollParentRef.current,
    estimateSize: (index) => {
      const post = posts[index]
      if (!post) return 200
      return post.image_urls.length > 0 ? 430 : 195
    },
    overscan: isLowEnd ? 2 : 4,
  })

  const commentsVirtualizer = useVirtualizer({
    count: comments.length,
    getScrollElement: () => commentsParentRef.current,
    estimateSize: () => 74,
    overscan: isLowEnd ? 2 : 6,
  })

  async function handleSelectImages(event: ChangeEvent<HTMLInputElement>) {
    const files = event.target.files
    event.target.value = ''
    if (!files || files.length === 0) return

    const remainingSlots = Math.max(0, 4 - pendingImages.length)
    const chosen = Array.from(files).slice(0, remainingSlots)
    const loaded: PendingImageItem[] = []

    for (const file of chosen) {
      const buf = await file.arrayBuffer()
      loaded.push({
        id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
        previewUrl: URL.createObjectURL(file),
        bytes: Array.from(new Uint8Array(buf)),
      })
    }

    setPendingImages((prev) => [...prev, ...loaded])
  }

  function removePendingImage(id: string) {
    setPendingImages((prev) => {
      const target = prev.find((item) => item.id === id)
      if (target) URL.revokeObjectURL(target.previewUrl)
      return prev.filter((item) => item.id !== id)
    })
  }

  async function submitPost(forceSend: boolean) {
    const clean = postContent.trim()
    if (!clean && pendingImages.length === 0) {
      setFeedError('Hãy nhập nội dung hoặc chọn ít nhất 1 hình ảnh.')
      return
    }

    setPublishing(true)
    setFeedError(null)
    try {
      const resp = await createFeedPost({
        content: clean,
        images: pendingImages.map((img) => img.bytes),
        visibility,
        forceSend,
      })

      if (!resp.success || !resp.data) {
        setFeedError(resp.message || 'Không thể đăng bài viết.')
        return
      }

      if (resp.data.requires_confirmation) {
        setSensitiveAction({
          kind: 'POST',
          reason: resp.data.moderation?.reason,
        })
        return
      }

      if (resp.data.post) {
        const created = resp.data.post
        setPosts((prev) => [created, ...prev.filter((p) => p.id !== created.id)])
      }
      for (const img of pendingImages) {
        URL.revokeObjectURL(img.previewUrl)
      }
      setPendingImages([])
      setPostContent('')
      setSensitiveAction(null)
    } finally {
      setPublishing(false)
      setUploadProgress(null)
    }
  }

  async function handleReact(post: FeedPostDto, chosen: ReactionType) {
    setOpenPickerPostId(null)
    const isRemoving = post.my_reaction === chosen
    const resp = isRemoving
      ? await unreactFeedPost(post.id)
      : await reactFeedPost(post.id, chosen)

    if (resp.success && resp.data) {
      const updated = resp.data
      setPosts((prev) =>
        prev.map((p) =>
          p.id === updated.post_id
            ? {
              ...p,
              reactions: updated.reactions,
              my_reaction: updated.my_reaction,
            }
            : p,
        ),
      )
    }
  }

  async function openCommentsSheet(post: FeedPostDto) {
    setCommentPost(post)
    setComments([])
    setCommentDraft('')
    setLoadingComments(true)
    try {
      const resp = await listPostComments(post.id)
      if (resp.success && resp.data) {
        setComments(resp.data)
      }
    } finally {
      setLoadingComments(false)
    }
  }

  async function submitComment(
    postId: string,
    text: string,
    forceSend: boolean,
  ) {
    const clean = text.trim()
    if (!clean) return

    setSubmittingComment(true)
    try {
      const resp = await createPostComment({
        postId,
        content: clean,
        forceSend,
      })

      if (!resp.success || !resp.data) {
        setFeedError(resp.message || 'Không thể gửi bình luận.')
        return
      }

      if (resp.data.requires_confirmation) {
        setSensitiveAction({
          kind: 'COMMENT',
          postId,
          content: clean,
          reason: resp.data.moderation?.reason,
        })
        return
      }

      if (resp.data.comment) {
        const added = resp.data.comment
        setComments((prev) =>
          prev.some((c) => c.id === added.id) ? prev : [...prev, added],
        )
        setPosts((prev) =>
          prev.map((p) =>
            p.id === postId ? { ...p, comments_count: p.comments_count + 1 } : p,
          ),
        )
      }
      setCommentDraft('')
      setSensitiveAction(null)
    } finally {
      setSubmittingComment(false)
    }
  }

  async function handleConfirmSensitive() {
    if (!sensitiveAction) return
    if (sensitiveAction.kind === 'POST') {
      await submitPost(true)
    } else {
      await submitComment(
        sensitiveAction.postId,
        sensitiveAction.content,
        true,
      )
    }
  }

  return (
    <div className="h-full flex flex-col bg-slate-950 text-slate-100 overflow-hidden">
      {/* Header */}
      <header className="shrink-0 px-4 py-3 border-b border-slate-800 bg-slate-900/95 flex items-center justify-between">
        <div>
          <h1 className="text-base font-bold text-white">Bảng tin</h1>
          <p className="text-[11px] text-slate-400">
            Ảnh nén WebP &lt; 300KB • Kiểm duyệt AI cục bộ
          </p>
        </div>
        <button
          type="button"
          onClick={() => void loadFeed()}
          className="rounded-lg border border-slate-700 bg-slate-800 px-3 py-1.5 text-xs font-semibold text-slate-200 hover:bg-slate-700 transition-colors"
        >
          Làm mới
        </button>
      </header>

      {/* Scrollable Container with Composer + Virtualized Feed */}
      <div ref={scrollParentRef} className="flex-1 overflow-y-auto px-3 py-3">
        <div className="mx-auto max-w-xl">
          {/* Quick Post Composer */}
          <form
            onSubmit={(e: FormEvent) => {
              e.preventDefault()
              void submitPost(false)
            }}
            className="mb-4 rounded-2xl border border-slate-800 bg-slate-900 p-4"
          >
            <div className="flex items-start gap-3">
              <button
                type="button"
                onClick={() => setViewProfileUserId(currentUser.id)}
                className="h-9 w-9 rounded-full bg-indigo-500/20 border border-indigo-400/40 flex items-center justify-center text-xs font-bold text-indigo-200 shrink-0 overflow-hidden hover:border-indigo-400 transition-colors"
                title="Xem trang cá nhân"
              >
                {currentUser.avatar_url ? (
                  <img
                    src={currentUser.avatar_url.startsWith('http') ? currentUser.avatar_url : `${apiBaseUrl.replace(/\/+$/, '')}/${currentUser.avatar_url.replace(/^\/+/, '')}`}
                    alt={currentUser.display_name}
                    className="w-full h-full object-cover"
                  />
                ) : (
                  getInitials(currentUser.display_name)
                )}
              </button>
              <textarea
                rows={2}
                value={postContent}
                disabled={publishing}
                onChange={(e) => setPostContent(e.target.value)}
                placeholder={`${currentUser.display_name} ơi, hôm nay bạn muốn chia sẻ điều gì?`}
                className="flex-1 resize-none rounded-xl border border-slate-800 bg-slate-950 px-3 py-2 text-sm text-white placeholder-slate-500 focus:border-indigo-500 focus:outline-none"
              />
            </div>

            {/* Lightweight Image Previews (Max 4) */}
            {pendingImages.length > 0 && (
              <div className="mt-3 grid grid-cols-4 gap-2">
                {pendingImages.map((img) => (
                  <div
                    key={img.id}
                    className="relative aspect-square overflow-hidden rounded-lg border border-slate-800 bg-slate-950"
                  >
                    <img
                      src={img.previewUrl}
                      alt="Preview"
                      loading="lazy"
                      decoding="async"
                      className="h-full w-full object-cover"
                    />
                    <button
                      type="button"
                      onClick={() => removePendingImage(img.id)}
                      className="absolute right-1 top-1 h-5 w-5 rounded-full bg-slate-950/80 text-[11px] font-bold text-white"
                      aria-label="Xóa ảnh"
                    >
                      ×
                    </button>
                  </div>
                ))}
              </div>
            )}

            {/* Compression / Upload Progress Bar */}
            {uploadProgress && uploadProgress.total > 0 && (
              <div className="mt-3">
                <div className="flex justify-between text-[11px] text-slate-400">
                  <span>
                    {uploadProgress.stage === 'compressing'
                      ? 'Đang nén WebP < 300KB & quét AI cục bộ...'
                      : `Đang tải ảnh ${uploadProgress.current}/${uploadProgress.total}...`}
                  </span>
                  <span>
                    {Math.round(
                      (uploadProgress.current / uploadProgress.total) * 100,
                    )}
                    %
                  </span>
                </div>
                <div className="mt-1 h-1.5 w-full overflow-hidden rounded-full bg-slate-800">
                  <div
                    className="h-full rounded-full bg-indigo-500 transition-[width] duration-200"
                    style={{
                      width: `${Math.max(
                        15,
                        Math.round(
                          (uploadProgress.current / uploadProgress.total) * 100,
                        ),
                      )}%`,
                    }}
                  />
                </div>
              </div>
            )}

            <div className="mt-3 flex flex-wrap items-center justify-between gap-2 border-t border-slate-800 pt-3">
              <div className="flex items-center gap-2">
                <input
                  ref={fileInputRef}
                  type="file"
                  multiple
                  accept="image/png,image/jpeg,image/webp"
                  onChange={(e) => void handleSelectImages(e)}
                  className="hidden"
                />
                <button
                  type="button"
                  disabled={publishing || pendingImages.length >= 4}
                  onClick={() => fileInputRef.current?.click()}
                  className="rounded-lg border border-slate-700 bg-slate-800 px-3 py-1.5 text-xs font-semibold text-slate-200 hover:bg-slate-700 disabled:opacity-50"
                >
                  Ảnh ({pendingImages.length}/4)
                </button>

                <select
                  value={visibility}
                  disabled={publishing}
                  onChange={(e) =>
                    setVisibility(e.target.value as PostVisibility)
                  }
                  className="rounded-lg border border-slate-700 bg-slate-950 px-2.5 py-1.5 text-xs font-medium text-slate-200 focus:border-indigo-500 focus:outline-none"
                >
                  <option value="PUBLIC">Công khai</option>
                  <option value="COUPLE">Chỉ cặp đôi ♥</option>
                </select>
              </div>

              <button
                type="submit"
                disabled={
                  publishing ||
                  (!postContent.trim() && pendingImages.length === 0)
                }
                className="rounded-lg bg-indigo-600 px-4 py-1.5 text-xs font-semibold text-white hover:bg-indigo-500 transition-colors disabled:opacity-50"
              >
                {publishing ? 'Đang xử lý...' : 'Đăng bài'}
              </button>
            </div>
          </form>

          {feedError && (
            <div className="mb-3 rounded-xl border border-rose-500/40 bg-rose-500/10 px-3.5 py-2.5 text-xs text-rose-200">
              {feedError}
            </div>
          )}

          {/* Virtualized 60 FPS Post List */}
          {loadingFeed && posts.length === 0 ? (
            <p className="py-10 text-center text-xs text-slate-500">
              Đang tải bảng tin...
            </p>
          ) : posts.length === 0 ? (
            <p className="py-10 text-center text-xs text-slate-500">
              Chưa có bài viết nào. Hãy đăng khoảnh khắc đầu tiên!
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
                const post = posts[virtualRow.index]
                const pickerOpen = openPickerPostId === post.id
                const imgCount = post.image_urls.length

                return (
                  <div
                    key={post.id}
                    data-index={virtualRow.index}
                    ref={rowVirtualizer.measureElement}
                    style={{
                      position: 'absolute',
                      top: 0,
                      left: 0,
                      width: '100%',
                      transform: `translateY(${virtualRow.start}px)`,
                    }}
                    className="pb-3.5"
                  >
                    <article className="rounded-2xl border border-slate-800 bg-slate-900 p-4">
                      {/* Author Header */}
                      <div className="flex items-center justify-between gap-2">
                        <button
                          type="button"
                          onClick={() => setViewProfileUserId(post.author.id)}
                          className="flex items-center gap-2.5 min-w-0 text-left group"
                        >
                          <div className="h-9 w-9 rounded-full bg-slate-800 border border-slate-700 flex items-center justify-center text-xs font-bold text-slate-200 shrink-0 overflow-hidden group-hover:border-indigo-500/50 transition-colors">
                            {post.author.avatar_url ? (
                              <img
                                src={post.author.avatar_url.startsWith('http') ? post.author.avatar_url : `${apiBaseUrl.replace(/\/+$/, '')}/${post.author.avatar_url.replace(/^\/+/, '')}`}
                                alt={post.author.display_name}
                                className="w-full h-full object-cover"
                              />
                            ) : (
                              getInitials(post.author.display_name)
                            )}
                          </div>
                          <div className="min-w-0">
                            <p className="text-sm font-bold text-white truncate group-hover:text-indigo-400 transition-colors">
                              {post.author.display_name}
                            </p>
                            <p className="text-[11px] text-slate-400">
                              @{post.author.username} ·{' '}
                              {formatRelativeTime(post.created_at)}
                            </p>
                          </div>
                        </button>
                        <span
                          className={`rounded-full px-2 py-0.5 text-[10px] font-semibold ${post.visibility === 'COUPLE'
                              ? 'bg-rose-500/15 text-rose-300 border border-rose-500/30'
                              : 'bg-slate-800 text-slate-400'
                            }`}
                        >
                          {post.visibility === 'COUPLE' ? 'Cặp đôi ♥' : 'Công khai'}
                        </span>
                      </div>

                      {/* Text Content */}
                      {post.content && (
                        <p className="mt-3 whitespace-pre-wrap break-words text-sm leading-relaxed text-slate-100">
                          {post.content}
                        </p>
                      )}

                      {/* Aspect-Ratio Locked Lazy Images (Zero Layout Shift) */}
                      {imgCount > 0 && (
                        <div
                          className={`mt-3 grid gap-1.5 ${imgCount === 1 ? 'grid-cols-1' : 'grid-cols-2'
                            }`}
                        >
                          {post.image_urls.map((url, idx) => (
                            <div
                              key={`${post.id}-img-${idx}`}
                              className={`overflow-hidden rounded-xl border border-slate-800 bg-slate-950 ${imgCount === 1 ? 'aspect-video' : 'aspect-square'
                                }`}
                            >
                              <CachedMediaImage
                                relativeUrl={url}
                                apiBaseUrl={apiBaseUrl}
                                alt={`Post media ${idx + 1}`}
                                className="h-full w-full object-cover"
                              />
                            </div>
                          ))}
                        </div>
                      )}

                      {/* Counters Summary */}
                      <div className="mt-3 flex items-center justify-between text-xs text-slate-400 border-b border-slate-800 pb-2">
                        <div className="flex items-center gap-1.5">
                          {post.reactions.total > 0 ? (
                            <>
                              <span>
                                {[
                                  post.reactions.like > 0 ? '👍' : '',
                                  post.reactions.love > 0 ? '❤️' : '',
                                  post.reactions.haha > 0 ? '😂' : '',
                                  post.reactions.sad > 0 ? '😢' : '',
                                  post.reactions.angry > 0 ? '😡' : '',
                                ]
                                  .filter(Boolean)
                                  .slice(0, 3)
                                  .join('')}
                              </span>
                              <span>{post.reactions.total} cảm xúc</span>
                            </>
                          ) : (
                            <span>Chưa có cảm xúc</span>
                          )}
                        </div>
                        <button
                          type="button"
                          onClick={() => void openCommentsSheet(post)}
                          className="hover:text-slate-200 transition-colors"
                        >
                          {post.comments_count} bình luận
                        </button>
                      </div>

                      {/* Action Buttons + Pure CSS Reaction Picker */}
                      <div className="relative mt-2 grid grid-cols-2 gap-2">
                        <div>
                          <button
                            type="button"
                            onClick={() =>
                              setOpenPickerPostId(pickerOpen ? null : post.id)
                            }
                            className={`w-full rounded-lg py-1.5 text-xs font-semibold transition-colors ${post.my_reaction
                                ? 'bg-indigo-500/15 text-indigo-300'
                                : 'text-slate-300 hover:bg-slate-800'
                              }`}
                          >
                            {reactionEmoji(post.my_reaction)}{' '}
                            {reactionLabel(post.my_reaction)}
                          </button>

                          {pickerOpen && (
                            <div className="absolute bottom-10 left-0 z-20 flex items-center gap-1 rounded-full border border-slate-700 bg-slate-900 px-2 py-1 shadow-xl">
                              {REACTIONS.map((item) => (
                                <button
                                  key={item.type}
                                  type="button"
                                  title={item.label}
                                  onClick={() => void handleReact(post, item.type)}
                                  className={`h-8 w-8 rounded-full text-base transition-transform hover:scale-125 ${post.my_reaction === item.type
                                      ? 'bg-indigo-500/30'
                                      : 'hover:bg-slate-800'
                                    }`}
                                >
                                  {item.emoji}
                                </button>
                              ))}
                            </div>
                          )}
                        </div>

                        <button
                          type="button"
                          onClick={() => void openCommentsSheet(post)}
                          className="w-full rounded-lg py-1.5 text-xs font-semibold text-slate-300 hover:bg-slate-800 transition-colors"
                        >
                          💬 Bình luận
                        </button>
                      </div>
                    </article>
                  </div>
                )
              })}
            </div>
          )}

          {hasMore && nextBeforeTs && nextBeforeId && (
            <div className="pt-2 pb-4 text-center">
              <button
                type="button"
                disabled={loadingFeed}
                onClick={() =>
                  void loadFeed({ ts: nextBeforeTs, id: nextBeforeId }, true)
                }
                className="rounded-lg border border-slate-700 bg-slate-900 px-4 py-2 text-xs font-semibold text-slate-300 hover:bg-slate-800"
              >
                {loadingFeed ? 'Đang tải...' : 'Xem thêm bài viết cũ'}
              </button>
            </div>
          )}
        </div>
      </div>

      {/* Pure Tailwind CSS 60 FPS Comment Bottom Sheet */}
      {commentPost && (
        <div
          className={`fixed inset-0 z-40 bg-slate-950/80 ${isLowEnd ? '' : 'backdrop-blur-sm'
            } flex items-end justify-center`}
          onClick={() => setCommentPost(null)}
        >
          <section
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-xl max-h-[78vh] rounded-t-2xl border-t border-x border-slate-800 bg-slate-900 flex flex-col shadow-2xl"
          >
            <header className="px-4 py-3 border-b border-slate-800 flex items-center justify-between">
              <div className="min-w-0">
                <h3 className="text-sm font-bold text-white truncate">
                  Bình luận · {commentPost.author.display_name}
                </h3>
                <p className="text-[11px] text-slate-400">
                  {comments.length} bình luận
                </p>
              </div>
              <button
                type="button"
                onClick={() => setCommentPost(null)}
                className="rounded-lg border border-slate-700 px-2.5 py-1 text-xs text-slate-300"
              >
                Đóng
              </button>
            </header>

            <div ref={commentsParentRef} className="flex-1 overflow-y-auto p-4">
              {loadingComments ? (
                <p className="text-center text-xs text-slate-500 py-6">
                  Đang tải bình luận...
                </p>
              ) : comments.length === 0 ? (
                <p className="text-center text-xs text-slate-500 py-6">
                  Chưa có bình luận nào. Hãy là người đầu tiên bình luận!
                </p>
              ) : (
                <div
                  style={{
                    height: `${commentsVirtualizer.getTotalSize()}px`,
                    width: '100%',
                    position: 'relative',
                  }}
                >
                  {commentsVirtualizer.getVirtualItems().map((virtualRow) => {
                    const cmt = comments[virtualRow.index]
                    return (
                      <div
                        key={cmt.id}
                        data-index={virtualRow.index}
                        ref={commentsVirtualizer.measureElement}
                        style={{
                          position: 'absolute',
                          top: 0,
                          left: 0,
                          width: '100%',
                          transform: `translateY(${virtualRow.start}px)`,
                        }}
                        className="pb-2.5"
                      >
                        <div className="rounded-xl border border-slate-800 bg-slate-950/80 px-3 py-2.5">
                          <div className="flex items-center justify-between gap-2">
                            <span className="text-xs font-bold text-white">
                              {cmt.author.display_name}
                            </span>
                            <span className="text-[10px] text-slate-500">
                              {formatRelativeTime(cmt.created_at)}
                            </span>
                          </div>
                          <p className="mt-1 whitespace-pre-wrap break-words text-xs text-slate-200">
                            {cmt.content}
                          </p>
                        </div>
                      </div>
                    )
                  })}
                </div>
              )}
            </div>

            <form
              onSubmit={(e) => {
                e.preventDefault()
                void submitComment(commentPost.id, commentDraft, false)
              }}
              className="p-3 border-t border-slate-800 flex items-center gap-2"
            >
              <input
                type="text"
                value={commentDraft}
                disabled={submittingComment}
                onChange={(e) => setCommentDraft(e.target.value)}
                placeholder="Viết bình luận..."
                className="flex-1 rounded-lg border border-slate-800 bg-slate-950 px-3 py-2 text-xs text-white placeholder-slate-500 focus:border-indigo-500 focus:outline-none"
              />
              <button
                type="submit"
                disabled={submittingComment || !commentDraft.trim()}
                className="rounded-lg bg-indigo-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-indigo-500 disabled:opacity-50"
              >
                Gửi
              </button>
            </form>
          </section>
        </div>
      )}

      {/* Local AI Moderation Confirmation Modal */}
      {sensitiveAction && (
        <div
          className={`fixed inset-0 z-50 bg-slate-950/85 ${isLowEnd ? '' : 'backdrop-blur-sm'
            } flex items-center justify-center p-4`}
        >
          <div className="w-full max-w-sm rounded-2xl border border-amber-500/40 bg-slate-900 p-5 shadow-2xl">
            <h3 className="text-base font-bold text-amber-300">
              Cảnh báo kiểm duyệt AI cục bộ
            </h3>
            <p className="mt-2 text-sm text-slate-200">
              Nội dung này có dấu hiệu nhạy cảm, bạn vẫn muốn đăng?
            </p>
            {sensitiveAction.reason && (
              <p className="mt-2 rounded-lg bg-amber-500/10 px-3 py-2 text-xs text-amber-200">
                {sensitiveAction.reason}
              </p>
            )}
            <div className="mt-4 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setSensitiveAction(null)}
                className="rounded-lg border border-slate-700 bg-slate-800 px-3.5 py-2 text-xs font-semibold text-slate-300"
              >
                Hủy
              </button>
              <button
                type="button"
                disabled={publishing || submittingComment}
                onClick={() => void handleConfirmSensitive()}
                className="rounded-lg bg-amber-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-amber-500"
              >
                Vẫn đăng
              </button>
            </div>
          </div>
        </div>
      )}
      {/* Profile Page Overlay */}
      {viewProfileUserId && (
        <ProfilePage
          userId={viewProfileUserId}
          currentUser={currentUser}
          onClose={() => setViewProfileUserId(null)}
          isLowEnd={isLowEnd}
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
