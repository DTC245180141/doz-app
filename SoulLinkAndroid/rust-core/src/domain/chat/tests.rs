use super::*;
use crate::PersistedSession;
use crate::core_vault::build_vault;
use crate::events::CoreEventListener;
use std::sync::{
    Mutex,
    atomic::{AtomicBool, AtomicI64},
};

struct CapturingListener {
    events: Arc<Mutex<Vec<CoreEvent>>>,
}

impl CoreEventListener for CapturingListener {
    fn on_core_event(&self, event: CoreEvent) {
        if let Ok(mut guard) = self.events.lock() {
            guard.push(event);
        }
    }
}

fn make_test_chat_service(
    dir: &std::path::Path,
    my_user_id: Uuid,
) -> (
    Arc<IdentityKeyPair>,
    LocalCacheDb,
    Arc<CoreEventBus>,
    Arc<ChatDomainService>,
) {
    let identity = Arc::new(IdentityKeyPair::load_or_create(dir).expect("identity"));
    let db = LocalCacheDb::open(dir).expect("sqlite wal");
    let bus = Arc::new(CoreEventBus::new());
    let session = Arc::new(RwLock::new(PersistedSession {
        user_id: Some(my_user_id.to_string()),
        display_name: Some("Alice".to_string()),
        access_token: Some("test-jwt".to_string()),
        ..PersistedSession::default()
    }));
    let http_ctx = Arc::new(CoreHttpContext {
        session_file_path: dir.join("session.json"),
        http: reqwest::Client::new(),
        vault: build_vault(),
        local_cache: db.clone(),
        event_bus: Arc::clone(&bus),
        device_id: identity.device_id.clone(),
        device_fingerprint: Arc::new(RwLock::new(None)),
        device_model: Arc::new(RwLock::new(String::new())),
        api_base_url: Arc::new(RwLock::new("https://api.soullink.test".to_string())),
        session,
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
    let svc = Arc::new(ChatDomainService::new(
        Arc::clone(&identity),
        http_ctx,
        db.clone(),
        Arc::clone(&bus),
    ));
    (identity, db, bus, svc)
}

#[tokio::test]
async fn e2ee_decrypt_persists_to_sqlite_wal_reconciles_optimistic_and_recalls() {
    let dir_alice = std::env::temp_dir().join(format!("sl_chat_a_{}", Uuid::new_v4()));
    let dir_bob = std::env::temp_dir().join(format!("sl_chat_b_{}", Uuid::new_v4()));
    let alice_id = Uuid::new_v4();
    let bob_id = Uuid::new_v4();

    let (alice_id_keys, alice_db, alice_bus, alice_chat) =
        make_test_chat_service(&dir_alice, alice_id);
    let bob_keys = IdentityKeyPair::load_or_create(&dir_bob).expect("bob keys");

    alice_db.upsert_friend_public_key(
        &bob_id.to_string(),
        "bob",
        "Bob",
        &bob_keys.public_key_b64(),
    );

    let captured = Arc::new(Mutex::new(Vec::new()));
    let listener_id = alice_bus.register_listener(Box::new(CapturingListener {
        events: Arc::clone(&captured),
    }));

    // 1. Alice sends direct E2EE message -> captures ciphertext sent to WS
    let sent_ws_payload = Arc::new(Mutex::new(None::<WsClientMessage>));
    let sent_ws_clone = Arc::clone(&sent_ws_payload);
    let optimistic = alice_chat
        .send_direct_message(
            &bob_id.to_string(),
            "TEXT",
            "Chào Bob từ Rust E2EE".to_string(),
            Vec::new(),
            None,
            None,
            None,
            None,
            move |ws_msg| {
                let sent = Arc::clone(&sent_ws_clone);
                async move {
                    if let Ok(mut guard) = sent.lock() {
                        *guard = Some(ws_msg);
                    }
                    Ok(())
                }
            },
        )
        .await
        .expect("send direct message");
    assert!(optimistic.id.starts_with("local-"));

    // Verify Bob can decrypt the E2EE payload sent over WS
    let (ciphertext, nonce) = match sent_ws_payload
        .lock()
        .expect("lock ws")
        .clone()
        .expect("ws payload present")
    {
        WsClientMessage::SendMessage {
            ciphertext, nonce, ..
        } => (ciphertext, nonce),
        other => panic!("unexpected ws message: {other:?}"),
    };
    let bob_plain = bob_keys
        .decrypt_e2ee_text(&alice_id_keys.public_key_b64(), &ciphertext, &nonce)
        .expect("bob decrypt");
    assert!(bob_plain.contains("Chào Bob từ Rust E2EE"));

    // 2. Server echoes authoritative NewMessage -> reconciles local-* and writes SQLite WAL
    let server_msg_id = Uuid::new_v4();
    alice_chat
        .on_incoming_direct_message(
            server_msg_id,
            alice_id,
            bob_id,
            MessageType::Text,
            &ciphertext,
            &nonce,
            Some(&alice_id_keys.public_key_b64()),
            Utc::now().to_rfc3339(),
        )
        .await;

    let persisted = alice_db
        .get_cached_messages_for_conversation("DIRECT", &bob_id.to_string())
        .expect("read sqlite messages");
    assert_eq!(persisted.len(), 1);
    assert_eq!(persisted[0].id, server_msg_id.to_string());
    assert_eq!(persisted[0].content, "Chào Bob từ Rust E2EE");

    let thread = alice_chat
        .get_thread_state("DIRECT", &bob_id.to_string())
        .expect("thread state");
    assert_eq!(thread.messages.len(), 1);
    assert_eq!(thread.messages[0].id, server_msg_id.to_string());
    assert!(!thread.messages[0].is_optimistic);

    // 3. Incoming MESSAGE_RECALLED updates SQLite WAL + thread state + emits event
    alice_chat.on_incoming_message_recalled(
        server_msg_id,
        ConversationKind::Direct,
        Some(bob_id),
        None,
        alice_id,
    );
    let thread_after_recall = alice_chat
        .get_thread_state("DIRECT", &bob_id.to_string())
        .expect("thread after recall");
    assert!(thread_after_recall.messages[0].is_recalled);
    assert_eq!(
        thread_after_recall.messages[0].content,
        "Tin nhắn đã bị thu hồi"
    );

    let sqlite_after_recall = alice_db
        .get_cached_messages_for_conversation("DIRECT", &bob_id.to_string())
        .expect("sqlite after recall");
    assert!(sqlite_after_recall[0].is_recalled);

    // 4. Corrupted E2EE ciphertext suppresses diagnostic dialog and renders inline locked bubble
    let bad_id = Uuid::new_v4();
    alice_chat
        .on_incoming_direct_message(
            bad_id,
            bob_id,
            alice_id,
            MessageType::Text,
            "invalid-cipher",
            "invalid-nonce",
            None,
            Utc::now().to_rfc3339(),
        )
        .await;

    alice_bus.flush();
    alice_bus.unregister_listener(listener_id);

    let events = captured.lock().expect("lock events");
    assert!(events.iter().any(|e| matches!(
        e,
        CoreEvent::DirectMessageReceived {
            reconciled_local_id: Some(_),
            ..
        }
    )));
    assert!(events.iter().any(|e| matches!(
        e,
        CoreEvent::MessageRecalled { message_id, .. } if message_id == &server_msg_id.to_string()
    )));
    assert!(!events.iter().any(|e| matches!(
        e,
        CoreEvent::DiagnosticErrorRaised { error }
            if error.scope == DiagnosticScope::ChatDirect && error.error_code == "ERR_E2EE_DECRYPT"
    )));
    assert!(events.iter().any(|e| matches!(
        e,
        CoreEvent::DirectMessageReceived { message, .. }
            if message.id == bad_id.to_string() && message.decrypt_error.is_some()
    )));

    let _ = std::fs::remove_dir_all(dir_alice);
    let _ = std::fs::remove_dir_all(dir_bob);
}

#[tokio::test]
async fn auto_refreshes_peer_public_key_from_server_on_decrypt_failure() {
    use tokio::io::{AsyncReadExt, AsyncWriteExt};

    let dir_alice = std::env::temp_dir().join(format!("sl_chat_ref_a_{}", Uuid::new_v4()));
    let dir_bob_old = std::env::temp_dir().join(format!("sl_chat_ref_bo_{}", Uuid::new_v4()));
    let dir_bob_new = std::env::temp_dir().join(format!("sl_chat_ref_bn_{}", Uuid::new_v4()));
    let alice_id = Uuid::new_v4();
    let bob_id = Uuid::new_v4();

    let alice_keys = Arc::new(IdentityKeyPair::load_or_create(&dir_alice).expect("alice"));
    let bob_old_keys = IdentityKeyPair::load_or_create(&dir_bob_old).expect("bob old");
    let bob_new_keys = IdentityKeyPair::load_or_create(&dir_bob_new).expect("bob new");

    let db = LocalCacheDb::open(&dir_alice).expect("db");
    db.upsert_friend_public_key(
        &bob_id.to_string(),
        "bob",
        "Bob",
        &bob_old_keys.public_key_b64(),
    );

    let enc_old = bob_old_keys
        .encrypt_e2ee_text(&alice_keys.public_key_b64(), "Tin cũ trước khi đổi khóa")
        .expect("enc old");
    let enc_new_ws = bob_new_keys
        .encrypt_e2ee_text(&alice_keys.public_key_b64(), "Tin mới sau khi đổi khóa")
        .expect("enc new ws");
    let enc_new_hist = bob_new_keys
        .encrypt_e2ee_text(&alice_keys.public_key_b64(), "Tin mới trong lịch sử")
        .expect("enc new hist");

    let user_contact_json = serde_json::json!({
        "success": true,
        "data": {
            "id": bob_id,
            "username": "bob",
            "display_name": "Bob New",
            "public_key_x25519": bob_new_keys.public_key_b64(),
            "avatar_url": null,
            "is_online": true,
            "is_verified_real_user": false,
            "last_seen_at": Utc::now()
        },
        "error_code": null,
        "message": null
    })
    .to_string();

    let history_json = serde_json::json!({
        "success": true,
        "data": {
            "messages": [
                {
                    "id": Uuid::new_v4(),
                    "sender_id": bob_id,
                    "receiver_id": alice_id,
                    "msg_type": "TEXT",
                    "ciphertext": enc_new_hist.ciphertext_b64,
                    "nonce": enc_new_hist.nonce_b64,
                    "is_read": false,
                    "is_recalled": false,
                    "reactions": [],
                    "created_at": Utc::now()
                },
                {
                    "id": Uuid::new_v4(),
                    "sender_id": bob_id,
                    "receiver_id": alice_id,
                    "msg_type": "TEXT",
                    "ciphertext": enc_old.ciphertext_b64,
                    "nonce": enc_old.nonce_b64,
                    "is_read": true,
                    "is_recalled": false,
                    "reactions": [],
                    "created_at": Utc::now()
                }
            ],
            "has_more": false
        },
        "error_code": null,
        "message": null
    })
    .to_string();

    let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
        .await
        .expect("bind");
    let addr = listener.local_addr().expect("addr");
    let user_path = format!("/api/v1/users/{bob_id}");
    tokio::spawn(async move {
        for _ in 0..4 {
            let Ok((mut stream, _)) = listener.accept().await else {
                break;
            };
            let mut buf = [0u8; 4096];
            let n = stream.read(&mut buf).await.unwrap_or(0);
            let req = String::from_utf8_lossy(&buf[..n]);
            let body = if req.contains(&user_path) {
                user_contact_json.as_str()
            } else {
                history_json.as_str()
            };
            let resp = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                body.len(),
                body
            );
            let _ = stream.write_all(resp.as_bytes()).await;
        }
    });

    let bus = Arc::new(CoreEventBus::new());
    let http_ctx = Arc::new(CoreHttpContext {
        session_file_path: dir_alice.join("session.json"),
        http: reqwest::Client::new(),
        vault: build_vault(),
        local_cache: db.clone(),
        event_bus: Arc::clone(&bus),
        device_id: alice_keys.device_id.clone(),
        device_fingerprint: Arc::new(RwLock::new(None)),
        device_model: Arc::new(RwLock::new(String::new())),
        api_base_url: Arc::new(RwLock::new(format!("http://{addr}"))),
        session: Arc::new(RwLock::new(PersistedSession {
            user_id: Some(alice_id.to_string()),
            display_name: Some("Alice".to_string()),
            access_token: Some("test-jwt".to_string()),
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
    let chat = ChatDomainService::new(alice_keys, http_ctx, db.clone(), bus);

    // 1. Incoming WS packet without sender_public_key fails on cached old key -> refreshes from server
    chat.on_incoming_direct_message(
        Uuid::new_v4(),
        bob_id,
        alice_id,
        MessageType::Text,
        &enc_new_ws.ciphertext_b64,
        &enc_new_ws.nonce_b64,
        None,
        Utc::now().to_rfc3339(),
    )
    .await;
    let thread = chat
        .get_thread_state("DIRECT", &bob_id.to_string())
        .expect("thread");
    assert_eq!(thread.messages[0].content, "Tin mới sau khi đổi khóa");
    assert!(thread.messages[0].decrypt_error.is_none());

    // 2. Reset cache back to old key and verify fetch_direct_messages refreshes and decodes BOTH old & new
    db.upsert_friend_public_key(
        &bob_id.to_string(),
        "bob",
        "Bob",
        &bob_old_keys.public_key_b64(),
    );
    let fetched = chat
        .fetch_direct_messages(&bob_id.to_string())
        .await
        .expect("fetch direct");
    assert!(
        fetched
            .iter()
            .any(|m| m.content == "Tin mới trong lịch sử" && m.decrypt_error.is_none())
    );
    assert!(
        fetched
            .iter()
            .any(|m| m.content == "Tin cũ trước khi đổi khóa" && m.decrypt_error.is_none())
    );

    let _ = std::fs::remove_dir_all(dir_alice);
    let _ = std::fs::remove_dir_all(dir_bob_old);
    let _ = std::fs::remove_dir_all(dir_bob_new);
}

#[tokio::test]
async fn send_direct_message_rolls_back_optimistic_item_and_reconciles_by_client_msg_id() {
    let dir_alice = std::env::temp_dir().join(format!("sl_cid_a_{}", Uuid::new_v4()));
    let dir_bob = std::env::temp_dir().join(format!("sl_cid_b_{}", Uuid::new_v4()));
    let alice_id = Uuid::new_v4();
    let bob_id = Uuid::new_v4();

    let (alice_keys, alice_db, _alice_bus, alice_chat) =
        make_test_chat_service(&dir_alice, alice_id);
    let bob_keys = IdentityKeyPair::load_or_create(&dir_bob).expect("bob identity");
    alice_db.upsert_friend_public_key(
        &bob_id.to_string(),
        "bob",
        "Bob",
        &bob_keys.public_key_b64(),
    );

    // 1. When WS send fails, optimistic message must be rolled back (not stuck in SENDING)
    let fail_res = alice_chat
        .send_direct_message(
            &bob_id.to_string(),
            "TEXT",
            "Tin nhắn bị rớt mạng".to_string(),
            Vec::new(),
            None,
            None,
            None,
            None,
            |_| async {
                Err(AppError::Network {
                    reason: "WS disconnected".to_string(),
                })
            },
        )
        .await;
    assert!(fail_res.is_err());
    let thread_after_fail = alice_chat
        .get_thread_state("DIRECT", &bob_id.to_string())
        .expect("thread");
    assert!(
        thread_after_fail.messages.is_empty(),
        "failed optimistic message must be rolled back"
    );

    // 2. Sending two identical "ok" messages embeds distinct `cid` and reconciles each exact one
    let mut payloads = Vec::new();
    let mut opt_ids = Vec::new();
    for _ in 0..2 {
        let sent_box = std::sync::Arc::new(std::sync::Mutex::new(None));
        let sent_ref = std::sync::Arc::clone(&sent_box);
        let opt = alice_chat
            .send_direct_message(
                &bob_id.to_string(),
                "TEXT",
                "ok".to_string(),
                Vec::new(),
                None,
                None,
                None,
                None,
                move |msg| {
                    *sent_ref.lock().expect("lock") = Some(msg);
                    async { Ok(()) }
                },
            )
            .await
            .expect("send ok");
        opt_ids.push(opt.id);
        let ws_msg = sent_box.lock().expect("lock").take().expect("ws msg");
        if let WsClientMessage::SendMessage {
            ciphertext, nonce, ..
        } = ws_msg
        {
            payloads.push((ciphertext, nonce));
        }
    }
    assert_ne!(opt_ids[0], opt_ids[1]);

    // Echo the SECOND message first; client_msg_id must remove opt_ids[1] and keep opt_ids[0]
    let srv_2 = Uuid::new_v4();
    alice_chat
        .on_incoming_direct_message(
            srv_2,
            alice_id,
            bob_id,
            MessageType::Text,
            &payloads[1].0,
            &payloads[1].1,
            Some(&alice_keys.public_key_b64()),
            Utc::now().to_rfc3339(),
        )
        .await;
    let mid_thread = alice_chat
        .get_thread_state("DIRECT", &bob_id.to_string())
        .expect("mid thread");
    assert!(mid_thread.messages.iter().any(|m| m.id == opt_ids[0]));
    assert!(!mid_thread.messages.iter().any(|m| m.id == opt_ids[1]));
    assert!(mid_thread.messages.iter().any(|m| m.id == srv_2.to_string()));

    // Echo the FIRST message; now opt_ids[0] is reconciled too
    let srv_1 = Uuid::new_v4();
    alice_chat
        .on_incoming_direct_message(
            srv_1,
            alice_id,
            bob_id,
            MessageType::Text,
            &payloads[0].0,
            &payloads[0].1,
            Some(&alice_keys.public_key_b64()),
            Utc::now().to_rfc3339(),
        )
        .await;
    let final_thread = alice_chat
        .get_thread_state("DIRECT", &bob_id.to_string())
        .expect("final thread");
    assert!(!final_thread.messages.iter().any(|m| m.is_optimistic));
    assert_eq!(final_thread.messages.len(), 2);

    let _ = std::fs::remove_dir_all(dir_alice);
    let _ = std::fs::remove_dir_all(dir_bob);
}

#[tokio::test]
async fn e2ee_image_data_uri_is_written_to_chat_media_file_and_never_stored_as_base64() {
    use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
    use image::{ImageFormat, Rgba, RgbaImage};
    use std::io::Cursor;

    let dir_alice = std::env::temp_dir().join(format!("sl_img_a_{}", Uuid::new_v4()));
    let dir_bob = std::env::temp_dir().join(format!("sl_img_b_{}", Uuid::new_v4()));
    let alice_id = Uuid::new_v4();
    let bob_id = Uuid::new_v4();

    let (alice_keys, alice_db, _bus, alice_chat) = make_test_chat_service(&dir_alice, alice_id);
    let bob_keys = IdentityKeyPair::load_or_create(&dir_bob).expect("bob keys");
    alice_db.upsert_friend_public_key(
        &bob_id.to_string(),
        "bob",
        "Bob",
        &bob_keys.public_key_b64(),
    );

    let img = RgbaImage::from_pixel(4, 4, Rgba([10, 120, 220, 255]));
    let mut webp_buf = Cursor::new(Vec::new());
    image::DynamicImage::ImageRgba8(img)
        .write_to(&mut webp_buf, ImageFormat::WebP)
        .expect("encode webp");
    let webp_bytes = webp_buf.into_inner();
    let data_uri = format!(
        "data:image/webp;base64,{}",
        BASE64_STANDARD.encode(&webp_bytes)
    );

    let enc = bob_keys
        .encrypt_e2ee_text(&alice_keys.public_key_b64(), &data_uri)
        .expect("encrypt data uri");
    let msg_id = Uuid::new_v4();
    alice_chat
        .on_incoming_direct_message(
            msg_id,
            bob_id,
            alice_id,
            MessageType::Image,
            &enc.ciphertext_b64,
            &enc.nonce_b64,
            Some(&bob_keys.public_key_b64()),
            Utc::now().to_rfc3339(),
        )
        .await;

    let cached = alice_db
        .get_cached_messages_for_conversation("DIRECT", &bob_id.to_string())
        .expect("read sqlite");
    assert_eq!(cached.len(), 1);
    assert!(cached[0].content.is_empty());
    assert_eq!(cached[0].image_media_ids.len(), 1);
    let file_uri = &cached[0].image_media_ids[0];
    assert!(file_uri.starts_with("file://"));
    assert!(!file_uri.contains("base64"));

    let expected_stem = crate::storage::media_cache::hashed_chat_media_stem(&msg_id.to_string());
    let expected_path = dir_alice.join("chat_media").join(format!("{expected_stem}.webp"));
    assert!(expected_path.is_file());
    assert_eq!(
        std::fs::read(&expected_path).expect("read cached webp"),
        webp_bytes
    );

    let _ = std::fs::remove_dir_all(dir_alice);
    let _ = std::fs::remove_dir_all(dir_bob);
}
