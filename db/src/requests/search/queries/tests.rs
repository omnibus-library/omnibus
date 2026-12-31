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

#[test]
fn search_queries_leaves_a_numeral_joined_by_a_hyphen_alone() {
    let queries = search_queries("Toddlers: 15 Months-4 Years", "");

    assert!(!queries.iter().any(|q| q.contains("IV")));
}

#[test]
fn search_queries_leaves_a_numeral_joined_by_a_dot_or_a_slash_alone() {
    let version = search_queries("Industry 4.0", "");
    let hours = search_queries("Open 24/7", "");

    assert!(!version.iter().any(|q| q.contains("IV")));
    assert!(!hours.iter().any(|q| q.contains("VII")));
}

#[test]
fn search_queries_swaps_a_numeral_beside_a_colon_or_a_bracket() {
    assert!(asks(
        &search_queries("Dune 2: Messiah", ""),
        "Dune II: Messiah"
    ));
    assert!(asks(
        &search_queries("Mystery (Book 2)", ""),
        "Mystery (Book II)"
    ));
    assert!(asks(&search_queries("Part III", ""), "Part 3"));
}

#[test]
fn search_queries_drops_dotted_and_mixed_case_credentials() {
    let karp = search_queries("Toddler Book", "Harvey Karp M.D.");
    let lee = search_queries("Toddler Book", "Pat Lee Ph.D");
    let psy = search_queries("Toddler Book", "Pat Lee PsyD");

    assert_eq!(karp.last().map(String::as_str), Some("Toddler Book Karp"));
    assert_eq!(lee.last().map(String::as_str), Some("Toddler Book Lee"));
    assert_eq!(psy.last().map(String::as_str), Some("Toddler Book Lee"));
}

#[test]
fn search_queries_drops_stacked_degrees_and_generational_suffixes() {
    let karp = search_queries("Toddler Book", "Harvey Karp MD FAAP");
    let smith = search_queries("Toddler Book", "John Smith III");

    assert_eq!(karp.last().map(String::as_str), Some("Toddler Book Karp"));
    assert_eq!(smith.last().map(String::as_str), Some("Toddler Book Smith"));
}

#[test]
fn search_queries_keeps_a_surname_that_spells_a_credential_in_another_case() {
    let do_ = search_queries("Toddler Book", "Anh Do");
    let ma = search_queries("Toddler Book", "Yo-Yo Ma");

    assert_eq!(do_.last().map(String::as_str), Some("Toddler Book Do"));
    assert_eq!(ma.last().map(String::as_str), Some("Toddler Book Ma"));
}

#[test]
fn search_queries_keeps_a_surname_written_in_capitals() {
    let king = search_queries("Toddler Book", "STEPHEN KING");
    let liu = search_queries("Toddler Book", "Ken LIU");
    let surname_first = search_queries("Toddler Book", "KING, Stephen");

    assert_eq!(king.last().map(String::as_str), Some("Toddler Book KING"));
    assert_eq!(liu.last().map(String::as_str), Some("Toddler Book LIU"));
    assert_eq!(
        surname_first.last().map(String::as_str),
        Some("Toddler Book KING")
    );
}

#[test]
fn search_queries_keeps_an_unspaced_en_dash_range_whole() {
    let queries = search_queries("Ages 3–5 Activity Book", "");

    assert!(!asks(&queries, "Ages 3"));
    assert!(asks(&queries, "Ages 3–5 Activity Book"));
}

#[test]
fn search_queries_cuts_at_an_unspaced_em_dash() {
    assert!(asks(&search_queries("Title—Subtitle", ""), "Title"));
}

#[test]
fn search_queries_keeps_combining_marks_when_dropping_punctuation() {
    let accented = search_queries("Les Mise\u{301}rables: Volume One", "");
    let devanagari = search_queries("निर्मला (Hindi)", "");

    assert!(asks(&accented, "Les Mise\u{301}rables Volume One"));
    assert!(asks(&devanagari, "निर्मला"));
}

mod short_title {
    use super::*;

    #[test]
    fn returns_the_part_before_the_earliest_subtitle_mark() {
        assert_eq!(
            short_title("Moms on Call – Toddlers: 15 Months-4 Years"),
            Some("Moms on Call")
        );
    }

    #[test]
    fn returns_none_when_the_title_has_no_subtitle_mark() {
        assert_eq!(short_title("Spider-Man"), None);
    }

    #[test]
    fn returns_none_when_the_part_before_the_mark_is_under_four_characters() {
        assert_eq!(short_title("Odd: Thomas"), None);
    }
}
