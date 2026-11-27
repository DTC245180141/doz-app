use std::sync::RwLock;

use shared_types::WsClientMessage;
use uuid::Uuid;

use crate::CallSignalRecord;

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
/// Owns `active_call_id`, automatic busy rejection, and buffered incoming SDP offers.
#[derive(Default)]
pub struct CallStateMachine {
    active_call_id: RwLock<Option<String>>,
    pending_offer: RwLock<Option<(String, String)>>,
}

impl CallStateMachine {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn set_active_call_id(&self, call_id: Option<String>) {
        let normalized = call_id
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());
        if let Ok(mut guard) = self.active_call_id.write() {
            *guard = normalized;
        }
    }

    pub fn get_active_call_id(&self) -> Option<String> {
        self.active_call_id.read().ok().and_then(|g| g.clone())
    }

    pub fn consume_incoming_offer(&self, call_id: &str) -> Option<String> {
        let clean = call_id.trim();
        if clean.is_empty() {
            return None;
        }
        let guard = self.pending_offer.read().ok()?;
        match guard.as_ref() {
            Some((stored_id, sdp)) if stored_id == clean => Some(sdp.clone()),
            _ => None,
        }
    }

    pub fn on_outgoing_invite(&self, call_id: &str) {
        self.set_active_call_id(Some(call_id.to_string()));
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

        let existing_active = self.get_active_call_id();
        if let Some(active) = existing_active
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

        self.set_active_call_id(Some(call_id.clone()));
        if let Ok(mut guard) = self.pending_offer.write() {
            *guard = Some((call_id, sdp_offer));
        }

        IncomingCallDecision::Incoming { signal }
    }

    pub fn handle_incoming_terminal(&self, call_id: &str) {
        self.clear_if_matching(call_id);
    }

    pub fn reset(&self) {
        if let Ok(mut guard) = self.active_call_id.write() {
            *guard = None;
        }
        if let Ok(mut guard) = self.pending_offer.write() {
            *guard = None;
        }
    }

    fn clear_if_matching(&self, call_id: &str) {
        let clean = call_id.trim();
        if let Ok(mut guard) = self.active_call_id.write()
            && guard.as_deref() == Some(clean)
        {
            *guard = None;
        }
        if let Ok(mut guard) = self.pending_offer.write()
            && guard
                .as_ref()
                .is_some_and(|(stored_id, _)| stored_id == clean)
        {
            *guard = None;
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

        // Active call and offer for call-1 remain intact
        assert_eq!(machine.get_active_call_id().as_deref(), Some("call-1"));
        assert_eq!(
            machine.consume_incoming_offer("call-1").as_deref(),
            Some("v=0\r\nOfferA")
        );

        machine.handle_incoming_terminal("call-1");
        assert!(machine.get_active_call_id().is_none());
    }
}
