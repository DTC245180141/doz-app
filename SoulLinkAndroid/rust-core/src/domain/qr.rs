use chrono::{Datelike, NaiveDate, Utc};

use crate::error::SoulLinkError;

/// Mã 63 tỉnh/thành hợp lệ trên số CCCD gắn chip Việt Nam (3 chữ số đầu).
const VALID_VN_PROVINCE_CODES: &[u16] = &[
    1, 2, 4, 6, 8, 10, 11, 12, 14, 15, 17, 19, 20, 22, 24, 25, 26, 27, 30, 31, 33, 34, 35, 36, 37,
    38, 40, 42, 44, 45, 46, 48, 49, 51, 52, 54, 56, 58, 60, 62, 64, 66, 67, 68, 70, 72, 74, 75, 77,
    79, 80, 82, 83, 84, 86, 87, 89, 91, 92, 93, 94, 95, 96,
];

/// Kết quả bóc tách và kiểm tra hợp lệ mã QR / số CCCD trên RAM.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ParsedCccdQr {
    pub is_valid: bool,
    pub cccd_number: String,
    pub old_cmnd: Option<String>,
    pub full_name: Option<String>,
    pub dob_formatted: Option<String>,
    pub birth_year: Option<i32>,
    pub gender: Option<String>,
    pub address: Option<String>,
    pub issue_date: Option<String>,
    pub error_reason: Option<String>,
}

/// Ma trận QR code chuẩn ISO/IEC 18004 (Mức sửa lỗi M, dữ liệu `size * size` bytes `0`/`1`).
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct QrMatrixRecord {
    pub size: u32,
    pub modules: Vec<u8>,
}

/// Kiểm tra và phân tích chuỗi QR của thẻ CCCD gắn chip Việt Nam ngay trên RAM:
/// `<12-digit CCCD>|<old CMND>|<full name>|<DDMMYYYY>|<Nam/Nữ>|<address>|<issue DDMMYYYY>`
pub fn parse_cccd_qr(raw_qr: &str) -> Result<ParsedCccdQr, SoulLinkError> {
    let trimmed = raw_qr.trim();
    if trimmed.is_empty() {
        return Err(SoulLinkError::InvalidInput {
            reason: "Dữ liệu mã QR CCCD trống".to_string(),
        });
    }

    let parts: Vec<&str> = trimmed.split('|').collect();
    if parts.len() < 5 {
        return Err(SoulLinkError::InvalidInput {
            reason: "Mã QR CCCD không đúng định dạng chuẩn gắn chip (thiếu trường phân cách '|')"
                .to_string(),
        });
    }

    let cccd_raw = parts.first().map(|s| s.trim()).unwrap_or("");
    let old_cmnd = parts
        .get(1)
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);
    let full_name = parts
        .get(2)
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);
    let dob_raw = parts.get(3).map(|s| s.trim()).unwrap_or("");
    let gender_raw = parts.get(4).map(|s| s.trim()).unwrap_or("");
    let address = parts
        .get(5)
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);
    let issue_raw = parts.get(6).map(|s| s.trim()).unwrap_or("");

    let mut birth_year_hint: Option<i32> = None;
    let mut dob_formatted: Option<String> = None;
    if !dob_raw.is_empty() {
        if dob_raw.len() != 8 || !dob_raw.bytes().all(|b| b.is_ascii_digit()) {
            return Err(SoulLinkError::InvalidInput {
                reason: "Ngày sinh trong mã QR CCCD không hợp lệ (cần DDMMYYYY)".to_string(),
            });
        }
        let day: u32 = dob_raw[0..2]
            .parse()
            .map_err(|_| SoulLinkError::InvalidInput {
                reason: "Ngày sinh QR không hợp lệ".to_string(),
            })?;
        let month: u32 = dob_raw[2..4]
            .parse()
            .map_err(|_| SoulLinkError::InvalidInput {
                reason: "Tháng sinh QR không hợp lệ".to_string(),
            })?;
        let year: i32 = dob_raw[4..8]
            .parse()
            .map_err(|_| SoulLinkError::InvalidInput {
                reason: "Năm sinh QR không hợp lệ".to_string(),
            })?;
        if NaiveDate::from_ymd_opt(year, month, day).is_none() {
            return Err(SoulLinkError::InvalidInput {
                reason: "Ngày tháng năm sinh trong mã QR CCCD không tồn tại".to_string(),
            });
        }
        birth_year_hint = Some(year);
        dob_formatted = Some(format!("{day:02}/{month:02}/{year:04}"));
    }

    let mut expected_is_female: Option<bool> = None;
    let gender_normalized = if !gender_raw.is_empty() {
        let lower = gender_raw.to_lowercase();
        if lower == "nam" || lower == "male" {
            expected_is_female = Some(false);
            Some("Nam".to_string())
        } else if lower == "nữ" || lower == "nu" || lower == "female" {
            expected_is_female = Some(true);
            Some("Nữ".to_string())
        } else {
            Some(gender_raw.to_string())
        }
    } else {
        None
    };

    let issue_date = if issue_raw.len() == 8 && issue_raw.bytes().all(|b| b.is_ascii_digit()) {
        Some(format!(
            "{}/{}/{}",
            &issue_raw[0..2],
            &issue_raw[2..4],
            &issue_raw[4..8]
        ))
    } else if !issue_raw.is_empty() {
        Some(issue_raw.to_string())
    } else {
        None
    };

    let validated = validate_cccd_components(cccd_raw, birth_year_hint, expected_is_female)?;

    Ok(ParsedCccdQr {
        is_valid: true,
        cccd_number: validated.cccd_number,
        old_cmnd,
        full_name,
        dob_formatted,
        birth_year: Some(validated.birth_year),
        gender: gender_normalized.or_else(|| {
            Some(if validated.is_female {
                "Nữ".to_string()
            } else {
                "Nam".to_string()
            })
        }),
        address,
        issue_date,
        error_reason: None,
    })
}

