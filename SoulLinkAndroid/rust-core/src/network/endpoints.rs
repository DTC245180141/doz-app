use std::collections::HashSet;

use obfstr::obfstr;
use shared_types::{
    AnniversaryDto, BookmarkPostResponse, CoupleStatusResponse, CreateStoryRequest,
    DeletePostResponse, FeedPageResponse, FeedPostDto, NotificationKind, NotificationsFeedResponse,
    ReactPostRequest, ReactPostResponse, SharedMemoriesPage, SharedMemoryDto,
    StoryArchiveResponse, StoryAuthorBucketDto, StoryDto, StoryMediaType, UserMoodDto,
};
use uuid::Uuid;

use crate::domain::couple::{assemble_couple_dashboard_state, CoupleDashboardState};
use crate::domain::state_store::FeedStateStore;
use crate::error::{DiagnosticScope, SoulLinkError};
use crate::events::CoreEvent;
use crate::network::client::CoreHttpContext;
use crate::{
    feed_dto_to_record, notification_dto_to_record, story_bucket_dto_to_record,
    story_dto_to_record, FeedPostRecord, NotificationsSnapshotRecord, StoryAuthorBucketRecord,
    StoryRecord,
};

pub async fn fetch_feed_posts(
    ctx: &CoreHttpContext,
    store: &FeedStateStore,
) -> Result<Vec<FeedPostRecord>, SoulLinkError> {
    let path = obfstr!("/api/v1/posts/feed?limit=10").to_string();
    let page: FeedPageResponse = ctx
        .authenticated_request_scoped::<(), FeedPageResponse>(
            reqwest::Method::GET,
            &path,
            None,
            Some(DiagnosticScope::Feed),
        )
        .await?;

    let records: Vec<FeedPostRecord> = page.posts.into_iter().map(feed_dto_to_record).collect();
    let _ = ctx.local_cache.replace_feed_bucket("FEED", &records);
    store.replace_bucket("FEED", records.clone());
    Ok(records)
}

pub async fn fetch_my_bookmarked_posts(
    ctx: &CoreHttpContext,
    store: &FeedStateStore,
) -> Result<Vec<FeedPostRecord>, SoulLinkError> {
    let path = obfstr!("/api/v1/users/me/bookmarks").to_string();
    let items: Vec<FeedPostDto> = ctx
        .authenticated_request_scoped::<(), Vec<FeedPostDto>>(
            reqwest::Method::GET,
            &path,
            None,
            Some(DiagnosticScope::Bookmarks),
        )
        .await?;

    let records: Vec<FeedPostRecord> = items.into_iter().map(feed_dto_to_record).collect();
    let _ = ctx.local_cache.replace_feed_bucket("BOOKMARK", &records);
    store.replace_bucket("BOOKMARK", records.clone());
    Ok(records)
}

pub async fn fetch_my_liked_posts(
    ctx: &CoreHttpContext,
    store: &FeedStateStore,
) -> Result<Vec<FeedPostRecord>, SoulLinkError> {
    let path = obfstr!("/api/v1/users/me/likes").to_string();
    let items: Vec<FeedPostDto> = ctx
        .authenticated_request_scoped::<(), Vec<FeedPostDto>>(
            reqwest::Method::GET,
            &path,
            None,
            Some(DiagnosticScope::Likes),
        )
        .await?;

    let records: Vec<FeedPostRecord> = items.into_iter().map(feed_dto_to_record).collect();
    let _ = ctx.local_cache.replace_feed_bucket("LIKED", &records);
    store.replace_bucket("LIKED", records.clone());
    Ok(records)
}

pub async fn toggle_post_like(
    ctx: &CoreHttpContext,
    store: &FeedStateStore,
    post_id: &str,
    currently_liked: bool,
) -> Result<i64, SoulLinkError> {
    let parsed = Uuid::parse_str(post_id.trim()).map_err(|_| SoulLinkError::InvalidInput {
        reason: "post_id phải là UUID hợp lệ".to_string(),
    })?;
    let parsed_str = parsed.to_string();
    let path = format!("{}/{parsed}/react", obfstr!("/api/v1/posts"));

    let res: ReactPostResponse = if currently_liked {
        ctx.authenticated_request_scoped::<(), ReactPostResponse>(
            reqwest::Method::DELETE,
            &path,
            None,
            Some(DiagnosticScope::Likes),
        )
        .await?
    } else {
        let body = ReactPostRequest {
            reaction_type: Some("heart".to_string()),
            reaction: Some("heart".to_string()),
        };
        ctx.authenticated_request_scoped(
            reqwest::Method::POST,
            &path,
            Some(&body),
            Some(DiagnosticScope::Likes),
        )
        .await?
    };

    let _ = ctx.local_cache.update_cached_post_like(
        &parsed_str,
        !currently_liked,
        res.reactions.total,
    );
    store.apply_like_update(&parsed_str, !currently_liked, res.reactions.total);
    Ok(res.reactions.total)
}

