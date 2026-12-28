use std::{
    collections::HashMap,
    sync::{Arc, Mutex},
    time::Duration,
};

use rand::Rng;
use shared_types::{FeedPostDto, PostUpdateAction, PresenceStatus, WsClientMessage, WsEvent};

use crate::{
    CallSignalRecord, MoodRecord, NotificationRecord,
    domain::{chat::ChatDomainService, state_store::FeedStateStore},
    events::{CoreEvent, CoreEventBus},
    feed_dto_to_record, group_summary_dto_to_record,
    network::client::CoreHttpContext,
    notification_dto_to_record,
    realtime::{
        call_machine::{CallStateMachine, IncomingCallDecision},
        ws_client::WsClient,
    },
    storage::LocalCacheDb,
};

#[derive(Default)]
pub struct PostUpdateDebouncer {
    pending: Mutex<HashMap<String, PostUpdateAction>>,
}

/// Dependencies needed by the Rust realtime event pipeline.
pub struct EventPipelineDeps {
    pub chat_service: Arc<ChatDomainService>,
    pub feed_store: Arc<FeedStateStore>,
    pub call_machine: Arc<CallStateMachine>,
    pub ws_client: Arc<WsClient>,
    pub http_ctx: Arc<CoreHttpContext>,
    pub local_cache: LocalCacheDb,
    pub event_bus: Arc<CoreEventBus>,
    pub post_debouncer: Arc<PostUpdateDebouncer>,
}

