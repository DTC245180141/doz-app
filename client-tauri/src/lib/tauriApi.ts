import { convertFileSrc, invoke } from '@tauri-apps/api/core'
import { getApiBaseUrl } from './appSettings'
import type {
  FriendItemDto,
  FriendRequestDto,
  FriendRequestsListDto,
  RespondFriendRequestResult,
  UserSearchResultDto,
} from '../types/friends'
import type {
  ConversationSummary,
  DiagnosticsSnapshot,
  LocalMessage,
  MarkMessagesReadResponse,
  SendMessageOutcome,
  UpdateMoodRequest,
  UserContactDto,
  UserMoodDto,
} from '../types/chat'
import type {
  AnniversaryDto,
  ClientCoupleStatus,
  CoupleInfoDto,
  CreateAnniversaryRequest,
  CreateMemoryOutcome,
  DecryptedCoupleMemoriesPage,
  UpdateAnniveDateRequest,
} from '../types/couple'
import type {
  ClientFeedPage,
  CreateCommentOutcome,
  CreatePostOutcome,
  PostCommentDto,
  PostVisibility,
  ReactPostResponse,
  ReactionType,
} from '../types/feed'
import type {
  ApiResponse,
  BlockedUserDto,
  ChangePasswordRequest,
  ClientSessionSnapshot,
  DeleteAccountRequest,
  DeviceTelemetrySnapshot,
  ExportedIdentityBundle,
  ImageCacheStats,
  TelemetryPingResponse,
  UpdateProfileRequest,
  UserProfile,
  UserSessionDto,
} from '../types/session'

export function getSessionState(): Promise<ApiResponse<ClientSessionSnapshot>> {
  return invoke<ApiResponse<ClientSessionSnapshot>>('get_session_state')
}

export function scanDeviceTelemetry(): Promise<
  ApiResponse<DeviceTelemetrySnapshot>
> {
  return invoke<ApiResponse<DeviceTelemetrySnapshot>>('scan_device_telemetry')
}

export function verifyGateWithTelemetry(
  accessKey: string,
): Promise<ApiResponse<ClientSessionSnapshot>> {
  return invoke<ApiResponse<ClientSessionSnapshot>>(
    'verify_gate_with_telemetry',
    { accessKey },
  )
}

export function getDiagnosticsSnapshot(): Promise<
  ApiResponse<DiagnosticsSnapshot>
> {
  return invoke<ApiResponse<DiagnosticsSnapshot>>('get_diagnostics_snapshot')
}

export function sendDeviceDiagnosticReport(
  note?: string,
): Promise<ApiResponse<TelemetryPingResponse>> {
  return invoke<ApiResponse<TelemetryPingResponse>>(
    'send_device_diagnostic_report',
    { note: note?.trim() ? note.trim() : null },
  )
}

export function clearImageCache(): Promise<ApiResponse<ImageCacheStats>> {
  return invoke<ApiResponse<ImageCacheStats>>('clear_image_cache')
}

export function resolveCachedMediaSrc(
  relativeUrl: string,
  apiBaseUrl?: string,
): string {
  const normalized = relativeUrl.startsWith('/')
    ? relativeUrl
    : `/${relativeUrl}`
  const base = (apiBaseUrl || getApiBaseUrl()).replace(/\/+$/, '')
  try {
    return convertFileSrc(normalized, 'imgcache')
  } catch {
    return `${base}${normalized}`
  }
}

export function registerAccount(params: {
  username: string
  displayName: string
  password: string
}): Promise<ApiResponse<ClientSessionSnapshot>> {
  return invoke<ApiResponse<ClientSessionSnapshot>>('register_account', {
    username: params.username,
    displayName: params.displayName,
    password: params.password,
  })
}

export function loginAccount(params: {
  username: string
  password: string
}): Promise<ApiResponse<ClientSessionSnapshot>> {
  return invoke<ApiResponse<ClientSessionSnapshot>>('login_account', {
    username: params.username,
    password: params.password,
  })
}

export function logoutSession(): Promise<ApiResponse<ClientSessionSnapshot>> {
  return invoke<ApiResponse<ClientSessionSnapshot>>('logout_session')
}

export function connectChatWs(): Promise<ApiResponse<boolean>> {
  return invoke<ApiResponse<boolean>>('connect_chat_ws')
}

