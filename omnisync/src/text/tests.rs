use super::*;

fn chars(s: &str) -> Vec<char> {
    s.chars().collect()
}

fn texts(s: &str) -> Vec<String> {
    let c = chars(s);
    sentences(&c, 0..c.len())
        .into_iter()
        .map(|x| c[x.start..x.end].iter().collect())
        .collect()
}

fn spoken(w: &Word) -> String {
    w.spoken.join(" ")
}

#[test]
fn split_keeps_mr_and_dr_inside_a_sentence() {
    let got = texts(
        "Mr. Utterson the lawyer was a man of a rugged countenance. He met Dr. Jekyll \
         and Mr. Hyde on St. Mary's road. “Did you ever remark that door?” he asked. \
         “It is connected,” said Mr. Enfield. J. Smith agreed!  Then they left. \
         SEARCH FOR MR. HYDE That evening.",
    );
    assert_eq!(
        got,
        vec![
            "Mr. Utterson the lawyer was a man of a rugged countenance.",
            "He met Dr. Jekyll and Mr. Hyde on St. Mary's road.",
            "“Did you ever remark that door?” he asked.",
            "“It is connected,” said Mr. Enfield.",
            "J. Smith agreed!",
            "Then they left.",
            "SEARCH FOR MR. HYDE That evening.",
        ]
    );
}

#[test]
fn split_caps_curly_quoted_dialogue_at_forty_words() {
    // Curly-quoted dialogue whose `?”` and `!”` are followed by lower-case
    // attributions never ends a sentence: 120 words with no break.
    let line = "“Did you ever remark that door?” he asked; and when his companion had \
                replied in the affirmative, “It is connected in my mind,” added he, \
                “with a very odd story!” ";
    let text = line.repeat(4);
    let c = chars(&text);
    let total = words(&c).len();
    let got = sentences(&c, 0..c.len());
    assert!(total > 2 * MAX_WORDS, "fixture too short: {total} words");
    assert!(
        got.len() >= 3,
        "expected a soft split, got {} sentences",
        got.len()
    );
    for s in &got {
        assert!(
            s.words.len() <= MAX_WORDS,
            "{} words in {:?}",
            s.words.len(),
            c[s.start..s.end].iter().collect::<String>()
        );
    }
    let covered: usize = got.iter().map(|s| s.words.len()).sum();
    assert_eq!(covered, total, "every word lands in exactly one sentence");
    // The cuts fall at clause marks, so no sentence starts mid-word.
    for s in &got[1..] {
        assert!(c[s.start - 1].is_whitespace() || ";:,—–".contains(c[s.start - 1]));
    }
}

#[test]
fn normalize_spells_numbers_and_maps_offsets_back() {
    let c = chars("In 1886, Mr. Hyde’s 3rd cheque for £1,250 cost 2.5 times—well-known.");
    let got = words(&c);
    let at = |w: &Word| c[w.offset..].iter().take(4).collect::<String>();
    let pairs: Vec<(String, String)> = got.iter().map(|w| (at(w), spoken(w))).collect();
    assert_eq!(
        pairs,
        vec![
            ("In 1".into(), "in".into()),
            ("1886".into(), "eighteen eighty six".into()),
            ("Mr. ".into(), "mister".into()),
            ("Hyde".into(), "hyde's".into()),
            ("3rd ".into(), "third".into()),
            ("cheq".into(), "cheque".into()),
            ("for ".into(), "for".into()),
            ("1,25".into(), "one thousand two hundred and fifty".into()),
            ("cost".into(), "cost".into()),
            ("2.5 ".into(), "two point five".into()),
            ("time".into(), "times".into()),
            ("well".into(), "well".into()),
            ("know".into(), "known".into()),
        ]
    );
    assert_eq!(got[1].offset, 3, "the year maps back to one original word");
}

#[test]
fn normalize_folds_accents_and_drops_symbols() {
    assert_eq!(
        spoken_words(" Café — naïve *** 'tis"),
        ["cafe", "naive", "tis"]
    );
}

#[test]
fn numbers_read_like_num2words() {
    assert_eq!(cardinal(101).join(" "), "one hundred and one");
    assert_eq!(cardinal(1001).join(" "), "one thousand and one");
    assert_eq!(cardinal(1100).join(" "), "one thousand one hundred");
    assert_eq!(cardinal(2_000_015).join(" "), "two million and fifteen");
    assert_eq!(ordinal(40).join(" "), "fortieth");
    assert_eq!(year(1905).join(" "), "nineteen oh five");
    assert_eq!(year(1900).join(" "), "nineteen hundred");
}