/// Processes every incoming Axum `WsEvent` completely inside Rust Core:
/// E2EE decrypt -> SQLite WAL write -> state update -> push `CoreEvent` via `CoreEventBus`.
pub async fn process_ws_event(deps: Arc<EventPipelineDeps>, event: WsEvent) {
    match event {
        WsEvent::NewMessage {
            id,
            sender_id,
            receiver_id,
            msg_type,
            packet,
            created_at,
            ..
        } => {
            let my_id = deps.http_ctx.current_user_id();
            let is_mine = !my_id.is_empty() && sender_id.to_string().eq_ignore_ascii_case(&my_id);
            deps.chat_service
                .on_incoming_direct_message(
                    id,
                    sender_id,
                    receiver_id,
                    msg_type,
                    &packet.ciphertext,
                    &packet.nonce,
                    packet.sender_public_key.as_deref(),
                    created_at.to_rfc3339(),
                )
                .await;
            if !is_mine
                && deps.ws_client.is_connected()
                && let Ok(ack) =
                    serialize_ws_client_message(&WsClientMessage::MessageDelivered {
                        message_id: id,
                        sender_id,
                    })
            {
                let _ = deps.ws_client.send_json(ack);
            }
        }
        WsEvent::NewGroupMessage { entry } => {
            deps.chat_service.on_incoming_group_message(entry);
        }
        WsEvent::MessageRecalled {
            message_id,
            conversation_type,
            peer_id,
            group_id,
            sender_id,
            ..
        } => {
            deps.chat_service.on_incoming_message_recalled(
                message_id,
                conversation_type,
                peer_id,
                group_id,
                sender_id,
            );
        }
        WsEvent::ConversationCleared {
            conversation_type,
            peer_id,
            group_id,
            cleared_by,
            ..
        } => {
            deps.chat_service.on_incoming_conversation_cleared(
                conversation_type,
                peer_id,
                group_id,
                cleared_by,
            );
        }
        WsEvent::Typing {
            sender_id,
            is_typing,
            ..
        } => {
            let my_id = deps.http_ctx.current_user_id();
            let sender_str = sender_id.to_string();
            if !my_id.is_empty() && sender_str.eq_ignore_ascii_case(&my_id) {
                return;
            }
            deps.chat_service
                .on_typing_changed("DIRECT", &sender_str, None, is_typing);
        }
        WsEvent::GroupTyping {
            group_id,
            sender_id,
            sender_name,
            is_typing,
        } => {
            let my_id = deps.http_ctx.current_user_id();
            if !my_id.is_empty() && sender_id.to_string().eq_ignore_ascii_case(&my_id) {
                return;
            }
            deps.chat_service.on_typing_changed(
                "GROUP",
                &group_id.to_string(),
                Some(sender_name),
                is_typing,
            );
        }
        WsEvent::PresenceUpdate {
            user_id, status, ..
        } => {
            let is_online = matches!(status, PresenceStatus::Online);
            let uid = user_id.to_string();
            let _ = deps.local_cache.update_friend_presence(&uid, is_online);
            deps.event_bus.emit(CoreEvent::PresenceUpdated {
                user_id: uid,
                is_online,
            });
        }
        WsEvent::GroupCreatedOrUpdated { group } => {
            let record = group_summary_dto_to_record(group);
            let _ = deps.local_cache.upsert_conversation_meta(
                "GROUP",
                &record.id,
                &record.name,
                &format!("Nhóm · {} thành viên", record.members_count),
                record.avatar_url.as_deref(),
                record.last_message_preview.as_deref(),
                record.last_message_at.as_deref(),
            );
            deps.event_bus
                .emit(CoreEvent::GroupSummaryUpdated { group: record });
        }
        WsEvent::CoupleLifecycleUpdated {
            actor_id, message, ..
        } => {
            deps.event_bus.emit(CoreEvent::CoupleLifecycleNotified {
                actor_id: Some(actor_id.to_string()),
                message,
            });
            refresh_couple_dashboard_background(&deps).await;
        }
        WsEvent::CouplePaired { user_2_id, .. } => {
            deps.event_bus.emit(CoreEvent::CoupleLifecycleNotified {
                actor_id: Some(user_2_id.to_string()),
                message: Some("Hai bạn đã ghép đôi thành công!".to_string()),
            });
            refresh_couple_dashboard_background(&deps).await;
        }
        WsEvent::CoupleBroken { broken_by, .. } => {
            deps.event_bus.emit(CoreEvent::CoupleLifecycleNotified {
                actor_id: Some(broken_by.to_string()),
                message: Some("Liên kết cặp đôi đã được gỡ bỏ.".to_string()),
            });
            refresh_couple_dashboard_background(&deps).await;
        }
        WsEvent::CoupleUpdated { .. } => {
            deps.event_bus.emit(CoreEvent::CoupleLifecycleNotified {
                actor_id: None,
                message: None,
            });
            refresh_couple_dashboard_background(&deps).await;
        }
        WsEvent::NotificationReceived { notification } => {
            let record = notification_dto_to_record(notification);
            let unread_count = deps
                .local_cache
                .upsert_notification_cache(&record)
                .unwrap_or(1);
            deps.event_bus.emit(CoreEvent::NotificationReceived {
                notification: record,
                unread_notifications_count: unread_count,
            });
        }
        WsEvent::SystemNotificationReceived { notification } => {
            deps.event_bus.emit(CoreEvent::SystemNotificationReceived {
                notification: crate::events::SystemNotificationRecord {
                    id: notification.id.to_string(),
                    user_id: notification.user_id.to_string(),
                    category: notification.category,
                    title: notification.title,
                    body: notification.body,
                    metadata_json: notification.metadata,
                    is_read: notification.is_read,
                    created_at: notification.created_at.to_rfc3339(),
                },
            });
        }
        WsEvent::LiveRoomUpdated {
            room_id,
            viewer_count,
            like_count,
            is_active,
        } => {
            deps.event_bus.emit(CoreEvent::LiveRoomUpdated {
                room_id: room_id.to_string(),
                viewer_count,
                like_count,
                is_active,
            });
        }
        WsEvent::LiveChatMessage {
            room_id,
            sender_id,
            sender_name,
            sender_avatar,
            text,
            created_at,
        } => {
            deps.event_bus.emit(CoreEvent::LiveChatReceived {
                message: crate::events::LiveChatMessageRecord {
                    room_id: room_id.to_string(),
                    sender_id: sender_id.to_string(),
                    sender_name,
                    sender_avatar,
                    text,
                    created_at: created_at.to_rfc3339(),
                },
            });
        }
        WsEvent::LiveHeartBurst {
            room_id,
            sender_id,
            like_count,
        } => {
            deps.event_bus.emit(CoreEvent::LiveHeartReceived {
                room_id: room_id.to_string(),
                sender_id: sender_id.to_string(),
                like_count,
            });
        }
        WsEvent::LiveViewerJoined { room_id, viewer_id } => {
            deps.event_bus.emit(CoreEvent::LiveViewerJoined {
                room_id: room_id.to_string(),
                viewer_id: viewer_id.to_string(),
            });
        }
        WsEvent::LiveOffer {
            room_id,
            from_user_id,
            sdp,
        } => {
            deps.event_bus.emit(CoreEvent::LiveOfferReceived {
                room_id: room_id.to_string(),
                from_user_id: from_user_id.to_string(),
                sdp,
            });
        }
        WsEvent::LiveAnswer {
            room_id,
            from_user_id,
            sdp,
        } => {
            deps.event_bus.emit(CoreEvent::LiveAnswerReceived {
                room_id: room_id.to_string(),
                from_user_id: from_user_id.to_string(),
                sdp,
            });
        }
        WsEvent::LiveIceCandidate {
            room_id,
            from_user_id,
            candidate,
            sdp_mid,
            sdp_mline_index,
        } => {
            deps.event_bus.emit(CoreEvent::LiveIceCandidateReceived {
                room_id: room_id.to_string(),
                from_user_id: from_user_id.to_string(),
                candidate,
                sdp_mid,
                sdp_mline_index,
            });
        }
        WsEvent::LiveRoomStarted { room } => {
            deps.event_bus.emit(CoreEvent::LiveRoomStarted {
                room: crate::live_room_dto_to_record(room),
            });
        }
        WsEvent::LiveRoomEnded {
            room_id,
            host_user_id,
        } => {
            deps.event_bus.emit(CoreEvent::LiveRoomEnded {
                room_id: room_id.to_string(),
                host_user_id: host_user_id.to_string(),
            });
        }
        WsEvent::CallInvite {
            call_id,
            caller_id,
            caller_name,
            caller_avatar,
            is_video,
            sdp_offer,
        } => {
            match deps.call_machine.handle_incoming_invite(
                call_id,
                caller_id,
                caller_name,
                caller_avatar,
                is_video,
                sdp_offer,
            ) {
                IncomingCallDecision::AutoBusy {
                    signal,
                    busy_message,
                } => {
                    if let Ok(encoded) = serde_json::to_string(busy_message.as_ref()) {
                        let _ = deps.ws_client.send_json(encoded);
                    }
                    deps.event_bus.emit(CoreEvent::CallSignalingReceived {
                        signal,
                        auto_busy_sent: true,
                    });
                }
                IncomingCallDecision::Incoming { signal } => {
                    deps.event_bus.emit(CoreEvent::CallSignalingReceived {
                        signal,
                        auto_busy_sent: false,
                    });
                }
            }
        }
        WsEvent::CallAnswer {
            call_id,
            responder_id,
            sdp_answer,
        } => {
            if !deps.call_machine.on_call_answer_received(&call_id) {
                tracing::warn!(call_id = %call_id, "Ignoring stale or mismatched CallAnswer");
                return;
            }
            let signal = CallSignalRecord {
                signal_type: "call_answer".to_string(),
                call_id,
                peer_id: responder_id.to_string(),
                peer_name: None,
                peer_avatar: None,
                is_video: false,
                sdp: Some(sdp_answer),
                candidate: None,
                sdp_mid: None,
                sdp_mline_index: None,
                duration_sec: 0,
            };
            deps.event_bus.emit(CoreEvent::CallSignalingReceived {
                signal,
                auto_busy_sent: false,
            });
        }
        WsEvent::CallIceCandidate {
            call_id,
            sender_id,
            candidate,
            sdp_mid,
            sdp_mline_index,
        } => {
            if !deps.call_machine.validate_call_signal(&call_id) {
                tracing::warn!(call_id = %call_id, "Ignoring stale or mismatched CallIceCandidate");
                return;
            }
            let signal = CallSignalRecord {
                signal_type: "call_ice_candidate".to_string(),
                call_id,
                peer_id: sender_id.to_string(),
                peer_name: None,
                peer_avatar: None,
                is_video: false,
                sdp: None,
                candidate: Some(candidate),
                sdp_mid,
                sdp_mline_index: Some(sdp_mline_index),
                duration_sec: 0,
            };
            deps.event_bus.emit(CoreEvent::CallSignalingReceived {
                signal,
                auto_busy_sent: false,
            });
        }
        WsEvent::CallIceRestart {
            call_id,
            sender_id,
            sdp_offer,
        } => {
            if !deps.call_machine.validate_call_signal(&call_id) {
                tracing::warn!(call_id = %call_id, "Ignoring stale or mismatched CallIceRestart");
                return;
            }
            let signal = CallSignalRecord {
                signal_type: "call_ice_restart".to_string(),
                call_id,
                peer_id: sender_id.to_string(),
                peer_name: None,
                peer_avatar: None,
                is_video: false,
                sdp: Some(sdp_offer),
                candidate: None,
                sdp_mid: None,
                sdp_mline_index: None,
                duration_sec: 0,
            };
            deps.event_bus.emit(CoreEvent::CallSignalingReceived {
                signal,
                auto_busy_sent: false,
            });
        }
        WsEvent::CallReject {
            call_id,
            sender_id,
            duration_sec,
        } => {
            deps.call_machine.handle_incoming_terminal(&call_id);
            let signal = CallSignalRecord {
                signal_type: "call_reject".to_string(),
                call_id,
                peer_id: sender_id.to_string(),
                peer_name: None,
                peer_avatar: None,
                is_video: false,
                sdp: None,
                candidate: None,
                sdp_mid: None,
                sdp_mline_index: None,
                duration_sec,
            };
            deps.event_bus.emit(CoreEvent::CallSignalingReceived {
                signal,
                auto_busy_sent: false,
            });
        }
        WsEvent::CallEnd {
            call_id,
            sender_id,
            duration_sec,
        } => {
            deps.call_machine.handle_incoming_terminal(&call_id);
            let signal = CallSignalRecord {
                signal_type: "call_end".to_string(),
                call_id,
                peer_id: sender_id.to_string(),
                peer_name: None,
                peer_avatar: None,
                is_video: false,
                sdp: None,
                candidate: None,
                sdp_mid: None,
                sdp_mline_index: None,
                duration_sec,
            };
            deps.event_bus.emit(CoreEvent::CallSignalingReceived {
                signal,
                auto_busy_sent: false,
            });
        }
        WsEvent::CallBusy {
            call_id,
            sender_id,
            duration_sec,
        } => {
            deps.call_machine.handle_incoming_terminal(&call_id);
            let signal = CallSignalRecord {
                signal_type: "call_busy".to_string(),
                call_id,
                peer_id: sender_id.to_string(),
                peer_name: None,
                peer_avatar: None,
                is_video: false,
                sdp: None,
                candidate: None,
                sdp_mid: None,
                sdp_mline_index: None,
                duration_sec,
            };
            deps.event_bus.emit(CoreEvent::CallSignalingReceived {
                signal,
                auto_busy_sent: false,
            });
        }
        WsEvent::SessionKickedNewDevice {
            new_device_id,
            new_device_model,
            kicked_at,
            reason,
            ..
        } => {
            if new_device_id != deps.http_ctx.effective_device_id() {
                if deps.http_ctx.is_within_login_grace_window() {
                    tracing::warn!("Ignoring WS SessionKickedNewDevice inside 5s post-login grace window");
                } else {
                    deps.ws_client.stop();
                    deps.http_ctx.handle_session_kicked_new_device(
                        &reason,
                        new_device_model,
                        Some(kicked_at.to_rfc3339()),
                    );
                }
            }
        }
        WsEvent::MessageDelivered {
            message_id,
            sender_id,
            receiver_id,
            ..
        } => {
            let my_id = deps.http_ctx.current_user_id();
            if !my_id.is_empty() && sender_id.to_string().eq_ignore_ascii_case(&my_id) {
                deps.chat_service
                    .on_message_delivered(&receiver_id.to_string(), &message_id.to_string());
            }
        }
        WsEvent::MessageRead { reader_id, .. } | WsEvent::MessagesRead { reader_id, .. } => {
            let my_id = deps.http_ctx.current_user_id();
            if !my_id.is_empty() && !reader_id.to_string().eq_ignore_ascii_case(&my_id) {
                deps.chat_service.on_messages_read(&reader_id.to_string());
            }
        }
        WsEvent::PostUpdated {
            post_id, action, ..
        } => {
            let post_id_str = post_id.to_string();
            match action {
                PostUpdateAction::Deleted => {
                    let _ = deps.local_cache.remove_cached_post(&post_id_str);
                    deps.feed_store.remove_post(&post_id_str);
                }
                PostUpdateAction::Created
                | PostUpdateAction::Updated
                | PostUpdateAction::ReactionChanged
                | PostUpdateAction::CommentAdded => {
                    schedule_single_post_refresh(Arc::clone(&deps), post_id_str, action);
                }
            }
        }
        WsEvent::MoodUpdated {
            user_id,
            emoji,
            status_text,
            updated_at,
        } => {
            let my_id = deps.http_ctx.current_user_id();
            let uid = user_id.to_string();
            let mood = MoodRecord {
                user_id: uid.clone(),
                emoji,
                status_text,
                updated_at: updated_at.to_rfc3339(),
            };
            let is_mine = !my_id.is_empty() && uid.eq_ignore_ascii_case(&my_id);
            if is_mine {
                let _ = deps.local_cache.upsert_current_mood(&mood);
                if let Ok(Some(dashboard)) = deps.local_cache.update_cached_couple_mood(&mood) {
                    deps.event_bus.emit(CoreEvent::CoupleDashboardUpdated {
                        dashboard,
                        pending_celebration: None,
                    });
                }
            } else if let Ok(Some(dashboard)) = deps.local_cache.get_cached_couple_dashboard()
                && dashboard
                    .partner_id
                    .as_deref()
                    .is_some_and(|pid| pid.eq_ignore_ascii_case(&uid))
            {
                refresh_couple_dashboard_background(&deps).await;
            }
        }
        WsEvent::FriendRequestReceived {
            request_id,
            requester,
            relation_type,
            created_at,
        } => {
            let is_couple = relation_type.eq_ignore_ascii_case("couple");
            let preview_text = if is_couple {
                format!("{} đã gửi lời mời ghép đôi cho bạn", requester.display_name)
            } else {
                format!("{} đã gửi lời mời kết bạn", requester.display_name)
            };
            let notif = NotificationRecord {
                id: request_id.to_string(),
                notification_type: if is_couple {
                    "COUPLE_REQUEST"
                } else {
                    "FRIEND_REQUEST"
                }
                .to_string(),
                actor_id: requester.id.to_string(),
                actor_username: requester.username,
                actor_display_name: requester.display_name,
                actor_avatar_url: requester.avatar_url,
                actor_is_verified_real_user: requester.is_verified_real_user,
                post_id: None,
                comment_id: None,
                reference_id: Some(request_id.to_string()),
                preview_text,
                is_read: false,
                created_at: created_at.to_rfc3339(),
            };
            let unread_count = deps
                .local_cache
                .upsert_notification_cache(&notif)
                .unwrap_or(1);
            deps.event_bus.emit(CoreEvent::NotificationReceived {
                notification: notif,
                unread_notifications_count: unread_count,
            });
        }
        WsEvent::FriendRequestAccepted {
            friendship_id,
            friend,
            relation_type,
            accepted_at,
        } => {
            let _ = deps.local_cache.upsert_friend_from_contact(
                &friendship_id.to_string(),
                &friend,
                &relation_type,
                accepted_at,
            );
            let friend_id_str = friend.id.to_string();
            deps.event_bus.emit(CoreEvent::PresenceUpdated {
                user_id: friend_id_str.clone(),
                is_online: friend.is_online,
            });
            let is_couple = relation_type.eq_ignore_ascii_case("couple");
            let notif = NotificationRecord {
                id: friendship_id.to_string(),
                notification_type: if is_couple {
                    "COUPLE_PAIRED"
                } else {
                    "FRIEND_ACCEPTED"
                }
                .to_string(),
                actor_id: friend_id_str.clone(),
                actor_username: friend.username,
                actor_display_name: friend.display_name.clone(),
                actor_avatar_url: friend.avatar_url,
                actor_is_verified_real_user: friend.is_verified_real_user,
                post_id: None,
                comment_id: None,
                reference_id: Some(friendship_id.to_string()),
                preview_text: if is_couple {
                    format!("{} đã đồng ý ghép đôi cùng bạn!", friend.display_name)
                } else {
                    format!("{} đã chấp nhận lời mời kết bạn", friend.display_name)
                },
                is_read: false,
                created_at: accepted_at.to_rfc3339(),
            };
            let unread_count = deps
                .local_cache
                .upsert_notification_cache(&notif)
                .unwrap_or(1);
            deps.event_bus.emit(CoreEvent::NotificationReceived {
                notification: notif,
                unread_notifications_count: unread_count,
            });
            if is_couple {
                deps.event_bus.emit(CoreEvent::CoupleLifecycleNotified {
                    actor_id: Some(friend_id_str),
                    message: Some("Hai bạn đã ghép đôi thành công!".to_string()),
                });
                refresh_couple_dashboard_background(&deps).await;
            }
        }
        WsEvent::FriendLocationUpdated {
            user_id,
            latitude,
            longitude,
            city_district,
            is_sharing_enabled,
            updated_at,
        } => {
            let _ = deps.local_cache.update_friend_location_by_user(
                &user_id.to_string(),
                latitude,
                longitude,
                &city_district,
                is_sharing_enabled,
                updated_at,
            );
        }
        WsEvent::MessageReactionUpdated {
            conversation_id,
            message_id,
            reactions,
            ..
        } => {
            deps.chat_service.on_message_reaction_updated(
                &conversation_id,
                &message_id.to_string(),
                !reactions.is_empty(),
            );
        }
    }
}

