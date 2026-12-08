//! Server-side markdown rendering for journal entries. Rendered HTML is
//! sanitized with a strict `ammonia` allowlist — never trust the raw output. A
//! custom `||spoiler||` pass runs over the source first, wrapping spoiler
//! regions in an inline `role="button"` span so keyboard and screen-reader
//! users get the same reveal affordance as mouse users, and a long spoiler
//! still wraps as prose.

use pulldown_cmark::{html, Event, Options, Parser, TagEnd};

/// Path prefix every embedded journal image must be served from. The
/// sanitizer drops any `<img>` whose `src` points elsewhere, so entries can't
/// embed cross-origin trackers or arbitrary remote content.
pub const IMAGE_URL_PREFIX: &str = "/api/journals/images/";

/// The accessible name a concealed spoiler carries. The client drops it on
/// reveal so the control is named by its text instead.
pub const SPOILER_LABEL: &str = "Reveal spoiler";

/// Render a journal body's markdown to sanitized HTML safe for
/// `dangerous_inner_html`.
pub fn render(md: &str) -> String {
    let with_spoilers = wrap_spoilers(md);
    let mut opts = Options::empty();
    opts.insert(Options::ENABLE_STRIKETHROUGH);
    // Task lists (`- [ ]` / `- [x]`) back the editor's checklist button. They
    // render as a disabled `<input type="checkbox">` which the sanitizer keeps
    // in a tightly constrained form (see `sanitize`).
    opts.insert(Options::ENABLE_TASKLISTS);
    // The live editor shows one visual line per source line, so a single
    // newline the author can see must survive publishing. CommonMark's soft
    // break would collapse it to a space — promote it to a hard `<br>` so a
    // multi-line quote (or paragraph) keeps its line structure.
    let parser = Parser::new_ext(&with_spoilers, opts).map(|ev| match ev {
        Event::SoftBreak => Event::HardBreak,
        ev => ev,
    });
    let mut raw_html = String::new();
    html::push_html(&mut raw_html, parser);
    wrap_figures(&sanitize(&raw_html))
}

/// Sanitize rendered HTML, additionally permitting the spoiler span the
/// spoiler pass introduces and the read-only task-list checkbox pulldown-cmark
/// emits for `- [ ]` items.
fn sanitize(html: &str) -> String {
    let cleaned = ammonia::Builder::default()
        .add_tags(["input"])
        // Embedded journal images: relative `src` values must survive (the
        // default policy strips them), but only ones under our own serving
        // prefix — anything else (absolute URLs included) loses its `src` and
        // the bare `<img>` is dropped wholesale by `drop_srcless_imgs`.
        .url_relative(ammonia::UrlRelative::PassThrough)
        .attribute_filter(|element, attribute, value| {
            if element == "img" && attribute == "src" && !value.starts_with(IMAGE_URL_PREFIX) {
                return None;
            }
            Some(value.into())
        })
        // Spoiler wrapper and its concealed text: each attribute pinned to the
        // exact values the spoiler pass writes (`aria-expanded` is flipped by
        // the client-side toggle), so a hand-authored span can't pose as a
        // control.
        .add_allowed_classes("span", ["spoiler", "spoiler-text"])
        .add_tag_attribute_values("span", "role", ["button"])
        .add_tag_attribute_values("span", "tabindex", ["0"])
        .add_tag_attribute_values("span", "aria-expanded", ["false", "true"])
        .add_tag_attribute_values("span", "aria-label", [SPOILER_LABEL])
        .add_tag_attribute_values("span", "aria-hidden", ["true"])
        // Task-list checkboxes only — `disabled`/`checked` are valueless flags;
        // `type` is pinned to `checkbox` via the value allowlist (kept out of
        // the generic attribute set, which would otherwise permit any value).
        .add_tag_attributes("input", ["checked", "disabled"])
        .add_tag_attribute_values("input", "type", ["checkbox"])
        .add_allowed_classes("input", ["task-list-item-checkbox"])
        .clean(html)
        .to_string();
    drop_srcless_imgs(&drop_non_checkbox_inputs(&cleaned))
}

