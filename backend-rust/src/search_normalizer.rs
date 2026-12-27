use std::collections::HashSet;

/// Kết quả chấm điểm độ liên quan của một bài đăng/video đối với truy vấn tìm kiếm.
#[derive(Debug, Clone)]
pub struct RelevanceResult {
    pub score: f64,
    pub matched: bool,
    pub matched_fields: Vec<&'static str>,
}

/// Ánh xạ ký tự tiếng Việt có dấu (NFC) về ký tự ASCII không dấu và chữ thường.
#[inline]
fn fold_vietnamese_char(ch: char) -> char {
    match ch {
        'à' | 'á' | 'ạ' | 'ả' | 'ã' | 'â' | 'ầ' | 'ấ' | 'ậ' | 'ẩ' | 'ẫ' | 'ă' | 'ằ' | 'ắ'
        | 'ặ' | 'ẳ' | 'ẵ' | 'À' | 'Á' | 'Ạ' | 'Ả' | 'Ã' | 'Â' | 'Ầ' | 'Ấ' | 'Ậ' | 'Ẩ'
        | 'Ẫ' | 'Ă' | 'Ằ' | 'Ắ' | 'Ặ' | 'Ẳ' | 'Ẵ' => 'a',
        'è' | 'é' | 'ẹ' | 'ẻ' | 'ẽ' | 'ê' | 'ề' | 'ế' | 'ệ' | 'ể' | 'ễ' | 'È' | 'É' | 'Ẹ'
        | 'Ẻ' | 'Ẽ' | 'Ê' | 'Ề' | 'Ế' | 'Ệ' | 'Ể' | 'Ễ' => 'e',
        'ì' | 'í' | 'ị' | 'ỉ' | 'ĩ' | 'Ì' | 'Í' | 'Ị' | 'Ỉ' | 'Ĩ' => 'i',
        'ò' | 'ó' | 'ọ' | 'ỏ' | 'õ' | 'ô' | 'ồ' | 'ố' | 'ộ' | 'ổ' | 'ỗ' | 'ơ' | 'ờ' | 'ớ'
        | 'ợ' | 'ở' | 'ỡ' | 'Ò' | 'Ó' | 'Ọ' | 'Ỏ' | 'Õ' | 'Ô' | 'Ồ' | 'Ố' | 'Ộ' | 'Ổ'
        | 'Ỗ' | 'Ơ' | 'Ờ' | 'Ớ' | 'Ợ' | 'Ở' | 'Ỡ' => 'o',
        'ù' | 'ú' | 'ụ' | 'ủ' | 'ũ' | 'ư' | 'ừ' | 'ứ' | 'ự' | 'ử' | 'ữ' | 'Ù' | 'Ú' | 'Ụ'
        | 'Ủ' | 'Ũ' | 'Ư' | 'Ừ' | 'Ứ' | 'Ự' | 'Ử' | 'Ữ' => 'u',
        'ỳ' | 'ý' | 'ỵ' | 'ỷ' | 'ỹ' | 'Ỳ' | 'Ý' | 'Ỵ' | 'Ỷ' | 'Ỹ' => 'y',
        'đ' | 'Đ' => 'd',
        other => other,
    }
}

#[inline]
fn is_combining_diacritic(ch: char) -> bool {
    matches!(ch, '\u{0300}'..='\u{036F}' | '\u{1AB0}'..='\u{1AFF}' | '\u{1DC0}'..='\u{1DFF}')
}

/// Chuẩn hóa chuỗi tiếng Việt có dấu/không dấu & tiếng Anh về chữ thường, không dấu,
/// thay thế dấu câu bằng khoảng trắng đơn.
pub fn normalize_for_search(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut prev_space = true;

    for raw_ch in input.chars() {
        if is_combining_diacritic(raw_ch) {
            continue;
        }
        let folded = fold_vietnamese_char(raw_ch);
        for lower_ch in folded.to_lowercase() {
            if lower_ch.is_alphanumeric() {
                out.push(lower_ch);
                prev_space = false;
            } else if !prev_space {
                out.push(' ');
                prev_space = true;
            }
        }
    }

    if out.ends_with(' ') {
        out.pop();
    }
    out
}