pub async fn toggle_post_bookmark(
    ctx: &CoreHttpContext,
    store: &FeedStateStore,
    post_id: &str,
) -> Result<bool, SoulLinkError> {
    let parsed = Uuid::parse_str(post_id.trim()).map_err(|_| SoulLinkError::InvalidInput {
        reason: "post_id phải là UUID hợp lệ".to_string(),
    })?;
    let parsed_str = parsed.to_string();
    let path = format!("{}/{parsed}/bookmark", obfstr!("/api/v1/posts"));
    let res: BookmarkPostResponse = ctx
        .authenticated_request_scoped::<(), BookmarkPostResponse>(
            reqwest::Method::POST,
            &path,
            None,
            Some(DiagnosticScope::Bookmarks),
        )
        .await?;

    let _ = ctx
        .local_cache
        .update_cached_post_bookmark(&parsed_str, res.is_bookmarked);
    store.apply_bookmark_update(&parsed_str, res.is_bookmarked);
    Ok(res.is_bookmarked)
}

pub async fn delete_feed_post(
    ctx: &CoreHttpContext,
    store: &FeedStateStore,
    post_id: &str,
) -> Result<(), SoulLinkError> {
    let parsed = Uuid::parse_str(post_id.trim()).map_err(|_| SoulLinkError::InvalidInput {
        reason: "post_id phải là UUID hợp lệ".to_string(),
    })?;
    let parsed_str = parsed.to_string();
    let path = format!("{}/{parsed}", obfstr!("/api/v1/posts"));
    let res: DeletePostResponse = ctx
        .authenticated_request_scoped::<(), DeletePostResponse>(
            reqwest::Method::DELETE,
            &path,
            None,
            Some(DiagnosticScope::Feed),
        )
        .await?;

    if !res.deleted {
        return Err(SoulLinkError::Network {
            reason: "Máy chủ không xác nhận xóa bài viết".to_string(),
        });
    }

    let _ = ctx.local_cache.remove_cached_post(&parsed_str);
    store.remove_post(&parsed_str);
    Ok(())
}

pub async fn fetch_notifications(
    ctx: &CoreHttpContext,
) -> Result<NotificationsSnapshotRecord, SoulLinkError> {
    let path = obfstr!("/api/v1/notifications").to_string();
    let res: NotificationsFeedResponse = ctx
        .authenticated_request_scoped::<(), NotificationsFeedResponse>(
            reqwest::Method::GET,
            &path,
            None,
            Some(DiagnosticScope::Notifications),
        )
        .await?;

    let notifications: Vec<_> = res
        .notifications
        .into_iter()
        .filter(|item| {
            matches!(
                item.notification_type,
                NotificationKind::PostLike
                    | NotificationKind::PostComment
                    | NotificationKind::FriendRequest
                    | NotificationKind::CoupleRequest
                    | NotificationKind::PostModeration
                    | NotificationKind::AccountModeration
            )
        })
        .map(notification_dto_to_record)
        .collect();
    let _ = ctx.local_cache.replace_notifications_cache(&notifications);

    Ok(NotificationsSnapshotRecord {
        notifications,
        unread_notifications_count: res.unread_notifications_count.max(0),
        unread_messages_count: res.unread_messages_count.max(0),
    })
}

pub async fn create_story(
    ctx: &CoreHttpContext,
    media_type: String,
    media_url: String,
    thumbnail_url: Option<String>,
    caption: String,
    caption_color_argb: i64,
    music_track_id: Option<String>,
) -> Result<StoryRecord, SoulLinkError> {
    let mt = StoryMediaType::from_db_str(&media_type);
    let my_id = ctx.current_user_id();
    let path = obfstr!("/api/v1/stories").to_string();
    let payload = CreateStoryRequest {
        media_type: mt,
        media_url,
        thumbnail_url,
        caption,
        caption_color_argb,
        music_track_id,
    };
    let dto: StoryDto = ctx
        .authenticated_request_scoped(
            reqwest::Method::POST,
            &path,
            Some(&payload),
            Some(DiagnosticScope::Stories),
        )
        .await?;
    Ok(story_dto_to_record(dto, &my_id))
}

