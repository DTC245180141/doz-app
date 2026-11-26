import type { ModerationResult } from './chat'

export type PostVisibility = 'PUBLIC' | 'COUPLE'
export type ReactionType = 'LIKE' | 'LOVE' | 'HAHA' | 'SAD' | 'ANGRY'

export interface PostAuthorDto {
  id: string
  username: string
  display_name: string
  avatar_url?: string
}

export interface ReactionCountsDto {
  like: number
  love: number
  haha: number
  sad: number
  angry: number
  total: number
}

export interface FeedPostDto {
  id: string
  author: PostAuthorDto
  content: string
  image_urls: string[]
  visibility: PostVisibility
  reactions: ReactionCountsDto
  my_reaction?: ReactionType
  comments_count: number
  created_at: string
}

export interface ClientFeedPage {
  posts: FeedPostDto[]
  next_before_ts?: string
  next_before_id?: string
  has_more: boolean
  api_base_url: string
}

export interface CreatePostOutcome {
  created: boolean
  requires_confirmation: boolean
  moderation?: ModerationResult
  post?: FeedPostDto
}

export interface ReactPostResponse {
  post_id: string
  reactions: ReactionCountsDto
  my_reaction?: ReactionType
}

export interface PostCommentDto {
  id: string
  post_id: string
  author: PostAuthorDto
  content: string
  created_at: string
}

export interface CreateCommentOutcome {
  created: boolean
  requires_confirmation: boolean
  moderation?: ModerationResult
  comment?: PostCommentDto
}

export interface FeedUploadProgressEvent {
  stage: string
  current: number
  total: number
}

export interface FeedPostUpdatedEvent {
  post_id: string
  author_id: string
  action: string
  updated_at: string
}
