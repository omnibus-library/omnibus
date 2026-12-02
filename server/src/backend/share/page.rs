//! The HTML of the public review page: one self-contained document, its styles
//! (`page.css`) and script (`page.js`) inline, with the Open Graph tags a chat
//! app's link preview reads, since an unfurler runs no script. Every value is
//! escaped here except the review's body, which arrives already sanitized by the
//! journal pipeline.
//!
//! The page is the book page's stage carried outside the app: the cover's own
//! colours behind the book, which rests askew under the lamp; stars that land one
//! at a time; a ribbon marking the review; a burst of ribbons for a review of four
//! stars or more; the stoat looking over the top of the sheet. Under the sheet a
//! note the visitor can dismiss says Omnibus can be hosted and links to its site.
//! It reads without the script and holds still under reduced motion.

use std::fmt::Write as _;

/// How many characters of the review a link preview's description carries.
const EXCERPT_CHARS: usize = 200;

/// A review up to this many characters is set large, as the line someone would quote.
const SHORT_CHARS: usize = 140;

/// A review from this many characters opens on a drop cap.
const DROPCAP_CHARS: usize = 400;

/// The rating, in half stars, from which the page opens with a burst: four stars.
const BURST_HALF_STARS: i64 = 8;

/// Where a visitor can read about Omnibus and how to host it.
const SITE_URL: &str = "https://omnibus-library.github.io/omnibus/";

const STYLE: &str = include_str!("page.css");
const SCRIPT: &str = include_str!("page.js");

const FONTS: &str = "https://fonts.googleapis.com/css2?family=Cormorant+Garamond:ital,wght@0,400..700;1,400..700&amp;family=Instrument+Sans:ital,wght@0,400..700;1,400..700&amp;family=Space+Mono&amp;display=swap";

/// The five-point star the book page draws (`StarShape` in the web client).
const STAR: &str = "M12 2.8 14.8 8.6l6.3.9-4.6 4.4 1.1 6.3L12 17.2l-5.6 3 1.1-6.3-4.6-4.4 6.3-.9z";

/// The burst's pieces, as the book page scatters them when a book is finished
/// (`PIECES` in `HeroCover.tsx`): a shape, a tone and where it lands.
const PIECES: [(&str, &str, &str); 16] = [
    ("squiggle", "gold", "translate(214 24) rotate(12)"),
    ("ribbon", "accent", "translate(262 14) rotate(-24)"),
    ("ribbon", "cream", "translate(318 30) rotate(36)"),
    ("squiggle", "accent", "translate(352 46) rotate(-18)"),
    ("ribbon", "deep", "translate(34 128) rotate(-58)"),
    ("squiggle", "cream", "translate(18 222) rotate(84)"),
    ("ribbon", "accent", "translate(46 318) rotate(30)"),
    ("diamond", "gold", "translate(30 410)"),
    ("ribbon", "cream", "translate(394 112) rotate(22)"),
    ("squiggle", "accent", "translate(404 204) rotate(-62)"),
    ("ribbon", "gold", "translate(392 300) rotate(58)"),
    ("diamond", "deep", "translate(400 398)"),
    ("diamond", "accent", "translate(70 60)"),
    ("squiggle", "gold", "translate(120 452) rotate(20)"),
    ("ribbon", "accent", "translate(236 452) rotate(-14)"),
    ("squiggle", "cream", "translate(330 456) rotate(-20)"),
];

/// Everything the page shows, already decided by the handler.
pub(super) struct PageView<'a> {
    pub reviewer: &'a str,
    pub title: &'a str,
    pub authors: &'a str,
    /// The rating in half stars, from 1 to 10.
    pub half_stars: Option<i64>,
    /// The review's sanitized HTML, its images pointed at the share route.
    pub body_html: Option<&'a str>,
    /// The review's words on one line, spoilers veiled, for the preview.
    pub plain_text: Option<&'a str>,
    pub spoiler: bool,
    pub updated_at: i64,
    /// The page's own absolute address.
    pub page_url: &'a str,
    /// Whether the book has a cover for `{page_url}/cover` to serve.
    pub has_cover: bool,
    /// The colour picked from the cover, as `oklch(L C H)`, which tints the page.
    pub accent: Option<&'a str>,
}

