use super::*;

fn asks(queries: &[String], query: &str) -> bool {
    queries.iter().any(|q| q == query)
}

#[test]
fn search_queries_asks_the_full_then_the_short_title_when_the_title_has_a_subtitle() {
    assert_eq!(
        search_queries(
            "Moms on Call – Toddlers: 15 Months-4 Years",
            "Laura Hunter, RN"
        ),
        [
            "Moms on Call – Toddlers: 15 Months-4 Years",
            "Moms on Call",
            "Toddlers: 15 Months-4 Years",
            "Moms on Call Toddlers 15 Months 4 Years",
            "Moms on Call – Toddlers: 15 Months-IV Years",
            "Moms on Call Hunter",
        ]
    );
}

#[test]
fn search_queries_asks_a_plain_title_and_then_the_title_with_the_last_name() {
    assert_eq!(
        search_queries("Dracula", "Bram Stoker"),
        ["Dracula", "Dracula Stoker"]
    );
}

#[test]
fn search_queries_skips_a_tail_shorter_than_four_characters() {
    let queries = search_queries("Dune: II", "Frank Herbert");

    assert!(asks(&queries, "Dune"));
    assert!(!asks(&queries, "II"));
}

#[test]
fn search_queries_keeps_a_hyphenated_word_whole() {
    let hyphenated = search_queries("Spider-Man: Homecoming", "");
    let spaced = search_queries("Third Book - Reborn", "");

    assert!(asks(&hyphenated, "Spider-Man"));
    assert!(!asks(&hyphenated, "Spider"));
    assert!(asks(&spaced, "Third Book"));
    assert!(asks(&spaced, "Reborn"));
}

#[test]
fn search_queries_drops_bracketed_parts_and_punctuation() {
    let queries = search_queries("Wolf Hall (Reissue) [Booker Winner], A Novel!", "");

    assert!(asks(&queries, "Wolf Hall A Novel"));
}

#[test]
fn search_queries_swaps_roman_numerals_for_arabic_but_leaves_i_alone() {
    assert!(asks(&search_queries("Rocky II", ""), "Rocky 2"));
    assert!(asks(&search_queries("Book 3", ""), "Book III"));
    assert_eq!(search_queries("I Am Legend", ""), ["I Am Legend"]);
}

#[test]
fn search_queries_uses_the_last_name_without_credentials() {
    let walker = search_queries("Toddler Book", "Jennifer Walker RN BSN");
    let hunter = search_queries("Toddler Book", "Laura Hunter, RN");
    let doctor = search_queries("Toddler Book", "Pat Lee Ph.D.");

    assert_eq!(
        walker.last().map(String::as_str),
        Some("Toddler Book Walker")
    );
    assert!(!walker
        .iter()
        .any(|q| q.contains("RN") || q.contains("BSN") || q.contains("Jennifer")));
    assert_eq!(
        hunter.last().map(String::as_str),
        Some("Toddler Book Hunter")
    );
    assert_eq!(doctor.last().map(String::as_str), Some("Toddler Book Lee"));
}

#[test]
fn search_queries_skips_the_author_step_for_a_book_with_no_author() {
    assert_eq!(search_queries("Dracula", ""), ["Dracula"]);
    assert_eq!(search_queries("Dracula", "RN, BSN"), ["Dracula"]);
    assert_eq!(search_queries("Dracula", "RN BSN"), ["Dracula"]);
}

#[test]
fn search_queries_never_repeats_a_query_ignoring_case() {
    let queries = search_queries("Dune: DUNE", "");

    let asked_dune = queries.iter().filter(|q| q.eq_ignore_ascii_case("dune"));
    assert_eq!(asked_dune.collect::<Vec<_>>(), ["Dune"]);
}
