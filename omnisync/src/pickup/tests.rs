use crate::search::Matrix;
use crate::tokenizer::{Piece, PieceKind};

use super::*;

/// `n` sentences of three words each, `<region>0` to `<region>{3n-1}`.
fn region(name: &str, n: usize) -> Vec<Vec<String>> {
    (0..n)
        .map(|k| (0..3).map(|w| format!("{name}{}", 3 * k + w)).collect())
        .collect()
}

/// The words of sentences `from..to`.
fn heard(text: &[Vec<String>], from: usize, to: usize) -> Vec<String> {
    text[from..to].concat()
}

fn tokenizer() -> Tokenizer {
    let piece = |p: &str| Piece {
        piece: p.to_string(),
        score: -1.0,
        kind: PieceKind::Normal,
    };
    Tokenizer::new(vec![piece("\u{2581}he"), piece("llo"), piece("\u{2581}w")])
}

#[test]
fn pick_up_searches_only_ahead_within_the_region() {
    let (tokenizer, text) = (tokenizer(), region("a", 12));
    let pick_up = PickUp::new(&tokenizer, &text);
    let back = heard(&text, 2, 5);
    assert_eq!(pick_up.best(&back, 1), Some(2), "ahead of sentence 1");
    assert_eq!(pick_up.best(&back, 4), None, "behind the stuck sentence");
    // A repeat of the stretch further on is found from past the first one.
    let twice = [text.clone(), text[2..5].to_vec()].concat();
    let pick_up = PickUp::new(&tokenizer, &twice);
    assert_eq!(pick_up.best(&back, 6), Some(12));
    // Text of the next region isn't in this region's index.
    let next = region("b", 12);
    assert_eq!(pick_up.best(&heard(&next, 2, 5), 0), None);
}

#[test]
fn pick_up_restarts_at_the_sentence_of_the_first_shared_ngram() {
    let (tokenizer, text) = (tokenizer(), region("a", 20));
    let pick_up = PickUp::new(&tokenizer, &text);
    // Misheard words around the stretch, and one inside it.
    let mut words = vec!["x".to_string(), "y".to_string()];
    words.extend(heard(&text, 9, 13));
    words[5] = "z".into();
    assert_eq!(pick_up.best(&words, 3), Some(9));
}

#[test]
fn greedy_decode_collapses_repeats_and_drops_blank_and_star() {
    // Columns: blank, "▁he", "llo", "▁w", star.
    let rows = [0, 1, 1, 0, 2, 4, 3, 3];
    let mut data = Vec::new();
    for top in rows {
        let mut row = vec![-9.0; 5];
        row[top] = -0.1;
        if top == 4 {
            row[0] = -1.0;
        }
        data.extend(row);
    }
    let em = Matrix { data, cols: 5 };
    let columns = greedy(&em, 0, em.frames(), 4);
    assert_eq!(columns, [1, 2, 3]);
    assert_eq!(detokenize(&tokenizer(), &columns), ["hello", "w"]);
}