/// Kiểm tra số CCCD 12 chữ số khi nhập thủ công (tùy chọn đối chiếu năm sinh).
pub fn validate_manual_cccd(
    cccd_number: &str,
    birth_year_hint: Option<i32>,
) -> Result<ParsedCccdQr, SoulLinkError> {
    let validated = validate_cccd_components(cccd_number, birth_year_hint, None)?;
    Ok(ParsedCccdQr {
        is_valid: true,
        cccd_number: validated.cccd_number,
        old_cmnd: None,
        full_name: None,
        dob_formatted: None,
        birth_year: Some(validated.birth_year),
        gender: Some(if validated.is_female {
            "Nữ".to_string()
        } else {
            "Nam".to_string()
        }),
        address: None,
        issue_date: None,
        error_reason: None,
    })
}

struct ValidatedCccdParts {
    cccd_number: String,
    birth_year: i32,
    is_female: bool,
}

fn validate_cccd_components(
    raw_number: &str,
    birth_year_hint: Option<i32>,
    expected_is_female: Option<bool>,
) -> Result<ValidatedCccdParts, SoulLinkError> {
    let trimmed = raw_number.trim();
    if trimmed.len() != 12 || !trimmed.bytes().all(|b| b.is_ascii_digit()) {
        return Err(SoulLinkError::InvalidInput {
            reason: "Số CCCD phải gồm đúng 12 chữ số".to_string(),
        });
    }

    let province_code: u16 = trimmed[0..3].parse().map_err(|_| SoulLinkError::InvalidInput {
        reason: "Mã tỉnh/thành trên CCCD không hợp lệ".to_string(),
    })?;
    if !VALID_VN_PROVINCE_CODES.contains(&province_code) {
        return Err(SoulLinkError::InvalidInput {
            reason: "Mã tỉnh/thành trên CCCD không thuộc danh mục hợp lệ".to_string(),
        });
    }

    let century_gender_digit: u8 =
        trimmed[3..4].parse().map_err(|_| SoulLinkError::InvalidInput {
            reason: "Mã thế kỷ/giới tính CCCD không hợp lệ".to_string(),
        })?;
    let (century_base, is_female) = match century_gender_digit {
        0 => (1900_i32, false),
        1 => (1900_i32, true),
        2 => (2000_i32, false),
        3 => (2000_i32, true),
        _ => {
            return Err(SoulLinkError::InvalidInput {
                reason: "Mã thế kỷ/giới tính (chữ số thứ 4) trên CCCD không hợp lệ".to_string(),
            });
        }
    };

    if let Some(qr_female) = expected_is_female
        && qr_female != is_female
    {
        return Err(SoulLinkError::InvalidInput {
            reason: "Thông tin giới tính trong QR không khớp với mã số CCCD".to_string(),
        });
    }

    let yy: i32 = trimmed[4..6].parse().map_err(|_| SoulLinkError::InvalidInput {
        reason: "Mã năm sinh trên CCCD không hợp lệ".to_string(),
    })?;
    let cccd_birth_year = century_base + yy;
    let current_year = Utc::now().year();

    if cccd_birth_year < 1900 || cccd_birth_year > current_year {
        return Err(SoulLinkError::InvalidInput {
            reason: "Năm sinh suy ra từ CCCD không hợp lệ".to_string(),
        });
    }
    if current_year - cccd_birth_year < 13 {
        return Err(SoulLinkError::InvalidInput {
            reason: "Chủ thẻ CCCD phải từ 13 tuổi trở lên".to_string(),
        });
    }

    if let Some(hint_year) = birth_year_hint
        && hint_year != cccd_birth_year
    {
        return Err(SoulLinkError::InvalidInput {
            reason: "Năm sinh không khớp với mã năm sinh trên số CCCD".to_string(),
        });
    }

    Ok(ValidatedCccdParts {
        cccd_number: trimmed.to_string(),
        birth_year: cccd_birth_year,
        is_female,
    })
}

