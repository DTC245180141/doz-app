use super::*;

impl ChatDomainService {
    pub async fn fetch_and_cache_peer_contact(
        &self,
        peer_id: &str,
    ) -> Result<ResolvedPeerContact, AppError> {
        let path = format!("{}/{}", obfstr!("/api/v1/users"), peer_id.trim());
        let contact: UserContactDto = self
            .http_ctx
            .authenticated_request_scoped::<(), UserContactDto>(
                reqwest::Method::GET,
                &path,
                None,
                Some(DiagnosticScope::ChatDirect),
            )
            .await?;
        let clean_pk = contact.public_key_x25519.trim().to_string();
        if is_valid_x25519_public_key_b64(&clean_pk) {
            self.local_cache.upsert_friend_public_key(
                &contact.id.to_string(),
                &contact.username,
                &contact.display_name,
                &clean_pk,
            );
            if let Ok(mut guard) = self.verified_peer_keys.write() {
                guard.insert(contact.id.to_string().to_lowercase());
            }
        }
        Ok(ResolvedPeerContact {
            display_name: contact.display_name,
            public_key_x25519: clean_pk,
        })
    }

    pub(super) async fn resolve_peer_contact_with_source(
        &self,
        peer_id: &str,
    ) -> Result<(ResolvedPeerContact, bool), AppError> {
        if let Some((display_name, pk)) = self.local_cache.get_friend_contact(peer_id)
            && is_valid_x25519_public_key_b64(&pk)
        {
            return Ok((
                ResolvedPeerContact {
                    display_name,
                    public_key_x25519: pk,
                },
                true,
            ));
        }
        let fresh = self.fetch_and_cache_peer_contact(peer_id).await?;
        Ok((fresh, false))
    }

    pub async fn resolve_peer_contact(
        &self,
        peer_id: &str,
    ) -> Result<ResolvedPeerContact, AppError> {
        let (contact, _) = self.resolve_peer_contact_with_source(peer_id).await?;
        Ok(contact)
    }

    /// Resolves the peer's X25519 public key before encrypting a new outgoing message.
    /// Ensures at least one fresh server check per session so key rotations/reinstalls on the
    /// peer's side never keep encrypting with a stale SQLite cached key.
    pub(super) async fn resolve_peer_contact_for_send(
        &self,
        peer_id: &str,
    ) -> Result<ResolvedPeerContact, AppError> {
        let already_verified = self
            .verified_peer_keys
            .read()
            .ok()
            .is_some_and(|g| g.contains(&peer_id.trim().to_lowercase()));
        if !already_verified {
            match self.fetch_and_cache_peer_contact(peer_id).await {
                Ok(fresh) if is_valid_x25519_public_key_b64(&fresh.public_key_x25519) => {
                    return Ok(fresh);
                }
                Ok(fresh) => {
                    tracing::warn!(
                        peer_id = %peer_id,
                        "Fetched peer contact has invalid/empty public_key_x25519; falling back to cache"
                    );
                    if let Some((display_name, pk)) = self.local_cache.get_friend_contact(peer_id)
                        && is_valid_x25519_public_key_b64(&pk)
                    {
                        return Ok(ResolvedPeerContact {
                            display_name,
                            public_key_x25519: pk,
                        });
                    }
                    return Ok(fresh);
                }
                Err(err) => {
                    tracing::warn!(
                        peer_id = %peer_id,
                        error = %err,
                        "Failed to refresh peer public key before send; falling back to local cache"
                    );
                }
            }
        }
        self.resolve_peer_contact(peer_id).await
    }

    #[allow(clippy::too_many_arguments)]

    pub async fn fetch_direct_messages(
        &self,
        peer_id: &str,
    ) -> Result<Vec<MessageRecord>, AppError> {
        let parsed_peer = Uuid::parse_str(peer_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "peer_id phải là UUID hợp lệ".to_string(),
        })?;
        let peer_str = parsed_peer.to_string();
        let my_id = self.http_ctx.current_user_id();
        let (mut peer_contact, from_cache) =
            self.resolve_peer_contact_with_source(&peer_str).await?;
        let _ = self.local_cache.upsert_conversation_meta(
            "DIRECT",
            &peer_str,
            &peer_contact.display_name,
            "",
            None,
            None,
            None,
        );

        let path = format!("{}/{parsed_peer}?limit=60", obfstr!("/api/v1/messages"));
        let resp: MessageHistoryResponse = self
            .http_ctx
            .authenticated_request_scoped::<(), MessageHistoryResponse>(
                reqwest::Method::GET,
                &path,
                None,
                Some(DiagnosticScope::ChatDirect),
            )
            .await?;

        let mut records = Vec::with_capacity(resp.messages.len());
        let mut used_peer_keys = Vec::with_capacity(resp.messages.len());
        for dto in &resp.messages {
            let is_mine = dto.sender_id.to_string().eq_ignore_ascii_case(&my_id);
            let sender_name = if is_mine {
                "Bạn".to_string()
            } else {
                peer_contact.display_name.clone()
            };
            let msg_id_str = dto.id.to_string();
            let mut record = self.decode_direct_message_record(
                msg_id_str,
                dto.sender_id.to_string(),
                sender_name,
                dto.msg_type,
                &dto.ciphertext,
                &dto.nonce,
                &peer_contact.public_key_x25519,
                is_mine,
                dto.is_recalled,
                dto.created_at.to_rfc3339(),
            );
            record.delivery_status = if dto.is_read {
                "READ".to_string()
            } else {
                "SENT".to_string()
            };
            records.push(record);
            used_peer_keys.push(peer_contact.public_key_x25519.clone());
        }

