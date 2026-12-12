//! English number words: cardinals the way `num2words` writes them
//! (`one hundred and five`), ordinals, years as they are read
//! (`eighteen eighty six`) and digit-by-digit for anything too long to be
//! a quantity. Hyphens never appear: each spoken word is its own entry.

const ONES: [&str; 20] = [
    "zero",
    "one",
    "two",
    "three",
    "four",
    "five",
    "six",
    "seven",
    "eight",
    "nine",
    "ten",
    "eleven",
    "twelve",
    "thirteen",
    "fourteen",
    "fifteen",
    "sixteen",
    "seventeen",
    "eighteen",
    "nineteen",
];
const TENS: [&str; 10] = [
    "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety",
];
const SCALES: [&str; 5] = ["", "thousand", "million", "billion", "trillion"];

/// `n` in words: `1886` → `one thousand eight hundred and eighty six`.
pub fn cardinal(n: u64) -> Vec<String> {
    if n == 0 {
        return vec!["zero".into()];
    }
    let mut groups = Vec::new();
    let mut rest = n;
    while rest > 0 {
        groups.push(rest % 1000);
        rest /= 1000;
    }
    if groups.len() > SCALES.len() {
        return digits(&n.to_string());
    }
    let mut out = Vec::new();
    for (scale, &group) in groups.iter().enumerate().rev() {
        if group == 0 {
            continue;
        }
        if scale == 0 && group < 100 && !out.is_empty() {
            out.push("and".into());
        }
        out.extend(below_thousand(group));
        if scale > 0 {
            out.push(SCALES[scale].into());
        }
    }
    out
}

fn below_thousand(n: u64) -> Vec<String> {
    let mut out = Vec::new();
    let (hundreds, rest) = (n / 100, n % 100);
    if hundreds > 0 {
        out.push(ONES[hundreds as usize].to_string());
        out.push("hundred".into());
        if rest > 0 {
            out.push("and".into());
        }
    }
    if rest > 0 {
        out.extend(below_hundred(rest));
    }
    out
}

fn below_hundred(n: u64) -> Vec<String> {
    if n < 20 {
        return vec![ONES[n as usize].to_string()];
    }
    let mut out = vec![TENS[(n / 10) as usize].to_string()];
    if !n.is_multiple_of(10) {
        out.push(ONES[(n % 10) as usize].to_string());
    }
    out
}

/// `n` as an ordinal: `21` → `twenty first`.
pub fn ordinal(n: u64) -> Vec<String> {
    let mut words = cardinal(n);
    if let Some(last) = words.last_mut() {
        *last = match last.as_str() {
            "one" => "first".into(),
            "two" => "second".into(),
            "three" => "third".into(),
            "five" => "fifth".into(),
            "eight" => "eighth".into(),
            "nine" => "ninth".into(),
            "twelve" => "twelfth".into(),
            w if w.ends_with('y') => format!("{}ieth", &w[..w.len() - 1]),
            w => format!("{w}th"),
        };
    }
    words
}

/// A four-digit year as it is read: `1886` → `eighteen eighty six`,
/// `1905` → `nineteen oh five`, `1900` → `nineteen hundred`.
pub fn year(n: u64) -> Vec<String> {
    let (high, low) = (n / 100, n % 100);
    let mut out = below_hundred(high);
    match low {
        0 => out.push("hundred".into()),
        1..=9 => {
            out.push("oh".into());
            out.push(ONES[low as usize].into());
        }
        _ => out.extend(below_hundred(low)),
    }
    out
}

/// Each digit of `s` in words.
pub fn digits(s: &str) -> Vec<String> {
    s.chars()
        .filter_map(|c| c.to_digit(10))
        .map(|d| ONES[d as usize].to_string())
        .collect()
}
