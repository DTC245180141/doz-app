use std::sync::Arc;

use base64::{Engine, engine::general_purpose::STANDARD as BASE64_STANDARD};
use obfstr::obfstr;
use rustls::{
    CertificateError, ClientConfig, DigitallySignedStruct, Error as RustlsError, RootCertStore,
    SignatureScheme,
    client::{
        WebPkiServerVerifier,
        danger::{HandshakeSignatureValid, ServerCertVerified, ServerCertVerifier},
    },
};
use rustls_pki_types::{CertificateDer, ServerName, UnixTime};
use sha2::{Digest, Sha256};

use crate::{core_vault::VaultProvider, error::AppError};

/// Parses a `sha256/<base64>` SPKI pin string into its raw 32-byte digest.
pub fn decode_spki_pin_sha256(pin: &str) -> Option<[u8; 32]> {
    let trimmed = pin.trim();
    let b64 = trimmed
        .strip_prefix("sha256/")
        .or_else(|| trimmed.strip_prefix("SHA256/"))
        .unwrap_or(trimmed)
        .trim();
    if b64.is_empty() {
        return None;
    }
    let decoded = BASE64_STANDARD.decode(b64).ok()?;
    decoded.try_into().ok()
}

type DerTlv<'a> = (u8, &'a [u8], &'a [u8], &'a [u8]);

/// Reads a single ASN.1 DER TLV element, returning `(tag, full_tlv, value_slice, remainder)`.
fn read_der_tlv(input: &[u8]) -> Option<DerTlv<'_>> {
    let &tag = input.first()?;
    let &len_byte = input.get(1)?;
    let (header_len, value_len) = if len_byte < 0x80 {
        (2usize, usize::from(len_byte))
    } else {
        let num_bytes = usize::from(len_byte & 0x7f);
        if num_bytes == 0 || num_bytes > 4 {
            return None;
        }
        let len_slice = input.get(2..2 + num_bytes)?;
        let mut len = 0usize;
        for &b in len_slice {
            len = (len << 8) | usize::from(b);
        }
        (2 + num_bytes, len)
    };
    let total_len = header_len.checked_add(value_len)?;
    let full_tlv = input.get(..total_len)?;
    let value = input.get(header_len..total_len)?;
    let rest = input.get(total_len..)?;
    Some((tag, full_tlv, value, rest))
}

/// Extracts the raw ASN.1 DER SubjectPublicKeyInfo (`SEQUENCE`) TLV bytes from an X.509 certificate.
pub fn extract_spki_der(cert_der: &[u8]) -> Option<&[u8]> {
    let (cert_tag, _, cert_body, _) = read_der_tlv(cert_der)?;
    if cert_tag != 0x30 {
        return None;
    }
    let (tbs_tag, _, mut tbs_cursor, _) = read_der_tlv(cert_body)?;
    if tbs_tag != 0x30 {
        return None;
    }

    // Optional explicit [0] version tag
    if tbs_cursor.first().copied() == Some(0xA0) {
        let (_, _, _, rest) = read_der_tlv(tbs_cursor)?;
        tbs_cursor = rest;
    }

    // Skip 5 mandatory fields: serialNumber, signature, issuer, validity, subject
    for _ in 0..5 {
        let (_, _, _, rest) = read_der_tlv(tbs_cursor)?;
        tbs_cursor = rest;
    }

    // 6th field: subjectPublicKeyInfo (SEQUENCE, tag 0x30)
    let (spki_tag, spki_tlv, _, _) = read_der_tlv(tbs_cursor)?;
    if spki_tag != 0x30 {
        return None;
    }
    Some(spki_tlv)
}

/// Computes the SHA-256 digest of a certificate's SubjectPublicKeyInfo DER bytes.
pub fn compute_cert_spki_sha256(cert_der: &[u8]) -> Option<[u8; 32]> {
    let spki = extract_spki_der(cert_der)?;
    let digest = Sha256::digest(spki);
    Some(digest.into())
}

/// Custom `rustls` certificate verifier enforcing standard WebPKI validation
/// plus SPKI SHA-256 pinning (leaf + intermediate/backup pins) for Soul-Link API hosts.
#[derive(Debug)]
pub struct PinnedServerCertVerifier {
    inner: Arc<WebPkiServerVerifier>,
    allowed_spki_hashes: Vec<[u8; 32]>,
    pinned_hosts: Vec<String>,
}

impl PinnedServerCertVerifier {
    pub fn new(
        inner: Arc<WebPkiServerVerifier>,
        allowed_spki_hashes: Vec<[u8; 32]>,
        pinned_hosts: Vec<String>,
    ) -> Self {
        Self {
            inner,
            allowed_spki_hashes,
            pinned_hosts,
        }
    }

    fn should_pin_server_name(&self, server_name: &ServerName<'_>) -> bool {
        match server_name {
            ServerName::DnsName(dns) => {
                let host = dns.as_ref().trim_end_matches('.').to_ascii_lowercase();
                self.pinned_hosts.iter().any(|pinned| {
                    host == *pinned || host.ends_with(&format!(".{pinned}"))
                })
            }
            _ => false,
        }
    }

    fn chain_matches_pin(&self, end_entity: &CertificateDer<'_>, intermediates: &[CertificateDer<'_>]) -> bool {
        if self.allowed_spki_hashes.is_empty() {
            return false;
        }
        std::iter::once(end_entity)
            .chain(intermediates.iter())
            .filter_map(|cert| compute_cert_spki_sha256(cert.as_ref()))
            .any(|digest| self.allowed_spki_hashes.contains(&digest))
    }
}

