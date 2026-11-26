use std::{collections::HashMap, io::Cursor, path::Path, sync::Mutex};

use aho_corasick::{AhoCorasick, AhoCorasickBuilder};
use image::{DynamicImage, ImageFormat, imageops::FilterType};
use ort::{
    environment::Environment,
    ep,
    session::{Session, builder::GraphOptimizationLevel},
    value::Tensor,
};
use serde::{Deserialize, Serialize};
use thiserror::Error;

const MAX_IMAGE_WIDTH: u32 = 1080;
const MAX_WEBP_BYTES: usize = 300 * 1024; // 300KB strict network payload budget
const TEXT_MODEL_FILE: &str = "text_toxicity_int8.onnx";
const TEXT_VOCAB_FILE: &str = "vocab.txt";
const IMAGE_MODEL_FILE: &str = "image_nsfw_int8.onnx";
const TEXT_SEQ_LEN: usize = 64;
const IMAGE_NET_DIM: u32 = 224;
const TEXT_TOXICITY_THRESHOLD: f32 = 0.75;
const IMAGE_NSFW_THRESHOLD: f32 = 0.70;
const MAX_WORDPIECE_WORD_CHARS: usize = 100;

const SENSITIVE_RULES: &[(&str, &str)] = &[
    ("chuyen khoan gap", "Cảnh báo lừa đảo tài chính"),
    ("gui ma otp", "Cảnh báo đánh cắp mã OTP"),
    ("doc ma otp", "Cảnh báo đánh cắp mã OTP"),
    ("link nhan qua", "Cảnh báo liên kết lừa đảo"),
    ("trung thuong lon", "Cảnh báo lừa đảo trúng thưởng"),
    ("vay tien nong", "Cảnh báo tín dụng đen / lừa đảo"),
    ("hack tai khoan", "Cảnh báo bảo mật tài khoản"),
    ("ban tai khoan", "Cảnh báo giao dịch đáng ngờ"),
    ("lua dao", "Cảnh báo nội dung lừa đảo"),
    ("web sex", "Cảnh báo nội dung 18+ / NSFW"),
    ("clip nong", "Cảnh báo nội dung 18+ / NSFW"),
    ("anh nong", "Cảnh báo nội dung 18+ / NSFW"),
    ("khieu dam", "Cảnh báo nội dung 18+ / NSFW"),
    ("tu tu di", "Cảnh báo ngôn từ kích động tự hại"),
    ("giet may", "Cảnh báo ngôn từ đe dọa bạo lực"),
    ("do ngu", "Cảnh báo ngôn từ xúc phạm"),
    ("oc cho", "Cảnh báo ngôn từ xúc phạm"),
    ("mat day", "Cảnh báo ngôn từ xúc phạm"),
    ("dit me", "Cảnh báo ngôn từ thô tục"),
    ("du ma", "Cảnh báo ngôn từ thô tục"),
    ("con cac", "Cảnh báo ngôn từ thô tục"),
    ("cai lon", "Cảnh báo ngôn từ thô tục"),
];

#[derive(Debug, Error)]
pub enum ModerationError {
    #[error("failed to initialize keyword matcher: {0}")]
    MatcherBuild(String),