/// The review page.
pub(super) fn review_page(view: &PageView) -> String {
    let heading = format!("{}’s review of {}", view.reviewer, view.title);
    let description = preview_description(view);
    let mut head = String::new();
    let _ = write!(
        head,
        "<title>{title}</title>\n\
         <meta name=\"description\" content=\"{description}\">\n\
         <meta property=\"og:type\" content=\"article\">\n\
         <meta property=\"og:site_name\" content=\"Omnibus\">\n\
         <meta property=\"og:title\" content=\"{title}\">\n\
         <meta property=\"og:description\" content=\"{description}\">\n\
         <meta property=\"og:url\" content=\"{url}\">\n\
         <meta name=\"twitter:card\" content=\"summary\">\n",
        title = escape(&heading),
        description = escape(&description),
        url = escape(view.page_url),
    );
    if view.has_cover {
        let _ = writeln!(
            head,
            "<meta property=\"og:image\" content=\"{}/cover\">",
            escape(view.page_url)
        );
    }
    let body = format!(
        "{}{}{}{}",
        stage(view),
        sheet(view),
        host_note(),
        colophon()
    );
    document(&head, &body, view.accent.and_then(safe_accent))
}

/// The page for a link that opens nothing: never made, stopped, or of a review
/// that is gone. One answer for all of them, so the page says nothing about which.
pub(super) fn gone_page() -> String {
    let body = format!(
        "<main class=\"lost\">\n{stoat}\n<div>\n<h1>Nothing to read here</h1>\n\
         <p>This link doesn’t open a review. The person who shared it may have \
         stopped sharing it, or removed the review.</p>\n</div>\n</main>\n",
        stoat = stoat(72),
    );
    document("<title>Nothing to read here</title>\n", &body, None)
}

fn document(head: &str, body: &str, accent: Option<&str>) -> String {
    // The book's own colour, when it has one, in place of the house amber.
    let tint = accent.map_or_else(String::new, |a| format!(" style=\"--accent:{a}\""));
    format!(
        "<!doctype html>\n<html lang=\"en\"{tint}>\n<head>\n<meta charset=\"utf-8\">\n\
         <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n\
         <meta name=\"robots\" content=\"noindex, nofollow\">\n\
         <meta name=\"referrer\" content=\"no-referrer\">\n\
         {head}<link rel=\"preconnect\" href=\"https://fonts.googleapis.com\">\n\
         <link rel=\"stylesheet\" href=\"{FONTS}\">\n<style>{STYLE}</style>\n</head>\n\
         <body>\n{body}<script>{SCRIPT}</script>\n</body>\n</html>\n"
    )
}

/// The stage: the cover's colours behind the book, the title and the stars.
fn stage(view: &PageView) -> String {
    // Relative, so it resolves under a sub-path proxy too.
    let cover = format!("{}/cover", escape(last_segment(view.page_url)));
    let backdrop = if view.has_cover {
        format!("<div class=\"drift\"><img src=\"{cover}\" alt=\"\"></div>")
    } else {
        "<div class=\"drift is-plain\"></div>".to_string()
    };
    let mut info = format!(
        "<p class=\"kicker\">{reviewer}’s review of</p>\n<h1>{title}</h1>\n",
        reviewer = escape(view.reviewer),
        title = escape(view.title),
    );
    if !view.authors.is_empty() {
        let _ = writeln!(info, "<p class=\"by\">by {}</p>", escape(view.authors));
    }
    if let Some(half_stars) = view.half_stars {
        info.push_str(&rating_markup(half_stars));
    }
    format!(
        "<div class=\"stage\">\n<div class=\"backdrop\" aria-hidden=\"true\">{backdrop}\
         <div class=\"warm\"></div><div class=\"shade\"></div></div>\n\
         <header class=\"hero\">\n{book}<div class=\"info\">\n{info}</div>\n</header>\n</div>\n",
        book = book(view, &cover),
    )
}

/// The book on the stage: its cover, or the neutral plate without one, and the
/// burst a review of four stars or more opens with.
fn book(view: &PageView, cover: &str) -> String {
    let front = if view.has_cover {
        format!(
            "<img class=\"cover\" src=\"{cover}\" alt=\"Cover of {title}\" width=\"300\" height=\"450\">",
            title = escape(view.title),
        )
    } else {
        format!(
            "<div class=\"plate\"><span class=\"plate-author\">{authors}</span>\
             <span class=\"plate-title\">{title}</span></div>",
            authors = escape(view.authors),
            title = escape(view.title),
        )
    };
    let burst = if view.half_stars.is_some_and(|h| h >= BURST_HALF_STARS) {
        burst_markup()
    } else {
        String::new()
    };
    format!(
        "<div class=\"book\" data-shape=\"portrait\">\n<div class=\"hop\"><div class=\"tilt\">\
         <div class=\"front\">{front}</div></div></div>\n<div class=\"floor\"></div>\n{burst}</div>\n"
    )
}

fn burst_markup() -> String {
    let pieces: String = PIECES
        .iter()
        .map(|(kind, tone, at)| {
            let shape = match *kind {
                "ribbon" => "M0 0h7v22l-3.5-4L0 22z",
                "squiggle" => "M0 0c5-7 11-7 14 0s9 7 14 0",
                _ => "M0 4 4 0 8 4 4 8z",
            };
            format!(
                "<g class=\"piece\"><path class=\"piece-{kind} is-{tone}\" d=\"{shape}\" transform=\"{at}\"/></g>"
            )
        })
        .collect();
    format!(
        "<svg class=\"burst\" viewBox=\"0 0 460 514\" preserveAspectRatio=\"none\" \
         aria-hidden=\"true\">{pieces}</svg>\n"
    )
}