/// Chuẩn hóa mã QR hoặc liên kết mời kết bạn (`soullink://add?...`, URL, `@username`, UUID).
pub fn normalize_qr_invite_payload(raw_qr: &str) -> Result<String, SoulLinkError> {
    let clean = raw_qr.trim();
    if clean.is_empty() {
        return Err(SoulLinkError::InvalidInput {
            reason: "Mã QR hoặc liên kết không được để trống".to_string(),
        });
    }
    if let Some(query_idx) = clean.find("token=") {
        let rest = &clean[query_idx + 6..];
        let token = rest.split('&').next().unwrap_or("").trim();
        if !token.is_empty() {
            return Ok(clean.to_string());
        }
    }
    if let Some(u_idx) = clean.find("u=") {
        let rest = &clean[u_idx + 2..];
        let handle = rest.split('&').next().unwrap_or("").trim();
        if !handle.is_empty() {
            return Ok(clean.to_string());
        }
    }
    Ok(clean.to_string())
}

// =========================================================================
// ISO/IEC 18004 QR Code Matrix Generator (Byte Mode, Error Correction M)
// =========================================================================

#[derive(Clone, Copy)]
struct VersionSpec {
    version: usize,
    size: usize,
    total_data_bytes: usize,
    ec_bytes_per_block: usize,
    num_blocks: usize,
    align_centers: &'static [usize],
}

const VERSIONS_EC_M: &[VersionSpec] = &[
    VersionSpec {
        version: 1,
        size: 21,
        total_data_bytes: 16,
        ec_bytes_per_block: 10,
        num_blocks: 1,
        align_centers: &[],
    },
    VersionSpec {
        version: 2,
        size: 25,
        total_data_bytes: 28,
        ec_bytes_per_block: 16,
        num_blocks: 1,
        align_centers: &[6, 18],
    },
    VersionSpec {
        version: 3,
        size: 29,
        total_data_bytes: 44,
        ec_bytes_per_block: 26,
        num_blocks: 1,
        align_centers: &[6, 22],
    },
    VersionSpec {
        version: 4,
        size: 33,
        total_data_bytes: 64,
        ec_bytes_per_block: 18,
        num_blocks: 2,
        align_centers: &[6, 26],
    },
    VersionSpec {
        version: 5,
        size: 37,
        total_data_bytes: 86,
        ec_bytes_per_block: 24,
        num_blocks: 2,
        align_centers: &[6, 30],
    },
    VersionSpec {
        version: 6,
        size: 41,
        total_data_bytes: 108,
        ec_bytes_per_block: 16,
        num_blocks: 4,
        align_centers: &[6, 34],
    },
    VersionSpec {
        version: 7,
        size: 45,
        total_data_bytes: 124,
        ec_bytes_per_block: 18,
        num_blocks: 4,
        align_centers: &[6, 22, 38],
    },
    VersionSpec {
        version: 8,
        size: 49,
        total_data_bytes: 152,
        ec_bytes_per_block: 22,
        num_blocks: 4,
        align_centers: &[6, 24, 42],
    },
    VersionSpec {
        version: 9,
        size: 53,
        total_data_bytes: 180,
        ec_bytes_per_block: 22,
        num_blocks: 5,
        align_centers: &[6, 26, 46],
    },
];

