//! The HTML of the public review page: one self-contained document, its styles
//! inline, with the Open Graph tags a chat app's link preview reads, since an
//! unfurler runs no script. Every value is escaped here except the review's body,
//! which arrives already sanitized by the journal pipeline. Its one script reveals
//! an inline spoiler and puts the date in the viewer's own calendar; without it
//! the page still reads, with the date in UTC.

use std::fmt::Write as _;

/// How many characters of the review a link preview's description carries.
const EXCERPT_CHARS: usize = 200;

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

    let mut body = String::from("<main class=\"sheet\">\n<header class=\"book\">\n");
    if view.has_cover {
        // Relative, so it resolves under a sub-path proxy too.
        let _ = writeln!(
            body,
            "<img class=\"cover\" src=\"{}/cover\" alt=\"\">",
            escape(last_segment(view.page_url))
        );
    }
    let _ = write!(
        body,
        "<div>\n<p class=\"kicker\">A review of</p>\n<h1>{title}</h1>\n",
        title = escape(view.title)
    );
    if !view.authors.is_empty() {
        let _ = writeln!(body, "<p class=\"by\">by {}</p>", escape(view.authors));
    }
    let _ = write!(
        body,
        "</div>\n</header>\n<article aria-label=\"{label}\">\n\
         <p class=\"meta\"><strong>{reviewer}</strong> · <time datetime=\"{iso}\">{date}</time></p>\n",
        label = escape(&format!("{}’s review", view.reviewer)),
        reviewer = escape(view.reviewer),
        iso = omnibus_shared::to_iso8601(view.updated_at),
        date = utc_date(view.updated_at),
    );
    if let Some(half_stars) = view.half_stars {
        body.push_str(&stars_markup(half_stars));
    }
    match view.body_html {
        Some(html) if view.spoiler => {
            let _ = write!(
                body,
                "<details class=\"veil\">\n<summary><span>This review gives away the story.</span> \
                 <span class=\"reveal\">Show review</span></summary>\n\
                 <div class=\"text\">{html}</div>\n</details>\n"
            );
        }
        Some(html) => {
            let _ = writeln!(body, "<div class=\"text\">{html}</div>");
        }
        None => {}
    }
    body.push_str("</article>\n<footer>Shared from Omnibus</footer>\n</main>\n");
    document(&head, &body)
}

/// The page for a link that opens nothing: never made, stopped, or of a review
/// that is gone. One answer for all of them, so the page says nothing about which.
pub(super) fn gone_page() -> String {
    let body = "<main class=\"sheet gone\">\n<h1>Nothing to read here</h1>\n\
                <p>This link doesn’t open a review. The person who shared it may have \
                stopped sharing it, or removed the review.</p>\n</main>\n";
    document("<title>Nothing to read here</title>\n", body)
}