/// Chuẩn hóa số ít/số nhiều cơ bản cho từ khóa tiếng Anh (ASCII).
pub fn normalize_english_lemma(token: &str) -> String {
    if !token.is_ascii() || token.len() < 4 {
        return token.to_string();
    }
    if token.ends_with("ies") && token.len() > 4 {
        let stem = &token[..token.len() - 3];
        return format!("{stem}y");
    }
    if (token.ends_with("ches")
        || token.ends_with("shes")
        || token.ends_with("xes")
        || token.ends_with("zes")
        || token.ends_with("sses"))
        && token.len() > 4
    {
        return token[..token.len() - 2].to_string();
    }
    if token.ends_with('s') && !token.ends_with("ss") && !token.ends_with("us") {
        return token[..token.len() - 1].to_string();
    }
    token.to_string()
}

/// Tách chuỗi đã chuẩn hóa thành danh sách token duy nhất theo thứ tự xuất hiện.
pub fn tokenize_normalized(normalized: &str) -> Vec<String> {
    let mut seen = HashSet::new();
    let mut tokens = Vec::new();
    for part in normalized.split_whitespace() {
        if part.is_empty() {
            continue;
        }
        if seen.insert(part.to_string()) {
            tokens.push(part.to_string());
        }
    }
    tokens
}

/// Tách các hashtag (`#...`) từ nội dung gốc, chuẩn hóa không dấu + chữ thường.
pub fn extract_normalized_hashtags(content: &str) -> Vec<String> {
    let mut seen = HashSet::new();
    let mut tags = Vec::new();
    let chars: Vec<char> = content.chars().collect();
    let mut i = 0;

    while i < chars.len() {
        if chars[i] == '#' {
            let start = i + 1;
            let mut end = start;
            while end < chars.len()
                && (chars[end].is_alphanumeric()
                    || chars[end] == '_'
                    || is_combining_diacritic(chars[end]))
            {
                end += 1;
            }
            if end > start {
                let raw_tag: String = chars[start..end].iter().collect();
                let norm_tag = normalize_for_search(&raw_tag).replace(' ', "");
                if !norm_tag.is_empty() && seen.insert(norm_tag.clone()) {
                    tags.push(norm_tag);
                }
            }
            i = end;
        } else {
            i += 1;
        }
    }

    tags
}

fn token_matches_haystack(
    token: &str,
    lemma: &str,
    haystack_norm: &str,
    haystack_tokens: &[String],
    haystack_lemmas: &[String],
) -> (bool, bool) {
    let exact_word = haystack_tokens
        .iter()
        .zip(haystack_lemmas.iter())
        .any(|(ht, hl)| ht == token || hl == lemma || ht == lemma || hl == token);

    if exact_word {
        return (true, true);
    }

    let substr_match = haystack_norm.contains(token)
        || (lemma != token && lemma.len() >= 3 && haystack_norm.contains(lemma));

    (substr_match, false)
}

struct PreNormalizedPost {
    content_norm: String,
    content_tokens: Vec<String>,
    content_lemmas: Vec<String>,
    hashtags: Vec<String>,
    display_norm: String,
    display_tokens: Vec<String>,
    display_lemmas: Vec<String>,
    username_norm: String,
    username_tokens: Vec<String>,
    username_lemmas: Vec<String>,
}

impl PreNormalizedPost {
    fn new(content: &str, author_display_name: &str, author_username: &str) -> Self {
        let content_norm = normalize_for_search(content);
        let content_tokens = tokenize_normalized(&content_norm);
        let content_lemmas: Vec<String> = content_tokens
            .iter()
            .map(|t| normalize_english_lemma(t))
            .collect();

        let hashtags = extract_normalized_hashtags(content);
        let display_norm = normalize_for_search(author_display_name);
        let display_tokens = tokenize_normalized(&display_norm);
        let display_lemmas: Vec<String> = display_tokens
            .iter()
            .map(|t| normalize_english_lemma(t))
            .collect();

        let username_clean = author_username.trim().trim_start_matches('@');
        let username_norm = normalize_for_search(username_clean);
        let username_tokens = tokenize_normalized(&username_norm);
        let username_lemmas: Vec<String> = username_tokens
            .iter()
            .map(|t| normalize_english_lemma(t))
            .collect();

        Self {
            content_norm,
            content_tokens,
            content_lemmas,
            hashtags,
            display_norm,
            display_tokens,
            display_lemmas,
            username_norm,
            username_tokens,
            username_lemmas,
        }
    }
}

