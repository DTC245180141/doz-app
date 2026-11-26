use std::sync::Arc;

use shared_types::{PresenceStatus, WsClientMessage, WsEvent};

use crate::{
    CallSignalRecord,
    domain::chat::ChatDomainService,
    events::{CoreEvent, CoreEventBus},
    group_summary_dto_to_record,
    network::client::CoreHttpContext,
    notification_dto_to_record,
    realtime::{
        call_machine::{CallStateMachine, IncomingCallDecision},
        ws_client::WsClient,
    },
    storage::LocalCacheDb,
};

/// Dependencies needed by the Rust realtime event pipeline.
pub struct EventPipelineDeps {
    pub chat_service: Arc<ChatDomainService>,
    pub call_machine: Arc<CallStateMachine>,
    pub ws_client: Arc<WsClient>,
    pub http_ctx: Arc<CoreHttpContext>,
    pub local_cache: LocalCacheDb,
    pub event_bus: Arc<CoreEventBus>,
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
                    if let Ok(encoded) = serde_json::to_string(&busy_message) {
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
        WsEvent::PostUpdated { .. }
        | WsEvent::MoodUpdated { .. }
        | WsEvent::FriendRequestReceived { .. }
        | WsEvent::FriendRequestAccepted { .. }
        | WsEvent::FriendLocationUpdated { .. }
        | WsEvent::MessageReactionUpdated { .. } => {}
    }
}

async fn refresh_couple_dashboard_background(deps: &EventPipelineDeps) {
    let my_name = deps.http_ctx.current_display_name().unwrap_or_default();
    let _ = crate::network::endpoints::fetch_couple_dashboard_state(&deps.http_ctx, &my_name).await;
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
        let peer_keys = IdentityKeyPair::load_or_create(&dir_peer).expect("peer keys");
        let db = LocalCacheDb::open(&dir_me).expect("open db");
        db.upsert_friend_public_key(&peer_id.to_string(), "lan", "Lan", &peer_keys.public_key_b64);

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
            last_login_epoch_ms: Arc::new(AtomicI64::new(0)),
        });
        let chat_service = Arc::new(ChatDomainService::new(
            Arc::clone(&my_keys),
            Arc::clone(&http_ctx),
            db.clone(),
            Arc::clone(&bus),
        ));
        let call_machine = Arc::new(CallStateMachine::new());
        let ws_client = Arc::new(WsClient::new(Arc::clone(&bus)));
        let deps = Arc::new(EventPipelineDeps {
            chat_service: Arc::clone(&chat_service),
            call_machine: Arc::clone(&call_machine),
            ws_client,
            http_ctx,
            local_cache: db.clone(),
            event_bus: Arc::clone(&bus),
        });

        // 1. Incoming encrypted E2EE message from peer
        let encrypted = peer_keys
            .encrypt_e2ee_text(&my_keys.public_key_b64, "Hẹn 7h tối nhé!")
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
                    sender_public_key: Some(peer_keys.public_key_b64.clone()),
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
            .encrypt_e2ee_text(&peer_keys.public_key_b64, "Nghe rõ nhé!")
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
                    sender_public_key: Some(my_keys.public_key_b64.clone()),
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
}