export function searchUsers(
  query: string,
): Promise<ApiResponse<UserContactDto[]>> {
  return invoke<ApiResponse<UserContactDto[]>>('search_users', { query })
}

export function getUserMood(
  userId?: string,
): Promise<ApiResponse<UserMoodDto | null>> {
  return invoke<ApiResponse<UserMoodDto | null>>('get_user_mood', {
    userId: userId || null,
  })
}

export function updateUserMood(
  params: UpdateMoodRequest,
): Promise<ApiResponse<UserMoodDto>> {
  return invoke<ApiResponse<UserMoodDto>>('update_user_mood', {
    emoji: params.emoji,
    statusText: params.status_text,
  })
}

export function listConversations(): Promise<ApiResponse<ConversationSummary[]>> {
  return invoke<ApiResponse<ConversationSummary[]>>('list_conversations')
}

export function openConversation(
  peer: UserContactDto,
  syncRemote: boolean,
): Promise<ApiResponse<LocalMessage[]>> {
  return invoke<ApiResponse<LocalMessage[]>>('open_conversation', {
    peer,
    syncRemote,
  })
}

export function sendTextMessage(params: {
  peerId: string
  text: string
  forceSend: boolean
}): Promise<ApiResponse<SendMessageOutcome>> {
  return invoke<ApiResponse<SendMessageOutcome>>('send_text_message', {
    peerId: params.peerId,
    text: params.text,
    forceSend: params.forceSend,
  })
}

export function sendImageMessage(params: {
  peerId: string
  imageBytes: number[]
  forceSend: boolean
}): Promise<ApiResponse<SendMessageOutcome>> {
  return invoke<ApiResponse<SendMessageOutcome>>('send_image_message', {
    peerId: params.peerId,
    imageBytes: params.imageBytes,
    forceSend: params.forceSend,
  })
}

export function sendTyping(
  peerId: string,
  isTyping: boolean,
): Promise<ApiResponse<boolean>> {
  return invoke<ApiResponse<boolean>>('send_typing', { peerId, isTyping })
}

export function markMessagesRead(
  peerId: string,
): Promise<ApiResponse<MarkMessagesReadResponse>> {
  return invoke<ApiResponse<MarkMessagesReadResponse>>('mark_messages_read', {
    peerId,
  })
}

// ==========================================
// COUPLE MODE (INLOVE) TAURI API
// ==========================================

export function getCoupleStatus(): Promise<ApiResponse<ClientCoupleStatus>> {
  return invoke<ApiResponse<ClientCoupleStatus>>('get_couple_status')
}

export function createCouple(params: {
  coupleTitle?: string
  anniversaryDate: string
}): Promise<ApiResponse<ClientCoupleStatus>> {
  return invoke<ApiResponse<ClientCoupleStatus>>('create_couple', {
    coupleTitle: params.coupleTitle || null,
    anniversaryDate: params.anniversaryDate,
  })
}

export function joinCouple(
  inviteCode: string,
): Promise<ApiResponse<ClientCoupleStatus>> {
  return invoke<ApiResponse<ClientCoupleStatus>>('join_couple', { inviteCode })
}

export function updateCoupleSettings(params: {
  coupleTitle?: string
  anniversaryDate?: string
}): Promise<ApiResponse<CoupleInfoDto>> {
  return invoke<ApiResponse<CoupleInfoDto>>('update_couple_settings', {
    coupleTitle: params.coupleTitle || null,
    anniversaryDate: params.anniversaryDate || null,
  })
}

export function breakupCouple(): Promise<ApiResponse<ClientCoupleStatus>> {
  return invoke<ApiResponse<ClientCoupleStatus>>('breakup_couple')
}

export function createCoupleMemory(params: {
  partnerPublicKeyX25519: string
  title: string
  note: string
  memoryDate: string
  imageBytes?: number[]
  forceSend: boolean
}): Promise<ApiResponse<CreateMemoryOutcome>> {
  return invoke<ApiResponse<CreateMemoryOutcome>>('create_couple_memory', {
    partnerPublicKeyX25519: params.partnerPublicKeyX25519,
    title: params.title,
    note: params.note,
    memoryDate: params.memoryDate,
    imageBytes: params.imageBytes ?? null,
    forceSend: params.forceSend,
  })
}