/// Tạo ma trận QR Byte-mode (mức sửa lỗi M) cho mọi thiết bị (Android & iOS).
#[uniffi::export]
pub fn generate_qr_matrix_shared(text: String) -> Result<QrMatrixRecord, SoulLinkError> {
    generate_qr_matrix(&text)
}

/// Tạo ma trận QR Byte-mode (mức sửa lỗi M) cho mọi thiết bị (Android & iOS).
pub fn generate_qr_matrix(text: &str) -> Result<QrMatrixRecord, SoulLinkError> {
    let payload = text.as_bytes();
    if payload.is_empty() {
        return Err(SoulLinkError::InvalidInput {
            reason: "Nội dung mã QR không được để trống".to_string(),
        });
    }

    let spec = VERSIONS_EC_M
        .iter()
        .find(|spec| payload.len() + 2 <= spec.total_data_bytes)
        .ok_or_else(|| SoulLinkError::InvalidInput {
            reason: format!(
                "Nội dung mã QR vượt quá giới hạn tối đa ({} bytes > 178 bytes)",
                payload.len()
            ),
        })?;

    let data_codewords = build_data_codewords(payload, spec)?;
    let full_codewords = interleave_with_ec(&data_codewords, spec);
    let bit_stream = to_bit_stream(&full_codewords);

    let size = spec.size;
    let mut best_grid: Option<Vec<bool>> = None;
    let mut best_penalty = i32::MAX;

    for mask in 0..8usize {
        let mut grid = vec![false; size * size];
        let mut is_function = vec![false; size * size];

        draw_finder_pattern(&mut grid, &mut is_function, size, 0, 0);
        draw_finder_pattern(&mut grid, &mut is_function, size, 0, size - 7);
        draw_finder_pattern(&mut grid, &mut is_function, size, size - 7, 0);
        draw_alignment_patterns(&mut grid, &mut is_function, size, spec.align_centers);
        draw_timing_and_format_placeholders(&mut grid, &mut is_function, size);
        if spec.version >= 7 {
            draw_version_info(&mut grid, &mut is_function, size, spec.version);
        }
        place_codewords(&mut grid, &is_function, size, &bit_stream, mask);
        draw_format_bits(&mut grid, size, 0, mask); // EC level M = 00

        let penalty = compute_penalty_score(&grid, size);
        if penalty < best_penalty {
            best_penalty = penalty;
            best_grid = Some(grid);
        }
    }

    let chosen = best_grid.ok_or_else(|| SoulLinkError::Crypto {
        reason: "Không thể dựng ma trận QR".to_string(),
    })?;

    Ok(QrMatrixRecord {
        size: size as u32,
        modules: chosen.into_iter().map(u8::from).collect(),
    })
}