fn score_query_against_post(
    raw_query: &str,
    post: &PreNormalizedPost,
    likes_count: i64,
    comments_count: i64,
    age_hours: f64,
) -> RelevanceResult {
    let query_norm = normalize_for_search(raw_query);
    if query_norm.is_empty() {
        return RelevanceResult {
            score: 0.0,
            matched: false,
            matched_fields: Vec::new(),
        };
    }

    let query_tokens = tokenize_normalized(&query_norm);
    if query_tokens.is_empty() {
        return RelevanceResult {
            score: 0.0,
            matched: false,
            matched_fields: Vec::new(),
        };
    }

    let query_compact = query_norm.replace(' ', "");

    let mut score = 0.0_f64;
    let mut matched_fields: Vec<&'static str> = Vec::new();

    // 1. Exact phrase matches (highest priority)
    if post.content_norm.contains(&query_norm) {
        score += 120.0;
        matched_fields.push("content");
    }

    if post
        .hashtags
        .iter()
        .any(|tag| tag == &query_compact || tag.contains(&query_compact))
    {
        score += 110.0;
        if !matched_fields.contains(&"hashtag") {
            matched_fields.push("hashtag");
        }
    }

    if !post.display_norm.is_empty() && post.display_norm.contains(&query_norm) {
        score += 85.0;
        if !matched_fields.contains(&"author_name") {
            matched_fields.push("author_name");
        }
    }

    if !post.username_norm.is_empty()
        && (post.username_norm == query_compact || post.username_norm.contains(&query_compact))
    {
        score += 90.0;
        if !matched_fields.contains(&"author_username") {
            matched_fields.push("author_username");
        }
    }

    // 2. Individual token matches (bilingual Vietnamese & English)
    let mut matched_token_count = 0usize;
    for token in &query_tokens {
        let lemma = normalize_english_lemma(token);
        let mut token_hit = false;

        let (in_content, exact_in_content) = token_matches_haystack(
            token,
            &lemma,
            &post.content_norm,
            &post.content_tokens,
            &post.content_lemmas,
        );
        if in_content {
            token_hit = true;
            score += if exact_in_content { 35.0 } else { 22.0 };
            if !matched_fields.contains(&"content") {
                matched_fields.push("content");
            }
        }

        if post
            .hashtags
            .iter()
            .any(|tag| tag == token || tag == &lemma || tag.contains(token))
        {
            token_hit = true;
            score += 30.0;
            if !matched_fields.contains(&"hashtag") {
                matched_fields.push("hashtag");
            }
        }

        let (in_display, exact_in_display) = token_matches_haystack(
            token,
            &lemma,
            &post.display_norm,
            &post.display_tokens,
            &post.display_lemmas,
        );
        if in_display {
            token_hit = true;
            score += if exact_in_display { 22.0 } else { 14.0 };
            if !matched_fields.contains(&"author_name") {
                matched_fields.push("author_name");
            }
        }

        let (in_username, exact_in_username) = token_matches_haystack(
            token,
            &lemma,
            &post.username_norm,
            &post.username_tokens,
            &post.username_lemmas,
        );
        if in_username {
            token_hit = true;
            score += if exact_in_username { 24.0 } else { 15.0 };
            if !matched_fields.contains(&"author_username") {
                matched_fields.push("author_username");
            }
        }

        if token_hit {
            matched_token_count += 1;
        }
    }

    if matched_token_count == 0 && matched_fields.is_empty() {
        return RelevanceResult {
            score: 0.0,
            matched: false,
            matched_fields: Vec::new(),
        };
    }

    // Coverage bonus: matching all tokens in multi-word query ranks much higher
    let coverage = matched_token_count as f64 / query_tokens.len() as f64;
    score += coverage * 40.0;

    // 3. Engagement & recency tie-breaker
    let engagement_raw = (likes_count.max(0) as f64 * 1.5) + (comments_count.max(0) as f64 * 2.5);
    let engagement_boost = engagement_raw.ln_1p() * 4.0;
    let recency_boost = (168.0 / (age_hours.max(1.0) + 24.0)).min(7.0);

    score += engagement_boost + recency_boost;

    RelevanceResult {
        score,
        matched: true,
        matched_fields,
    }
}