        // If any message failed decryption against a cached public key, the peer may have
        // rotated/restored their E2EE key: fetch the latest key from the server once and
        // re-decode only the failed messages (preserving older messages encrypted under the old key).
        if from_cache
            && records.iter().any(|r| r.decrypt_error.is_some())
            && let Ok(fresh_contact) = self.fetch_and_cache_peer_contact(&peer_str).await
            && is_valid_x25519_public_key_b64(&fresh_contact.public_key_x25519)
            && fresh_contact.public_key_x25519 != peer_contact.public_key_x25519
        {
            for (idx, dto) in resp.messages.iter().enumerate() {
                if records[idx].decrypt_error.is_none() {
                    continue;
                }
                let is_mine = dto.sender_id.to_string().eq_ignore_ascii_case(&my_id);
                let sender_name = if is_mine {
                    "Bạn".to_string()
                } else {
                    fresh_contact.display_name.clone()
                };
                let mut retried = self.decode_direct_message_record(
                    dto.id.to_string(),
                    dto.sender_id.to_string(),
                    sender_name,
                    dto.msg_type,
                    &dto.ciphertext,
                    &dto.nonce,
                    &fresh_contact.public_key_x25519,
                    is_mine,
                    dto.is_recalled,
                    dto.created_at.to_rfc3339(),
                );
                if retried.decrypt_error.is_none() {
                    retried.delivery_status = records[idx].delivery_status.clone();
                    records[idx] = retried;
                    used_peer_keys[idx] = fresh_contact.public_key_x25519.clone();
                }
            }
            peer_contact = fresh_contact;
            let _ = self.local_cache.upsert_conversation_meta(
                "DIRECT",
                &peer_str,
                &peer_contact.display_name,
                "",
                None,
                None,
                None,
            );
        }

        let first_decrypt_err = records.iter().find_map(|r| r.decrypt_error.clone());
        let failed_count = records.iter().filter(|r| r.decrypt_error.is_some()).count();
        let total_count = records.len();

        let upsert_items: Vec<(MessageRecord, Option<RawCiphertextMeta>)> = records
            .iter()
            .zip(resp.messages.iter().zip(used_peer_keys.iter()))
            .map(|(rec, (dto, pk))| {
                let meta = (!dto.is_recalled && !dto.ciphertext.trim().is_empty()).then(|| {
                    RawCiphertextMeta {
                        raw_ciphertext: Some(dto.ciphertext.clone()),
                        raw_nonce: Some(dto.nonce.clone()),
                        raw_sender_pub_key: (!pk.trim().is_empty()).then(|| pk.clone()),
                    }
                });
                (rec.clone(), meta)
            })
            .collect();

        let visible = self
            .local_cache
            .upsert_messages_with_raw("DIRECT", &peer_str, &upsert_items)
            .unwrap_or(records);

        if let Some(latest) = visible.first() {
            let preview = if latest.is_recalled {
                "Tin nhắn đã bị thu hồi".to_string()
            } else {
                build_message_preview(
                    &latest.message_type,
                    &latest.content,
                    latest.video_url.as_deref(),
                    !latest.image_media_ids.is_empty(),
                )
            };
            let _ = self.local_cache.update_conversation_preview(
                "DIRECT",
                &peer_str,
                &preview,
                Some(&latest.sent_at),
            );
        }

        if let Some(derr) = first_decrypt_err {
            let my_pk_prefix: String = self.identity.public_key_b64().chars().take(10).collect();
            let peer_pk_prefix: String = peer_contact.public_key_x25519.chars().take(10).collect();
            tracing::warn!(
                peer_id = %peer_str,
                failed_count,
                total_count,
                from_cache,
                my_pk_prefix = %my_pk_prefix,
                peer_pk_prefix = %peer_pk_prefix,
                error = %derr,
                "E2EE direct message history decryption failed (suppressed diagnostic dialog; rendered inline locked bubble)"
            );
        }
        self.event_bus.clear_diagnostic(DiagnosticScope::ChatDirect);

