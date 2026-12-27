use std::sync::{Arc, RwLock};

use crate::events::{CoreEvent, CoreEventBus, FeedStateRecord};
use crate::storage::LocalCacheDb;
use crate::FeedPostRecord;

const MAX_FEED_POSTS_IN_RAM: usize = 500;

#[derive(Debug, Default, Clone)]
struct FeedBuckets {
    feed_posts: Vec<FeedPostRecord>,
    bookmarked_posts: Vec<FeedPostRecord>,
    liked_posts: Vec<FeedPostRecord>,
}

/// Quản lý trạng thái Feed / Bookmarks / Likes tập trung trên RAM + đồng bộ EventBus & SQLite WAL.
pub struct FeedStateStore {
    buckets: RwLock<FeedBuckets>,
    event_bus: Arc<CoreEventBus>,
}

impl FeedStateStore {
    pub fn new(db: &LocalCacheDb, event_bus: Arc<CoreEventBus>) -> Self {
        let initial = FeedBuckets {
            feed_posts: db.get_feed_bucket("FEED").unwrap_or_default(),
            bookmarked_posts: db.get_feed_bucket("BOOKMARK").unwrap_or_default(),
            liked_posts: db.get_feed_bucket("LIKED").unwrap_or_default(),
        };
        Self {
            buckets: RwLock::new(initial),
            event_bus,
        }
    }

    pub fn snapshot(&self) -> FeedStateRecord {
        match self.buckets.read() {
            Ok(guard) => FeedStateRecord {
                feed_posts: guard.feed_posts.clone(),
                bookmarked_posts: guard.bookmarked_posts.clone(),
                liked_posts: guard.liked_posts.clone(),
            },
            Err(_) => FeedStateRecord {
                feed_posts: Vec::new(),
                bookmarked_posts: Vec::new(),
                liked_posts: Vec::new(),
            },
        }
    }

    pub fn reset_on_logout(&self) {
        if let Ok(mut guard) = self.buckets.write() {
            guard.feed_posts.clear();
            guard.bookmarked_posts.clear();
            guard.liked_posts.clear();
        }
        self.event_bus.emit(CoreEvent::FeedSnapshotUpdated {
            snapshot: FeedStateRecord {
                feed_posts: Vec::new(),
                bookmarked_posts: Vec::new(),
                liked_posts: Vec::new(),
            },
        });
    }

    pub fn replace_bucket(&self, bucket: &str, items: Vec<FeedPostRecord>) {
        let snapshot = {
            let Ok(mut guard) = self.buckets.write() else {
                return;
            };
            match bucket {
                "FEED" => guard.feed_posts = items,
                "BOOKMARK" => guard.bookmarked_posts = items,
                "LIKED" => guard.liked_posts = items,
                _ => return,
            }
            FeedStateRecord {
                feed_posts: guard.feed_posts.clone(),
                bookmarked_posts: guard.bookmarked_posts.clone(),
                liked_posts: guard.liked_posts.clone(),
            }
        };
        self.event_bus
            .emit(CoreEvent::FeedSnapshotUpdated { snapshot });
    }

    pub fn apply_like_update(&self, post_id: &str, is_liked: bool, likes_count: i64) {
        let snapshot = {
            let Ok(mut guard) = self.buckets.write() else {
                return;
            };
            let mut matched_post: Option<FeedPostRecord> = None;
            Self::update_like_in_slice(&mut guard.feed_posts, post_id, is_liked, likes_count, &mut matched_post);
            Self::update_like_in_slice(
                &mut guard.bookmarked_posts,
                post_id,
                is_liked,
                likes_count,
                &mut matched_post,
            );
            Self::update_like_in_slice(&mut guard.liked_posts, post_id, is_liked, likes_count, &mut matched_post);

            if is_liked {
                if let Some(post) = matched_post
                    && !guard.liked_posts.iter().any(|p| p.id == post_id)
                {
                    guard.liked_posts.insert(0, post);
                }
            } else {
                guard.liked_posts.retain(|p| p.id != post_id);
            }
            FeedStateRecord {
                feed_posts: guard.feed_posts.clone(),
                bookmarked_posts: guard.bookmarked_posts.clone(),
                liked_posts: guard.liked_posts.clone(),
            }
        };
        self.event_bus
            .emit(CoreEvent::FeedSnapshotUpdated { snapshot });
    }

    pub fn apply_bookmark_update(&self, post_id: &str, is_bookmarked: bool) {
        let snapshot = {
            let Ok(mut guard) = self.buckets.write() else {
                return;
            };
            let mut matched_post: Option<FeedPostRecord> = None;
            Self::update_bookmark_in_slice(&mut guard.feed_posts, post_id, is_bookmarked, &mut matched_post);
            Self::update_bookmark_in_slice(
                &mut guard.bookmarked_posts,
                post_id,
                is_bookmarked,
                &mut matched_post,
            );
            Self::update_bookmark_in_slice(&mut guard.liked_posts, post_id, is_bookmarked, &mut matched_post);

            if is_bookmarked {
                if let Some(post) = matched_post
                    && !guard.bookmarked_posts.iter().any(|p| p.id == post_id)
                {
                    guard.bookmarked_posts.insert(0, post);
                }
            } else {
                guard.bookmarked_posts.retain(|p| p.id != post_id);
            }
            FeedStateRecord {
                feed_posts: guard.feed_posts.clone(),
                bookmarked_posts: guard.bookmarked_posts.clone(),
                liked_posts: guard.liked_posts.clone(),
            }
        };
        self.event_bus
            .emit(CoreEvent::FeedSnapshotUpdated { snapshot });
    }