fn build_data_codewords(payload: &[u8], spec: &VersionSpec) -> Result<Vec<u8>, SoulLinkError> {
    let total_bits = spec.total_data_bytes * 8;
    let mut bits = Vec::with_capacity(total_bits);

    let push_bits = |buf: &mut Vec<u8>, value: u32, count: usize| {
        for shift in (0..count).rev() {
            buf.push(((value >> shift) & 1) as u8);
        }
    };

    // Byte mode indicator = 0100, count = 8 bits for versions 1..=9
    push_bits(&mut bits, 0b0100, 4);
    let len_u32 = u32::try_from(payload.len()).map_err(|_| SoulLinkError::InvalidInput {
        reason: "Độ dài mã QR vượt quá giới hạn".to_string(),
    })?;
    push_bits(&mut bits, len_u32, 8);
    for &b in payload {
        push_bits(&mut bits, u32::from(b), 8);
    }

    let terminator_len = 4usize.min(total_bits.saturating_sub(bits.len()));
    bits.resize(bits.len() + terminator_len, 0);
    while !bits.len().is_multiple_of(8) {
        bits.push(0);
    }
    let mut pad_index = 0usize;
    while bits.len() < total_bits {
        push_bits(
            &mut bits,
            if pad_index.is_multiple_of(2) { 0xEC } else { 0x11 },
            8,
        );
        pad_index += 1;
    }

    let mut out = Vec::with_capacity(spec.total_data_bytes);
    for i in 0..spec.total_data_bytes {
        let mut byte_val = 0u8;
        for b in 0..8 {
            byte_val = (byte_val << 1) | bits.get(i * 8 + b).copied().unwrap_or(0);
        }
        out.push(byte_val);
    }
    Ok(out)
}

fn interleave_with_ec(data: &[u8], spec: &VersionSpec) -> Vec<u8> {
    let num_blocks = spec.num_blocks;
    let base_len = spec.total_data_bytes / num_blocks;
    let remainder = spec.total_data_bytes % num_blocks;
    let ec_len = spec.ec_bytes_per_block;
    let poly = rs_generator_poly(ec_len);

    let mut data_blocks: Vec<&[u8]> = Vec::with_capacity(num_blocks);
    let mut cursor = 0usize;
    for b in 0..num_blocks {
        // ISO/IEC 18004: trailing blocks get +1 byte when total_data_bytes isn't evenly divisible
        let block_len = if b >= num_blocks - remainder {
            base_len + 1
        } else {
            base_len
        };
        let end = (cursor + block_len).min(data.len());
        data_blocks.push(&data[cursor..end]);
        cursor = end;
    }

    let ec_blocks: Vec<Vec<u8>> = data_blocks
        .iter()
        .map(|block| rs_compute_remainder(block, &poly, ec_len))
        .collect();

    let mut result = Vec::with_capacity(spec.total_data_bytes + num_blocks * ec_len);
    let max_data_len = data_blocks.iter().map(|b| b.len()).max().unwrap_or(0);
    for i in 0..max_data_len {
        for block in &data_blocks {
            if let Some(&byte) = block.get(i) {
                result.push(byte);
            }
        }
    }
    for i in 0..ec_len {
        for ec_block in &ec_blocks {
            if let Some(&byte) = ec_block.get(i) {
                result.push(byte);
            }
        }
    }
    result
}

fn to_bit_stream(bytes: &[u8]) -> Vec<bool> {
    let mut bits = Vec::with_capacity(bytes.len() * 8);
    for &b in bytes {
        for shift in (0..8).rev() {
            bits.push(((b >> shift) & 1) == 1);
        }
    }
    bits
}

fn set_module(grid: &mut [bool], is_function: &mut [bool], size: usize, x: usize, y: usize, dark: bool) {
    if x < size && y < size {
        let idx = y * size + x;
        grid[idx] = dark;
        is_function[idx] = true;
    }
}

fn draw_finder_pattern(
    grid: &mut [bool],
    is_function: &mut [bool],
    size: usize,
    top_row: usize,
    left_col: usize,
) {
    for dy in -1isize..=7isize {
        for dx in -1isize..=7isize {
            let xx = left_col as isize + dx;
            let yy = top_row as isize + dy;
            if xx < 0 || yy < 0 || xx >= size as isize || yy >= size as isize {
                continue;
            }
            let dark = if !(0..=6).contains(&dx) || !(0..=6).contains(&dy) {
                false
            } else {
                dx == 0
                    || dx == 6
                    || dy == 0
                    || dy == 6
                    || ((2..=4).contains(&dx) && (2..=4).contains(&dy))
            };
            set_module(grid, is_function, size, xx as usize, yy as usize, dark);
        }
    }
}