async fn refresh_couple_dashboard_background(deps: &EventPipelineDeps) {
    let my_name = deps.http_ctx.current_display_name().unwrap_or_default();
    let _ = crate::network::endpoints::fetch_couple_dashboard_state(&deps.http_ctx, &my_name).await;
}

fn schedule_single_post_refresh(
    deps: Arc<EventPipelineDeps>,
    post_id: String,
    action: PostUpdateAction,
) {
    let is_tracked_locally = action == PostUpdateAction::Created
        || deps.feed_store.has_post(&post_id)
        || deps.local_cache.has_cached_post(&post_id);
    if !is_tracked_locally {
        return;
    }

    let should_spawn = {
        let mut guard = deps
            .post_debouncer
            .pending
            .lock()
            .unwrap_or_else(|err| err.into_inner());
        let is_new = !guard.contains_key(&post_id);
        guard.insert(post_id.clone(), action);
        is_new
    };

    if !should_spawn {
        return;
    }

    let jitter_ms = rand::thread_rng().gen_range(250..=450);
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(jitter_ms)).await;
        let latest_action = deps
            .post_debouncer
            .pending
            .lock()
            .unwrap_or_else(|err| err.into_inner())
            .remove(&post_id);
        let Some(latest_action) = latest_action else {
            return;
        };
        refresh_single_post_counters(&deps, &post_id, latest_action).await;
    });
}

