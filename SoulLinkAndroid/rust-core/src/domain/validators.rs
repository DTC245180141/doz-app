pub fn normalize_phone(raw: &str) -> String {
    raw.trim().replace([' ', '-', '.'], "")
}

pub fn is_valid_phone_number(raw: &str) -> bool {
    let cleaned = normalize_phone(raw);
    if cleaned.is_empty() {
        return true;
    }
    let digits = if let Some(rest) = cleaned.strip_prefix("+84") {
        rest
    } else if let Some(rest) = cleaned.strip_prefix('0') {
        rest
    } else {
        return false;
    };
    (9..=10).contains(&digits.len()) && digits.bytes().all(|b| b.is_ascii_digit())
}

pub fn is_valid_email(raw: &str) -> bool {
    let cleaned = raw.trim();
    if cleaned.is_empty() {
        return true;
    }
    let Some((local, domain)) = cleaned.split_once('@') else {
        return false;
    };
    if local.is_empty() || domain.is_empty() || domain.contains('@') {
        return false;
    }
    let valid_local = local
        .bytes()
        .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'_' | b'%' | b'+' | b'-'));
    if !valid_local {
        return false;
    }
    let valid_domain = domain
        .bytes()
        .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'-'));
    if !valid_domain || domain.starts_with('.') || domain.ends_with('.') || domain.contains("..") {
        return false;
    }
    let Some((_, tld)) = domain.rsplit_once('.') else {
        return false;
    };
    tld.len() >= 2 && tld.bytes().all(|b| b.is_ascii_alphabetic())
}

#[uniffi::export]
pub fn normalize_phone_shared(raw: String) -> String {
    normalize_phone(&raw)
}

#[uniffi::export]
pub fn is_valid_phone_number_shared(raw: String) -> bool {
    is_valid_phone_number(&raw)
}

#[uniffi::export]
pub fn is_valid_email_shared(raw: String) -> bool {
    is_valid_email(&raw)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn phone_validation_handles_vn_formats() {
        assert_eq!(normalize_phone(" 0912-345.678 "), "0912345678");
        assert!(is_valid_phone_number(""));
        assert!(is_valid_phone_number("0912345678"));
        assert!(is_valid_phone_number("+84912345678"));
        assert!(is_valid_phone_number("01234567890"));
        assert!(!is_valid_phone_number("12345"));
        assert!(!is_valid_phone_number("09123abc78"));
    }

    #[test]
    fn email_validation_handles_standard_and_academic_domains() {
        assert!(is_valid_email(""));
        assert!(is_valid_email("ban@gmail.com"));
        assert!(is_valid_email("sv.k20+test@ictu.edu.vn"));
        assert!(!is_valid_email("missing-at.com"));
        assert!(!is_valid_email("a@b"));
        assert!(!is_valid_email("a@.com"));
        assert!(!is_valid_email("a@b..com"));
    }
}