    pub fn has_post(&self, post_id: &str) -> bool {
        let Ok(guard) = self.buckets.read() else {
            return false;
        };
        guard.feed_posts.iter().any(|p| p.id.eq_ignore_ascii_case(post_id))
            || guard
                .bookmarked_posts
                .iter()
                .any(|p| p.id.eq_ignore_ascii_case(post_id))
            || guard.liked_posts.iter().any(|p| p.id.eq_ignore_ascii_case(post_id))
    }

    pub fn apply_post_counters_update(
        &self,
        post_id: &str,
        likes_count: i64,
        comments_count: i64,
    ) {
        let snapshot = {
            let Ok(mut guard) = self.buckets.write() else {
                return;
            };
            let buckets = &mut *guard;
            let mut changed = false;
            for slice in [
                buckets.feed_posts.as_mut_slice(),
                buckets.bookmarked_posts.as_mut_slice(),
                buckets.liked_posts.as_mut_slice(),
            ] {
                for post in slice.iter_mut() {
                    if post.id.eq_ignore_ascii_case(post_id) {
                        post.likes_count = likes_count.max(0);
                        post.comments_count = comments_count.max(0);
                        changed = true;
                    }
                }
            }
            if !changed {
                return;
            }
            FeedStateRecord {
                feed_posts: buckets.feed_posts.clone(),
                bookmarked_posts: buckets.bookmarked_posts.clone(),
                liked_posts: buckets.liked_posts.clone(),
            }
        };
        self.event_bus
            .emit(CoreEvent::FeedSnapshotUpdated { snapshot });
    }

    pub fn upsert_feed_post(&self, post: FeedPostRecord) {
        let snapshot = {
            let Ok(mut guard) = self.buckets.write() else {
                return;
            };
            let buckets = &mut *guard;
            if let Some(existing) = buckets
                .feed_posts
                .iter_mut()
                .find(|p| p.id.eq_ignore_ascii_case(&post.id))
            {
                *existing = post.clone();
            } else {
                buckets.feed_posts.insert(0, post.clone());
                if buckets.feed_posts.len() > MAX_FEED_POSTS_IN_RAM {
                    buckets.feed_posts.truncate(MAX_FEED_POSTS_IN_RAM);
                }
            }
            for slice in [
                buckets.bookmarked_posts.as_mut_slice(),
                buckets.liked_posts.as_mut_slice(),
            ] {
                if let Some(existing) = slice.iter_mut().find(|p| p.id.eq_ignore_ascii_case(&post.id)) {
                    existing.likes_count = post.likes_count;
                    existing.comments_count = post.comments_count;
                    existing.content = post.content.clone();
                    existing.post_kind = post.post_kind.clone();
                }
            }
            FeedStateRecord {
                feed_posts: buckets.feed_posts.clone(),
                bookmarked_posts: buckets.bookmarked_posts.clone(),
                liked_posts: buckets.liked_posts.clone(),
            }
        };
        self.event_bus
            .emit(CoreEvent::FeedSnapshotUpdated { snapshot });
    }

    pub fn remove_post(&self, post_id: &str) {
        let snapshot = {
            let Ok(mut guard) = self.buckets.write() else {
                return;
            };
            guard.feed_posts.retain(|p| p.id != post_id);
            guard.bookmarked_posts.retain(|p| p.id != post_id);
            guard.liked_posts.retain(|p| p.id != post_id);
            FeedStateRecord {
                feed_posts: guard.feed_posts.clone(),
                bookmarked_posts: guard.bookmarked_posts.clone(),
                liked_posts: guard.liked_posts.clone(),
            }
        };
        self.event_bus
            .emit(CoreEvent::FeedSnapshotUpdated { snapshot });
    }

    fn update_like_in_slice(
        slice: &mut [FeedPostRecord],
        post_id: &str,
        is_liked: bool,
        likes_count: i64,
        matched_post: &mut Option<FeedPostRecord>,
    ) {
        for post in slice.iter_mut() {
            if post.id == post_id {
                post.is_liked = is_liked;
                post.likes_count = likes_count;
                if matched_post.is_none() {
                    *matched_post = Some(post.clone());
                }
            }
        }
    }

    fn update_bookmark_in_slice(
        slice: &mut [FeedPostRecord],
        post_id: &str,
        is_bookmarked: bool,
        matched_post: &mut Option<FeedPostRecord>,
    ) {
        for post in slice.iter_mut() {
            if post.id == post_id {
                post.is_bookmarked = is_bookmarked;
                if matched_post.is_none() {
                    *matched_post = Some(post.clone());
                }
            }
        }
    }
}
