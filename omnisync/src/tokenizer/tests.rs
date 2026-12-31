use super::*;

/// The model bundle's `tokens.tsv` (CC BY 4.0, see tests/data/NOTICE).
const TOKENS: &str = include_str!("../../tests/data/tokens.tsv");
/// 400 words of the Jekyll & Hyde fixture and the ids NeMo's own
/// SentencePiece tokenizer gives them, written once with `sentencepiece`.
const REFERENCE: &str = include_str!("../../tests/data/tokenizer_reference.tsv");

#[test]
fn tokenize_matches_reference_segmentation_for_fixture_words() {
    let tok = Tokenizer::parse_tsv(TOKENS).expect("tokens.tsv parses");
    assert_eq!(tok.len(), 1024);
    let mut checked = 0;
    for line in REFERENCE.lines() {
        let (word, ids) = line.split_once('\t').expect("word<TAB>ids");
        let want: Vec<u32> = ids.split(' ').map(|i| i.parse().expect("id")).collect();
        assert_eq!(tok.encode_word(word), want, "segmentation of {word:?}");
        checked += 1;
    }
    assert_eq!(checked, 400);
}

#[test]
fn tokenize_drops_characters_outside_the_vocabulary() {
    let tok = Tokenizer::parse_tsv(TOKENS).expect("tokens.tsv parses");
    let plain = tok.encode_word("cafe");
    assert_eq!(tok.encode_word("caf\u{e9}"), tok.encode_word("caf"));
    assert_eq!(
        tok.encode_word("ca#fe"),
        plain,
        "the unknown `#` is dropped, not <unk>"
    );
    assert!(!tok.encode_word("ca#fe").contains(&0));
}

#[test]
fn parse_tsv_rejects_a_row_without_a_score() {
    assert!(matches!(
        Tokenizer::parse_tsv("<unk>\t0\tunknown\n\u{2581}the\n"),
        Err(OmnisyncError::ModelMissing(_))
    ));
}
