use super::*;

impl ChatDomainService {
    pub fn redecrypt_undecryptable_messages(&self) -> usize {
        let rows = match self.local_cache.list_undecryptable_messages() {
            Ok(list) => list,
            Err(err) => {
                tracing::warn!(error = %err, "Failed to list undecryptable messages for re-decryption");
                return 0;
            }
        };

        let mut recovered = 0usize;
        let mut affected_threads: HashSet<(String, String)> = HashSet::new();

        for row in rows {
            let msg_type = match row.message_type.trim().to_ascii_uppercase().as_str() {
                "IMAGE" | "IMAGE_GROUP" => MessageType::Image,
                "VIDEO" => MessageType::Video,
                "SYSTEM_NOTICE" | "SYSTEM" => MessageType::System,
                "CALL_LOG" => MessageType::CallLog,
                "FILE" => MessageType::File,
                _ => MessageType::Text,
            };

            let mut candidate_keys: Vec<String> = Vec::new();
            if let Some(ref raw_pk) = row.raw_sender_pub_key {
                let clean = raw_pk.trim();
                if is_valid_x25519_public_key_b64(clean) {
                    candidate_keys.push(clean.to_string());
                }
            }
            if let Some((_, cached_pk)) = self.local_cache.get_friend_contact(&row.target_id) {
                let clean = cached_pk.trim();
                if is_valid_x25519_public_key_b64(clean) && !candidate_keys.iter().any(|k| k == clean)
                {
                    candidate_keys.push(clean.to_string());
                }
            }
            if !row.sender_id.trim().is_empty()
                && !row.sender_id.eq_ignore_ascii_case(&row.target_id)
                && let Some((_, sender_pk)) = self.local_cache.get_friend_contact(&row.sender_id)
            {
                let clean = sender_pk.trim();
                if is_valid_x25519_public_key_b64(clean) && !candidate_keys.iter().any(|k| k == clean)
                {
                    candidate_keys.push(clean.to_string());
                }
            }
            let self_pk = self.identity.public_key_b64();
            if is_valid_x25519_public_key_b64(&self_pk)
                && !candidate_keys.iter().any(|k| k == &self_pk)
            {
                candidate_keys.push(self_pk);
            }

            for peer_pk in candidate_keys {
                let mut decoded = self.decode_direct_message_record(
                    row.id.clone(),
                    row.sender_id.clone(),
                    row.sender_name.clone(),
                    msg_type,
                    &row.raw_ciphertext,
                    &row.raw_nonce,
                    &peer_pk,
                    row.is_mine,
                    false,
                    row.sent_at.clone(),
                );
                if decoded.decrypt_error.is_none() {
                    decoded.delivery_status = row.delivery_status.clone();
                    if self.local_cache.mark_message_redecrypted(&decoded).is_ok() {
                        recovered += 1;
                        affected_threads.insert((row.conv_type.clone(), row.target_id.clone()));
                    }
                    break;
                }
            }
        }

        self.clear_threads_cache();
        for (conv_type, target_id) in affected_threads {
            self.emit_thread_state(&conv_type, &target_id);
        }
        recovered
    }

    pub fn encrypt_message(
        &self,
        peer_public_key_b64: &str,
        plaintext: &str,
    ) -> Result<crate::EncryptedPayloadDto, AppError> {
        self.identity
            .encrypt_e2ee_text(peer_public_key_b64, plaintext)
    }

    pub fn decrypt_message(
        &self,
        peer_public_key_b64: &str,
        ciphertext_b64: &str,
        nonce_b64: &str,
    ) -> Result<String, AppError> {
        self.identity
            .decrypt_e2ee_text(peer_public_key_b64, ciphertext_b64, nonce_b64)
    }

    /// Fetches the peer's latest profile & X25519 public key directly from the server
    /// and updates the local SQLite `cached_friends` table when valid.
    #[allow(clippy::too_many_arguments)]
    pub fn decode_direct_message_record(
        &self,
        id: String,
        sender_id: String,
        sender_name: String,
        msg_type: MessageType,
        ciphertext: &str,
        nonce: &str,
        peer_public_key_b64: &str,
        is_mine: bool,
        is_recalled: bool,
        sent_at: String,
    ) -> MessageRecord {
        self.decode_direct_message_record_with_cid(
            id,
            sender_id,
            sender_name,
            msg_type,
            ciphertext,
            nonce,
            peer_public_key_b64,
            is_mine,
            is_recalled,
            sent_at,
        )
        .0
    }

