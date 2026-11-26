import type {
  DeviceOptimizationConfig,
  ImageCacheStats,
  LiveMemorySnapshot,
} from './session'

export type MessageType = 'TEXT' | 'IMAGE' | 'SYSTEM'

export interface UserContactDto {
  id: string
  username: string
  display_name: string
  public_key_x25519: string
  avatar_url?: string
  is_online: boolean
  last_seen_at: string
}

export interface LocalMessage {
  id: string
  peer_id: string
  sender_id: string
  receiver_id: string
  msg_type: MessageType
  plaintext: string
  is_sensitive: boolean
  warning_reason?: string
  is_read: boolean
  delivery_status: 'PENDING' | 'SENT' | string
  created_at: string
}

export interface ConversationSummary {
  peer: UserContactDto
  last_message_preview?: string
  last_message_type?: MessageType
  last_message_sensitive: boolean
  last_message_at?: string
}

export interface ModerationResult {
  is_sensitive: boolean
  score: number
  reason?: string
  tier_used: string
  tier2_active: boolean
}

export interface SendMessageOutcome {
  sent: boolean
  queued_offline: boolean
  requires_confirmation: boolean
  moderation?: ModerationResult
  compressed_bytes?: number
}

export interface TypingUiEvent {
  sender_id: string
  is_typing: boolean
}

export interface PresenceUiEvent {
  user_id: string
  is_online: boolean
  last_seen_at: string
}

export interface WsStatusUiEvent {
  connected: boolean
  status: 'ONLINE' | 'RECONNECTING' | 'OFFLINE' | string
  latency_ms?: number
  retry_in_secs?: number
  outbox_pending: number
}

export interface OutboxReconciledUiEvent {
  replaced_local_id: string
  message: LocalMessage
}

export interface MessagesReadUiEvent {
  reader_id: string
  peer_id: string
  read_at: string
}

export interface MarkMessagesReadResponse {
  peer_id: string
  marked_count: number
  read_at: string
}

export interface UserMoodDto {
  user_id: string
  emoji: string
  status_text: string
  updated_at: string
}

export interface UpdateMoodRequest {
  emoji: string
  status_text: string
}

export interface MoodUpdatedUiEvent {
  user_id: string
  emoji: string
  status_text: string
  updated_at: string
}

export interface DiagnosticsSnapshot {
  ws: WsStatusUiEvent
  memory: LiveMemorySnapshot
  optimization: DeviceOptimizationConfig
  image_cache: ImageCacheStats
  api_base_url: string
  device_id: string
}