/// Remove every `<img>` without a `src` attribute. The `attribute_filter` in
/// [`sanitize`] strips off-prefix `src` values but ammonia keeps the (now
/// useless) tag, which would render as a broken-image placeholder. Runs on
/// already-sanitized HTML, so scanning to the next `>` bounds each tag (no
/// allowlisted attribute can contain one).
fn drop_srcless_imgs(html: &str) -> String {
    let mut out = String::with_capacity(html.len());
    let mut rest = html;
    while let Some(start) = rest.find("<img") {
        out.push_str(&rest[..start]);
        let tag_rest = &rest[start..];
        let Some(end) = tag_rest.find('>').map(|i| i + 1) else {
            // No closing `>` — malformed; drop the remainder rather than emit it.
            return out;
        };
        let tag = &tag_rest[..end];
        if tag.contains(" src=\"") {
            out.push_str(tag);
        }
        rest = &tag_rest[end..];
    }
    out.push_str(rest);
    out
}

/// Upgrade a paragraph that contains exactly one image (and nothing else) into
/// `<figure><img …><figcaption>alt</figcaption></figure>`, so the alt text
/// doubles as the caption. Inline images are left as-is. Runs after [`sanitize`],
/// so the only `<p><img…></p>` shapes seen here are ones the sanitizer produced.
fn wrap_figures(html: &str) -> String {
    let mut out = String::with_capacity(html.len());
    let mut rest = html;
    while let Some(start) = rest.find("<p><img ") {
        let after_p = &rest[start + 3..]; // keep `<img …` at the head
        let Some(img_end) = after_p.find('>').map(|i| i + 1) else {
            break;
        };
        // Only a lone image directly followed by the paragraph close counts.
        if !after_p[img_end..].starts_with("</p>") {
            out.push_str(&rest[..start + 3]);
            rest = after_p;
            continue;
        }
        let img = &after_p[..img_end];
        out.push_str(&rest[..start]);
        out.push_str("<figure class=\"journal-figure\">");
        out.push_str(img);
        if let Some(alt) = attr_value(img, "alt").filter(|a| !a.trim().is_empty()) {
            // The attribute value is already HTML-escaped, which is equally
            // valid as element text — copy it through verbatim.
            out.push_str("<figcaption>");
            out.push_str(alt);
            out.push_str("</figcaption>");
        }
        out.push_str("</figure>");
        rest = &after_p[img_end + 4..];
    }
    out.push_str(rest);
    out
}

/// The raw (still-escaped) value of `name="…"` in `tag`, if present.
fn attr_value<'a>(tag: &'a str, name: &str) -> Option<&'a str> {
    let needle = format!(" {name}=\"");
    let start = tag.find(&needle)? + needle.len();
    let end = tag[start..].find('"')? + start;
    Some(&tag[start..end])
}

/// Remove every `<input>` that isn't a disabled task-list checkbox: `ammonia`
/// strips disallowed attributes but keeps the tag, so a hand-authored
/// `<input type="text">` would survive as a bare text field. Runs on sanitized
/// HTML; attribute presence is matched on name boundaries, so `aria-disabled`
/// can't sneak an interactive input through.
fn drop_non_checkbox_inputs(html: &str) -> String {
    let mut out = String::with_capacity(html.len());
    let mut rest = html;
    while let Some(start) = rest.find("<input") {
        out.push_str(&rest[..start]);
        let tag_rest = &rest[start..];
        // Allowlisted attributes never contain `>`, so the next one bounds the tag.
        let Some(end) = tag_rest.find('>').map(|i| i + 1) else {
            // No closing `>` — malformed; drop the remainder rather than emit it.
            return out;
        };
        let tag = &tag_rest[..end];
        if has_attr_value(tag, "type", "checkbox") && has_bool_attr(tag, "disabled") {
            out.push_str(tag);
        }
        rest = &tag_rest[end..];
    }
    out.push_str(rest);
    out
}