fn draw_alignment_patterns(
    grid: &mut [bool],
    is_function: &mut [bool],
    size: usize,
    centers: &[usize],
) {
    if centers.is_empty() {
        return;
    }
    for &cy in centers {
        for &cx in centers {
            let in_top_left = cx <= 8 && cy <= 8;
            let in_top_right = cx >= size - 9 && cy <= 8;
            let in_bottom_left = cx <= 8 && cy >= size - 9;
            if in_top_left || in_top_right || in_bottom_left {
                continue;
            }
            for dy in -2isize..=2isize {
                for dx in -2isize..=2isize {
                    let dist = dx.abs().max(dy.abs());
                    let dark = dist == 2 || dist == 0;
                    set_module(
                        grid,
                        is_function,
                        size,
                        (cx as isize + dx) as usize,
                        (cy as isize + dy) as usize,
                        dark,
                    );
                }
            }
        }
    }
}

fn draw_timing_and_format_placeholders(grid: &mut [bool], is_function: &mut [bool], size: usize) {
    for i in 8..(size - 8) {
        let dark = i.is_multiple_of(2);
        if !is_function[6 * size + i] {
            set_module(grid, is_function, size, i, 6, dark);
        }
        if !is_function[i * size + 6] {
            set_module(grid, is_function, size, 6, i, dark);
        }
    }

    for i in 0..=8 {
        if i != 6 {
            set_module(grid, is_function, size, i, 8, false);
            set_module(grid, is_function, size, 8, i, false);
        }
    }
    for i in (size - 8)..size {
        set_module(grid, is_function, size, i, 8, false);
    }
    for i in (size - 7)..size {
        set_module(grid, is_function, size, 8, i, false);
    }
    set_module(grid, is_function, size, 8, size - 8, true); // Dark module
}

fn draw_version_info(grid: &mut [bool], is_function: &mut [bool], size: usize, version: usize) {
    let mut rem = (version as u32) << 12;
    let generator_poly = 0x1F25u32;
    for shift in (12..=17).rev() {
        if ((rem >> shift) & 1) != 0 {
            rem ^= generator_poly << (shift - 12);
        }
    }
    let bits = ((version as u32) << 12) | rem;
    for i in 0..18usize {
        let bit = ((bits >> i) & 1) == 1;
        let a = size - 11 + (i % 3);
        let b = i / 3;
        set_module(grid, is_function, size, a, b, bit);
        set_module(grid, is_function, size, b, a, bit);
    }
}

fn draw_format_bits(grid: &mut [bool], size: usize, ec_bits: usize, mask: usize) {
    let data = (ec_bits << 3) | mask;
    let mut rem = data << 10;
    for i in (0..5).rev() {
        if ((rem >> (i + 10)) & 1) != 0 {
            rem ^= 0x537 << i;
        }
    }
    let bits = ((data << 10) | rem) ^ 0x5412;

    let mut set_dark = |x: usize, y: usize, dark: bool| {
        if x < size && y < size {
            grid[y * size + x] = dark;
        }
    };

    for i in 0..15usize {
        let dark = ((bits >> i) & 1) == 1;
        if i < 6 {
            set_dark(8, i, dark);
        } else if i < 8 {
            set_dark(8, i + 1, dark);
        } else {
            set_dark(8, size - 15 + i, dark);
        }

        if i < 8 {
            set_dark(size - 1 - i, 8, dark);
        } else if i < 9 {
            set_dark(15 - i, 8, dark);
        } else {
            set_dark(14 - i, 8, dark);
        }
    }
    set_dark(8, size - 8, true);
}

fn mask_condition(mask: usize, x: usize, y: usize) -> bool {
    match mask {
        0 => (x + y).is_multiple_of(2),
        1 => y.is_multiple_of(2),
        2 => x.is_multiple_of(3),
        3 => (x + y).is_multiple_of(3),
        4 => (y / 2 + x / 3).is_multiple_of(2),
        5 => (x * y) % 2 + (x * y) % 3 == 0,
        6 => ((x * y) % 2 + (x * y) % 3).is_multiple_of(2),
        _ => ((x + y) % 2 + (x * y) % 3).is_multiple_of(2),
    }
}

