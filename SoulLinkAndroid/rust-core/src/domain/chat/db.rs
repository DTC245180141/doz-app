use super::*;

impl ChatDomainService {
    pub fn get_thread_state(
        &self,
        conv_type: &str,
        target_id: &str,
    ) -> Result<ChatThreadState, AppError> {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);

        let existing = self.threads.read().ok().and_then(|g| g.get(&key).cloned());

        let messages = match existing {
            Some(list) if !list.is_empty() => list,
            _ => {
                let cached = self
                    .local_cache
                    .get_cached_messages_for_conversation(&norm_type, &norm_target)?;
                let mapped: Vec<ChatMessageItem> = cached
                    .iter()
                    .map(|m| ChatMessageItem::from_record(&norm_type, &norm_target, m))
                    .collect();
                if let Ok(mut guard) = self.threads.write() {
                    guard.insert(key.clone(), mapped.clone());
                    self.touch_thread_lru_and_evict(&mut guard, &key);
                }
                mapped
            }
        };

        Ok(self.compose_thread_state(&norm_type, &norm_target, messages))
    }

    pub(super) fn compose_thread_state(
        &self,
        conv_type: &str,
        target_id: &str,
        messages: Vec<ChatMessageItem>,
    ) -> ChatThreadState {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);
        let is_archived = self
            .local_cache
            .is_conversation_archived(&norm_type, &norm_target)
            .unwrap_or(false);
        let typing_subtitle = self
            .typing
            .read()
            .ok()
            .and_then(|g| g.get(&key).cloned())
            .flatten();
        let (stored_preview, stored_at) = self
            .local_cache
            .get_conversation_preview(&norm_type, &norm_target)
            .unwrap_or((None, None));
        let last_message_preview = stored_preview.or_else(|| {
            messages.first().map(|m| {
                if m.is_recalled {
                    "Tin nhắn đã bị thu hồi".to_string()
                } else {
                    build_message_preview(
                        &m.message_type,
                        &m.content,
                        m.video_url.as_deref(),
                        !m.image_media_ids.is_empty(),
                    )
                }
            })
        });
        let last_message_at = stored_at.or_else(|| messages.first().map(|m| m.sent_at.clone()));

        ChatThreadState {
            conversation_type: norm_type,
            target_id: norm_target,
            messages,
            is_archived,
            typing_subtitle,
            unread_count: self.unread_messages_count(),
            last_message_preview,
            last_message_at,
        }
    }

    pub(super) fn emit_thread_state(&self, conv_type: &str, target_id: &str) {
        if let Ok(thread) = self.get_thread_state(conv_type, target_id) {
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        }
    }

    pub(super) fn replace_thread_items(&self, conv_type: &str, target_id: &str, items: Vec<ChatMessageItem>) {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);
        if let Ok(mut guard) = self.threads.write() {
            guard.insert(key.clone(), items.clone());
            self.touch_thread_lru_and_evict(&mut guard, &key);
        }
        let thread = self.compose_thread_state(&norm_type, &norm_target, items);
        self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
    }

    /// Loads authoritative direct message history, decrypts inside Rust, persists to SQLite WAL,
    /// pushes ChatThreadUpdated + E2EE diagnostic if any message failed decryption.
    pub(super) fn touch_thread_lru_and_evict(&self, guard: &mut HashMap<String, Vec<ChatMessageItem>>, key: &str) {
        if let Ok(mut lru) = self.thread_lru.write() {
            if let Some(pos) = lru.iter().position(|k| k == key) {
                lru.remove(pos);
            }
            lru.push_back(key.to_string());
            while guard.len() > MAX_CACHED_THREADS_IN_RAM {
                if let Some(evict_key) = lru.pop_front() {
                    if evict_key != key {
                        guard.remove(&evict_key);
                    } else {
                        lru.push_back(evict_key);
                        break;
                    }
                } else {
                    break;
                }
            }
        }
    }

    pub(super) fn ensure_thread_hydrated(&self, conv_type: &str, target_id: &str) {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);
        if self
            .threads
            .read()
            .ok()
            .is_some_and(|g| g.contains_key(&key))
        {
            return;
        }
        let mut cached: Vec<ChatMessageItem> = self
            .local_cache
            .get_cached_messages_for_conversation(&norm_type, &norm_target)
            .unwrap_or_default()
            .iter()
            .map(|m| ChatMessageItem::from_record(&norm_type, &norm_target, m))
            .collect();
        if cached.len() > MAX_MESSAGES_PER_THREAD_IN_RAM {
            cached.truncate(MAX_MESSAGES_PER_THREAD_IN_RAM);
        }
        if let Ok(mut guard) = self.threads.write() {
            guard.entry(key.clone()).or_insert(cached);
            self.touch_thread_lru_and_evict(&mut guard, &key);
        }
    }

    /// Removes a failed optimistic `local-*` message from RAM and notifies UI via `ChatThreadUpdated`.
    pub(super) fn rollback_optimistic_message_in_ram(&self, conv_type: &str, target_id: &str, local_id: &str) {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);

        let updated_list = {
            let mut guard = match self.threads.write() {
                Ok(g) => g,
                Err(_) => return,
            };
            let Some(list) = guard.get_mut(&key) else {
                return;
            };
            let before = list.len();
            list.retain(|existing| existing.id != local_id);
            if list.len() == before {
                return;
            }
            list.clone()
        };

        let thread = self.compose_thread_state(&norm_type, &norm_target, updated_list);
        self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
    }

    /// Inserts an item into the in-memory thread list (hydrating from SQLite first if empty),
    /// reconciles matching optimistic `local-*` placeholder when `reconcile_optimistic == true`
    /// (preferring exact `client_msg_id` match when present, falling back to `content + message_type`
    /// only for legacy messages without `cid`), emits `CoreEvent::ChatThreadUpdated`, and returns
    /// `(reconciled_local_id, inserted_new)`.
    pub(super) fn prepend_message_in_ram(
        &self,
        conv_type: &str,
        target_id: &str,
        item: ChatMessageItem,
        reconcile_optimistic: bool,
        client_msg_id: Option<&str>,
    ) -> (Option<String>, bool) {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_string();
        let key = LocalCacheDb::make_conv_id(&norm_type, &norm_target);

        let (updated_list, reconciled_local_id, inserted_new) = {
            let mut guard = match self.threads.write() {
                Ok(g) => g,
                Err(_) => return (None, false),
            };
            let list = guard.entry(key.clone()).or_insert_with(|| {
                self.local_cache
                    .get_cached_messages_for_conversation(&norm_type, &norm_target)
                    .unwrap_or_default()
                    .iter()
                    .map(|m| ChatMessageItem::from_record(&norm_type, &norm_target, m))
                    .collect()
            });

            let mut reconciled: Option<String> = None;
            if reconcile_optimistic {
                let clean_cid = client_msg_id.map(str::trim).filter(|s| !s.is_empty());
                let pos = if let Some(cid) = clean_cid {
                    list.iter().position(|existing| {
                        existing.is_optimistic && existing.is_mine && existing.id == cid
                    })
                } else {
                    list.iter().position(|existing| {
                        existing.is_optimistic
                            && existing.is_mine
                            && existing.content == item.content
                            && existing.message_type == item.message_type
                    })
                };
                if let Some(pos) = pos {
                    reconciled = Some(list[pos].id.clone());
                    list.remove(pos);
                }
            }

            let inserted_new = if list.iter().any(|existing| existing.id == item.id) {
                false
            } else {
                list.insert(0, item);
                if list.len() > MAX_MESSAGES_PER_THREAD_IN_RAM {
                    list.truncate(MAX_MESSAGES_PER_THREAD_IN_RAM);
                }
                true
            };
            let snapshot = list.clone();
            self.touch_thread_lru_and_evict(&mut guard, &key);
            (snapshot, reconciled, inserted_new)
        };

        let thread = self.compose_thread_state(&norm_type, &norm_target, updated_list);
        self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        (reconciled_local_id, inserted_new)
    }

    /// Calls server recall API, updates SQLite WAL, updates in-memory thread, and pushes CoreEvents.
    pub(super) fn apply_recall_in_ram(&self, msg_id: &str, conv_hint: Option<(String, String)>) {
        let mut affected: Option<(String, String, Vec<ChatMessageItem>)> = None;

        if let Ok(mut guard) = self.threads.write() {
            if let Some((ref ctype, ref tid)) = conv_hint {
                let key = LocalCacheDb::make_conv_id(ctype, tid);
                if let Some(list) = guard.get_mut(&key) {
                    let mut changed = false;
                    for m in list.iter_mut() {
                        if m.id == msg_id {
                            mark_item_recalled(m);
                            changed = true;
                        }
                    }
                    if changed {
                        affected = Some((ctype.clone(), tid.clone(), list.clone()));
                    }
                }
            }

            if affected.is_none() {
                for list in guard.values_mut() {
                    let mut matched_meta: Option<(String, String)> = None;
                    for m in list.iter_mut() {
                        if m.id == msg_id {
                            mark_item_recalled(m);
                            matched_meta = Some((m.conversation_type.clone(), m.target_id.clone()));
                        }
                    }
                    if let Some((ctype, tid)) = matched_meta {
                        affected = Some((ctype, tid, list.clone()));
                        break;
                    }
                }
            }
        }

        if let Some((ctype, tid, items)) = affected {
            let thread = self.compose_thread_state(&ctype, &tid, items);
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
            self.event_bus.emit(CoreEvent::MessageRecalled {
                conversation_type: ctype,
                target_id: tid,
                message_id: msg_id.to_string(),
            });
        } else if let Some((ctype, tid)) = conv_hint {
            self.emit_thread_state(&ctype, &tid);
            self.event_bus.emit(CoreEvent::MessageRecalled {
                conversation_type: ctype,
                target_id: tid,
                message_id: msg_id.to_string(),
            });
        }
    }

    pub fn delete_message_locally(&self, message_id: &str) -> Result<(), AppError> {
        let clean_id = message_id.trim();
        if clean_id.is_empty() {
            return Ok(());
        }
        let conv_hint = self
            .local_cache
            .find_message_conversation(clean_id)
            .ok()
            .flatten();
        self.local_cache.delete_message_locally(clean_id)?;

        let mut affected: Option<(String, String, Vec<ChatMessageItem>)> = None;
        if let Ok(mut guard) = self.threads.write() {
            for list in guard.values_mut() {
                if let Some(pos) = list.iter().position(|m| m.id == clean_id) {
                    let removed = list.remove(pos);
                    affected = Some((removed.conversation_type, removed.target_id, list.clone()));
                    break;
                }
            }
        }
        if let Some((ctype, tid, items)) = affected {
            let thread = self.compose_thread_state(&ctype, &tid, items);
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        } else if let Some((ctype, tid)) = conv_hint {
            self.emit_thread_state(&ctype, &tid);
        }
        Ok(())
    }

    pub fn clear_conversation_locally(
        &self,
        conv_type: &str,
        target_id: &str,
    ) -> Result<(), AppError> {
        let norm_type = conv_type.trim().to_uppercase();
        let norm_target = target_id.trim().to_lowercase();
        if norm_type.is_empty() || norm_target.is_empty() {
            return Ok(());
        }
        self.local_cache
            .clear_conversation_messages(&norm_type, &norm_target)?;
        self.replace_thread_items(&norm_type, &norm_target, Vec::new());
        Ok(())
    }

    pub fn on_incoming_conversation_cleared(
        &self,
        conversation_type: ConversationKind,
        peer_id: Option<Uuid>,
        group_id: Option<Uuid>,
        cleared_by: Uuid,
    ) {
        let my_id = self.http_ctx.current_user_id();
        let cleared_by_self =
            !my_id.is_empty() && cleared_by.to_string().eq_ignore_ascii_case(&my_id);
        let target: Option<(String, String)> = match conversation_type {
            ConversationKind::Direct => {
                let tid = if cleared_by_self {
                    peer_id.map(|id| id.to_string())
                } else {
                    Some(cleared_by.to_string())
                };
                tid.map(|id| ("DIRECT".to_string(), id))
            }
            ConversationKind::Group => group_id.map(|id| ("GROUP".to_string(), id.to_string())),
        };
        if let Some((ctype, tid)) = target {
            let _ = self.clear_conversation_locally(&ctype, &tid);
        }
    }

    pub fn toggle_message_like_locally(&self, message_id: &str) -> Result<bool, AppError> {
        let clean_id = message_id.trim();
        if clean_id.is_empty() {
            return Ok(false);
        }
        let db_res = self.local_cache.toggle_message_like(clean_id)?;
        let mut next_liked = db_res.as_ref().map(|(_, _, liked)| *liked).unwrap_or(false);

        let mut affected: Option<(String, String, Vec<ChatMessageItem>)> = None;
        if let Ok(mut guard) = self.threads.write() {
            for list in guard.values_mut() {
                if let Some(item) = list.iter_mut().find(|m| m.id == clean_id) {
                    if let Some((_, _, liked)) = db_res {
                        item.is_liked = liked;
                        next_liked = liked;
                    } else {
                        item.is_liked = !item.is_liked;
                        next_liked = item.is_liked;
                    }
                    affected = Some((
                        item.conversation_type.clone(),
                        item.target_id.clone(),
                        list.clone(),
                    ));
                    break;
                }
            }
        }

        if let Some((ctype, tid, items)) = affected {
            let thread = self.compose_thread_state(&ctype, &tid, items);
            self.event_bus.emit(CoreEvent::ChatThreadUpdated { thread });
        } else if let Some((ctype, tid, _)) = db_res {
            self.emit_thread_state(&ctype, &tid);
        }

        Ok(next_liked)
    }

}