async fn refresh_single_post_counters(
    deps: &EventPipelineDeps,
    post_id: &str,
    action: PostUpdateAction,
) {
    let path = format!("{}/{}", obfstr::obfstr!("/api/v1/posts"), post_id.trim());
    let Ok(dto) = deps
        .http_ctx
        .authenticated_request::<(), FeedPostDto>(reqwest::Method::GET, &path, None)
        .await
    else {
        return;
    };
    let record = feed_dto_to_record(dto);
    match action {
        PostUpdateAction::ReactionChanged | PostUpdateAction::CommentAdded => {
            let _ = deps.local_cache.update_cached_post_counters(
                &record.id,
                record.likes_count,
                record.comments_count,
            );
            deps.feed_store.apply_post_counters_update(
                &record.id,
                record.likes_count,
                record.comments_count,
            );
        }
        PostUpdateAction::Updated | PostUpdateAction::Created => {
            let _ = deps.local_cache.update_cached_post_counters(
                &record.id,
                record.likes_count,
                record.comments_count,
            );
            deps.feed_store.upsert_feed_post(record);
        }
        PostUpdateAction::Deleted => {}
    }
}

pub fn serialize_ws_client_message(msg: &WsClientMessage) -> Result<String, crate::error::AppError> {
    serde_json::to_string(msg).map_err(|err| crate::error::AppError::InvalidInput {
        reason: err.to_string(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core_vault::build_vault;
    use crate::domain::crypto::IdentityKeyPair;
    use crate::events::CoreEventListener;
    use crate::PersistedSession;
    use chrono::Utc;
    use shared_types::{EncryptedPacket, EncryptionAlgorithm, MessageType};
    use std::sync::{
        Mutex, RwLock,
        atomic::{AtomicBool, AtomicI64},
    };
    use uuid::Uuid;

    struct RecordingListener {
        events: Arc<Mutex<Vec<CoreEvent>>>,
    }

    impl CoreEventListener for RecordingListener {
        fn on_core_event(&self, event: CoreEvent) {
            if let Ok(mut guard) = self.events.lock() {
                guard.push(event);
            }
        }
    }

    #[tokio::test]
    async fn event_pipeline_handles_call_busy_typing_presence_and_e2ee_message() {
        let dir_me = std::env::temp_dir().join(format!("sl_pipe_me_{}", Uuid::new_v4()));
        let dir_peer = std::env::temp_dir().join(format!("sl_pipe_peer_{}", Uuid::new_v4()));
        let my_id = Uuid::new_v4();
        let peer_id = Uuid::new_v4();

        let my_keys = Arc::new(IdentityKeyPair::load_or_create(&dir_me).expect("my keys"));
        let peer_keys = Arc::new(IdentityKeyPair::load_or_create(&dir_peer).expect("peer keys"));
        let db = LocalCacheDb::open(&dir_me).expect("open db");
        db.upsert_friend_public_key(&peer_id.to_string(), "lan", "Lan", &peer_keys.public_key_b64());

        let bus = Arc::new(CoreEventBus::new());
        let captured = Arc::new(Mutex::new(Vec::new()));
        let lid = bus.register_listener(Box::new(RecordingListener {
            events: Arc::clone(&captured),
        }));

        let http_ctx = Arc::new(CoreHttpContext {
            session_file_path: dir_me.join("session.json"),
            http: reqwest::Client::new(),
            vault: build_vault(),
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            device_id: my_keys.device_id.clone(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new("https://api.soullink.test".to_string())),
            session: Arc::new(RwLock::new(PersistedSession {
                user_id: Some(my_id.to_string()),
                display_name: Some("Minh".to_string()),
                access_token: Some("tok".to_string()),
                ..PersistedSession::default()
            })),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(true)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(std::sync::atomic::AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(std::sync::OnceLock::new()),
            session_generation: Arc::new(std::sync::atomic::AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        });
        let chat_service = Arc::new(ChatDomainService::new(
            Arc::clone(&my_keys),
            Arc::clone(&http_ctx),
            db.clone(),
            Arc::clone(&bus),
        ));
        let feed_store = Arc::new(FeedStateStore::new(&db, Arc::clone(&bus)));
        let call_machine = Arc::new(CallStateMachine::new());
        let ws_client = Arc::new(WsClient::new(Arc::clone(&bus)));
        let deps = Arc::new(EventPipelineDeps {
            chat_service: Arc::clone(&chat_service),
            feed_store,
            call_machine: Arc::clone(&call_machine),
            ws_client,
            http_ctx,
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            post_debouncer: Arc::new(PostUpdateDebouncer::default()),
        });

        // 1. Incoming encrypted E2EE message from peer
        let encrypted = peer_keys
            .encrypt_e2ee_text(&my_keys.public_key_b64(), "Hẹn 7h tối nhé!")
            .expect("peer encrypt");
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::NewMessage {
                id: Uuid::new_v4(),
                sender_id: peer_id,
                receiver_id: my_id,
                msg_type: MessageType::Text,
                packet: EncryptedPacket {
                    ciphertext: encrypted.ciphertext_b64,
                    nonce: encrypted.nonce_b64,
                    sender_public_key: Some(peer_keys.public_key_b64()),
                    algorithm: EncryptionAlgorithm::ChaCha20Poly1305,
                },
                created_at: Utc::now(),
                file_url: None,
                file_name: None,
                file_size: None,
                mime_type: None,
            },
        )
        .await;

        // 2. Typing & Presence events
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::Typing {
                sender_id: peer_id,
                receiver_id: my_id,
                is_typing: true,
            },
        )
        .await;
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::PresenceUpdate {
                user_id: peer_id,
                status: PresenceStatus::Online,
                last_seen_at: Utc::now(),
            },
        )
        .await;

        // 3. CallInvite while busy on another call triggers auto_busy_sent = true
        call_machine.set_active_call_id(Some("existing-call".to_string()));
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::CallInvite {
                call_id: "second-call".to_string(),
                caller_id: peer_id,
                caller_name: "Lan".to_string(),
                caller_avatar: None,
                is_video: true,
                sdp_offer: "v=0".to_string(),
            },
        )
        .await;

        // 4. Outgoing message delivery & read receipt lifecycle (SENT -> DELIVERED -> READ)
        let out_id = Uuid::new_v4();
        let out_enc = my_keys
            .encrypt_e2ee_text(&peer_keys.public_key_b64(), "Nghe rõ nhé!")
            .expect("my encrypt");
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::NewMessage {
                id: out_id,
                sender_id: my_id,
                receiver_id: peer_id,
                msg_type: MessageType::Text,
                packet: EncryptedPacket {
                    ciphertext: out_enc.ciphertext_b64,
                    nonce: out_enc.nonce_b64,
                    sender_public_key: Some(my_keys.public_key_b64()),
                    algorithm: EncryptionAlgorithm::ChaCha20Poly1305,
                },
                created_at: Utc::now(),
                file_url: None,
                file_name: None,
                file_size: None,
                mime_type: None,
            },
        )
        .await;
        assert_eq!(
            chat_service
                .get_thread_state("DIRECT", &peer_id.to_string())
                .expect("thread")
                .messages[0]
                .delivery_status,
            "SENT"
        );

        process_ws_event(
            Arc::clone(&deps),
            WsEvent::MessageDelivered {
                message_id: out_id,
                conversation_id: shared_types::direct_conversation_id(my_id, peer_id),
                sender_id: my_id,
                receiver_id: peer_id,
                delivered_at: Utc::now(),
            },
        )
        .await;
        assert_eq!(
            chat_service
                .get_thread_state("DIRECT", &peer_id.to_string())
                .expect("thread")
                .messages[0]
                .delivery_status,
            "DELIVERED"
        );

        process_ws_event(
            Arc::clone(&deps),
            WsEvent::MessageRead {
                conversation_id: shared_types::direct_conversation_id(my_id, peer_id),
                reader_id: peer_id,
                peer_id: my_id,
                message_id: Some(out_id),
                read_at: Utc::now(),
            },
        )
        .await;
        assert_eq!(
            chat_service
                .get_thread_state("DIRECT", &peer_id.to_string())
                .expect("thread")
                .messages[0]
                .delivery_status,
            "READ"
        );

        bus.flush();
        bus.unregister_listener(lid);

        let events = captured.lock().expect("events lock");
        assert!(events.iter().any(|e| matches!(
            e,
            CoreEvent::DirectMessageReceived { message, unread_messages_count: 1, .. }
                if message.content == "Hẹn 7h tối nhé!"
        )));
        assert!(events.iter().any(|e| matches!(
            e,
            CoreEvent::TypingChanged { is_typing: true, .. }
        )));
        assert!(events.iter().any(|e| matches!(
            e,
            CoreEvent::PresenceUpdated { is_online: true, .. }
        )));
        assert!(events.iter().any(|e| matches!(
            e,
            CoreEvent::CallSignalingReceived { auto_busy_sent: true, signal }
                if signal.call_id == "second-call"
        )));

        let _ = std::fs::remove_dir_all(dir_me);
        let _ = std::fs::remove_dir_all(dir_peer);
    }

    #[tokio::test]
    async fn process_ws_event_uses_valid_sender_public_key_when_peer_rotated_key() {
        let dir_me = std::env::temp_dir().join(format!("sl_rot_me_{}", Uuid::new_v4()));
        let dir_old = std::env::temp_dir().join(format!("sl_rot_old_{}", Uuid::new_v4()));
        let dir_new = std::env::temp_dir().join(format!("sl_rot_new_{}", Uuid::new_v4()));
        let my_id = Uuid::new_v4();
        let peer_id = Uuid::new_v4();

        let my_keys = Arc::new(IdentityKeyPair::load_or_create(&dir_me).expect("my keys"));
        let peer_old_keys = IdentityKeyPair::load_or_create(&dir_old).expect("old keys");
        let peer_new_keys = IdentityKeyPair::load_or_create(&dir_new).expect("new keys");
        let db = LocalCacheDb::open(&dir_me).expect("open db");
        // Cache still holds peer's OLD key
        db.upsert_friend_public_key(&peer_id.to_string(), "lan", "Lan", &peer_old_keys.public_key_b64());

        let bus = Arc::new(CoreEventBus::new());
        let http_ctx = Arc::new(CoreHttpContext {
            session_file_path: dir_me.join("session.json"),
            http: reqwest::Client::new(),
            vault: build_vault(),
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            device_id: my_keys.device_id.clone(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new("https://api.soullink.test".to_string())),
            session: Arc::new(RwLock::new(PersistedSession {
                user_id: Some(my_id.to_string()),
                display_name: Some("Minh".to_string()),
                access_token: Some("tok".to_string()),
                ..PersistedSession::default()
            })),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(true)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(std::sync::atomic::AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(std::sync::OnceLock::new()),
            session_generation: Arc::new(std::sync::atomic::AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        });
        let chat_service = Arc::new(ChatDomainService::new(
            Arc::clone(&my_keys),
            Arc::clone(&http_ctx),
            db.clone(),
            Arc::clone(&bus),
        ));
        let feed_store = Arc::new(FeedStateStore::new(&db, Arc::clone(&bus)));
        let deps = Arc::new(EventPipelineDeps {
            chat_service: Arc::clone(&chat_service),
            feed_store,
            call_machine: Arc::new(CallStateMachine::new()),
            ws_client: Arc::new(WsClient::new(Arc::clone(&bus))),
            http_ctx,
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            post_debouncer: Arc::new(PostUpdateDebouncer::default()),
        });

        let enc = peer_new_keys
            .encrypt_e2ee_text(&my_keys.public_key_b64(), "Tin nhắn sau khi đổi khóa")
            .expect("encrypt with new key");
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::NewMessage {
                id: Uuid::new_v4(),
                sender_id: peer_id,
                receiver_id: my_id,
                msg_type: MessageType::Text,
                packet: EncryptedPacket {
                    ciphertext: enc.ciphertext_b64,
                    nonce: enc.nonce_b64,
                    sender_public_key: Some(peer_new_keys.public_key_b64()),
                    algorithm: EncryptionAlgorithm::ChaCha20Poly1305,
                },
                created_at: Utc::now(),
                file_url: None,
                file_name: None,
                file_size: None,
                mime_type: None,
            },
        )
        .await;

        let thread = chat_service
            .get_thread_state("DIRECT", &peer_id.to_string())
            .expect("thread");
        assert_eq!(thread.messages[0].content, "Tin nhắn sau khi đổi khóa");
        assert!(thread.messages[0].decrypt_error.is_none());
        // WS payload sender_public_key must NOT overwrite the cached peer identity key.
        let (_, cached_pk) = db.get_friend_contact(&peer_id.to_string()).expect("cached");
        assert_eq!(cached_pk, peer_old_keys.public_key_b64());

        let _ = std::fs::remove_dir_all(dir_me);
        let _ = std::fs::remove_dir_all(dir_old);
        let _ = std::fs::remove_dir_all(dir_new);
    }

    #[tokio::test]
    async fn event_pipeline_handles_social_mood_friends_location_and_reactions() {
        let dir_me = std::env::temp_dir().join(format!("sl_pipe_all_{}", Uuid::new_v4()));
        let my_id = Uuid::new_v4();
        let peer_id = Uuid::new_v4();
        let post_id = Uuid::new_v4();
        let msg_id = Uuid::new_v4();

        let my_keys = Arc::new(IdentityKeyPair::load_or_create(&dir_me).expect("my keys"));
        let db = LocalCacheDb::open(&dir_me).expect("open db");
        let bus = Arc::new(CoreEventBus::new());
        let captured = Arc::new(Mutex::new(Vec::new()));
        let lid = bus.register_listener(Box::new(RecordingListener {
            events: Arc::clone(&captured),
        }));

        let http_ctx = Arc::new(CoreHttpContext {
            session_file_path: dir_me.join("session.json"),
            http: reqwest::Client::new(),
            vault: build_vault(),
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            device_id: my_keys.device_id.clone(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new("https://api.soullink.test".to_string())),
            session: Arc::new(RwLock::new(PersistedSession {
                user_id: Some(my_id.to_string()),
                display_name: Some("Minh".to_string()),
                access_token: Some("tok".to_string()),
                ..PersistedSession::default()
            })),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(true)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(std::sync::atomic::AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(std::sync::OnceLock::new()),
            session_generation: Arc::new(std::sync::atomic::AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        });

        let post = crate::FeedPostRecord {
            id: post_id.to_string(),
            author_id: my_id.to_string(),
            author_username: "minh".to_string(),
            author_display_name: "Minh".to_string(),
            author_avatar_url: None,
            author_is_verified_real_user: false,
            content: "Bài viết cần xóa".to_string(),
            image_urls: Vec::new(),
            video_url: None,
            video_thumbnail_url: None,
            thumbnail_url: None,
            video_thumbnail_media_id: None,
            media_type: "text".to_string(),
            post_kind: "post".to_string(),
            visibility: "PUBLIC".to_string(),
            likes_count: 0,
            comments_count: 0,
            is_liked: false,
            is_bookmarked: false,
            allow_download: true,
            music_id: None,
            has_music: false,
            attached_product_id: None,
            attached_product: None,
            created_at: Utc::now().to_rfc3339(),
        };
        db.replace_feed_bucket("FEED", &[post])
            .expect("seed feed cache");

        db.upsert_messages(
            "DIRECT",
            &peer_id.to_string(),
            &[crate::MessageRecord {
                id: msg_id.to_string(),
                message_type: "TEXT".to_string(),
                sender_id: peer_id.to_string(),
                sender_name: "Lan".to_string(),
                content: "Chào cậu".to_string(),
                reply_to_id: None,
                reply_preview: None,
                reply_to_story_json: None,
                image_media_ids: Vec::new(),
                video_url: None,
                video_thumbnail_media_id: None,
                memory_title: None,
                memory_date: None,
                is_mine: false,
                is_liked: false,
                is_recalled: false,
                sent_at: Utc::now().to_rfc3339(),
                is_encrypted: true,
                decrypt_error: None,
                delivery_status: "SENT".to_string(),
            }],
        )
        .expect("seed direct message");

        db.upsert_couple_dashboard_record(&crate::CoupleDashboardRecord {
            is_paired: true,
            couple_status: "ACTIVE".to_string(),
            love_days_count: 10,
            partner_id: Some(peer_id.to_string()),
            partner_name: Some("Lan".to_string()),
            partner_username: Some("lan".to_string()),
            partner_avatar_url: None,
            partner_is_verified: false,
            invite_code: None,
            married_at: None,
            frozen_days: None,
            marriage_confirmed_by: Vec::new(),
            breakup_requested_at: None,
            breakup_requested_by: None,
            scheduled_delete_at: None,
            reunion_confirmed_by: Vec::new(),
            next_milestone_days: None,
            latest_unlocked_milestone_days: None,
            anniversary_years: None,
            milestones: Vec::new(),
            status_message: None,
            current_mood: None,
            anniversaries: Vec::new(),
            memories: Vec::new(),
        })
        .expect("seed couple dashboard");

        let feed_store = Arc::new(FeedStateStore::new(&db, Arc::clone(&bus)));
        let chat_service = Arc::new(ChatDomainService::new(
            Arc::clone(&my_keys),
            Arc::clone(&http_ctx),
            db.clone(),
            Arc::clone(&bus),
        ));
        let deps = Arc::new(EventPipelineDeps {
            chat_service: Arc::clone(&chat_service),
            feed_store: Arc::clone(&feed_store),
            call_machine: Arc::new(CallStateMachine::new()),
            ws_client: Arc::new(WsClient::new(Arc::clone(&bus))),
            http_ctx,
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            post_debouncer: Arc::new(PostUpdateDebouncer::default()),
        });

        // 1. PostUpdated (Deleted)
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::PostUpdated {
                post_id,
                author_id: my_id,
                action: PostUpdateAction::Deleted,
                updated_at: Utc::now(),
            },
        )
        .await;
        assert!(db.get_feed_bucket("FEED").expect("feed bucket").is_empty());
        assert!(feed_store.snapshot().feed_posts.is_empty());

        // 2. MoodUpdated (self)
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::MoodUpdated {
                user_id: my_id,
                emoji: "🥰".to_string(),
                status_text: "Đang vui".to_string(),
                updated_at: Utc::now(),
            },
        )
        .await;
        let saved_mood = db.get_current_mood().expect("mood query").expect("mood some");
        assert_eq!(saved_mood.emoji, "🥰");
        assert_eq!(saved_mood.status_text, "Đang vui");

        // 3. FriendRequestReceived
        let req_id = Uuid::new_v4();
        let req_user = shared_types::UserContactDto {
            id: peer_id,
            username: "lan".to_string(),
            display_name: "Lan".to_string(),
            public_key_x25519: "pk-lan".to_string(),
            avatar_url: None,
            is_online: true,
            is_verified_real_user: true,
            last_seen_at: Utc::now(),
        };
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::FriendRequestReceived {
                request_id: req_id,
                requester: req_user.clone(),
                relation_type: "friend".to_string(),
                created_at: Utc::now(),
            },
        )
        .await;
        let notifs = db.get_cached_notifications().expect("notifs");
        assert!(notifs.iter().any(|n| n.id == req_id.to_string() && n.notification_type == "FRIEND_REQUEST"));

        // 4. FriendRequestAccepted
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::FriendRequestAccepted {
                friendship_id: Uuid::new_v4(),
                friend: req_user,
                relation_type: "friend".to_string(),
                accepted_at: Utc::now(),
            },
        )
        .await;
        assert!(db.get_friend_contact(&peer_id.to_string()).is_some());

        // 5. FriendLocationUpdated
        let now_str = Utc::now().to_rfc3339();
        db.upsert_my_location(10.762622, 106.660172, "Quận 10", true, &now_str)
            .expect("my location");
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::FriendLocationUpdated {
                user_id: peer_id,
                latitude: Some(10.776889),
                longitude: Some(106.700806),
                city_district: "Quận 1, TP.HCM".to_string(),
                is_sharing_enabled: true,
                updated_at: Utc::now(),
            },
        )
        .await;
        let friends = db
            .query_friends_by_area(Some("Quận 1"))
            .expect("friends by area");
        assert_eq!(friends.len(), 1);
        assert_eq!(friends[0].city_district, "Quận 1, TP.HCM");
        assert!(friends[0].distance_km.is_some());

        // 6. MessageReactionUpdated
        let conv_id = shared_types::direct_conversation_id(my_id, peer_id);
        process_ws_event(
            Arc::clone(&deps),
            WsEvent::MessageReactionUpdated {
                conversation_id: conv_id,
                message_id: msg_id,
                reactions: vec![shared_types::MessageReactionDto {
                    user_id: my_id,
                    emoji: "❤️".to_string(),
                    created_at: Some(Utc::now()),
                }],
                actor_id: Some(my_id),
                emoji: Some("❤️".to_string()),
                updated_at: Utc::now(),
            },
        )
        .await;
        let thread = chat_service
            .get_thread_state("DIRECT", &peer_id.to_string())
            .expect("thread");
        assert!(thread.messages[0].is_liked);

        bus.flush();
        let events = captured.lock().expect("lock captured").clone();
        assert!(events.iter().any(|e| matches!(e, CoreEvent::FeedSnapshotUpdated { .. })));
        assert!(events.iter().any(|e| matches!(e, CoreEvent::CoupleDashboardUpdated { .. })));
        assert!(events.iter().any(|e| matches!(e, CoreEvent::NotificationReceived { .. })));
        assert!(events.iter().any(|e| matches!(e, CoreEvent::PresenceUpdated { is_online: true, .. })));
        assert!(events.iter().any(|e| matches!(e, CoreEvent::ChatThreadUpdated { .. })));

        bus.unregister_listener(lid);
        let _ = std::fs::remove_dir_all(dir_me);
    }

    #[tokio::test]
    async fn post_updated_refreshes_single_post_counters_with_debounce_instead_of_full_feed() {
        use std::sync::atomic::{AtomicUsize, Ordering as AtomicOrdering};
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        let dir = std::env::temp_dir().join(format!("sl_post_upd_{}", Uuid::new_v4()));
        let my_id = Uuid::new_v4();
        let post_id = Uuid::new_v4();
        let my_keys = Arc::new(IdentityKeyPair::load_or_create(&dir).expect("keys"));
        let db = LocalCacheDb::open(&dir).expect("open db");
        let bus = Arc::new(CoreEventBus::new());

        let feed_hits = Arc::new(AtomicUsize::new(0));
        let detail_hits = Arc::new(AtomicUsize::new(0));
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("bind");
        let addr = listener.local_addr().expect("addr");
        let feed_hits_srv = Arc::clone(&feed_hits);
        let detail_hits_srv = Arc::clone(&detail_hits);

        let srv = tokio::spawn(async move {
            let post_dto = shared_types::FeedPostDto {
                id: post_id,
                author: shared_types::PostAuthorDto {
                    id: my_id,
                    username: "minh".to_string(),
                    display_name: "Minh".to_string(),
                    avatar_url: None,
                    is_verified_real_user: false,
                    is_live: false,
                    active_live_room_id: None,
                },
                content: "Clip mới".to_string(),
                image_urls: Vec::new(),
                video_url: None,
                video_thumbnail_url: None,
                thumbnail_url: None,
                media_type: "text".to_string(),
                post_kind: "clip".to_string(),
                visibility: shared_types::PostVisibility::Public,
                reactions: shared_types::ReactionCountsDto {
                    like: 42,
                    total: 42,
                    ..Default::default()
                },
                my_reaction: None,
                is_bookmarked: false,
                comments_count: 9,
                likes_count: 42,
                is_liked: false,
                reactions_count: Default::default(),
                user_reaction: None,
                allow_download: true,
                music_id: None,
                has_music: false,
                attached_product_id: None,
                attached_product: None,
                created_at: Utc::now(),
            };
            let body = serde_json::to_string(&shared_types::ApiResponse::ok(post_dto)).expect("json");
            while let Ok((mut sock, _)) = listener.accept().await {
                let mut buf = [0u8; 2048];
                let n = sock.read(&mut buf).await.unwrap_or(0);
                let req = String::from_utf8_lossy(&buf[..n]);
                if req.contains("/api/v1/posts/feed") {
                    feed_hits_srv.fetch_add(1, AtomicOrdering::SeqCst);
                } else if req.contains(&format!("/api/v1/posts/{post_id}")) {
                    detail_hits_srv.fetch_add(1, AtomicOrdering::SeqCst);
                }
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                );
                let _ = sock.write_all(resp.as_bytes()).await;
                let _ = sock.shutdown().await;
            }
        });

        let http_ctx = Arc::new(CoreHttpContext {
            session_file_path: dir.join("session.json"),
            http: reqwest::Client::new(),
            vault: build_vault(),
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            device_id: my_keys.device_id.clone(),
            device_fingerprint: Arc::new(RwLock::new(None)),
            device_model: Arc::new(RwLock::new(String::new())),
            api_base_url: Arc::new(RwLock::new(format!("http://{addr}"))),
            session: Arc::new(RwLock::new(PersistedSession {
                user_id: Some(my_id.to_string()),
                display_name: Some("Minh".to_string()),
                access_token: Some("tok".to_string()),
                ..PersistedSession::default()
            })),
            server_time_offset_secs: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(true)),
            refresh_lock: Arc::new(tokio::sync::Mutex::new(())),
            app_version_code: Arc::new(std::sync::atomic::AtomicI32::new(1)),
            app_version_name: Arc::new(RwLock::new("1.0.0".to_string())),
            last_login_instant: Arc::new(RwLock::new(None)),
            hmac_secret_fp_cache: Arc::new(std::sync::OnceLock::new()),
            session_generation: Arc::new(std::sync::atomic::AtomicU64::new(0)),
            session_cleanup_hook: Arc::new(RwLock::new(None)),
        });

        let initial_post = crate::FeedPostRecord {
            id: post_id.to_string(),
            author_id: my_id.to_string(),
            author_username: "minh".to_string(),
            author_display_name: "Minh".to_string(),
            author_avatar_url: None,
            author_is_verified_real_user: false,
            content: "Clip mới".to_string(),
            image_urls: Vec::new(),
            video_url: None,
            video_thumbnail_url: None,
            thumbnail_url: None,
            video_thumbnail_media_id: None,
            media_type: "text".to_string(),
            post_kind: "clip".to_string(),
            visibility: "PUBLIC".to_string(),
            likes_count: 1,
            comments_count: 0,
            is_liked: false,
            is_bookmarked: false,
            allow_download: true,
            music_id: None,
            has_music: false,
            attached_product_id: None,
            attached_product: None,
            created_at: Utc::now().to_rfc3339(),
        };
        db.replace_feed_bucket("FEED", &[initial_post])
            .expect("seed feed");
        let cached_before = db.get_feed_bucket("FEED").expect("read feed");
        assert_eq!(cached_before[0].post_kind, "clip");

        let feed_store = Arc::new(FeedStateStore::new(&db, Arc::clone(&bus)));
        let chat_service = Arc::new(ChatDomainService::new(
            Arc::clone(&my_keys),
            Arc::clone(&http_ctx),
            db.clone(),
            Arc::clone(&bus),
        ));
        let deps = Arc::new(EventPipelineDeps {
            chat_service,
            feed_store: Arc::clone(&feed_store),
            call_machine: Arc::new(CallStateMachine::new()),
            ws_client: Arc::new(WsClient::new(Arc::clone(&bus))),
            http_ctx,
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
            post_debouncer: Arc::new(PostUpdateDebouncer::default()),
        });

        // Burst of 3 PostUpdated events must coalesce into a single GET /api/v1/posts/{id}
        for action in [
            PostUpdateAction::ReactionChanged,
            PostUpdateAction::CommentAdded,
            PostUpdateAction::ReactionChanged,
        ] {
            process_ws_event(
                Arc::clone(&deps),
                WsEvent::PostUpdated {
                    post_id,
                    author_id: my_id,
                    action,
                    updated_at: Utc::now(),
                },
            )
            .await;
        }

        tokio::time::timeout(Duration::from_secs(3), async {
            loop {
                if detail_hits.load(AtomicOrdering::SeqCst) >= 1
                    && feed_store.snapshot().feed_posts[0].likes_count == 42
                {
                    break;
                }
                tokio::time::sleep(Duration::from_millis(25)).await;
            }
        })
        .await
        .expect("counters updated");

        assert_eq!(feed_hits.load(AtomicOrdering::SeqCst), 0);
        assert_eq!(detail_hits.load(AtomicOrdering::SeqCst), 1);
        let cached_after = db.get_feed_bucket("FEED").expect("read feed after");
        assert_eq!(cached_after[0].likes_count, 42);
        assert_eq!(cached_after[0].comments_count, 9);
        assert_eq!(cached_after[0].post_kind, "clip");

        srv.abort();
        let _ = std::fs::remove_dir_all(dir);
    }
}
