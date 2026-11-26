import type { UserContactDto } from './chat'

export type RelationStatus = 'none' | 'pending_sent' | 'pending_received' | 'accepted'
export type RelationType = 'friend' | 'couple'

export interface UserSearchResultDto {
  id: string
  username: string
  display_name: string
  public_key_x25519: string
  avatar_url?: string | null
  bio: string
  is_online: boolean
  relation_status: RelationStatus
  relation_type?: RelationType | null
  mood_emoji: string
  mood_text: string
  friendship_id?: string | null
}

export interface FriendRequestDto {
  id: string
  requester_id: string
  addressee_id: string
  status: string
  relation_type: string
  created_at: string
}

export interface FriendRequestItemDto {
  id: string
  user: UserContactDto
  relation_type: RelationType
  created_at: string
  bio?: string
  mood_emoji?: string
  mood_text?: string
}

export interface FriendRequestsListDto {
  incoming: FriendRequestItemDto[]
  outgoing: FriendRequestItemDto[]
}

export interface RespondFriendRequestResult {
  id: string
  status: 'accepted' | 'rejected'
  relation_type: string
  couple_paired: boolean
  couple_id?: string | null
}

export interface FriendItemDto {
  friendship_id: string
  user_id: string
  username: string
  display_name: string
  public_key_x25519: string
  avatar_url?: string | null
  bio: string
  relation_type: RelationType
  is_online: boolean
  mood_emoji: string
  mood_text: string
  last_seen_at: string
  since: string
}

export interface FriendRequestReceivedUiEvent {
  request_id: string
  requester: UserContactDto
  relation_type: string
  created_at: string
}

export interface FriendRequestAcceptedUiEvent {
  friendship_id: string
  friend: UserContactDto
  relation_type: string
  accepted_at: string
}