fn place_codewords(
    grid: &mut [bool],
    is_function: &[bool],
    size: usize,
    bits: &[bool],
    mask: usize,
) {
    let mut bit_idx = 0usize;
    let mut right = (size as isize) - 1;
    let mut upward = true;

    while right >= 1 {
        if right == 6 {
            right -= 1;
        }
        let mut step = 0isize;
        while step < size as isize {
            let y = if upward {
                (size as isize) - 1 - step
            } else {
                step
            };
            for j in 0..2isize {
                let x = right - j;
                if x < 0 || y < 0 {
                    continue;
                }
                let xu = x as usize;
                let yu = y as usize;
                let idx = yu * size + xu;
                if !is_function[idx] {
                    let bit = bit_idx < bits.len() && bits[bit_idx];
                    bit_idx += 1;
                    grid[idx] = bit ^ mask_condition(mask, xu, yu);
                }
            }
            step += 1;
        }
        upward = !upward;
        right -= 2;
    }
}

fn compute_penalty_score(grid: &[bool], size: usize) -> i32 {
    let mut penalty = 0i32;

    // N1: 5+ consecutive same-color modules in rows/columns
    for r in 0..size {
        let mut run_color = grid[r * size];
        let mut run_len = 1i32;
        for c in 1..size {
            if grid[r * size + c] == run_color {
                run_len += 1;
                if run_len == 5 {
                    penalty += 3;
                } else if run_len > 5 {
                    penalty += 1;
                }
            } else {
                run_color = grid[r * size + c];
                run_len = 1;
            }
        }
    }
    for c in 0..size {
        let mut run_color = grid[c];
        let mut run_len = 1i32;
        for r in 1..size {
            if grid[r * size + c] == run_color {
                run_len += 1;
                if run_len == 5 {
                    penalty += 3;
                } else if run_len > 5 {
                    penalty += 1;
                }
            } else {
                run_color = grid[r * size + c];
                run_len = 1;
            }
        }
    }

    // N2: 2x2 blocks of same color
    for r in 0..(size - 1) {
        for c in 0..(size - 1) {
            let color = grid[r * size + c];
            if grid[r * size + c + 1] == color
                && grid[(r + 1) * size + c] == color
                && grid[(r + 1) * size + c + 1] == color
            {
                penalty += 3;
            }
        }
    }

    // N3: 1:1:3:1:1 finder-like ratio pattern
    for r in 0..size {
        let row_offset = r * size;
        for c in 0..size {
            if c + 11 <= size
                && grid[row_offset + c]
                && !grid[row_offset + c + 1]
                && grid[row_offset + c + 2]
                && grid[row_offset + c + 3]
                && grid[row_offset + c + 4]
                && !grid[row_offset + c + 5]
                && grid[row_offset + c + 6]
                && !grid[row_offset + c + 7]
                && !grid[row_offset + c + 8]
                && !grid[row_offset + c + 9]
                && !grid[row_offset + c + 10]
            {
                penalty += 40;
            }
            if c + 11 <= size
                && !grid[row_offset + c]
                && !grid[row_offset + c + 1]
                && !grid[row_offset + c + 2]
                && !grid[row_offset + c + 3]
                && grid[row_offset + c + 4]
                && !grid[row_offset + c + 5]
                && grid[row_offset + c + 6]
                && grid[row_offset + c + 7]
                && grid[row_offset + c + 8]
                && !grid[row_offset + c + 9]
                && grid[row_offset + c + 10]
            {
                penalty += 40;
            }
            if r + 11 <= size
                && grid[r * size + c]
                && !grid[(r + 1) * size + c]
                && grid[(r + 2) * size + c]
                && grid[(r + 3) * size + c]
                && grid[(r + 4) * size + c]
                && !grid[(r + 5) * size + c]
                && grid[(r + 6) * size + c]
                && !grid[(r + 7) * size + c]
                && !grid[(r + 8) * size + c]
                && !grid[(r + 9) * size + c]
                && !grid[(r + 10) * size + c]
            {
                penalty += 40;
            }
            if r + 11 <= size
                && !grid[r * size + c]
                && !grid[(r + 1) * size + c]
                && !grid[(r + 2) * size + c]
                && !grid[(r + 3) * size + c]
                && grid[(r + 4) * size + c]
                && !grid[(r + 5) * size + c]
                && grid[(r + 6) * size + c]
                && grid[(r + 7) * size + c]
                && grid[(r + 8) * size + c]
                && !grid[(r + 9) * size + c]
                && grid[(r + 10) * size + c]
            {
                penalty += 40;
            }
        }
    }

    // N4: dark module balance vs 50%
    let dark_count = grid.iter().filter(|&&b| b).count() as i32;
    let total = (size * size) as i32;
    let k = ((dark_count * 100 / total - 50).abs()) / 5;
    penalty += k * 10;

    penalty
}