/// Five stars filled to the rating, named for a screen reader, and the figure beside them.
fn rating_markup(half_stars: i64) -> String {
    let stars: String = (0..5)
        .map(|slot| {
            let class = match half_stars - slot * 2 {
                i64::MIN..=0 => "off",
                1 => "half",
                _ => "on",
            };
            format!(
                "<span class=\"star {class}\" style=\"--i:{slot}\">\
                 <svg viewBox=\"0 0 24 24\"><path d=\"{STAR}\"/></svg>\
                 <svg class=\"fill\" viewBox=\"0 0 24 24\"><path d=\"{STAR}\"/></svg></span>"
            )
        })
        .collect();
    let figure = fmt_stars(half_stars);
    format!(
        "<div class=\"rating\">\n<p class=\"stars\" role=\"img\" \
         aria-label=\"Rated {figure} out of 5\">{stars}</p>\n\
         <p class=\"score\" aria-hidden=\"true\">{figure} out of 5</p>\n</div>\n"
    )
}

/// The sheet: who wrote the review and when, then the review, under a ribbon.
fn sheet(view: &PageView) -> String {
    let mut article = format!(
        "<article aria-label=\"{label}\">\n<p class=\"meta\">\
         <span class=\"monogram\" aria-hidden=\"true\">{monogram}</span>\
         <span class=\"who\"><strong>{reviewer}</strong>\
         <time datetime=\"{iso}\">{date}</time></span></p>\n",
        label = escape(&format!("{}’s review", view.reviewer)),
        monogram = escape(&monogram(view.reviewer)),
        reviewer = escape(view.reviewer),
        iso = omnibus_shared::to_iso8601(view.updated_at),
        date = utc_date(view.updated_at),
    );
    match view.body_html {
        Some(html) => {
            let text = format!(
                "<div class=\"{class}\">{html}</div>\n{ENDMARK}",
                class = text_class(html, view.plain_text.unwrap_or_default()),
            );
            if view.spoiler {
                let _ = write!(
                    article,
                    "<details class=\"veil\">\n<summary><span>This review gives away the story.</span> \
                     <span class=\"reveal\">Show review</span></summary>\n{text}</details>\n"
                );
            } else {
                article.push_str(&text);
            }
        }
        None => article.push_str("<p class=\"rated-only\">Rated, with no written review.</p>\n"),
    }
    article.push_str("</article>\n");
    // The stoat rises from behind the sheet, as it rises from its book in the mark.
    let perch = format!(
        "<span class=\"perch\" aria-hidden=\"true\">{}</span>\n",
        stoat(60)
    );
    format!(
        "<main class=\"sheet\">\n<div class=\"card\">\n{perch}{RIBBON}{article}</div>\n</main>\n"
    )
}

/// The cloth ribbon the book page's tabs hang, marking the review.
const RIBBON: &str = "<span class=\"bookmark\" aria-hidden=\"true\">\
<svg viewBox=\"0 0 22 46\" preserveAspectRatio=\"none\">\
<path class=\"cloth\" d=\"M0 0H22V46L11 38L0 46Z\"/>\
<path d=\"M0 0H22V4H0Z\" fill=\"#000\" fill-opacity=\"0.35\"/>\
<path d=\"M3.5 6V41M18.5 6V41\" stroke=\"#fff\" stroke-opacity=\"0.18\" stroke-width=\"1\" \
stroke-dasharray=\"2 2\"/></svg></span>\n";

/// Three of the burst's squiggles in a row, closing the review.
const ENDMARK: &str = "<svg class=\"endmark\" viewBox=\"0 0 84 14\" aria-hidden=\"true\">\
<path d=\"M2 9c5-7 11-7 14 0s9 7 14 0M30 9c5-7 11-7 14 0s9 7 14 0M58 9c5-7 11-7 14 0s9 7 10 2\"/>\
</svg>\n";

/// How the review's text is set: a few words large, a long review on a drop
/// cap, anything else plainly. Only a body that is one paragraph of words is
/// set large, and only one opening on a word takes the cap.
fn text_class(html: &str, plain: &str) -> &'static str {
    let chars = plain.chars().count();
    let one_paragraph = html.matches("<p>").count() == 1
        && html.trim_end().ends_with("</p>")
        && html.starts_with("<p>")
        && !["<img", "<ul", "<ol", "<blockquote", "<pre", "<h"]
            .iter()
            .any(|tag| html.contains(tag));
    let opens_on_a_word = html
        .strip_prefix("<p>")
        .and_then(|rest| rest.chars().next())
        .is_some_and(char::is_alphanumeric);
    if chars > 0 && chars <= SHORT_CHARS && one_paragraph {
        "text is-short"
    } else if chars >= DROPCAP_CHARS && opens_on_a_word {
        "text has-dropcap"
    } else {
        "text"
    }
}

