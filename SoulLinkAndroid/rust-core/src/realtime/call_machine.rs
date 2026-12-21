use std::sync::Mutex;
use std::time::{Duration, Instant};

use shared_types::WsClientMessage;
use uuid::Uuid;

use crate::CallSignalRecord;

const CALL_RINGING_TIMEOUT: Duration = Duration::from_secs(60);

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CallPhase {
    Idle,
    OutgoingRinging,
    IncomingRinging,
    Active,
}

#[derive(Debug)]
struct CallState {
    phase: CallPhase,
    active_call_id: Option<String>,
    pending_offer: Option<(String, String)>,
    updated_at: Option<Instant>,
}

impl Default for CallState {
    fn default() -> Self {
        Self {
            phase: CallPhase::Idle,
            active_call_id: None,
            pending_offer: None,
            updated_at: None,
        }
    }
}

impl CallState {
    fn expire_if_stale(&mut self) {
        let should_expire = matches!(
            self.phase,
            CallPhase::OutgoingRinging | CallPhase::IncomingRinging
        ) && self
            .updated_at
            .is_some_and(|ts| ts.elapsed() >= CALL_RINGING_TIMEOUT);
        if should_expire {
            *self = Self::default();
        }
    }
}

#[derive(Debug, Clone)]
pub enum IncomingCallDecision {
    /// Device is already in another active call; Rust automatically sends CALL_BUSY.
    AutoBusy {
        signal: CallSignalRecord,
        busy_message: Box<WsClientMessage>,
    },
    /// Ready to present incoming call UI / ringtone on platform.
    Incoming { signal: CallSignalRecord },
}

/// Authoritative WebRTC Call Signaling State Machine inside Rust Core.
/// Owns `active_call_id`, phase, 60s ringing timeout, automatic busy rejection,
/// and buffered incoming SDP offers under a single lock.
#[derive(Default)]
pub struct CallStateMachine {
    state: Mutex<CallState>,
}