fn rs_generator_poly(degree: usize) -> Vec<u8> {
    let mut poly = vec![1u8];
    for i in 0..degree {
        let factor = gf_pow_alpha(i);
        let mut next = vec![0u8; poly.len() + 1];
        for (j, &coeff) in poly.iter().enumerate() {
            next[j] ^= coeff;
            next[j + 1] ^= gf_mul(coeff, factor);
        }
        poly = next;
    }
    poly
}

fn rs_compute_remainder(data: &[u8], poly: &[u8], ec_len: usize) -> Vec<u8> {
    let mut rem = vec![0u8; ec_len];
    for &byte in data {
        let factor = byte ^ rem[0];
        rem.copy_within(1.., 0);
        rem[ec_len - 1] = 0;
        for (i, coeff) in poly.iter().skip(1).take(ec_len).enumerate() {
            rem[i] ^= gf_mul(*coeff, factor);
        }
    }
    rem
}

fn gf_mul(a: u8, b: u8) -> u8 {
    let mut x = a;
    let mut y = b;
    let mut r = 0u8;
    while y > 0 {
        if (y & 1) != 0 {
            r ^= x;
        }
        y >>= 1;
        let carry = (x & 0x80) != 0;
        x <<= 1;
        if carry {
            x ^= 0x1D; // primitive polynomial x^8 + x^4 + x^3 + x^2 + 1
        }
    }
    r
}

fn gf_pow_alpha(exp: usize) -> u8 {
    let mut v = 1u8;
    for _ in 0..exp {
        v = gf_mul(v, 2);
    }
    v
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_valid_chip_cccd_qr_on_ram() {
        let qr = "079098001234|025123456|NGUYEN VAN AN|15051998|Nam|123 Le Loi, Quan 1, TP HCM|10052021";
        let parsed = parse_cccd_qr(qr).expect("valid CCCD QR");
        assert!(parsed.is_valid);
        assert_eq!(parsed.cccd_number, "079098001234");
        assert_eq!(parsed.birth_year, Some(1998));
        assert_eq!(parsed.dob_formatted.as_deref(), Some("15/05/1998"));
        assert_eq!(parsed.gender.as_deref(), Some("Nam"));
    }

    #[test]
    fn rejects_cccd_with_gender_mismatch_or_bad_province() {
        let bad_gender = "079098001234|025|TEST|15051998|Nữ|HN|10052021";
        assert!(parse_cccd_qr(bad_gender).is_err());

        let bad_province = "099098001234|025|TEST|15051998|Nam|HN|10052021";
        assert!(parse_cccd_qr(bad_province).is_err());
    }

    #[test]
    fn generates_qr_matrix_versions_and_valid_finder_corners() {
        let invite = "soullink://add?u=minhan&token=abcdef1234567890";
        let mat = generate_qr_matrix(invite).expect("valid QR matrix");
        assert!(mat.size >= 29);
        assert_eq!(mat.modules.len(), (mat.size * mat.size) as usize);
        // Top-left finder corner (0,0) and inner core (3,3) must be dark (1)
        assert_eq!(mat.modules[0], 1);
        assert_eq!(mat.modules[(3 * mat.size + 3) as usize], 1);
        // Separator around top-left finder at (7,0) must be light (0)
        assert_eq!(mat.modules[7], 0);
    }

    #[test]
    fn generates_version_7_with_version_info_bits() {
        let long_payload = "https://soullink.example/invite/verylongtoken-0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ01234567890123456789";
        let mat = generate_qr_matrix(long_payload).expect("version >= 7 QR");
        assert!(mat.size >= 45);
        assert_eq!(mat.modules.len(), (mat.size * mat.size) as usize);
    }
}