/// The reviewer's initial, for the round badge beside their name.
fn monogram(reviewer: &str) -> String {
    reviewer
        .chars()
        .find(|c| c.is_alphanumeric())
        .map_or_else(|| "·".to_string(), |c| c.to_uppercase().collect())
}

/// The note under a review that Omnibus is something a visitor can host too.
/// Its dismiss button starts hidden: only the script can honour it.
fn host_note() -> String {
    format!(
        "<aside class=\"host\" aria-label=\"About Omnibus\">\n{stoat}\n\
         <p>This review lives in someone’s own Omnibus, a home for the books they own. \
         <a href=\"{SITE_URL}\" target=\"_blank\" rel=\"noopener noreferrer\">Host your own \
         Omnibus<span aria-hidden=\"true\"> →</span></a></p>\n\
         <button type=\"button\" class=\"host-dismiss\" aria-label=\"Dismiss\" hidden>\
         <svg viewBox=\"0 0 16 16\" aria-hidden=\"true\"><path d=\"M4 4l8 8M12 4l-8 8\"/></svg>\
         </button>\n</aside>\n",
        stoat = stoat(30),
    )
}

fn colophon() -> &'static str {
    "<footer class=\"colophon\">Shared from Omnibus</footer>\n"
}

/// The stoat, Omnibus's mark, served beside the pages at `/share/stoat.png`.
fn stoat(size: u32) -> String {
    format!(
        "<img class=\"stoat\" src=\"../stoat.png\" alt=\"\" width=\"{size}\" height=\"{size}\">"
    )
}

/// The cover's accent if it is exactly an `oklch(…)` of numbers, the only shape
/// let into the page's inline style.
pub(super) fn safe_accent(raw: &str) -> Option<&str> {
    let inner = raw.strip_prefix("oklch(")?.strip_suffix(')')?;
    let plain = !inner.is_empty()
        && inner.len() <= 40
        && inner
            .chars()
            .all(|c| c.is_ascii_digit() || matches!(c, '.' | ' ' | '%'));
    plain.then_some(raw)
}

/// What a link preview says under the title: the stars, then the opening of the
/// text, unless the reviewer flagged it as a spoiler.
fn preview_description(view: &PageView) -> String {
    let stars = view.half_stars.map(star_glyphs);
    let text = match view.plain_text.filter(|t| !t.is_empty()) {
        Some(_) if view.spoiler => Some("Contains spoilers.".to_string()),
        Some(text) => Some(excerpt(text, EXCERPT_CHARS)),
        None => None,
    };
    [stars, text]
        .into_iter()
        .flatten()
        .collect::<Vec<_>>()
        .join(" · ")
}

/// `text` cut to at most `max` characters at a word, with an ellipsis when cut.
pub(super) fn excerpt(text: &str, max: usize) -> String {
    if text.chars().count() <= max {
        return text.to_string();
    }
    let cut: String = text.chars().take(max).collect();
    let at_word = cut.rfind(' ').map_or(cut.as_str(), |i| &cut[..i]);
    format!("{}…", at_word.trim_end_matches([',', ';', ':', ' ']))
}

/// A rating as text: a ★ per whole star and a ½ for a half, such as `★★★★½`.
pub(super) fn star_glyphs(half_stars: i64) -> String {
    let halves = usize::try_from(half_stars.clamp(0, 10)).unwrap_or(0);
    let mut out = "★".repeat(halves / 2);
    if halves % 2 == 1 {
        out.push('½');
    }
    out
}

/// A rating in stars without a trailing `.0`: 9 half stars reads "4.5", 8 reads "4".
fn fmt_stars(half_stars: i64) -> String {
    if half_stars % 2 == 0 {
        (half_stars / 2).to_string()
    } else {
        format!("{}.5", half_stars / 2)
    }
}

/// The day `epoch` falls on in UTC, such as `3 March 2026`: the page's date until its
/// script puts it in the viewer's own calendar.
fn utc_date(epoch: i64) -> String {
    time::OffsetDateTime::from_unix_timestamp(epoch)
        .map(|t| format!("{} {} {}", t.day(), t.month(), t.year()))
        .unwrap_or_default()
}

/// Escape text for HTML element content and quoted attribute values.
pub(super) fn escape(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for c in text.chars() {
        match c {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&#39;"),
            _ => out.push(c),
        }
    }
    out
}

/// The last path segment of a URL: the token, which the page's relative links start from.
fn last_segment(url: &str) -> &str {
    url.rsplit('/').next().unwrap_or(url)
}