impl ServerCertVerifier for PinnedServerCertVerifier {
    fn verify_server_cert(
        &self,
        end_entity: &CertificateDer<'_>,
        intermediates: &[CertificateDer<'_>],
        server_name: &ServerName<'_>,
        ocsp_response: &[u8],
        now: UnixTime,
    ) -> Result<ServerCertVerified, RustlsError> {
        let verified = self.inner.verify_server_cert(
            end_entity,
            intermediates,
            server_name,
            ocsp_response,
            now,
        )?;

        if self.should_pin_server_name(server_name)
            && !self.chain_matches_pin(end_entity, intermediates)
        {
            tracing::error!(
                server = ?server_name,
                "SSL certificate pinning mismatch: neither leaf nor intermediate cert SPKI matches configured pins"
            );
            return Err(RustlsError::InvalidCertificate(
                CertificateError::ApplicationVerificationFailure,
            ));
        }

        Ok(verified)
    }

    fn verify_tls12_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, RustlsError> {
        self.inner.verify_tls12_signature(message, cert, dss)
    }

    fn verify_tls13_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, RustlsError> {
        self.inner.verify_tls13_signature(message, cert, dss)
    }

    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        self.inner.supported_verify_schemes()
    }
}

/// Builds a hardened `rustls::ClientConfig` with WebPKI trust roots and SPKI SHA-256 pinning
/// shared by both `reqwest::Client` and `tokio-tungstenite` WebSocket connections.
pub fn build_pinned_rustls_config(vault: &dyn VaultProvider) -> Result<Arc<ClientConfig>, AppError> {
    let mut root_store = RootCertStore::empty();
    root_store.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());

    let provider = Arc::new(rustls::crypto::ring::default_provider());
    let webpki_verifier = WebPkiServerVerifier::builder_with_provider(
        Arc::new(root_store),
        Arc::clone(&provider),
    )
    .build()
    .map_err(|err| AppError::Network {
        reason: format!("Không thể khởi tạo WebPKI TLS verifier: {err}"),
    })?;

    let mut allowed_hashes = Vec::new();
    for pin in vault.ssl_pins_sha256() {
        if let Some(hash) = decode_spki_pin_sha256(&pin)
            && !allowed_hashes.contains(&hash)
        {
            allowed_hashes.push(hash);
        }
    }
    if allowed_hashes.is_empty() {
        return Err(AppError::Network {
            reason: "Cấu hình SSL pinning không hợp lệ (không có mã băm SPKI hợp lệ)".to_string(),
        });
    }

    let pinned_hosts = vec![obfstr!("duanlqd.tech").to_string()];
    let verifier = Arc::new(PinnedServerCertVerifier::new(
        webpki_verifier,
        allowed_hashes,
        pinned_hosts,
    ));

    let config = ClientConfig::builder_with_provider(provider)
        .with_safe_default_protocol_versions()
        .map_err(|err| AppError::Network {
            reason: format!("Không thể cấu hình phiên bản TLS an toàn: {err}"),
        })?
        .dangerous()
        .with_custom_certificate_verifier(verifier)
        .with_no_client_auth();

    Ok(Arc::new(config))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core_vault::DevMockVault;

    fn der_tlv(tag: u8, value: &[u8]) -> Vec<u8> {
        let mut out = vec![tag];
        let len = value.len();
        if len < 0x80 {
            out.push(u8::try_from(len).unwrap_or(0));
        } else if len <= 0xff {
            out.push(0x81);
            out.push(u8::try_from(len).unwrap_or(0));
        } else {
            out.push(0x82);
            let bytes = u16::try_from(len).unwrap_or(0).to_be_bytes();
            out.extend_from_slice(&bytes);
        }
        out.extend_from_slice(value);
        out
    }

    #[test]
    fn extracts_spki_der_and_computes_sha256_pin() {
        let spki_inner = [0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x6e, 0x03, 0x03, 0x00, 0xab, 0xcd];
        let spki_tlv = der_tlv(0x30, &spki_inner);

        let mut tbs = Vec::new();
        tbs.extend_from_slice(&der_tlv(0xA0, &[0x02, 0x01, 0x02])); // version v3
        tbs.extend_from_slice(&der_tlv(0x02, &[0x01])); // serial
        tbs.extend_from_slice(&der_tlv(0x30, &[0x06, 0x01, 0x00])); // sig alg
        tbs.extend_from_slice(&der_tlv(0x30, &[])); // issuer
        tbs.extend_from_slice(&der_tlv(0x30, &[])); // validity
        tbs.extend_from_slice(&der_tlv(0x30, &[])); // subject
        tbs.extend_from_slice(&spki_tlv);

        let mut cert_body = Vec::new();
        cert_body.extend_from_slice(&der_tlv(0x30, &tbs));
        cert_body.extend_from_slice(&der_tlv(0x30, &[]));
        cert_body.extend_from_slice(&der_tlv(0x03, &[0x00, 0x01]));
        let cert_der = der_tlv(0x30, &cert_body);

        let extracted = extract_spki_der(&cert_der).expect("extract spki");
        assert_eq!(extracted, spki_tlv.as_slice());

        let expected_digest: [u8; 32] = Sha256::digest(&spki_tlv).into();
        assert_eq!(compute_cert_spki_sha256(&cert_der), Some(expected_digest));
    }

    #[test]
    fn vault_pins_decode_and_build_tls_config() {
        let vault = DevMockVault;
        let pins = vault.ssl_pins_sha256();
        assert!(pins.len() >= 2);
        for pin in &pins {
            assert!(decode_spki_pin_sha256(pin).is_some(), "invalid pin {pin}");
        }
        assert!(build_pinned_rustls_config(&vault).is_ok());
    }
}