/// Whether `tag` carries a standalone boolean attribute `name` — matched on
/// name boundaries so `aria-disabled` / `notdisabled` don't count, and tolerant
/// of both the bare form and a serializer's `name=""` (ammonia emits the latter).
fn has_bool_attr(tag: &str, name: &str) -> bool {
    tag.match_indices(name).any(|(i, _)| {
        let preceded_by_space = tag[..i]
            .chars()
            .next_back()
            .is_some_and(char::is_whitespace);
        let boundary = tag[i + name.len()..]
            .chars()
            .next()
            .is_none_or(|c| c.is_whitespace() || matches!(c, '=' | '>' | '/'));
        preceded_by_space && boundary
    })
}

/// Whether `tag` carries `name="value"` as a real attribute (name preceded by
/// whitespace), not a substring of a longer name like `data-type="checkbox"`.
fn has_attr_value(tag: &str, name: &str, value: &str) -> bool {
    let needle = format!("{name}=\"{value}\"");
    tag.match_indices(needle.as_str()).any(|(i, _)| {
        tag[..i]
            .chars()
            .next_back()
            .is_some_and(char::is_whitespace)
    })
}

/// Rewrite `||text||` spoiler markers in the markdown **source** into an inline
/// `role="button"` span around an `aria-hidden` text span, which pulldown-cmark
/// passes through. Not a `<button>`: that is an atomic box, so a wide spoiler
/// drops whole to the next line. The client handles Enter/Space.
fn wrap_spoilers(md: &str) -> String {
    map_spoilers(md, |inner| {
        format!(
            "<span class=\"spoiler\" role=\"button\" tabindex=\"0\" \
             aria-expanded=\"false\" aria-label=\"{SPOILER_LABEL}\">\
             <span class=\"spoiler-text\" aria-hidden=\"true\">{inner}</span></span>"
        )
    })
}

/// Replace each `||text||` region of `md` with what `replace` makes of its text.
/// Pairs match greedily left-to-right; an unterminated trailing `||` is left literal.
fn map_spoilers(md: &str, replace: impl Fn(&str) -> String) -> String {
    let mut out = String::with_capacity(md.len());
    let mut rest = md;
    while let Some(open) = rest.find("||") {
        let after = &rest[open + 2..];
        match after.find("||") {
            Some(close) => {
                out.push_str(&rest[..open]);
                out.push_str(&replace(&after[..close]));
                rest = &after[close + 2..];
            }
            None => break, // no closing marker — emit the remainder verbatim
        }
    }
    out.push_str(rest);
    out
}

fn is_inline(end: TagEnd) -> bool {
    matches!(
        end,
        TagEnd::Emphasis
            | TagEnd::Strong
            | TagEnd::Strikethrough
            | TagEnd::Superscript
            | TagEnd::Subscript
            | TagEnd::Link
            | TagEnd::Image
    )
}

/// What a spoiler reads as in [`plain_text`].
pub const SPOILER_PLACEHOLDER: &str = "[spoiler]";

/// The markdown's words on one line, for a link preview: formatting dropped,
/// blocks and line breaks joined by a space, and every `||spoiler||` replaced by
/// [`SPOILER_PLACEHOLDER`], so a preview never gives one away.
pub fn plain_text(md: &str) -> String {
    let veiled = map_spoilers(md, |_| SPOILER_PLACEHOLDER.to_string());
    let mut opts = Options::empty();
    opts.insert(Options::ENABLE_STRIKETHROUGH);
    opts.insert(Options::ENABLE_TASKLISTS);
    let mut text = String::new();
    for event in Parser::new_ext(&veiled, opts) {
        match event {
            Event::Text(t) | Event::Code(t) => text.push_str(&t),
            Event::SoftBreak | Event::HardBreak => text.push(' '),
            // A space where a block ends; the end of `*a*` sits inside a word.
            Event::End(end) if !is_inline(end) => text.push(' '),
            _ => {}
        }
    }
    text.split_whitespace().collect::<Vec<_>>().join(" ")
}

#[cfg(test)]
mod tests;