    #[error("failed to read image: {0}")]
    Io(#[from] std::io::Error),

    #[error("failed to decode or encode image: {0}")]
    Image(#[from] image::ImageError),

    #[error("image cannot be compressed below 300KB WebP limit")]
    CompressionLimitExceeded,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModerationResult {
    pub is_sensitive: bool,
    pub score: f32,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub reason: Option<String>,
    pub tier_used: String,
    pub tier2_active: bool,
}

impl ModerationResult {
    pub fn safe(tier_used: impl Into<String>, tier2_active: bool) -> Self {
        Self {
            is_sensitive: false,
            score: 0.0,
            reason: None,
            tier_used: tier_used.into(),
            tier2_active,
        }
    }
}

/// Lightweight zero-bloat WordPiece tokenizer backed by `vocab.txt`.
/// Required for genuine MiniLM/BERT INT8 ONNX text inference so we never feed raw ASCII bytes.
struct WordPieceTokenizer {
    vocab: HashMap<String, i64>,
    cls_id: i64,
    sep_id: i64,
    unk_id: i64,
    pad_id: i64,
}

impl WordPieceTokenizer {
    fn from_file(path: &Path) -> Option<Self> {
        if !path.exists() {
            return None;
        }
        let raw = match std::fs::read_to_string(path) {
            Ok(content) => content,
            Err(err) => {
                log::warn!(
                    "Failed to read WordPiece vocab '{}': {err}; Tier 2 text ONNX disabled.",
                    path.display()
                );
                return None;
            }
        };
        Self::from_vocab_str(&raw)
    }

    fn from_vocab_str(raw: &str) -> Option<Self> {
        let mut vocab = HashMap::new();
        for (idx, line) in raw.lines().enumerate() {
            let token = line.trim_end_matches('\r');
            if !token.is_empty()
                && let Ok(id) = i64::try_from(idx)
            {
                vocab.insert(token.to_string(), id);
            }
        }

        if vocab.is_empty() {
            return None;
        }

        let cls_id = *vocab.get("[CLS]")?;
        let sep_id = *vocab.get("[SEP]")?;
        let unk_id = *vocab.get("[UNK]")?;
        let pad_id = vocab.get("[PAD]").copied().unwrap_or(0);

        Some(Self {
            vocab,
            cls_id,
            sep_id,
            unk_id,
            pad_id,
        })
    }

    fn encode(&self, normalized_text: &str, max_len: usize) -> (Vec<i64>, Vec<i64>) {
        let mut input_ids = vec![self.pad_id; max_len];
        let mut attention_mask = vec![0_i64; max_len];
        if max_len < 2 {
            return (input_ids, attention_mask);
        }

        let mut tokens = Vec::with_capacity(max_len);
        tokens.push(self.cls_id);

        let content_budget = max_len - 1; // Reserve final slot for [SEP]
        for word in normalized_text.split_whitespace() {
            if tokens.len() >= content_budget {
                break;
            }
            if word.chars().count() > MAX_WORDPIECE_WORD_CHARS {
                tokens.push(self.unk_id);
                continue;
            }

            let chars: Vec<char> = word.chars().collect();
            let mut start = 0_usize;
            let mut word_sub_tokens = Vec::new();
            let mut matched_all = true;

            while start < chars.len() {
                let mut end = chars.len();
                let mut found_id: Option<i64> = None;

                while start < end {
                    let piece: String = chars[start..end].iter().collect();
                    let candidate = if start == 0 {
                        piece
                    } else {
                        format!("##{piece}")
                    };
                    if let Some(&id) = self.vocab.get(&candidate) {
                        found_id = Some(id);
                        break;
                    }
                    end -= 1;
                }

                if let Some(id) = found_id {
                    word_sub_tokens.push(id);
                    start = end;
                } else {
                    matched_all = false;
                    break;
                }
            }

            if !matched_all || word_sub_tokens.is_empty() {
                tokens.push(self.unk_id);
            } else {
                for id in word_sub_tokens {
                    if tokens.len() >= content_budget {
                        break;
                    }
                    tokens.push(id);
                }
            }
        }

        tokens.push(self.sep_id);

        for (idx, token_id) in tokens.into_iter().take(max_len).enumerate() {
            input_ids[idx] = token_id;
            attention_mask[idx] = 1;
        }

        (input_ids, attention_mask)
    }
}

pub struct AiModeratorState {
    matcher: AhoCorasick,
    _ort_env: Option<Environment>,
    text_vocab: Option<WordPieceTokenizer>,
    text_session: Mutex<Option<Session>>,
    image_session: Mutex<Option<Session>>,
}

impl AiModeratorState {
    pub fn new(models_dir: &Path) -> Result<Self, ModerationError> {
        let patterns: Vec<&str> = SENSITIVE_RULES.iter().map(|(kw, _)| *kw).collect();
        let matcher = AhoCorasickBuilder::new()
            .ascii_case_insensitive(true)
            .build(patterns)
            .map_err(|err| ModerationError::MatcherBuild(err.to_string()))?;

        let text_path = models_dir.join(TEXT_MODEL_FILE);
        let vocab_path = models_dir.join(TEXT_VOCAB_FILE);
        let image_path = models_dir.join(IMAGE_MODEL_FILE);

        let text_vocab = WordPieceTokenizer::from_file(&vocab_path);
        let text_model_ready = text_path.exists() && text_vocab.is_some();
        if text_path.exists() && text_vocab.is_none() {
            log::warn!(
                "Found '{}' without valid WordPiece '{}'; skipping Tier 2 text ONNX to prevent misclassifications.",
                text_path.display(),
                vocab_path.display()
            );
        }

        let ort_env = if text_model_ready || image_path.exists() {
            match ort::init()
                .with_execution_providers([ep::XNNPACK::default().build()])
                .build()
            {
                Ok(env) => Some(env),
                Err(err) => {
                    log::warn!(
                        "ONNX Runtime dynamic library unavailable ({err}); falling back to Tier 1 moderation."
                    );
                    None
                }
            }
        } else {
            log::warn!(
                "No complete ONNX models/vocab found in '{}'; running Tier 1 zero-latency moderation.",
                models_dir.display()
            );
            None
        };

        let text_session = if text_model_ready {
            ort_env
                .as_ref()
                .and_then(|env| load_optional_onnx_session(env, &text_path, "text"))
        } else {
            None
        };
        let image_session = ort_env
            .as_ref()
            .and_then(|env| load_optional_onnx_session(env, &image_path, "image"));

        Ok(Self {
            matcher,
            _ort_env: ort_env,
            text_vocab,
            text_session: Mutex::new(text_session),
            image_session: Mutex::new(image_session),
        })
    }

    pub fn is_text_tier2_active(&self) -> bool {
        self.text_vocab.is_some()
            && self
                .text_session
                .lock()
                .map(|g| g.is_some())
                .unwrap_or(false)
    }

    /// Tier 1 (<1ms Aho-Corasick) + Tier 2 (INT8 ONNX MiniLM ONLY when both valid model & WordPiece vocab.txt exist).
    /// Must be invoked off the UI thread (e.g., via `tokio::task::spawn_blocking`).
    pub fn scan_text(&self, text: &str) -> ModerationResult {
        let normalized = normalize_vietnamese_text(text);
        let compact = normalized.replace(' ', "");
        let tier2_ready = self.is_text_tier2_active();

        // Tier 1: Zero-latency keyword & obfuscation filter (<1ms)
        if let Some(found) = self.matcher.find(&normalized) {
            let reason = SENSITIVE_RULES
                .get(found.pattern().as_usize())
                .map(|(_, label)| (*label).to_string())
                .unwrap_or_else(|| "Phát hiện nội dung nhạy cảm".to_string());

            return ModerationResult {
                is_sensitive: true,
                score: 0.99,
                reason: Some(reason),
                tier_used: "tier1_aho_corasick".to_string(),
                tier2_active: tier2_ready,
            };
        }

        // Catch bypasses like "l.u.a d.a.o" or "c h u y e n k h o a n g a p"
        for (kw, label) in SENSITIVE_RULES {
            let compact_kw = kw.replace(' ', "");
            if compact_kw.len() >= 5 && compact.contains(&compact_kw) {
                return ModerationResult {
                    is_sensitive: true,
                    score: 0.96,
                    reason: Some((*label).to_string()),
                    tier_used: "tier1_aho_corasick_compact".to_string(),
                    tier2_active: tier2_ready,
                };
            }
        }

        // Tier 2: Local INT8 ONNX Toxicity Classifier (strictly requires BOTH vocab.txt & valid .onnx)
        if let Some(vocab) = self.text_vocab.as_ref()
            && let Ok(mut guard) = self.text_session.lock()
            && let Some(session) = guard.as_mut()
        {
            match run_text_onnx_inference(session, Some(vocab), &normalized) {
                Ok(score) if score >= TEXT_TOXICITY_THRESHOLD => {
                    return ModerationResult {
                        is_sensitive: true,
                        score,
                        reason: Some(
                            "AI kiểm duyệt cục bộ phát hiện nội dung có dấu hiệu độc hại"
                                .to_string(),
                        ),
                        tier_used: "tier2_onnx_int8".to_string(),
                        tier2_active: true,
                    };
                }
                Ok(score) => {
                    return ModerationResult {
                        is_sensitive: false,
                        score,
                        reason: None,
                        tier_used: "tier2_onnx_int8".to_string(),
                        tier2_active: true,
                    };
                }
                Err(err) => {
                    log::warn!("Text ONNX inference failed, falling back to Tier 1: {err}");
                }
            }
        }

        ModerationResult::safe("tier1_aho_corasick", false)
    }

    /// Resizes an in-memory image to <= 1080px width, runs optional ONNX NSFW scan,
    /// and compresses to WebP < 300KB in RAM before E2EE encryption (ideal for Android scoped storage).
    pub fn scan_and_compress_image_bytes(
        &self,
        raw_bytes: &[u8],
    ) -> Result<(Vec<u8>, ModerationResult), ModerationError> {
        let decoded = image::load_from_memory(raw_bytes)?;
        let resized = resize_max_width(&decoded, MAX_IMAGE_WIDTH);
        let moderation = self.scan_decoded_image(&resized);
        let webp_bytes = compress_to_webp_under_budget(&resized, MAX_WEBP_BYTES)?;
        Ok((webp_bytes, moderation))
    }

    /// Scans an already-decrypted received image in RAM for receiver-side blur protection.
    pub fn scan_received_image_bytes(&self, image_bytes: &[u8]) -> ModerationResult {
        match image::load_from_memory(image_bytes) {
            Ok(decoded) => self.scan_decoded_image(&decoded),
            Err(err) => {
                log::warn!("Skipping image moderation for undecodable payload: {err}");
                ModerationResult::safe("tier1_fallback", false)
            }
        }
    }

    fn scan_decoded_image(&self, img: &DynamicImage) -> ModerationResult {
        if let Ok(mut guard) = self.image_session.lock()
            && let Some(session) = guard.as_mut()
        {
            match run_image_onnx_inference(session, img) {
                Ok(score) if score >= IMAGE_NSFW_THRESHOLD => {
                    return ModerationResult {
                        is_sensitive: true,
                        score,
                        reason: Some(
                            "AI kiểm duyệt cục bộ phát hiện hình ảnh có dấu hiệu nhạy cảm"
                                .to_string(),
                        ),
                        tier_used: "tier2_onnx_image_int8".to_string(),
                        tier2_active: true,
                    };
                }
                Ok(score) => {
                    return ModerationResult {
                        is_sensitive: false,
                        score,
                        reason: None,
                        tier_used: "tier2_onnx_image_int8".to_string(),
                        tier2_active: true,
                    };
                }
                Err(err) => {
                    log::warn!("Image ONNX inference failed, falling back safely: {err}");
                }
            }
        }

        ModerationResult::safe("tier1_fallback", false)
    }
}

fn load_optional_onnx_session(
    env: &Environment,
    model_path: &Path,
    label: &str,
) -> Option<Session> {
    if !model_path.exists() {
        log::warn!(
            "ONNX {label} model not found at '{}' — falling back safely to Tier 1 moderation.",
            model_path.display()
        );
        return None;
    }

    let builder = match Session::builder(env) {
        Ok(b) => b,
        Err(err) => {
            log::warn!(
                "ONNX Runtime builder unavailable for {label} model ({err}); falling back to Tier 1."
            );
            return None;
        }
    };

    let builder = match builder.with_optimization_level(GraphOptimizationLevel::Level3) {
        Ok(b) => b,
        Err(err) => {
            log::warn!("Failed to set ONNX opt level for {label}: {err}");
            return None;
        }
    };

    let mut builder = match builder.with_intra_threads(2) {
        Ok(b) => b,
        Err(err) => {
            log::warn!("Failed to set ONNX thread count for {label}: {err}");
            return None;
        }
    };

    match builder.commit_from_file(model_path) {
        Ok(session) => {
            log::info!(
                "Loaded local ONNX INT8 {label} moderation model from '{}'",
                model_path.display()
            );
            Some(session)
        }
        Err(err) => {
            log::warn!(
                "Failed to load ONNX {label} model '{}': {err}; falling back to Tier 1.",
                model_path.display()
            );
            None
        }
    }
}

fn run_text_onnx_inference(
    session: &mut Session,
    vocab: Option<&WordPieceTokenizer>,
    normalized_text: &str,
) -> Result<f32, String> {
    let Some(tokenizer) = vocab else {
        return Err(
            "WordPiece vocab.txt is not loaded; refusing bogus ASCII-byte ONNX inference"
                .to_string(),
        );
    };

    let (input_ids, attention_mask) = tokenizer.encode(normalized_text, TEXT_SEQ_LEN);

    let ids_tensor =
        Tensor::from_array(([1_usize, TEXT_SEQ_LEN], input_ids)).map_err(|err| err.to_string())?;
    let mask_tensor = Tensor::from_array(([1_usize, TEXT_SEQ_LEN], attention_mask))
        .map_err(|err| err.to_string())?;

    let outputs = session
        .run(ort::inputs![ids_tensor, mask_tensor])
        .map_err(|err| err.to_string())?;

    let Some((_, first_output)) = outputs.iter().next() else {
        return Err("ONNX text model produced no outputs".to_string());
    };

    let (_, slice) = first_output
        .try_extract_tensor::<f32>()
        .map_err(|err| err.to_string())?;

    Ok(extract_positive_probability(slice))
}

fn run_image_onnx_inference(session: &mut Session, img: &DynamicImage) -> Result<f32, String> {
    let rgb = img
        .resize_exact(IMAGE_NET_DIM, IMAGE_NET_DIM, FilterType::Triangle)
        .to_rgb8();

    let plane_size = (IMAGE_NET_DIM * IMAGE_NET_DIM) as usize;
    let mut nchw = vec![0.0_f32; 3 * plane_size];

    for (idx, pixel) in rgb.pixels().enumerate() {
        nchw[idx] = f32::from(pixel[0]) / 255.0;
        nchw[plane_size + idx] = f32::from(pixel[1]) / 255.0;
        nchw[2 * plane_size + idx] = f32::from(pixel[2]) / 255.0;
    }

    let tensor = Tensor::from_array((
        [1_usize, 3, IMAGE_NET_DIM as usize, IMAGE_NET_DIM as usize],
        nchw,
    ))
    .map_err(|err| err.to_string())?;

    let outputs = session
        .run(ort::inputs![tensor])
        .map_err(|err| err.to_string())?;

    let Some((_, first_output)) = outputs.iter().next() else {
        return Err("ONNX image model produced no outputs".to_string());
    };

    let (_, slice) = first_output
        .try_extract_tensor::<f32>()
        .map_err(|err| err.to_string())?;

    Ok(extract_positive_probability(slice))
}

fn extract_positive_probability(values: &[f32]) -> f32 {
    match values {
        [] => 0.0,
        [single] => {
            if !single.is_finite() {
                return 0.0;
            }
            if (0.0..=1.0).contains(single) {
                *single
            } else {
                1.0 / (1.0 + (-single).exp())
            }
        }
        [neg, pos, ..] => {
            if !neg.is_finite() || !pos.is_finite() {
                return 0.0;
            }
            // 2-class softmax positive class probability
            let max_v = neg.max(*pos);
            let e_neg = (neg - max_v).exp();
            let e_pos = (pos - max_v).exp();
            let denom = e_neg + e_pos;
            if denom > 0.0 && denom.is_finite() {
                e_pos / denom
            } else {
                0.0
            }
        }
    }
}

fn resize_max_width(img: &DynamicImage, max_width: u32) -> DynamicImage {
    if img.width() <= max_width {
        return img.clone();
    }
    let ratio = f64::from(max_width) / f64::from(img.width());
    let target_height = (f64::from(img.height()) * ratio).round().max(1.0) as u32;
    img.resize(max_width, target_height, FilterType::Triangle)
}

fn compress_to_webp_under_budget(
    img: &DynamicImage,
    max_bytes: usize,
) -> Result<Vec<u8>, ModerationError> {
    let widths = [1080_u32, 900, 720, 576, 448, 360, 280];
    for target_w in widths {
        let candidate = resize_max_width(img, target_w);
        let mut buffer = Cursor::new(Vec::new());
        candidate.write_to(&mut buffer, ImageFormat::WebP)?;
        let bytes = buffer.into_inner();
        if bytes.len() <= max_bytes {
            return Ok(bytes);
        }
    }

    Err(ModerationError::CompressionLimitExceeded)
}

/// Normalizes Vietnamese text (lowercase, diacritic folding, leetspeak mapping, punctuation stripping)
/// for sub-millisecond Tier 1 keyword matching.
fn normalize_vietnamese_text(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut prev_space = true;

    for ch in input.chars().flat_map(char::to_lowercase) {
        let mapped = match ch {
            'á' | 'à' | 'ả' | 'ã' | 'ạ' | 'ă' | 'ắ' | 'ằ' | 'ẳ' | 'ẵ' | 'ặ' | 'â' | 'ấ' | 'ầ'
            | 'ẩ' | 'ẫ' | 'ậ' | '@' | '4' => 'a',
            'đ' => 'd',
            'é' | 'è' | 'ẻ' | 'ẽ' | 'ẹ' | 'ê' | 'ế' | 'ề' | 'ể' | 'ễ' | 'ệ' | '3' => {
                'e'
            }
            'í' | 'ì' | 'ỉ' | 'ĩ' | 'ị' | '1' => 'i',
            'ó' | 'ò' | 'ỏ' | 'õ' | 'ọ' | 'ô' | 'ố' | 'ồ' | 'ổ' | 'ỗ' | 'ộ' | 'ơ' | 'ớ' | 'ờ'
            | 'ở' | 'ỡ' | 'ợ' | '0' => 'o',
            'ú' | 'ù' | 'ủ' | 'ũ' | 'ụ' | 'ư' | 'ứ' | 'ừ' | 'ử' | 'ữ' | 'ự' => {
                'u'
            }
            'ý' | 'ỳ' | 'ỷ' | 'ỹ' | 'ỵ' => 'y',
            '5' => 's',
            c if c.is_ascii_alphanumeric() => c,
            _ => ' ',
        };

        if mapped == ' ' {
            if !prev_space {
                out.push(' ');
                prev_space = true;
            }
        } else {
            out.push(mapped);
            prev_space = false;
        }
    }

    out.trim_end().to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ai_moderator_falls_back_safely_without_vocab_and_onnx() {
        let missing_dir =
            std::env::temp_dir().join(format!("soullink_no_models_{}", uuid::Uuid::new_v4()));
        let moderator = AiModeratorState::new(&missing_dir);
        assert!(moderator.is_ok());

        if let Ok(state) = moderator {
            assert!(!state.is_text_tier2_active());

            let clean = state.scan_text("Hôm nay trời đẹp quá, đi uống cà phê nhé!");
            assert!(!clean.is_sensitive);
            assert!(!clean.tier2_active);
            assert_eq!(clean.tier_used, "tier1_aho_corasick");

            let scam = state.scan_text("Gửi m@ 0tp cho anh gấp nhé");
            assert!(scam.is_sensitive);
            assert!(!scam.tier2_active);
        }
    }

    #[test]
    fn wordpiece_tokenizer_encodes_subwords_with_cls_and_sep() {
        let vocab_raw = "[PAD]\n[UNK]\n[CLS]\n[SEP]\nxin\nchao\n##link\nsoul\n";
        let tokenizer = WordPieceTokenizer::from_vocab_str(vocab_raw);
        assert!(tokenizer.is_some());

        if let Some(tok) = tokenizer {
            let (ids, mask) = tok.encode("xin soullink unknownword", 8);
            // Expected: [CLS]=2, xin=4, soul=7, ##link=6, [UNK]=1, [SEP]=3, [PAD]=0, [PAD]=0
            assert_eq!(ids, vec![2, 4, 7, 6, 1, 3, 0, 0]);
            assert_eq!(mask, vec![1, 1, 1, 1, 1, 1, 0, 0]);
        }
    }
}