export function listCoupleMemories(params: {
  partnerPublicKeyX25519: string
  beforeDate?: string
  before?: string
  limit?: number
}): Promise<ApiResponse<DecryptedCoupleMemoriesPage>> {
  return invoke<ApiResponse<DecryptedCoupleMemoriesPage>>(
    'list_couple_memories',
    {
      partnerPublicKeyX25519: params.partnerPublicKeyX25519,
      beforeDate: params.beforeDate ?? null,
      before: params.before ?? null,
      limit: params.limit ?? 30,
    },
  )
}

export function deleteSharedMemory(id: string): Promise<ApiResponse<boolean>> {
  return invoke<ApiResponse<boolean>>('delete_shared_memory', { id })
}

export function listCoupleAnniversaries(): Promise<ApiResponse<AnniversaryDto[]>> {
  return invoke<ApiResponse<AnniversaryDto[]>>('list_couple_anniversaries')
}

export function createCoupleAnniversary(
  params: CreateAnniversaryRequest,
): Promise<ApiResponse<AnniversaryDto>> {
  return invoke<ApiResponse<AnniversaryDto>>('create_couple_anniversary', {
    title: params.title,
    eventDate: params.event_date,
    isRecurring: params.is_recurring ?? true,
    icon: params.icon ?? 'heart',
  })
}

export function updateCoupleAnniveDate(
  params: UpdateAnniveDateRequest,
): Promise<ApiResponse<CoupleInfoDto>> {
  return invoke<ApiResponse<CoupleInfoDto>>('update_couple_annive_date', {
    loveStartDate: params.love_start_date,
  })
}

export function deleteCoupleAnniversary(id: string): Promise<ApiResponse<boolean>> {
  return invoke<ApiResponse<boolean>>('delete_couple_anniversary', { id })
}

// ==========================================
// SOCIAL FEED TAURI API
// ==========================================

export function getFeedPosts(params?: {
  beforeTs?: string
  beforeId?: string
  limit?: number
}): Promise<ApiResponse<ClientFeedPage>> {
  return invoke<ApiResponse<ClientFeedPage>>('get_feed_posts', {
    beforeTs: params?.beforeTs ?? null,
    beforeId: params?.beforeId ?? null,
    limit: params?.limit ?? 15,
  })
}

export function getUserPosts(params: {
  authorId: string
  beforeTs?: string
  beforeId?: string
  limit?: number
}): Promise<ApiResponse<ClientFeedPage>> {
  return invoke<ApiResponse<ClientFeedPage>>('get_user_posts', {
    authorId: params.authorId,
    beforeTs: params.beforeTs ?? null,
    beforeId: params.beforeId ?? null,
    limit: params.limit ?? 20,
  })
}

export function createFeedPost(params: {
  content: string
  images: number[][]
  visibility: PostVisibility
  forceSend: boolean
}): Promise<ApiResponse<CreatePostOutcome>> {
  return invoke<ApiResponse<CreatePostOutcome>>('create_feed_post', {
    content: params.content,
    images: params.images,
    visibility: params.visibility,
    forceSend: params.forceSend,
  })
}

export function reactFeedPost(
  postId: string,
  reactionType: ReactionType,
): Promise<ApiResponse<ReactPostResponse>> {
  return invoke<ApiResponse<ReactPostResponse>>('react_feed_post', {
    postId,
    reactionType,
  })
}

export function unreactFeedPost(
  postId: string,
): Promise<ApiResponse<ReactPostResponse>> {
  return invoke<ApiResponse<ReactPostResponse>>('unreact_feed_post', {
    postId,
  })
}

export function listPostComments(
  postId: string,
): Promise<ApiResponse<PostCommentDto[]>> {
  return invoke<ApiResponse<PostCommentDto[]>>('list_post_comments', { postId })
}

export function createPostComment(params: {
  postId: string
  content: string
  forceSend: boolean
}): Promise<ApiResponse<CreateCommentOutcome>> {
  return invoke<ApiResponse<CreateCommentOutcome>>('create_post_comment', {
    postId: params.postId,
    content: params.content,
    forceSend: params.forceSend,
  })
}