/// Chấm điểm độ liên quan của một bài viết/video dựa trên:
/// 1. Khớp chính xác cụm từ trong caption / hashtag / tác giả (ưu tiên cao nhất)
/// 2. Khớp từng từ khóa (có hỗ trợ tiếng Việt không dấu & số ít/nhiều tiếng Anh)
/// 3. Độ phủ từ khóa & tương tác + độ mới nhất (tie-breaker)
pub fn compute_post_relevance_score(
    raw_query: &str,
    content: &str,
    author_display_name: &str,
    author_username: &str,
    likes_count: i64,
    comments_count: i64,
    age_hours: f64,
) -> RelevanceResult {
    let query_norm = normalize_for_search(raw_query);
    if query_norm.is_empty() {
        return RelevanceResult {
            score: 0.0,
            matched: false,
            matched_fields: Vec::new(),
        };
    }
    let post = PreNormalizedPost::new(content, author_display_name, author_username);
    score_query_against_post(raw_query, &post, likes_count, comments_count, age_hours)
}

/// Tính điểm ưu tiên đề xuất (affinity boost) dựa trên danh sách từ khóa tìm kiếm gần đây
/// (sắp xếp từ mới nhất đến cũ hơn).
pub fn compute_keyword_affinity_boost(
    recent_keywords: &[String],
    content: &str,
    author_display_name: &str,
    author_username: &str,
) -> f64 {
    if recent_keywords.is_empty() {
        return 0.0;
    }

    let post = PreNormalizedPost::new(content, author_display_name, author_username);
    let mut best_boost = 0.0_f64;
    for (idx, kw) in recent_keywords.iter().enumerate() {
        let recency_weight = 1.0 / (1.0 + (idx as f64 * 0.35));
        let res = score_query_against_post(kw, &post, 0, 0, 24.0);
        if res.matched {
            let weighted = res.score * recency_weight;
            if weighted > best_boost {
                best_boost = weighted;
            }
        }
    }
    best_boost
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn vietnamese_accented_and_unaccented_match() {
        let norm_accented = normalize_for_search("Quân sự & Công nghệ #QuanSu");
        let norm_plain = normalize_for_search("quan su");
        assert_eq!(norm_accented, "quan su cong nghe quansu");
        assert_eq!(norm_plain, "quan su");

        let score = compute_post_relevance_score(
            "quan su",
            "Tin tức quân sự mới nhất hôm nay #QuanSu",
            "Minh Quân",
            "minhquan",
            10,
            2,
            3.0,
        );
        assert!(score.matched);
        assert!(score.score > 150.0);
        assert!(score.matched_fields.contains(&"content"));
        assert!(score.matched_fields.contains(&"hashtag"));
    }

    #[test]
    fn english_singular_plural_and_author_match() {
        let score = compute_post_relevance_score(
            "videos",
            "Amazing travel video in Da Nang",
            "Travel Channel",
            "@travel_vn",
            5,
            1,
            12.0,
        );
        assert!(score.matched);
        assert!(score.matched_fields.contains(&"content"));

        let author_score = compute_post_relevance_score(
            "travel_vn",
            "Sunset clip",
            "Travel Channel",
            "travel_vn",
            0,
            0,
            5.0,
        );
        assert!(author_score.matched);
        assert!(author_score.matched_fields.contains(&"author_username"));
    }
}