fn document(head: &str, body: &str) -> String {
    format!(
        "<!doctype html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n\
         <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n\
         <meta name=\"robots\" content=\"noindex, nofollow\">\n\
         <meta name=\"referrer\" content=\"no-referrer\">\n\
         {head}<link rel=\"preconnect\" href=\"https://fonts.googleapis.com\">\n\
         <link rel=\"stylesheet\" href=\"{FONTS}\">\n<style>{STYLE}</style>\n</head>\n\
         <body>\n{body}<script>{SCRIPT}</script>\n</body>\n</html>\n"
    )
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

/// Five stars filled to the rating, named for a screen reader.
fn stars_markup(half_stars: i64) -> String {
    let slots: String = (0..5)
        .map(|slot| {
            let class = match half_stars - slot * 2 {
                i64::MIN..=0 => "off",
                1 => "half",
                _ => "on",
            };
            format!("<span class=\"{class}\">★</span>")
        })
        .collect();
    format!(
        "<p class=\"stars\" role=\"img\" aria-label=\"Rated {} out of 5\">{slots}</p>\n",
        fmt_stars(half_stars)
    )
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

const FONTS: &str = "https://fonts.googleapis.com/css2?family=Cormorant+Garamond:ital,wght@0,400..700;1,400..700&amp;family=Instrument+Sans:ital,wght@0,400..700;1,400..700&amp;family=Space+Mono&amp;display=swap";

// The house tokens from `frontend-js/src/styles/theme.css`: dark by default, light when asked.
const STYLE: &str = r#"
:root{--bg-0:oklch(0.135 0.006 70);--bg-1:oklch(0.175 0.008 70);--bg-2:oklch(0.215 0.01 70);--line-2:oklch(0.3 0.01 70 / 0.3);--ink-0:oklch(0.97 0.006 80);--ink-1:oklch(0.82 0.01 75);--ink-2:oklch(0.62 0.012 70);--ink-3:oklch(0.48 0.012 70);--accent:oklch(0.78 0.13 65);--off:oklch(0.3 0.01 70);color-scheme:dark}
@media (prefers-color-scheme: light){:root{--bg-0:oklch(0.985 0.003 75);--bg-1:oklch(0.965 0.004 75);--bg-2:oklch(0.94 0.006 75);--line-2:oklch(0.4 0.01 70 / 0.1);--ink-0:oklch(0.17 0.006 70);--ink-1:oklch(0.36 0.008 70);--ink-2:oklch(0.52 0.01 70);--ink-3:oklch(0.5 0.01 70);--accent:oklch(0.6 0.13 60);--off:oklch(0.88 0.006 75);color-scheme:light}}
*{box-sizing:border-box}
body{margin:0;background:var(--bg-0);color:var(--ink-1);font:16px/1.6 "Instrument Sans",ui-sans-serif,-apple-system,system-ui,sans-serif}
.sheet{max-width:680px;margin:0 auto;padding:48px 20px 64px}
.book{display:flex;gap:20px;align-items:flex-end;padding-bottom:24px;border-bottom:1px solid var(--line-2)}
.cover{width:96px;height:auto;border-radius:3px 6px 6px 3px;box-shadow:0 18px 40px -18px rgba(0,0,0,.6);flex:0 0 auto}
.kicker,footer{font:10.5px/1.4 "Space Mono",ui-monospace,monospace;letter-spacing:.14em;text-transform:uppercase;color:var(--ink-3);margin:0 0 6px}
h1{font:600 clamp(28px,6vw,40px)/1.05 "Cormorant Garamond","EB Garamond",Georgia,serif;letter-spacing:-.005em;color:var(--ink-0);margin:0}
.by{margin:8px 0 0;color:var(--ink-2)}
article{padding:24px 0}
.meta{margin:0 0 6px;color:var(--ink-2);font-size:14px}
.meta strong{color:var(--ink-0);font-weight:600}
.stars{margin:0 0 16px;font-size:24px;letter-spacing:2px;line-height:1}
.stars .on{color:var(--accent)}.stars .off{color:var(--off)}
.stars .half{background:linear-gradient(90deg,var(--accent) 50%,var(--off) 50%);-webkit-background-clip:text;background-clip:text;color:transparent}
.text{color:var(--ink-1)}
.text :first-child{margin-top:0}
.text a{color:var(--accent)}
.text img{max-width:100%;height:auto;border-radius:8px}
.text figure{margin:16px 0}.text figcaption{color:var(--ink-3);font-size:14px;margin-top:6px}
.text blockquote{margin:16px 0;padding-left:16px;border-left:2px solid var(--accent);font-family:"Cormorant Garamond",Georgia,serif;font-size:20px;color:var(--ink-0)}
.spoiler{cursor:pointer;border-radius:3px;background:var(--bg-2);-webkit-box-decoration-break:clone;box-decoration-break:clone}
.spoiler-text{filter:blur(5px);transition:filter .12s ease}
.spoiler:focus-visible,summary:focus-visible{outline:2px solid var(--accent);outline-offset:2px}
.spoiler.revealed{cursor:auto;background:transparent}.spoiler.revealed .spoiler-text{filter:none}
.veil summary{cursor:pointer;list-style:none;padding:14px 16px;border:1px dashed var(--line-2);border-radius:10px;background:var(--bg-1);color:var(--ink-2)}
.veil summary::-webkit-details-marker{display:none}
.veil .reveal{color:var(--accent);margin-left:6px}
.veil[open] summary{display:none}
footer{border-top:1px solid var(--line-2);padding-top:16px;margin:0}
.gone h1{margin-bottom:12px}
@media (prefers-reduced-motion: reduce){.spoiler-text{transition:none}}
"#;

const SCRIPT: &str = r#"
document.querySelectorAll('.spoiler').forEach(function (s) {
  function reveal() {
    s.classList.add('revealed');
    s.setAttribute('aria-expanded', 'true');
    s.removeAttribute('aria-label');
    var t = s.querySelector('.spoiler-text');
    if (t) t.removeAttribute('aria-hidden');
  }
  s.addEventListener('click', reveal);
  s.addEventListener('keydown', function (e) {
    if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); reveal(); }
  });
});
document.querySelectorAll('time[datetime]').forEach(function (t) {
  var d = new Date(t.getAttribute('datetime'));
  if (!isNaN(d)) t.textContent = d.toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: 'numeric' });
});
"#;