// User Profile, Sessions, Security & Block Management
export function getMyProfile(): Promise<ApiResponse<UserProfile>> {
  return invoke<ApiResponse<UserProfile>>('get_my_profile')
}

export function getUserProfile(userId: string): Promise<ApiResponse<UserProfile>> {
  return invoke<ApiResponse<UserProfile>>('get_user_profile', { userId })
}

export function updateMyProfile(
  payload: UpdateProfileRequest,
): Promise<ApiResponse<UserProfile>> {
  return invoke<ApiResponse<UserProfile>>('update_my_profile', { payload })
}

export function uploadAvatar(
  imageBytes: number[],
): Promise<ApiResponse<{ image_url: string; size_bytes: number }>> {
  return invoke<ApiResponse<{ image_url: string; size_bytes: number }>>('upload_avatar', { imageBytes })
}

export function uploadCover(
  imageBytes: number[],
): Promise<ApiResponse<{ image_url: string; size_bytes: number }>> {
  return invoke<ApiResponse<{ image_url: string; size_bytes: number }>>('upload_cover', { imageBytes })
}

export function exportE2eeIdentity(): Promise<ApiResponse<ExportedIdentityBundle>> {
  return invoke<ApiResponse<ExportedIdentityBundle>>('export_e2ee_identity')
}

export function restoreE2eeIdentity(
  privateKeyB64: string,
): Promise<ApiResponse<ClientSessionSnapshot>> {
  return invoke<ApiResponse<ClientSessionSnapshot>>('restore_e2ee_identity', {
    privateKeyB64,
  })
}

export function changePassword(
  payload: ChangePasswordRequest,
): Promise<ApiResponse<boolean>> {
  return invoke<ApiResponse<boolean>>('change_password', { payload })
}

export function listSessions(): Promise<ApiResponse<UserSessionDto[]>> {
  return invoke<ApiResponse<UserSessionDto[]>>('list_sessions')
}

export function revokeSession(sessionId: string): Promise<ApiResponse<boolean>> {
  return invoke<ApiResponse<boolean>>('revoke_session', { sessionId })
}

export function listBlockedUsers(): Promise<ApiResponse<BlockedUserDto[]>> {
  return invoke<ApiResponse<BlockedUserDto[]>>('list_blocked_users')
}

export function blockUser(targetUserId: string): Promise<ApiResponse<boolean>> {
  return invoke<ApiResponse<boolean>>('block_user', { targetUserId })
}

export function unblockUser(targetUserId: string): Promise<ApiResponse<boolean>> {
  return invoke<ApiResponse<boolean>>('unblock_user', { targetUserId })
}

export function deleteAccount(
  payload: DeleteAccountRequest,
): Promise<ApiResponse<boolean>> {
  return invoke<ApiResponse<boolean>>('delete_account', { payload })
}

// ==========================================
// FRIENDSHIPS & PAIRING APIs
// ==========================================

export function searchFriends(
  query: string,
): Promise<ApiResponse<UserSearchResultDto[]>> {
  return invoke<ApiResponse<UserSearchResultDto[]>>('search_friends', { query })
}

export function sendFriendRequest(params: {
  targetUserId: string
  relationType?: 'friend' | 'couple'
}): Promise<ApiResponse<FriendRequestDto>> {
  return invoke<ApiResponse<FriendRequestDto>>('send_friend_request', {
    targetUserId: params.targetUserId,
    relationType: params.relationType || 'friend',
  })
}

export function listFriendRequests(): Promise<
  ApiResponse<FriendRequestsListDto>
> {
  return invoke<ApiResponse<FriendRequestsListDto>>('list_friend_requests')
}

export function respondFriendRequest(params: {
  requestId: string
  action: 'accept' | 'reject'
}): Promise<ApiResponse<RespondFriendRequestResult>> {
  return invoke<ApiResponse<RespondFriendRequestResult>>(
    'respond_friend_request',
    {
      requestId: params.requestId,
      action: params.action,
    },
  )
}

export function listFriends(): Promise<ApiResponse<FriendItemDto[]>> {
  return invoke<ApiResponse<FriendItemDto[]>>('list_friends')
}

export function deleteFriend(friendId: string): Promise<ApiResponse<boolean>> {
  return invoke<ApiResponse<boolean>>('delete_friend', { friendId })
}