#[derive(serde::Deserialize)]
struct ActiveStoriesResponseCompat {
    buckets: Vec<StoryAuthorBucketDto>,
}

pub async fn fetch_active_stories(
    ctx: &CoreHttpContext,
) -> Result<Vec<StoryAuthorBucketRecord>, SoulLinkError> {
    let my_id = ctx.current_user_id();
    let path = obfstr!("/api/v1/stories").to_string();
    let resp: ActiveStoriesResponseCompat = ctx
        .authenticated_request_scoped::<(), ActiveStoriesResponseCompat>(
            reqwest::Method::GET,
            &path,
            None,
            Some(DiagnosticScope::Stories),
        )
        .await?;

    let local_viewed: HashSet<String> = ctx
        .local_cache
        .list_viewed_story_ids()
        .unwrap_or_default()
        .into_iter()
        .collect();

    let buckets = resp
        .buckets
        .into_iter()
        .map(|b| {
            let mut rec = story_bucket_dto_to_record(b, &my_id);
            for story in &mut rec.stories {
                if local_viewed.contains(&story.id) {
                    story.is_viewed = true;
                } else if story.is_viewed {
                    let _ = ctx.local_cache.mark_story_viewed(&story.id);
                }
            }
            rec.has_unviewed =
                !rec.stories.is_empty() && rec.stories.iter().any(|story| !story.is_viewed);
            rec
        })
        .collect();

    Ok(buckets)
}

pub async fn fetch_archived_stories(
    ctx: &CoreHttpContext,
) -> Result<Vec<StoryRecord>, SoulLinkError> {
    let my_id = ctx.current_user_id();
    let path = obfstr!("/api/v1/stories/archive").to_string();
    let resp: StoryArchiveResponse = ctx
        .authenticated_request_scoped::<(), StoryArchiveResponse>(
            reqwest::Method::GET,
            &path,
            None,
            Some(DiagnosticScope::Stories),
        )
        .await?;
    Ok(resp
        .stories
        .into_iter()
        .map(|s| story_dto_to_record(s, &my_id))
        .collect())
}

pub async fn mark_story_viewed(ctx: &CoreHttpContext, story_id: &str) -> Result<(), SoulLinkError> {
    let parsed = Uuid::parse_str(story_id.trim()).map_err(|_| SoulLinkError::InvalidInput {
        reason: "story_id phải là UUID hợp lệ".to_string(),
    })?;
    let clean_id = parsed.to_string();
    // Ghi nhận tức thì xuống SQLite WAL trước khi đồng bộ lên server
    let _ = ctx.local_cache.mark_story_viewed(&clean_id);

    let path = format!("{}/{parsed}/view", obfstr!("/api/v1/stories"));
    let _: serde_json::Value = ctx
        .authenticated_request_scoped::<(), serde_json::Value>(
            reqwest::Method::POST,
            &path,
            None,
            Some(DiagnosticScope::Stories),
        )
        .await?;
    Ok(())
}

pub async fn repost_archived_story(
    ctx: &CoreHttpContext,
    story_id: &str,
) -> Result<StoryRecord, SoulLinkError> {
    let parsed = Uuid::parse_str(story_id.trim()).map_err(|_| SoulLinkError::InvalidInput {
        reason: "story_id phải là UUID hợp lệ".to_string(),
    })?;
    let my_id = ctx.current_user_id();
    let path = format!("{}/{parsed}/repost", obfstr!("/api/v1/stories"));
    let dto: StoryDto = ctx
        .authenticated_request_scoped::<(), StoryDto>(
            reqwest::Method::POST,
            &path,
            None,
            Some(DiagnosticScope::Stories),
        )
        .await?;
    Ok(story_dto_to_record(dto, &my_id))
}

pub async fn delete_archived_story(
    ctx: &CoreHttpContext,
    story_id: &str,
) -> Result<(), SoulLinkError> {
    let parsed = Uuid::parse_str(story_id.trim()).map_err(|_| SoulLinkError::InvalidInput {
        reason: "story_id phải là UUID hợp lệ".to_string(),
    })?;
    let clean_id = parsed.to_string();
    let path = format!("{}/{parsed}", obfstr!("/api/v1/stories"));
    let _: serde_json::Value = ctx
        .authenticated_request_scoped::<(), serde_json::Value>(
            reqwest::Method::DELETE,
            &path,
            None,
            Some(DiagnosticScope::Stories),
        )
        .await?;
    let _ = ctx.local_cache.remove_viewed_story(&clean_id);
    Ok(())
}