        let items: Vec<ChatMessageItem> = visible
            .iter()
            .map(|m| ChatMessageItem::from_record("DIRECT", &peer_str, m))
            .collect();
        self.replace_thread_items("DIRECT", &peer_str, items);
        Ok(visible)
    }

    pub async fn fetch_group_feed(
        &self,
        group_id: &str,
    ) -> Result<Vec<GroupFeedEntryRecord>, AppError> {
        let parsed = Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "group_id phải là UUID hợp lệ".to_string(),
        })?;
        let group_str = parsed.to_string();
        let path = format!("{}/{parsed}/feed", obfstr!("/api/v1/groups"));
        let items: Vec<GroupFeedEntryDto> = self
            .http_ctx
            .authenticated_request_scoped::<(), Vec<GroupFeedEntryDto>>(
                reqwest::Method::GET,
                &path,
                None,
                Some(DiagnosticScope::ChatGroup),
            )
            .await?;
        let records: Vec<GroupFeedEntryRecord> =
            items.into_iter().map(group_entry_dto_to_record).collect();
        let my_id = self.http_ctx.current_user_id();
        let cache_msgs: Vec<MessageRecord> = records
            .iter()
            .filter(|e| e.entry_kind.eq_ignore_ascii_case("CHAT"))
            .map(|e| group_record_to_cache_message(e, &my_id))
            .collect();
        let visible_cache = self
            .local_cache
            .upsert_messages("GROUP", &group_str, &cache_msgs)
            .unwrap_or(cache_msgs);
        let visible_ids: HashSet<String> = visible_cache.iter().map(|m| m.id.clone()).collect();

        let thread_items: Vec<ChatMessageItem> = visible_cache
            .iter()
            .map(|m| ChatMessageItem::from_record("GROUP", &group_str, m))
            .collect();
        self.replace_thread_items("GROUP", &group_str, thread_items);

        Ok(records
            .into_iter()
            .filter(|r| !r.entry_kind.eq_ignore_ascii_case("CHAT") || visible_ids.contains(&r.id))
            .collect())
    }

    /// Encrypts a direct message inside Rust, records an optimistic local item in the thread store,
    /// pushes ChatThreadUpdated, and dispatches the encrypted frame over WebSocket.
    #[allow(clippy::too_many_arguments)]
    pub async fn send_direct_message<F, Fut>(
        &self,
        peer_id: &str,
        message_type: &str,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_media_id: Option<String>,
        reply_to_id: Option<String>,
        reply_preview: Option<String>,
        send_ws_frame: F,
    ) -> Result<MessageRecord, AppError>
    where
        F: FnOnce(WsClientMessage) -> Fut,
        Fut: std::future::Future<Output = Result<(), AppError>>,
    {
        self.send_direct_message_with_story(
            peer_id,
            message_type,
            content,
            image_urls,
            video_url,
            video_thumbnail_media_id,
            reply_to_id,
            reply_preview,
            None,
            send_ws_frame,
        )
        .await
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn send_direct_message_with_story<F, Fut>(
        &self,
        peer_id: &str,
        message_type: &str,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_media_id: Option<String>,
        reply_to_id: Option<String>,
        reply_preview: Option<String>,
        story_reply: Option<StoryReplyMetadata>,
        send_ws_frame: F,
    ) -> Result<MessageRecord, AppError>
    where
        F: FnOnce(WsClientMessage) -> Fut,
        Fut: std::future::Future<Output = Result<(), AppError>>,
    {
        let parsed_peer = Uuid::parse_str(peer_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "peer_id phải là UUID hợp lệ".to_string(),
        })?;
        let peer_str = parsed_peer.to_string();
        let my_id = self.http_ctx.current_user_id();
        let my_name = self
            .http_ctx
            .current_display_name()
            .unwrap_or_else(|| "Bạn".to_string());

        if peer_str.eq_ignore_ascii_case(&my_id) {
            return Err(AppError::InvalidInput {
                reason: "Không thể tự nhắn tin cho chính mình".to_string(),
            });
        }

        let peer_contact = self.resolve_peer_contact_for_send(&peer_str).await?;
        let norm_msg_type = message_type.trim().to_uppercase();
        let wire_msg_type = match norm_msg_type.as_str() {
            "IMAGE" | "IMAGE_GROUP" => MessageType::Image,
            "VIDEO" => MessageType::Video,
            _ => MessageType::Text,
        };

        let reply_to_story_json = story_reply
            .as_ref()
            .and_then(|sr| serde_json::to_string(sr).ok());

        let client_msg_id = format!("local-{}", Uuid::new_v4());
        let envelope = DirectE2eeEnvelope {
            v: 1,
            t: norm_msg_type.clone(),
            c: content.clone(),
            imgs: image_urls.clone(),
            vurl: video_url.clone(),
            vthumb: video_thumbnail_media_id.clone(),
            rid: reply_to_id.clone(),
            rp: reply_preview.clone(),
            story_reply,
            cid: Some(client_msg_id.clone()),
        };
        let plaintext_json =
            serde_json::to_string(&envelope).map_err(|err| AppError::InvalidInput {
                reason: err.to_string(),
            })?;
        let encrypted = match self.encrypt_message(&peer_contact.public_key_x25519, &plaintext_json)
        {
            Ok(enc) => enc,
            Err(err) => {
                self.event_bus
                    .raise_diagnostic(CoreDiagnosticError::from_app_error(
                        DiagnosticScope::ChatDirect,
                        "rust-core::domain::chat::encrypt_message",
                        &err,
                    ));
                return Err(err);
            }
        };

        let outbox_id = format!("dm:{peer_str}:{}", encrypted.nonce_b64.trim());
        let ws_msg = WsClientMessage::SendMessage {
            to_user_id: parsed_peer,
            msg_type: wire_msg_type,
            ciphertext: encrypted.ciphertext_b64,
            nonce: encrypted.nonce_b64,
            file_url: None,
            file_name: None,
            file_size: None,
            mime_type: None,
        };

        let optimistic_record = MessageRecord {
            id: client_msg_id.clone(),
            message_type: norm_msg_type,
            sender_id: my_id,
            sender_name: my_name,
            content,
            reply_to_id,
            reply_preview,
            reply_to_story_json,
            image_media_ids: image_urls,
            video_url,
            video_thumbnail_media_id,
            memory_title: None,
            memory_date: None,
            is_mine: true,
            is_liked: false,
            is_recalled: false,
            sent_at: Utc::now().to_rfc3339(),
            is_encrypted: true,
            decrypt_error: None,
            delivery_status: "SENDING".to_string(),
        };

        // Insert optimistic message first so UI updates at 60fps immediately
        let optimistic_item = ChatMessageItem::from_record("DIRECT", &peer_str, &optimistic_record);
        self.prepend_message_in_ram("DIRECT", &peer_str, optimistic_item, false, None);

        if let Err(err) = send_ws_frame(ws_msg).await {
            // Remove from pending_ws_outbox so reconnect does not resend a message rolled back as failed
            let _ = self.local_cache.delete_ws_outbox_item(&outbox_id);
            self.rollback_optimistic_message_in_ram("DIRECT", &peer_str, &client_msg_id);
            let ws_endpoint = crate::realtime::ws_client::format_ws_endpoint(
                &self.http_ctx.full_endpoint_url(""),
            );
            self.event_bus
                .raise_diagnostic(CoreDiagnosticError::from_app_error(
                    DiagnosticScope::ChatDirect,
                    ws_endpoint,
                    &err,
                ));
            return Err(err);
        }

        self.event_bus.clear_diagnostic(DiagnosticScope::ChatDirect);
        Ok(optimistic_record)
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn send_group_chat_message(
        &self,
        group_id: &str,
        content: String,
        image_urls: Vec<String>,
        video_url: Option<String>,
        video_thumbnail_url: Option<String>,
        reply_to_id: Option<String>,
        reply_preview: Option<String>,
    ) -> Result<GroupFeedEntryRecord, AppError> {
        let parsed_group =
            Uuid::parse_str(group_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "group_id phải là UUID hợp lệ".to_string(),
            })?;
        let parsed_reply = reply_to_id
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .and_then(|s| Uuid::parse_str(s).ok());
        let path = format!("{}/{parsed_group}/feed", obfstr!("/api/v1/groups"));
        let payload = CreateGroupFeedEntryRequest {
            entry_kind: GroupEntryKind::Chat,
            content,
            image_urls,
            video_url,
            video_thumbnail_url,
            reply_to_id: parsed_reply,
            reply_preview,
            file_url: None,
            file_name: None,
            file_size: None,
            mime_type: None,
        };
        let dto: GroupFeedEntryDto = self
            .http_ctx
            .authenticated_request_scoped(
                reqwest::Method::POST,
                &path,
                Some(&payload),
                Some(DiagnosticScope::ChatGroup),
            )
            .await?;
        let record = group_entry_dto_to_record(dto);
        self.apply_group_entry_record(&record);
        Ok(record)
    }

    /// Processes an incoming realtime `WsEvent::NewMessage`:
    /// Decrypt E2EE -> persist to SQLite WAL -> reconcile optimistic `local-*` -> emit CoreEvent.
    #[allow(clippy::too_many_arguments)]
    pub async fn on_incoming_direct_message(
        &self,
        id: Uuid,
        sender_id: Uuid,
        receiver_id: Uuid,
        msg_type: MessageType,
        ciphertext: &str,
        nonce: &str,
        sender_public_key: Option<&str>,
        created_at_iso: String,
    ) {
        let my_id = self.http_ctx.current_user_id();
        let is_mine = !my_id.is_empty() && sender_id.to_string().eq_ignore_ascii_case(&my_id);
        let peer_uuid = if is_mine { receiver_id } else { sender_id };
        let peer_str = peer_uuid.to_string();

        // Only incoming messages from the peer carry the peer's own X25519 public key in
        // `sender_public_key`. For self-echoed outgoing messages, `sender_public_key` is ours.
        let valid_packet_pk = if !is_mine {
            sender_public_key
                .map(str::trim)
                .filter(|pk| is_valid_x25519_public_key_b64(pk))
        } else {
            None
        };

        let (peer_contact, from_cache, resolve_err) =
            match self.resolve_peer_contact_with_source(&peer_str).await {
                Ok((c, fc)) => (Some(c), fc, None),
                Err(err) => (None, false, Some(err.to_string())),
            };
        let cached_pk = peer_contact
            .as_ref()
            .map(|c| c.public_key_x25519.as_str())
            .unwrap_or("");
        let sender_name = if is_mine {
            "Bạn".to_string()
        } else {
            peer_contact
                .as_ref()
                .map(|c| c.display_name.clone())
                .unwrap_or_else(|| "Bạn bè".to_string())
        };

        let primary_pk = valid_packet_pk.unwrap_or(cached_pk);
        let (mut msg_record, mut client_msg_id) = self.decode_direct_message_record_with_cid(
            id.to_string(),
            sender_id.to_string(),
            sender_name.clone(),
            msg_type,
            ciphertext,
            nonce,
            primary_pk,
            is_mine,
            false,
            created_at_iso.clone(),
        );

        if let Some(packet_pk) = valid_packet_pk
            && msg_record.decrypt_error.is_some()
            && !cached_pk.is_empty()
            && cached_pk != packet_pk
        {
            // Fall back to cached/server key if the packet key did not match.
            // Do NOT trust `sender_public_key` from unauthenticated WS payloads to overwrite cached peer keys.
            let (fallback, fallback_cid) = self.decode_direct_message_record_with_cid(
                id.to_string(),
                sender_id.to_string(),
                sender_name.clone(),
                msg_type,
                ciphertext,
                nonce,
                cached_pk,
                is_mine,
                false,
                created_at_iso.clone(),
            );
            if fallback.decrypt_error.is_none() {
                msg_record = fallback;
                client_msg_id = fallback_cid;
            }
        }

        // If decryption still failed against a cached key, fetch the peer's latest key from the
        // server (in case they rotated/restored keys without sending `sender_public_key`).
        if msg_record.decrypt_error.is_some()
            && from_cache
            && let Ok(fresh_contact) = self.fetch_and_cache_peer_contact(&peer_str).await
            && is_valid_x25519_public_key_b64(&fresh_contact.public_key_x25519)
            && fresh_contact.public_key_x25519 != cached_pk
            && valid_packet_pk != Some(fresh_contact.public_key_x25519.as_str())
        {
            let fresh_sender_name = if is_mine {
                "Bạn".to_string()
            } else {
                fresh_contact.display_name.clone()
            };
            let (retried, retried_cid) = self.decode_direct_message_record_with_cid(
                id.to_string(),
                sender_id.to_string(),
                fresh_sender_name,
                msg_type,
                ciphertext,
                nonce,
                &fresh_contact.public_key_x25519,
                is_mine,
                false,
                created_at_iso.clone(),
            );
            if retried.decrypt_error.is_none() {
                msg_record = retried;
                client_msg_id = retried_cid;
            }
        }

        if msg_record.decrypt_error.is_some()
            && primary_pk.is_empty()
            && let Some(err_str) = resolve_err
        {
            msg_record.decrypt_error = Some(err_str);
        }

        if let Some(ref derr) = msg_record.decrypt_error {
            let my_pk_prefix: String = self.identity.public_key_b64().chars().take(10).collect();
            let peer_pk_prefix: String = primary_pk.chars().take(10).collect();
            tracing::warn!(
                peer_id = %peer_str,
                msg_id = %id,
                is_mine,
                from_cache,
                my_pk_prefix = %my_pk_prefix,
                peer_pk_prefix = %peer_pk_prefix,
                error = %derr,
                "E2EE incoming direct message decryption failed (suppressed diagnostic dialog; rendered inline locked bubble)"
            );
        }

        // Ensure thread cache is hydrated BEFORE SQLite upsert so deduplication accurately
        // detects genuinely new incoming messages even for unopened conversations.
        self.ensure_thread_hydrated("DIRECT", &peer_str);

        // SQLite-First atomic persistence before emitting to UI
        let effective_pk = if !primary_pk.trim().is_empty() {
            Some(primary_pk.to_string())
        } else {
            None
        };
        let raw_meta = (!ciphertext.trim().is_empty()).then(|| RawCiphertextMeta {
            raw_ciphertext: Some(ciphertext.to_string()),
            raw_nonce: Some(nonce.to_string()),
            raw_sender_pub_key: effective_pk,
        });
        let visible = match self
            .local_cache
            .upsert_messages_with_raw("DIRECT", &peer_str, &[(msg_record.clone(), raw_meta)])
        {
            Ok(rows) => rows,
            Err(err) => {
                tracing::error!(
                    peer_id = %peer_str,
                    message_id = %msg_record.id,
                    error = %err,
                    "Failed to persist incoming direct message to SQLite"
                );
                self.event_bus.raise_diagnostic(CoreDiagnosticError::new(
                    DiagnosticScope::ChatDirect,
                    None,
                    "ERR_SQLITE_WRITE",
                    "local://sqlite/messages",
                    "Không thể lưu tin nhắn vào bộ nhớ cục bộ",
                    err.to_string(),
                ));
                vec![msg_record.clone()]
            }
        };
        if visible.is_empty() {
            // Locally deleted tombstone — ignore silently
            return;
        }
        let msg_record = visible.into_iter().next().unwrap_or(msg_record);

        let preview = build_message_preview(
            &msg_record.message_type,
            &msg_record.content,
            msg_record.video_url.as_deref(),
            !msg_record.image_media_ids.is_empty(),
        );
        let _ = self.local_cache.update_conversation_preview(
            "DIRECT",
            &peer_str,
            &preview,
            Some(&created_at_iso),
        );

        let item = ChatMessageItem::from_record("DIRECT", &peer_str, &msg_record);
        let (reconciled_local_id, inserted_new) = self.prepend_message_in_ram(
            "DIRECT",
            &peer_str,
            item,
            is_mine,
            client_msg_id.as_deref(),
        );

        let unread = if !is_mine && inserted_new {
            self.unread_messages_count.fetch_add(1, Ordering::Relaxed) + 1
        } else {
            self.unread_messages_count()
        };

        if self
            .local_cache
            .is_conversation_archived("DIRECT", &peer_str)
            .unwrap_or(false)
            && let Ok(archived_list) = self.local_cache.list_archived_conversations()
        {
            self.event_bus
                .emit(CoreEvent::ArchivedConversationsUpdated {
                    conversations: archived_list,
                });
        }

        self.event_bus.emit(CoreEvent::DirectMessageReceived {
            peer_id: peer_str,
            message: msg_record,
            reconciled_local_id,
            unread_messages_count: unread,
        });
    }

    pub fn on_incoming_group_message(&self, dto: GroupFeedEntryDto) {
        let record = group_entry_dto_to_record(dto);
        self.apply_group_entry_record(&record);
        self.event_bus.emit(CoreEvent::GroupMessageReceived {
            group_id: record.group_id.clone(),
            entry: record,
            updated_group: None,
        });
    }

    pub(super) fn apply_group_entry_record(&self, record: &GroupFeedEntryRecord) {
        if !record.entry_kind.eq_ignore_ascii_case("CHAT") {
            return;
        }
        self.ensure_thread_hydrated("GROUP", &record.group_id);
        let my_id = self.http_ctx.current_user_id();
        let cache_msg = group_record_to_cache_message(record, &my_id);
        let visible = match self
            .local_cache
            .upsert_messages("GROUP", &record.group_id, std::slice::from_ref(&cache_msg))
        {
            Ok(rows) => rows,
            Err(err) => {
                tracing::error!(
                    group_id = %record.group_id,
                    message_id = %cache_msg.id,
                    error = %err,
                    "Failed to persist incoming group message to SQLite"
                );
                self.event_bus.raise_diagnostic(CoreDiagnosticError::new(
                    DiagnosticScope::ChatGroup,
                    None,
                    "ERR_SQLITE_WRITE",
                    "local://sqlite/messages",
                    "Không thể lưu tin nhắn nhóm vào bộ nhớ cục bộ",
                    err.to_string(),
                ));
                vec![cache_msg.clone()]
            }
        };
        if visible.is_empty() {
            return;
        }

        let preview = build_message_preview(
            &cache_msg.message_type,
            &cache_msg.content,
            cache_msg.video_url.as_deref(),
            !cache_msg.image_media_ids.is_empty(),
        );
        let labeled_preview = format!("{}: {}", cache_msg.sender_name, preview);
        let _ = self.local_cache.update_conversation_preview(
            "GROUP",
            &record.group_id,
            &labeled_preview,
            Some(&record.created_at),
        );

        let item = ChatMessageItem::from_record("GROUP", &record.group_id, &cache_msg);
        let _ = self.prepend_message_in_ram("GROUP", &record.group_id, item, cache_msg.is_mine, None);

        if self
            .local_cache
            .is_conversation_archived("GROUP", &record.group_id)
            .unwrap_or(false)
            && let Ok(archived_list) = self.local_cache.list_archived_conversations()
        {
            self.event_bus
                .emit(CoreEvent::ArchivedConversationsUpdated {
                    conversations: archived_list,
                });
        }
    }


    pub async fn recall_message(&self, message_id: &str) -> Result<(), AppError> {
        let parsed = Uuid::parse_str(message_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "message_id phải là UUID hợp lệ".to_string(),
        })?;
        let msg_id_str = parsed.to_string();
        let path = format!("{}/{parsed}/recall", obfstr!("/api/messages"));
        let resp: RecallMessageResponse = self
            .http_ctx
            .authenticated_request_scoped::<(), RecallMessageResponse>(
                reqwest::Method::POST,
                &path,
                None,
                Some(DiagnosticScope::ChatDirect),
            )
            .await?;

        let (conv_type, target_id) = match resp.conversation_type {
            ConversationKind::Direct => (
                "DIRECT".to_string(),
                resp.peer_id.map(|id| id.to_string()).unwrap_or_default(),
            ),
            ConversationKind::Group => (
                "GROUP".to_string(),
                resp.group_id.map(|id| id.to_string()).unwrap_or_default(),
            ),
        };

        let resolved = if !target_id.is_empty() {
            Some((conv_type, target_id))
        } else {
            self.local_cache
                .find_message_conversation(&msg_id_str)
                .ok()
                .flatten()
        };

        let _ = self.local_cache.mark_message_recalled(&msg_id_str);
        self.apply_recall_in_ram(&msg_id_str, resolved);
        Ok(())
    }

    pub fn on_incoming_message_recalled(
        &self,
        message_id: Uuid,
        conversation_type: ConversationKind,
        peer_id: Option<Uuid>,
        group_id: Option<Uuid>,
        sender_id: Uuid,
    ) {
        let msg_id_str = message_id.to_string();
        let _ = self.local_cache.mark_message_recalled(&msg_id_str);

        let my_id = self.http_ctx.current_user_id();
        let is_mine = !my_id.is_empty() && sender_id.to_string().eq_ignore_ascii_case(&my_id);
        let hint = match conversation_type {
            ConversationKind::Direct => {
                let target = if is_mine {
                    peer_id.map(|id| id.to_string())
                } else {
                    Some(sender_id.to_string())
                };
                target.map(|t| ("DIRECT".to_string(), t))
            }
            ConversationKind::Group => group_id.map(|g| ("GROUP".to_string(), g.to_string())),
        }
        .or_else(|| {
            self.local_cache
                .find_message_conversation(&msg_id_str)
                .ok()
                .flatten()
        });

        self.apply_recall_in_ram(&msg_id_str, hint);
    }


    pub async fn sync_archived_conversations(
        &self,
    ) -> Result<Vec<ArchivedConversationRecord>, AppError> {
        let path = obfstr!("/api/v1/conversations/archives").to_string();
        let archives: Vec<ConversationArchiveDto> = self
            .http_ctx
            .authenticated_request_scoped::<(), Vec<ConversationArchiveDto>>(
                reqwest::Method::GET,
                &path,
                None,
                Some(DiagnosticScope::ChatArchive),
            )
            .await?;
        let synced = self.local_cache.sync_archived_conversations(&archives)?;
        self.event_bus
            .emit(CoreEvent::ArchivedConversationsUpdated {
                conversations: synced.clone(),
            });
        Ok(synced)
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn set_conversation_archived(
        &self,
        conversation_type: &str,
        target_id: &str,
        is_archived: bool,
        title: &str,
        subtitle: &str,
        avatar_url: Option<&str>,
        last_message_preview: Option<&str>,
    ) -> Result<Vec<ArchivedConversationRecord>, AppError> {
        let kind = ConversationKind::from_db_str(conversation_type).ok_or_else(|| {
            AppError::InvalidInput {
                reason: "conversation_type phải là DIRECT hoặc GROUP".to_string(),
            }
        })?;
        let parsed_target =
            Uuid::parse_str(target_id.trim()).map_err(|_| AppError::InvalidInput {
                reason: "target_id phải là UUID hợp lệ".to_string(),
            })?;
        let norm_type = kind.as_db_str();
        let target_str = parsed_target.to_string();

        // Optimistic SQLite WAL update + event push for instant UI response
        let fallback_preview = last_message_preview.map(ToString::to_string).or_else(|| {
            self.local_cache
                .get_conversation_preview(norm_type, &target_str)
                .ok()
                .and_then(|(p, _)| p)
        });
        let _ = self.local_cache.set_conversation_archived(
            norm_type,
            &target_str,
            is_archived,
            None,
            Some(title),
            Some(subtitle),
            avatar_url,
            fallback_preview.as_deref(),
        );
        if let Ok(optimistic_list) = self.local_cache.list_archived_conversations() {
            self.event_bus
                .emit(CoreEvent::ArchivedConversationsUpdated {
                    conversations: optimistic_list,
                });
        }

        let path = obfstr!("/api/v1/conversations/archives").to_string();
        let payload = SetConversationArchiveRequest {
            conversation_type: kind,
            target_id: parsed_target,
            is_archived,
        };
        let dto: ConversationArchiveDto = match self
            .http_ctx
            .authenticated_request_scoped(
                reqwest::Method::PUT,
                &path,
                Some(&payload),
                Some(DiagnosticScope::ChatArchive),
            )
            .await
        {
            Ok(d) => d,
            Err(err) => {
                // Rollback SQLite archive flag on server failure
                let _ = self.local_cache.set_conversation_archived(
                    norm_type,
                    &target_str,
                    !is_archived,
                    None,
                    Some(title),
                    Some(subtitle),
                    avatar_url,
                    fallback_preview.as_deref(),
                );
                if let Ok(rolled_back) = self.local_cache.list_archived_conversations() {
                    self.event_bus
                        .emit(CoreEvent::ArchivedConversationsUpdated {
                            conversations: rolled_back,
                        });
                }
                return Err(err);
            }
        };

        self.local_cache.set_conversation_archived(
            dto.conversation_type.as_db_str(),
            &dto.target_id.to_string(),
            dto.is_archived,
            Some(&dto.archived_at.to_rfc3339()),
            Some(title),
            Some(subtitle),
            avatar_url,
            fallback_preview.as_deref(),
        )?;

        let updated = self.local_cache.list_archived_conversations()?;
        self.event_bus
            .emit(CoreEvent::ArchivedConversationsUpdated {
                conversations: updated.clone(),
            });
        self.emit_thread_state(norm_type, &target_str);
        Ok(updated)
    }

    pub async fn mark_direct_messages_read(&self, peer_id: &str) -> Result<u64, AppError> {
        let parsed_peer = Uuid::parse_str(peer_id.trim()).map_err(|_| AppError::InvalidInput {
            reason: "peer_id phải là UUID hợp lệ".to_string(),
        })?;
        let path = format!("{}/{parsed_peer}/read", obfstr!("/api/v1/messages"));
        let res: MarkMessagesReadResponse = self
            .http_ctx
            .authenticated_request_scoped::<(), MarkMessagesReadResponse>(
                reqwest::Method::POST,
                &path,
                None,
                Some(DiagnosticScope::ChatDirect),
            )
            .await?;
        if res.marked_count > 0 {
            let current = self.unread_messages_count();
            let next = (current - i64::try_from(res.marked_count).unwrap_or(0)).max(0);
            self.set_unread_messages_count(next);
        }
        Ok(res.marked_count)
    }

    pub fn on_message_delivered(&self, peer_id: &str, message_id: &str) {
        let clean_peer = peer_id.trim();
        let clean_msg = message_id.trim();
        if clean_peer.is_empty() || clean_msg.is_empty() {
            return;
        }
        let _ = self
            .local_cache
            .mark_messages_delivered("DIRECT", clean_peer, Some(clean_msg));
        let key = LocalCacheDb::make_conv_id("DIRECT", clean_peer);
        let updated_items = if let Ok(mut guard) = self.threads.write() {
            guard.get_mut(&key).and_then(|list| {
                let mut changed = false;
                for m in list.iter_mut() {
                    if m.id == clean_msg
                        && m.is_mine
                        && matches!(m.delivery_status.as_str(), "SENDING" | "SENT")
                    {
                        m.delivery_status = "DELIVERED".to_string();
                        changed = true;
                    }
                }
                if changed { Some(list.clone()) } else { None }
            })
        } else {
            None
        };
        if let Some(items) = updated_items {
            let thread = self.compose_thread_state("DIRECT", clean_peer, items);
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        }
    }

    pub fn on_messages_read(&self, peer_id: &str) {
        let clean_peer = peer_id.trim();
        if clean_peer.is_empty() {
            return;
        }
        let _ = self
            .local_cache
            .mark_outgoing_messages_read("DIRECT", clean_peer);
        let key = LocalCacheDb::make_conv_id("DIRECT", clean_peer);
        let updated_items = if let Ok(mut guard) = self.threads.write() {
            guard.get_mut(&key).and_then(|list| {
                let mut changed = false;
                for m in list.iter_mut() {
                    if m.is_mine && m.delivery_status != "READ" {
                        m.delivery_status = "READ".to_string();
                        changed = true;
                    }
                }
                if changed { Some(list.clone()) } else { None }
            })
        } else {
            None
        };
        if let Some(items) = updated_items {
            let thread = self.compose_thread_state("DIRECT", clean_peer, items);
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        }
    }

    pub fn on_message_reaction_updated(
        &self,
        conversation_id: &str,
        message_id: &str,
        has_reactions: bool,
    ) {
        let clean_msg = message_id.trim();
        if clean_msg.is_empty() {
            return;
        }
        let sql_target = self
            .local_cache
            .set_message_like_state(clean_msg, has_reactions)
            .ok()
            .flatten();

        let my_id = self.http_ctx.current_user_id();
        let resolved_conv = sql_target.or_else(|| {
            let trimmed = conversation_id.trim();
            if let Some(group_id) = trimmed.strip_prefix("group:") {
                let g = group_id.trim();
                if !g.is_empty() {
                    return Some(("GROUP".to_string(), g.to_string()));
                }
            } else if let Some(rest) = trimmed.strip_prefix("direct:") {
                let mut parts = rest.split('_').filter(|p| !p.trim().is_empty());
                if let (Some(a), Some(b)) = (parts.next(), parts.next()) {
                    let target = if !my_id.is_empty() && a.eq_ignore_ascii_case(&my_id) {
                        b.trim()
                    } else {
                        a.trim()
                    };
                    if !target.is_empty() {
                        return Some(("DIRECT".to_string(), target.to_string()));
                    }
                }
            }
            None
        });

        let mut threads_to_emit: Vec<(String, String, Vec<ChatMessageItem>)> = Vec::new();
        if let Ok(mut guard) = self.threads.write() {
            if let Some((ref conv_type, ref target_id)) = resolved_conv {
                let key = LocalCacheDb::make_conv_id(conv_type, target_id);
                if let Some(list) = guard.get_mut(&key) {
                    for m in list.iter_mut() {
                        if m.id.eq_ignore_ascii_case(clean_msg) {
                            m.is_liked = has_reactions;
                        }
                    }
                    threads_to_emit.push((conv_type.clone(), target_id.clone(), list.clone()));
                }
            } else {
                for (key, list) in guard.iter_mut() {
                    let mut changed = false;
                    for m in list.iter_mut() {
                        if m.id.eq_ignore_ascii_case(clean_msg) {
                            m.is_liked = has_reactions;
                            changed = true;
                        }
                    }
                    if changed && let Some((ct, tid)) = key.split_once(':') {
                        threads_to_emit.push((ct.to_string(), tid.to_string(), list.clone()));
                    }
                }
            }
        }

        if threads_to_emit.is_empty()
            && let Some((conv_type, target_id)) = resolved_conv
        {
            self.emit_thread_state(&conv_type, &target_id);
        } else {
            for (conv_type, target_id, items) in threads_to_emit {
                let thread = self.compose_thread_state(&conv_type, &target_id, items);
                self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
            }
        }
    }

    pub fn on_typing_changed(
        &self,
        conversation_type: &str,
        target_id: &str,
        sender_name: Option<String>,
        is_typing: bool,
    ) {
        let norm_type = conversation_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);
        let subtitle = if is_typing {
            let who = sender_name
                .as_deref()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToString::to_string)
                .or_else(|| {
                    self.local_cache
                        .get_friend_contact(&norm_target)
                        .map(|(name, _)| name)
                })
                .unwrap_or_else(|| "Ai đó".to_string());
            Some(format!("{who} đang nhập..."))
        } else {
            None
        };
        if let Ok(mut guard) = self.typing.write() {
            guard.insert(key, subtitle);
        }
        self.event_bus.emit(CoreEvent::TypingChanged {
            conversation_type: norm_type,
            target_id: norm_target,
            sender_name,
            is_typing,
        });
    }
}