    #[allow(clippy::too_many_arguments)]
    pub(super) fn decode_direct_message_record_with_cid(
        &self,
        id: String,
        sender_id: String,
        sender_name: String,
        msg_type: MessageType,
        ciphertext: &str,
        nonce: &str,
        peer_public_key_b64: &str,
        is_mine: bool,
        is_recalled: bool,
        sent_at: String,
    ) -> (MessageRecord, Option<String>) {
        if is_recalled {
            return (
                MessageRecord {
                    id,
                    message_type: "TEXT".to_string(),
                    sender_id,
                    sender_name,
                    content: "Tin nhắn đã bị thu hồi".to_string(),
                    reply_to_id: None,
                    reply_preview: None,
                    reply_to_story_json: None,
                    image_media_ids: Vec::new(),
                    video_url: None,
                    video_thumbnail_media_id: None,
                    memory_title: None,
                    memory_date: None,
                    is_mine,
                    is_liked: false,
                    is_recalled: true,
                    sent_at,
                    is_encrypted: true,
                    decrypt_error: None,
                    delivery_status: "SENT".to_string(),
                },
                None,
            );
        }

        if matches!(msg_type, MessageType::CallLog)
            || (matches!(msg_type, MessageType::System) && nonce == "CALL_LOG")
        {
            return (
                MessageRecord {
                    id,
                    message_type: "CALL_LOG".to_string(),
                    sender_id,
                    sender_name,
                    content: ciphertext.to_string(),
                    reply_to_id: None,
                    reply_preview: None,
                    reply_to_story_json: None,
                    image_media_ids: Vec::new(),
                    video_url: None,
                    video_thumbnail_media_id: None,
                    memory_title: None,
                    memory_date: None,
                    is_mine,
                    is_liked: false,
                    is_recalled: false,
                    sent_at,
                    is_encrypted: false,
                    decrypt_error: None,
                    delivery_status: "SENT".to_string(),
                },
                None,
            );
        }

        let (decrypted, decrypt_err_msg) = if !peer_public_key_b64.trim().is_empty() {
            match self.decrypt_message(peer_public_key_b64, ciphertext, nonce) {
                Ok(plain) => (Some(plain), None),
                Err(err) => (
                    None,
                    Some(format!(
                        "{err} tại rust-core::domain::chat::decrypt_message"
                    )),
                ),
            }
        } else {
            (
                None,
                Some(
                    "Thiếu public_key_x25519 của đối phương tại rust-core::domain::chat::decode_direct_message_record"
                        .to_string(),
                ),
            )
        };

        let fallback_type = match msg_type {
            MessageType::Image => "IMAGE_GROUP",
            MessageType::Video => "VIDEO",
            MessageType::System => "SYSTEM_NOTICE",
            MessageType::CallLog => "CALL_LOG",
            MessageType::Text => "TEXT",
            MessageType::File => "FILE",
        };

        if let Some(plain) = decrypted {
            let chat_media_dir = self.current_chat_media_dir();
            if let Ok(env) = serde_json::from_str::<DirectE2eeEnvelope>(&plain) {
                let mut resolved_type = if env.t.trim().is_empty() {
                    fallback_type.to_string()
                } else {
                    env.t
                };
                let thumb_id = env.vthumb.or_else(|| {
                    env.vurl.as_deref().and_then(|url| {
                        url.rsplit('/')
                            .next()
                            .and_then(|fname| fname.strip_suffix(".mp4"))
                            .map(|vid| format!("vthumb-{vid}"))
                    })
                });
                let reply_to_story_json = env
                    .story_reply
                    .as_ref()
                    .and_then(|sr| serde_json::to_string(sr).ok());
                let client_msg_id = env
                    .cid
                    .map(|s| s.trim().to_string())
                    .filter(|s| !s.is_empty());

                let img_count = env.imgs.len();
                let mut image_media_ids: Vec<String> = Vec::with_capacity(img_count);
                for (idx, raw_img) in env.imgs.into_iter().enumerate() {
                    let suffix = if img_count > 1 { Some(idx) } else { None };
                    match crate::storage::media_cache::save_data_uri_image_to_chat_cache(
                        &chat_media_dir,
                        &id,
                        suffix,
                        &raw_img,
                    ) {
                        Ok(Some(file_uri)) => image_media_ids.push(file_uri),
                        Ok(None) => image_media_ids.push(raw_img),
                        Err(err) => {
                            tracing::warn!(msg_id = %id, error = %err, "Failed to materialize inline chat image data URI");
                        }
                    }
                }

                let content = match crate::storage::media_cache::save_data_uri_image_to_chat_cache(
                    &chat_media_dir,
                    &id,
                    if image_media_ids.is_empty() {
                        None
                    } else {
                        Some(image_media_ids.len())
                    },
                    &env.c,
                ) {
                    Ok(Some(file_uri)) => {
                        image_media_ids.push(file_uri);
                        if resolved_type == "TEXT" {
                            resolved_type = "IMAGE_GROUP".to_string();
                        }
                        String::new()
                    }
                    Ok(None) => env.c,
                    Err(err) => {
                        tracing::warn!(msg_id = %id, error = %err, "Failed to materialize inline envelope content image data URI");
                        String::new()
                    }
                };

                return (
                    MessageRecord {
                        id,
                        message_type: resolved_type,
                        sender_id,
                        sender_name,
                        content,
                        reply_to_id: env.rid,
                        reply_preview: env.rp,
                        reply_to_story_json,
                        image_media_ids,
                        video_url: env.vurl,
                        video_thumbnail_media_id: thumb_id,
                        memory_title: None,
                        memory_date: None,
                        is_mine,
                        is_liked: false,
                        is_recalled: false,
                        sent_at,
                        is_encrypted: true,
                        decrypt_error: None,
                        delivery_status: "SENT".to_string(),
                    },
                    client_msg_id,
                );
            }

            let mut resolved_type = fallback_type.to_string();
            let mut image_media_ids = Vec::new();
            let content = match crate::storage::media_cache::save_data_uri_image_to_chat_cache(
                &chat_media_dir,
                &id,
                None,
                &plain,
            ) {
                Ok(Some(file_uri)) => {
                    resolved_type = "IMAGE_GROUP".to_string();
                    image_media_ids.push(file_uri);
                    String::new()
                }
                Ok(None) => plain,
                Err(err) => {
                    tracing::warn!(msg_id = %id, error = %err, "Failed to decode legacy MessageType::Image data URI");
                    String::new()
                }
            };

            return (
                MessageRecord {
                    id,
                    message_type: resolved_type,
                    sender_id,
                    sender_name,
                    content,
                    reply_to_id: None,
                    reply_preview: None,
                    reply_to_story_json: None,
                    image_media_ids,
                    video_url: None,
                    video_thumbnail_media_id: None,
                    memory_title: None,
                    memory_date: None,
                    is_mine,
                    is_liked: false,
                    is_recalled: false,
                    sent_at,
                    is_encrypted: true,
                    decrypt_error: None,
                    delivery_status: "SENT".to_string(),
                },
                None,
            );
        }

        (
            MessageRecord {
                id,
                message_type: fallback_type.to_string(),
                sender_id,
                sender_name,
                content: LEGACY_E2EE_UNDECRYPTABLE_TEXT.to_string(),
                reply_to_id: None,
                reply_preview: None,
                reply_to_story_json: None,
                image_media_ids: Vec::new(),
                video_url: None,
                video_thumbnail_media_id: None,
                memory_title: None,
                memory_date: None,
                is_mine,
                is_liked: false,
                is_recalled: false,
                sent_at,
                is_encrypted: true,
                decrypt_error: decrypt_err_msg,
                delivery_status: "SENT".to_string(),
            },
            None,
        )
    }

}