pub async fn fetch_couple_dashboard_state(
    ctx: &CoreHttpContext,
    my_display_name: &str,
) -> Result<CoupleDashboardState, SoulLinkError> {
    let status_path = obfstr!("/api/v1/couple/status").to_string();
    let mood_path = obfstr!("/api/v1/users/mood").to_string();
    let anniv_path = obfstr!("/api/v1/couple/anniversaries").to_string();
    let memories_path = obfstr!("/api/v1/memories").to_string();

    let (status_res, mood_res, anniv_res, memories_res) = tokio::join!(
        ctx.authenticated_request_scoped::<(), CoupleStatusResponse>(
            reqwest::Method::GET,
            &status_path,
            None,
            Some(DiagnosticScope::Couple),
        ),
        ctx.authenticated_request::<(), Option<UserMoodDto>>(reqwest::Method::GET, &mood_path, None),
        ctx.authenticated_request::<(), Vec<AnniversaryDto>>(reqwest::Method::GET, &anniv_path, None),
        ctx.authenticated_request::<(), SharedMemoriesPage>(reqwest::Method::GET, &memories_path, None),
    );

    let status = status_res?;
    build_couple_state_from_status_with_parts(
        ctx,
        status,
        mood_res.ok(),
        anniv_res.ok(),
        memories_res.ok().map(|p| p.memories),
        my_display_name,
    )
}

pub async fn build_couple_dashboard_state_from_status(
    ctx: &CoreHttpContext,
    status: CoupleStatusResponse,
    my_display_name: &str,
) -> Result<CoupleDashboardState, SoulLinkError> {
    let mood_path = obfstr!("/api/v1/users/mood").to_string();
    let anniv_path = obfstr!("/api/v1/couple/anniversaries").to_string();
    let memories_path = obfstr!("/api/v1/memories").to_string();

    let (mood_res, anniv_res, memories_res) = tokio::join!(
        ctx.authenticated_request::<(), Option<UserMoodDto>>(reqwest::Method::GET, &mood_path, None),
        ctx.authenticated_request::<(), Vec<AnniversaryDto>>(reqwest::Method::GET, &anniv_path, None),
        ctx.authenticated_request::<(), SharedMemoriesPage>(reqwest::Method::GET, &memories_path, None),
    );

    build_couple_state_from_status_with_parts(
        ctx,
        status,
        mood_res.ok(),
        anniv_res.ok(),
        memories_res.ok().map(|p| p.memories),
        my_display_name,
    )
}

fn build_couple_state_from_status_with_parts(
    ctx: &CoreHttpContext,
    status: CoupleStatusResponse,
    mood_res: Option<Option<UserMoodDto>>,
    anniv_res: Option<Vec<AnniversaryDto>>,
    memories_res: Option<Vec<SharedMemoryDto>>,
    my_display_name: &str,
) -> Result<CoupleDashboardState, SoulLinkError> {
    let mood_ok = mood_res.is_some();
    let anniv_ok = anniv_res.is_some();
    let memories_ok = memories_res.is_some();
    let cached_prev = if !mood_ok || !anniv_ok || !memories_ok {
        ctx.local_cache.get_cached_couple_dashboard().ok().flatten()
    } else {
        None
    };

    let mut state = assemble_couple_dashboard_state(
        &ctx.local_cache,
        status,
        mood_res.flatten(),
        anniv_res.unwrap_or_default(),
        memories_res.unwrap_or_default(),
        my_display_name,
    );

    if let Some(prev) = cached_prev {
        if !mood_ok {
            state.dashboard.current_mood = prev.current_mood;
        }
        if !anniv_ok {
            state.dashboard.anniversaries = prev.anniversaries;
        }
        if !memories_ok {
            state.dashboard.memories = prev.memories;
        }
    }

    let _ = ctx
        .local_cache
        .upsert_couple_dashboard_record(&state.dashboard);
    if mood_ok {
        if let Some(ref mood) = state.dashboard.current_mood {
            let _ = ctx.local_cache.upsert_current_mood(mood);
        } else {
            let _ = ctx.local_cache.clear_current_mood();
        }
    }

    ctx.event_bus.emit(CoreEvent::CoupleDashboardUpdated {
        dashboard: state.dashboard.clone(),
        pending_celebration: state.pending_celebration.clone(),
    });

    Ok(state)
}