impl CallStateMachine {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn set_active_call_id(&self, call_id: Option<String>) {
        let normalized = call_id
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());
        let mut guard = self
            .state
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        match normalized {
            Some(id) => {
                if guard
                    .pending_offer
                    .as_ref()
                    .is_some_and(|(stored_id, _)| stored_id != &id)
                {
                    guard.pending_offer = None;
                }
                guard.active_call_id = Some(id);
                guard.phase = CallPhase::Active;
                guard.updated_at = Some(Instant::now());
            }
            None => {
                *guard = CallState::default();
            }
        }
    }

    pub fn get_active_call_id(&self) -> Option<String> {
        let mut guard = self
            .state
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        guard.expire_if_stale();
        guard.active_call_id.clone()
    }

    pub fn consume_incoming_offer(&self, call_id: &str) -> Option<String> {
        let clean = call_id.trim();
        if clean.is_empty() {
            return None;
        }
        let mut guard = self
            .state
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        guard.expire_if_stale();
        match guard.pending_offer.as_ref() {
            Some((stored_id, _)) if stored_id == clean => {
                guard.pending_offer.take().map(|(_, sdp)| sdp)
            }
            _ => None,
        }
    }

    pub fn validate_call_signal(&self, call_id: &str) -> bool {
        let clean = call_id.trim();
        if clean.is_empty() {
            return false;
        }
        let mut guard = self
            .state
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        guard.expire_if_stale();
        guard.active_call_id.as_deref() == Some(clean)
    }

    pub fn on_call_answer_received(&self, call_id: &str) -> bool {
        let clean = call_id.trim();
        if clean.is_empty() {
            return false;
        }
        let mut guard = self
            .state
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        guard.expire_if_stale();
        if guard.active_call_id.as_deref() == Some(clean) {
            guard.phase = CallPhase::Active;
            guard.updated_at = Some(Instant::now());
            true
        } else {
            false
        }
    }

    pub fn on_outgoing_invite(&self, call_id: &str) {
        let clean = call_id.trim();
        let mut guard = self
            .state
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        if clean.is_empty() {
            *guard = CallState::default();
            return;
        }
        guard.phase = CallPhase::OutgoingRinging;
        guard.active_call_id = Some(clean.to_string());
        guard.pending_offer = None;
        guard.updated_at = Some(Instant::now());
    }

    pub fn on_outgoing_terminal(&self, call_id: &str) {
        self.clear_if_matching(call_id);
    }

    pub fn handle_incoming_invite(
        &self,
        call_id: String,
        caller_id: Uuid,
        caller_name: String,
        caller_avatar: Option<String>,
        is_video: bool,
        sdp_offer: String,
    ) -> IncomingCallDecision {
        let signal = CallSignalRecord {
            signal_type: "call_invite".to_string(),
            call_id: call_id.clone(),
            peer_id: caller_id.to_string(),
            peer_name: Some(caller_name),
            peer_avatar: caller_avatar,
            is_video,
            sdp: Some(sdp_offer.clone()),
            candidate: None,
            sdp_mid: None,
            sdp_mline_index: None,
            duration_sec: 0,
        };

        let mut guard = self
            .state
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        guard.expire_if_stale();
        if let Some(active) = guard.active_call_id.as_deref()
            && active != call_id
        {
            return IncomingCallDecision::AutoBusy {
                signal,
                busy_message: Box::new(WsClientMessage::CallBusy {
                    target_user_id: caller_id,
                    call_id,
                    duration_sec: 0,
                }),
            };
        }

        guard.phase = CallPhase::IncomingRinging;
        guard.active_call_id = Some(call_id.clone());
        guard.pending_offer = Some((call_id, sdp_offer));
        guard.updated_at = Some(Instant::now());

        IncomingCallDecision::Incoming { signal }
    }

    pub fn handle_incoming_terminal(&self, call_id: &str) {
        self.clear_if_matching(call_id);
    }

    pub fn reset(&self) {
        let mut guard = self
            .state
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        *guard = CallState::default();
    }

    fn clear_if_matching(&self, call_id: &str) {
        let clean = call_id.trim();
        let mut guard = self
            .state
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        guard.expire_if_stale();
        let matches_active = guard.active_call_id.as_deref() == Some(clean);
        let matches_offer = guard
            .pending_offer
            .as_ref()
            .is_some_and(|(stored_id, _)| stored_id == clean);
        if matches_active {
            *guard = CallState::default();
        } else if matches_offer {
            guard.pending_offer = None;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn incoming_invite_while_busy_returns_auto_busy_and_preserves_active_call() {
        let machine = CallStateMachine::new();
        let caller_a = Uuid::new_v4();
        let caller_b = Uuid::new_v4();

        let first = machine.handle_incoming_invite(
            "call-1".to_string(),
            caller_a,
            "Alice".to_string(),
            None,
            true,
            "v=0\r\nOfferA".to_string(),
        );
        assert!(matches!(first, IncomingCallDecision::Incoming { .. }));
        assert_eq!(machine.get_active_call_id().as_deref(), Some("call-1"));

        let second = machine.handle_incoming_invite(
            "call-2".to_string(),
            caller_b,
            "Bob".to_string(),
            None,
            false,
            "v=0\r\nOfferB".to_string(),
        );
        match second {
            IncomingCallDecision::AutoBusy {
                signal,
                busy_message,
            } => {
                assert_eq!(signal.call_id, "call-2");
                assert!(matches!(
                    *busy_message,
                    WsClientMessage::CallBusy {
                        target_user_id,
                        ref call_id,
                        duration_sec: 0,
                    } if target_user_id == caller_b && call_id == "call-2"
                ));
            }
            IncomingCallDecision::Incoming { .. } => {
                panic!("expected AutoBusy when already in call-1")
            }
        }

        // Active call and offer for call-1 remain intact; consuming offer takes it once
        assert_eq!(machine.get_active_call_id().as_deref(), Some("call-1"));
        assert!(machine.validate_call_signal("call-1"));
        assert!(!machine.validate_call_signal("call-2"));
        assert_eq!(
            machine.consume_incoming_offer("call-1").as_deref(),
            Some("v=0\r\nOfferA")
        );
        assert!(machine.consume_incoming_offer("call-1").is_none());

        machine.handle_incoming_terminal("call-1");
        assert!(machine.get_active_call_id().is_none());
    }
}
