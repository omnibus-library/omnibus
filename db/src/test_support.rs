//! Shared test-only helpers for the `omnibus-db` crate, gated behind
//! `#[cfg(any(test, feature = "test-support"))]` so non-test consumers don't
//! pay the compile cost. The single source of truth for cross-cutting helpers —
//! temp-dir builders, in-memory pool seeders, env-var guards, and the
//! `IndexedBook` factories. Module-local helpers stay next to their callers.

#![cfg(any(test, feature = "test-support"))]

use std::ffi::{OsStr, OsString};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};

use omnibus_shared::{
    Contributor, EbookMetadata, MetadataOverrides, ProgressFormat, ProgressUpdate, ReadStatus,
    ReadingStatus, SetReadStatus,
};
use sqlx::SqlitePool;

use crate::ebook::IndexedBook;

mod wal;

pub use wal::{file_db_url, hold_write_lock, reopen_file_pool};

// ---------------------------------------------------------------------------
// Filesystem helpers
// ---------------------------------------------------------------------------

/// A loopback `http://` URL nothing listens on: a port bound, then released.
pub fn closed_port_url() -> String {
    let listener = std::net::TcpListener::bind("127.0.0.1:0").expect("bind a free port");
    let port = listener.local_addr().expect("local addr").port();
    format!("http://127.0.0.1:{port}")
}

/// Build an in-memory PNG of a single solid color — a *decodable* image, for
/// the paths that decode one (accent extraction, avatar downscaling) and so
/// can't be driven with a magic-bytes stub.
pub fn solid_color_png(r: u8, g: u8, b: u8, w: u32, h: u32) -> Vec<u8> {
    striped_png(&[[r, g, b]], w, h)
}

/// Build an in-memory PNG of equal horizontal bands, one per colour, top to bottom — a
/// *decodable* multi-colour cover.
pub fn striped_png(stripes: &[[u8; 3]], w: u32, h: u32) -> Vec<u8> {
    let band = (h / stripes.len() as u32).max(1);
    let img = image::RgbImage::from_fn(w, h, |_, y| {
        let i = ((y / band) as usize).min(stripes.len() - 1);
        image::Rgb(stripes[i])
    });
    let mut bytes = Vec::new();
    image::DynamicImage::ImageRgb8(img)
        .write_to(
            &mut std::io::Cursor::new(&mut bytes),
            image::ImageFormat::Png,
        )
        .expect("png encode");
    bytes
}

/// A fileless book by `author`, with a solid PNG cover of `size` pixels when given: its uuid.
/// The caller holds a [`CoversTempDir`].
pub async fn book_with_png_cover(
    pool: &SqlitePool,
    title: &str,
    author: &str,
    size: Option<(u32, u32)>,
) -> String {
    let book = crate::FilelessBook {
        title: title.to_string(),
        authors: vec![author.to_string()],
        isbn: None,
        pubdate: None,
        description: None,
        cover: size.map(|(w, h)| crate::FilelessCover {
            mime: "image/png".to_string(),
            bytes: solid_color_png(10, 10, 200, w, h),
        }),
    };
    crate::create_fileless_book(pool, book)
        .await
        .expect("create fileless book")
}

/// Build a unique temp directory per test invocation. Rust runs unit
/// tests in parallel by default, so a fixed path under `temp_dir()`
/// would collide between tests (and between repeated runs).
pub fn make_test_dir(suffix: &str) -> PathBuf {
    static COUNTER: AtomicUsize = AtomicUsize::new(0);
    let pid = std::process::id();
    let seq = COUNTER.fetch_add(1, Ordering::Relaxed);
    let dir = std::env::temp_dir().join(format!("omnibus_test_{suffix}_{pid}_{seq}"));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).expect("should create test dir");
    dir
}

/// Absolute path to a committed (non-download-gated) generated audiobook
/// fixture under `test_data/audiobooks/generated/`.
pub fn generated_audiobook(rel: &str) -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../test_data/audiobooks/generated")
        .join(rel)
}

// ---------------------------------------------------------------------------
// In-memory EPUB fixtures
// ---------------------------------------------------------------------------

/// IEEE CRC32 over `bytes` — the checksum each stored ZIP entry needs.
fn crc32(bytes: &[u8]) -> u32 {
    let mut crc: u32 = 0xFFFF_FFFF;
    for &b in bytes {
        crc ^= b as u32;
        for _ in 0..8 {
            let mask = (crc & 1).wrapping_neg();
            crc = (crc >> 1) ^ (0xEDB8_8320 & mask);
        }
    }
    !crc
}

/// Assemble an uncompressed (stored) ZIP from `(name, bytes)` entries.
/// Stored entries keep the writer trivial — no deflate, just headers,
/// CRCs, and a central directory — and `EpubDoc` reads them fine. Names are
/// written as given with the UTF-8 flag unset, so a non-UTF-8 name reads back
/// as CP437.
pub fn build_stored_zip<N: AsRef<[u8]>>(entries: &[(N, &[u8])]) -> Vec<u8> {
    let mut out: Vec<u8> = Vec::new();
    let mut central: Vec<u8> = Vec::new();

    for (name, data) in entries {
        let name = name.as_ref();
        let offset = out.len() as u32;
        let crc = crc32(data);
        let name_len = name.len() as u16;
        let size = data.len() as u32;

        // Local file header + the (stored) file data.
        out.extend_from_slice(&0x0403_4b50u32.to_le_bytes());
        out.extend_from_slice(&20u16.to_le_bytes()); // version needed
        out.extend_from_slice(&0u16.to_le_bytes()); // flags
        out.extend_from_slice(&0u16.to_le_bytes()); // method: stored
        out.extend_from_slice(&0u16.to_le_bytes()); // mod time
        out.extend_from_slice(&0u16.to_le_bytes()); // mod date
        out.extend_from_slice(&crc.to_le_bytes());
        out.extend_from_slice(&size.to_le_bytes()); // compressed size
        out.extend_from_slice(&size.to_le_bytes()); // uncompressed size
        out.extend_from_slice(&name_len.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes()); // extra len
        out.extend_from_slice(name);
        out.extend_from_slice(data);

        // Matching central-directory record, accumulated for the tail.
        central.extend_from_slice(&0x0201_4b50u32.to_le_bytes());
        central.extend_from_slice(&20u16.to_le_bytes()); // version made by
        central.extend_from_slice(&20u16.to_le_bytes()); // version needed
        central.extend_from_slice(&0u16.to_le_bytes()); // flags
        central.extend_from_slice(&0u16.to_le_bytes()); // method
        central.extend_from_slice(&0u16.to_le_bytes()); // mod time
        central.extend_from_slice(&0u16.to_le_bytes()); // mod date
        central.extend_from_slice(&crc.to_le_bytes());
        central.extend_from_slice(&size.to_le_bytes());
        central.extend_from_slice(&size.to_le_bytes());
        central.extend_from_slice(&name_len.to_le_bytes());
        central.extend_from_slice(&0u16.to_le_bytes()); // extra
        central.extend_from_slice(&0u16.to_le_bytes()); // comment
        central.extend_from_slice(&0u16.to_le_bytes()); // disk start
        central.extend_from_slice(&0u16.to_le_bytes()); // internal attrs
        central.extend_from_slice(&0u32.to_le_bytes()); // external attrs
        central.extend_from_slice(&offset.to_le_bytes());
        central.extend_from_slice(name);
    }

    let cd_offset = out.len() as u32;
    let cd_size = central.len() as u32;
    out.extend_from_slice(&central);

    // End-of-central-directory record.
    out.extend_from_slice(&0x0605_4b50u32.to_le_bytes());
    out.extend_from_slice(&0u16.to_le_bytes()); // this disk
    out.extend_from_slice(&0u16.to_le_bytes()); // cd start disk
    out.extend_from_slice(&(entries.len() as u16).to_le_bytes());
    out.extend_from_slice(&(entries.len() as u16).to_le_bytes());
    out.extend_from_slice(&cd_size.to_le_bytes());
    out.extend_from_slice(&cd_offset.to_le_bytes());
    out.extend_from_slice(&0u16.to_le_bytes()); // comment len
    out
}

/// Inputs for [`build_test_pdf`]: one entry per page (each string becomes
/// that page's text, `\n`-separated lines), optional Info-dict fields, an
/// outline as `(title, 0-based page)` pairs, and an optional `/Rotate` for
/// every page. All `Default`, so a test names only what it asserts on.
#[derive(Debug, Default, Clone)]
pub struct TestPdf<'a> {
    pub pages: &'a [&'a str],
    pub title: Option<&'a str>,
    pub author: Option<&'a str>,
    pub keywords: Option<&'a str>,
    pub outline: &'a [(&'a str, usize)],
    pub rotate: Option<u16>,
}

/// Hand-assemble a small but complete PDF (a computed xref, base-14 Helvetica,
/// one content stream per page) so the PDF paths can be tested without a
/// fixture on disk, the sibling of [`build_stored_zip`]. Byte-deterministic so
/// an iOS port can pin the same bytes.
pub fn build_test_pdf(spec: &TestPdf<'_>) -> Vec<u8> {
    fn escape(text: &str) -> String {
        let mut out = String::with_capacity(text.len());
        for ch in text.chars() {
            match ch {
                '(' | ')' | '\\' => {
                    out.push('\\');
                    out.push(ch);
                }
                '\n' | '\r' => {}
                c if c.is_ascii() => out.push(c),
                // Base-14 WinAnsi can't spell it; the Info dict and outline
                // titles carry non-ASCII separately below.
                _ => out.push('?'),
            }
        }
        out
    }
    /// PDF text-string with a UTF-16BE BOM so any Unicode survives.
    fn utf16_string(text: &str) -> String {
        let mut hex = String::from("<FEFF");
        for unit in text.encode_utf16() {
            hex.push_str(&format!("{unit:04X}"));
        }
        hex.push('>');
        hex
    }

    let page_count = spec.pages.len().max(1);
    // Object numbering: 1 catalog, 2 pages, 3 font, then (page, content)
    // pairs, then info, then the outlines root and one item per entry.
    let first_page_obj = 4usize;
    let obj_for_page = |i: usize| first_page_obj + i * 2;
    let info_obj = first_page_obj + page_count * 2;
    let outlines_obj = info_obj + 1;
    let item_obj = |i: usize| outlines_obj + 1 + i;
    // Without an outline the root object is never emitted, so numbering
    // ends at the Info dict.
    let total_objs = if spec.outline.is_empty() {
        info_obj
    } else {
        outlines_obj + spec.outline.len()
    };

    let mut objects: Vec<(usize, String)> = Vec::new();
    let outlines_ref = if spec.outline.is_empty() {
        String::new()
    } else {
        format!(" /Outlines {outlines_obj} 0 R")
    };
    objects.push((
        1,
        format!("<< /Type /Catalog /Pages 2 0 R{outlines_ref} >>"),
    ));
    let kids: Vec<String> = (0..page_count)
        .map(|i| format!("{} 0 R", obj_for_page(i)))
        .collect();
    objects.push((
        2,
        format!(
            "<< /Type /Pages /Kids [{}] /Count {page_count} >>",
            kids.join(" ")
        ),
    ));
    objects.push((
        3,
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"
            .to_string(),
    ));
    for i in 0..page_count {
        let text = spec.pages.get(i).copied().unwrap_or("");
        let mut content = String::from("BT /F1 12 Tf 14 TL 72 720 Td ");
        for (n, line) in text.split('\n').enumerate() {
            if n > 0 {
                content.push_str("T* ");
            }
            content.push_str(&format!("({}) Tj ", escape(line)));
        }
        content.push_str("ET");
        let rotate = spec
            .rotate
            .map(|r| format!(" /Rotate {r}"))
            .unwrap_or_default();
        objects.push((
            obj_for_page(i),
            format!(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792]{rotate} \
                 /Resources << /Font << /F1 3 0 R >> >> /Contents {} 0 R >>",
                obj_for_page(i) + 1
            ),
        ));
        objects.push((
            obj_for_page(i) + 1,
            format!(
                "<< /Length {} >>\nstream\n{content}\nendstream",
                content.len()
            ),
        ));
    }
    let mut info = String::from("<<");
    if let Some(t) = spec.title {
        info.push_str(&format!(" /Title {}", utf16_string(t)));
    }
    if let Some(a) = spec.author {
        info.push_str(&format!(" /Author {}", utf16_string(a)));
    }
    if let Some(k) = spec.keywords {
        info.push_str(&format!(" /Keywords {}", utf16_string(k)));
    }
    info.push_str(" /Producer (omnibus test_support) >>");
    objects.push((info_obj, info));
    if !spec.outline.is_empty() {
        let last = spec.outline.len() - 1;
        objects.push((
            outlines_obj,
            format!(
                "<< /Type /Outlines /First {} 0 R /Last {} 0 R /Count {} >>",
                item_obj(0),
                item_obj(last),
                spec.outline.len()
            ),
        ));
        for (i, (title, page)) in spec.outline.iter().enumerate() {
            let page = (*page).min(page_count - 1);
            let mut item = format!(
                "<< /Title {} /Parent {outlines_obj} 0 R /Dest [{} 0 R /XYZ 0 792 0]",
                utf16_string(title),
                obj_for_page(page)
            );
            if i > 0 {
                item.push_str(&format!(" /Prev {} 0 R", item_obj(i - 1)));
            }
            if i < last {
                item.push_str(&format!(" /Next {} 0 R", item_obj(i + 1)));
            }
            item.push_str(" >>");
            objects.push((item_obj(i), item));
        }
    }
    objects.sort_by_key(|(n, _)| *n);
    debug_assert_eq!(objects.len(), total_objs);

    let mut out: Vec<u8> = Vec::new();
    out.extend_from_slice(b"%PDF-1.4\n%\xE2\xE3\xCF\xD3\n");
    let mut offsets = vec![0usize; total_objs + 1];
    for (num, body) in &objects {
        offsets[*num] = out.len();
        out.extend_from_slice(format!("{num} 0 obj\n{body}\nendobj\n").as_bytes());
    }
    let xref_at = out.len();
    out.extend_from_slice(format!("xref\n0 {}\n", total_objs + 1).as_bytes());
    out.extend_from_slice(b"0000000000 65535 f \n");
    for offset in offsets.iter().skip(1) {
        out.extend_from_slice(format!("{offset:010} 00000 n \n").as_bytes());
    }
    out.extend_from_slice(
        format!(
            "trailer\n<< /Size {} /Root 1 0 R /Info {info_obj} 0 R >>\nstartxref\n{xref_at}\n%%EOF\n",
            total_objs + 1
        )
        .as_bytes(),
    );
    out
}

/// Minimal valid EPUB container around the given spine documents. Each
/// `(href, xhtml)` pair becomes one manifest item + spine itemref, in
/// order, so `href`s map to spine indices 0..n. The OCF-required stored
/// `mimetype` entry comes first.
pub fn build_test_epub(spine: &[(&str, &str)]) -> Vec<u8> {
    assemble_test_epub(spine, "", "", &[])
}

/// [`build_test_epub`] plus an EPUB3 `nav.xhtml` carrying
/// `properties="nav"`, whose `<nav epub:type="toc">` lists `toc` as
/// `(title, href)` anchors. The nav document sits at the OPF root, so
/// hrefs are OPF-root-relative as written.
pub fn build_test_epub_with_nav(spine: &[(&str, &str)], toc: &[(&str, &str)]) -> Vec<u8> {
    let items: String = toc
        .iter()
        .map(|(title, href)| format!(r#"<li><a href="{href}">{title}</a></li>"#))
        .collect();
    let nav = format!(
        r#"<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<head><title>nav</title></head>
<body><nav epub:type="toc"><ol>{items}</ol></nav></body>
</html>"#
    );
    assemble_test_epub(
        spine,
        r#"<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>"#,
        "",
        &[("nav.xhtml", nav.into_bytes())],
    )
}

/// [`build_test_epub`] plus an EPUB2-style `toc.ncx` wired via
/// `<spine toc="ncx">`, listing `toc` as `(title, src)` navPoints — the
/// shape the `epub` crate parses into `doc.toc`.
pub fn build_test_epub_with_ncx(spine: &[(&str, &str)], toc: &[(&str, &str)]) -> Vec<u8> {
    let points: String = toc
        .iter()
        .enumerate()
        .map(|(i, (title, src))| {
            let n = i + 1;
            format!(
                r#"<navPoint id="np{n}" playOrder="{n}"><navLabel><text>{title}</text></navLabel><content src="{src}"/></navPoint>"#
            )
        })
        .collect();
    let ncx = format!(
        r#"<?xml version="1.0" encoding="utf-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
<head><meta name="dtb:uid" content="test-epub"/></head>
<docTitle><text>Test</text></docTitle>
<navMap>{points}</navMap>
</ncx>"#
    );
    assemble_test_epub(
        spine,
        r#"<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>"#,
        r#" toc="ncx""#,
        &[("toc.ncx", ncx.into_bytes())],
    )
}

/// [`build_test_epub`] plus one manifest image per `(href, media_type, bytes)`,
/// stored at `href` (OPF-root-relative, as written).
pub fn build_test_epub_with_images(
    spine: &[(&str, &str)],
    images: &[(&str, &str, &[u8])],
) -> Vec<u8> {
    let manifest: String = images
        .iter()
        .enumerate()
        .map(|(i, (href, media_type, _))| {
            format!(r#"<item id="img{i}" href="{href}" media-type="{media_type}"/>"#)
        })
        .collect();
    let entries: Vec<(&str, Vec<u8>)> = images
        .iter()
        .map(|(href, _, bytes)| (*href, bytes.to_vec()))
        .collect();
    assemble_test_epub(spine, &manifest, "", &entries)
}

/// The builder behind the others: [`build_test_epub`] plus raw `extra_manifest`
/// items, `spine_attrs` on `<spine>`, and `extra_entries` written to the archive,
/// so a manifest item can name an entry the archive lacks. Entries are named by
/// the percent-decoded href, as exporters write them.
pub fn assemble_test_epub(
    spine: &[(&str, &str)],
    extra_manifest: &str,
    spine_attrs: &str,
    extra_entries: &[(&str, Vec<u8>)],
) -> Vec<u8> {
    let container: &[u8] = br#"<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>"#;
    let mut manifest = String::new();
    let mut spine_xml = String::new();
    for (i, (href, _)) in spine.iter().enumerate() {
        manifest.push_str(&format!(
            r#"<item id="it{i}" href="{href}" media-type="application/xhtml+xml"/>"#
        ));
        spine_xml.push_str(&format!(r#"<itemref idref="it{i}"/>"#));
    }
    manifest.push_str(extra_manifest);
    let opf = format!(
        r#"<?xml version="1.0"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="pub-id">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="pub-id">test-epub</dc:identifier>
    <dc:title>Test</dc:title>
  </metadata>
  <manifest>{manifest}</manifest>
  <spine{spine_attrs}>{spine_xml}</spine>
</package>"#
    );
    let decoded = |href: &str| {
        urlencoding::decode(href)
            .expect("test href is valid percent-encoding")
            .into_owned()
    };
    let named: Vec<(String, &[u8])> = spine
        .iter()
        .map(|(href, xhtml)| (decoded(href), xhtml.as_bytes()))
        .chain(
            extra_entries
                .iter()
                .map(|(href, bytes)| (decoded(href), bytes.as_slice())),
        )
        .collect();
    let mut entries: Vec<(&str, &[u8])> = vec![
        ("mimetype", b"application/epub+zip"),
        ("META-INF/container.xml", container),
        ("content.opf", opf.as_bytes()),
    ];
    entries.extend(named.iter().map(|(name, bytes)| (name.as_str(), *bytes)));
    build_stored_zip(&entries)
}

/// Kepub-variant assembler: identical container shape to [`build_test_epub`],
/// with the caller passing spine bodies already wrapped in
/// `<span class="koboSpan" id="kobo.N.M">` markup (this helper does not
/// reimplement kepubify's segmentation).
pub fn build_test_kepub(spine: &[(&str, &str)]) -> Vec<u8> {
    build_test_epub(spine)
}

// ---------------------------------------------------------------------------
// In-memory audiobook fixtures
// ---------------------------------------------------------------------------

/// Minimal MP4/M4B carrying a Nero `chpl` atom with the given chapters, as
/// `(start_100ns, title)` pairs: just `ftyp` + `moov/udta/chpl`, no media
/// payload. Panics on a title over 255 bytes (`chpl` uses a single-byte length
/// prefix) rather than emitting a container that parses into garbage chapters.
pub fn build_m4b_with_chapters(chapters: &[(u64, &str)]) -> Vec<u8> {
    let mut chpl_body = Vec::new();
    // version=0, flags=0x000000
    chpl_body.extend_from_slice(&[0u8; 4]);
    // chapter count (u32 BE for version 0)
    let count = u32::try_from(chapters.len()).expect("chpl chapter count must fit in u32");
    chpl_body.extend_from_slice(&count.to_be_bytes());
    for (start_100ns, title) in chapters {
        chpl_body.extend_from_slice(&start_100ns.to_be_bytes());
        let title_bytes = title.as_bytes();
        let title_len =
            u8::try_from(title_bytes.len()).expect("chpl chapter title must be <= 255 bytes");
        chpl_body.push(title_len);
        chpl_body.extend_from_slice(title_bytes);
    }

    let chpl = wrap_mp4_box(b"chpl", &chpl_body);
    let udta = wrap_mp4_box(b"udta", &chpl);
    let moov = wrap_mp4_box(b"moov", &udta);

    // A minimal `ftyp` up front so the file looks like a real MP4.
    let mut ftyp_body = Vec::new();
    ftyp_body.extend_from_slice(b"M4B ");
    ftyp_body.extend_from_slice(&0u32.to_be_bytes());

    let mut out = wrap_mp4_box(b"ftyp", &ftyp_body);
    out.extend_from_slice(&moov);
    out
}

/// Wrap `body` in an MP4 box header: 32-bit big-endian total size, then the
/// four-byte type. Panics past 4 GiB rather than wrapping the size field into
/// a header that claims less than it holds — this builder feeds a parser
/// hardened against exactly that, so it must not be the one producing it.
fn wrap_mp4_box(box_type: &[u8; 4], body: &[u8]) -> Vec<u8> {
    let size = u32::try_from(8 + body.len()).expect("mp4 box must be under 4 GiB");
    let mut out = Vec::with_capacity(8 + body.len());
    out.extend_from_slice(&size.to_be_bytes());
    out.extend_from_slice(box_type);
    out.extend_from_slice(body);
    out
}

// ---------------------------------------------------------------------------
// Generic env-var guard
// ---------------------------------------------------------------------------

/// Process-wide lock serializing all env-var mutations in tests. A single
/// lock is used so guards for different variables still serialize against
/// one another — env-var space is process-global.
pub static ENV_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());

/// RAII guard that sets one or more env vars for the lifetime of the test, then
/// restores each previous value on drop. Holds `ENV_LOCK` so parallel `cargo
/// test` runs can't race on shared variables. Create with
/// `EnvVarGuard::set(var, value)` and chain `.also_set(..)` for more vars; a
/// `None` value removes the variable. Use the `_os` variants for an `OsStr`.
pub struct EnvVarGuard {
    /// `(var_name, previous_value)` pairs, restored in reverse on drop.
    /// Snapshots use `OsString` via `var_os` so a pre-existing non-UTF-8
    /// value is restored verbatim instead of being treated as "unset".
    vars: Vec<(&'static str, Option<OsString>)>,
    _lock: std::sync::MutexGuard<'static, ()>,
}

impl EnvVarGuard {
    /// Acquire `ENV_LOCK`, save the current value of `var`, and set it to
    /// `value` (or remove it when `value` is `None`).
    pub fn set(var: &'static str, value: Option<&str>) -> Self {
        Self::set_os(var, value.map(OsStr::new))
    }

    /// `OsStr` variant of [`set`] — accepts paths (e.g.
    /// `tmp.path().as_os_str()`) without forcing the caller through
    /// `to_str().unwrap()`.
    pub fn set_os(var: &'static str, value: Option<&OsStr>) -> Self {
        let lock = ENV_LOCK
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        let prev = std::env::var_os(var);
        // SAFETY: ENV_LOCK is held; no other thread in this process
        // mutates the environment concurrently.
        unsafe { Self::apply(var, value) }
        Self {
            vars: vec![(var, prev)],
            _lock: lock,
        }
    }

    /// Set an additional env var under the already-held `ENV_LOCK`. The
    /// previous value is restored (in LIFO order) when the guard drops.
    pub fn also_set(self, var: &'static str, value: Option<&str>) -> Self {
        self.also_set_os(var, value.map(OsStr::new))
    }

    /// `OsStr` variant of [`also_set`].
    pub fn also_set_os(mut self, var: &'static str, value: Option<&OsStr>) -> Self {
        let prev = std::env::var_os(var);
        // SAFETY: ENV_LOCK is still held via `self._lock`.
        unsafe { Self::apply(var, value) }
        self.vars.push((var, prev));
        self
    }

    /// Inner: apply one set/remove under an already-held lock.
    unsafe fn apply(var: &'static str, value: Option<&OsStr>) {
        match value {
            Some(v) => std::env::set_var(var, v),
            None => std::env::remove_var(var),
        }
    }
}

impl Drop for EnvVarGuard {
    fn drop(&mut self) {
        // SAFETY: ENV_LOCK is still held via `_lock`; no other thread
        // can mutate the environment while we restore. Restore in reverse
        // insertion order so nested also_set chains unwind correctly.
        for (var, prev) in self.vars.drain(..).rev() {
            unsafe {
                match prev {
                    Some(v) => std::env::set_var(var, v),
                    None => std::env::remove_var(var),
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Covers env guard
// ---------------------------------------------------------------------------

/// RAII guard that points `OMNIBUS_COVERS_DIR` at a unique temp dir for the
/// lifetime of the test, then restores the previous value (and removes the
/// temp dir) on drop. Holds the shared [`ENV_LOCK`] that `EnvVarGuard` uses, so
/// it serializes against every other env-var mutation in the crate.
pub struct CoversTempDir {
    pub path: PathBuf,
    prev: Option<String>,
    _guard: std::sync::MutexGuard<'static, ()>,
}

impl CoversTempDir {
    /// Point `$OMNIBUS_COVERS_DIR` at a fresh `tag`-named temp dir, holding the
    /// process-wide env lock until the guard drops.
    pub fn new(tag: &str) -> Self {
        let guard = ENV_LOCK
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        let pid = std::process::id();
        let seq = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let path = std::env::temp_dir().join(format!("omnibus_covers_{tag}_{pid}_{seq}"));
        let _ = std::fs::remove_dir_all(&path);
        let prev = std::env::var("OMNIBUS_COVERS_DIR").ok();
        // SAFETY: ENV_LOCK is held; no other thread mutates the env.
        unsafe {
            std::env::set_var("OMNIBUS_COVERS_DIR", &path);
        }
        Self {
            path,
            prev,
            _guard: guard,
        }
    }
}

impl Drop for CoversTempDir {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.path);
        // SAFETY: ENV_LOCK is still held via `_guard`.
        unsafe {
            match self.prev.take() {
                Some(v) => std::env::set_var("OMNIBUS_COVERS_DIR", v),
                None => std::env::remove_var("OMNIBUS_COVERS_DIR"),
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Minimal book row seeder (bypasses the indexer)
// ---------------------------------------------------------------------------

/// Seed `count` minimal `books` rows under `/lib` using a recursive CTE.
/// Bypasses `replace_books` / the indexer entirely — callers that only
/// need rows to exist (e.g. response-cap tests) avoid the multi-second
/// cost of running the full pipeline.
pub async fn seed_minimal_books(pool: &SqlitePool, count: i64) {
    sqlx::query("INSERT INTO scan_roots (path, display_name) VALUES ('/lib', 'lib')")
        .execute(pool)
        .await
        .unwrap();
    let lib_id: i64 = sqlx::query_scalar("SELECT id FROM scan_roots WHERE path = '/lib'")
        .fetch_one(pool)
        .await
        .unwrap();
    sqlx::query(
        r"
        WITH RECURSIVE n(i) AS (
            SELECT 1
            UNION ALL
            SELECT i + 1 FROM n WHERE i < ?
        )
        INSERT INTO books (uuid, scan_key, library_id, path, title, sort)
        SELECT 'uuid-' || i, 'b' || i || '.epub', ?, '/lib/b' || i, 'Title ' || i,
               'Title ' || printf('%010d', i)
          FROM n
        ",
    )
    .bind(count)
    .bind(lib_id)
    .execute(pool)
    .await
    .unwrap();
    // Give every seeded book a `book_files` row so the fileless filter (F2) —
    // which hides fileless books from list/count reads — doesn't drop them.
    sqlx::query(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch)
         SELECT id, 'EPUB', 'b' || id, 1, 1 FROM books WHERE library_id = ?",
    )
    .bind(lib_id)
    .execute(pool)
    .await
    .unwrap();
}

// ---------------------------------------------------------------------------
// IndexedBook factories (formerly `sync::test_helpers`)
// ---------------------------------------------------------------------------

/// Shared `IndexedBook` builder used by db tests across modules.
pub fn indexed(
    filename: &str,
    title: Option<&str>,
    authors: &[&str],
    subjects: &[&str],
    series: Option<(&str, &str)>,
    cover: Option<(&str, &[u8])>,
) -> IndexedBook {
    IndexedBook {
        metadata: EbookMetadata {
            filename: filename.into(),
            title: title.map(Into::into),
            creators: authors
                .iter()
                .map(|a| Contributor {
                    name: (*a).into(),
                    ..Default::default()
                })
                .collect(),
            subjects: subjects.iter().map(|s| (*s).to_string()).collect(),
            series: series.map(|(n, _)| n.into()),
            series_index: series.map(|(_, i)| i.into()),
            ..Default::default()
        },
        cover: cover.map(|(m, b)| (m.into(), b.to_vec())),
        mtime_epoch: 0,
        size_bytes: 0,
        word_count: None,
    }
}

/// Build an `IndexedBook` matching `indexed(...)` but with the supplied
/// (mtime_epoch, size_bytes). Used to drive the New + Changed branches
/// of `sync_books` with realistic fs metadata.
pub fn indexed_with_stat(
    filename: &str,
    title: Option<&str>,
    mtime_epoch: i64,
    size_bytes: i64,
) -> IndexedBook {
    IndexedBook {
        metadata: EbookMetadata {
            filename: filename.into(),
            title: title.map(Into::into),
            ..Default::default()
        },
        cover: None,
        mtime_epoch,
        size_bytes,
        word_count: None,
    }
}

// ---------------------------------------------------------------------------
// IndexedAudiobook factories
// ---------------------------------------------------------------------------

/// Shared `IndexedAudiobook` builder for tests that need audiobook rows.
pub fn indexed_audiobook(
    group_path: &str,
    title: &str,
    creator: Option<&str>,
) -> crate::audiobook::IndexedAudiobook {
    crate::audiobook::IndexedAudiobook {
        scan_key: group_path.into(),
        group_path: group_path.into(),
        format: "M4B".into(),
        title: title.into(),
        creator_name: creator.map(Into::into),
        cover: None,
        accent: None,
        parts: vec![crate::audiobook::AudiobookPart {
            ordinal: 0,
            filename: format!("{group_path}/part1.m4b"),
            size_bytes: 1000,
            mtime_epoch: 100,
            duration_seconds: 3600.0,
        }],
        chapters: vec![],
        total_size_bytes: 1000,
        max_mtime_epoch: 100,
        description: Some("Audiobook · 1h 00m".into()),
        error: None,
    }
}

// ---------------------------------------------------------------------------
// Discovery fixture seeders (formerly `discovery::test_helpers`)
// ---------------------------------------------------------------------------

/// Seed a small multi-author, multi-series, multi-tag fixture for the
/// discovery query tests. Returns the pool and a `CoversTempDir` guard
/// the caller must keep alive for the lifetime of the test.
pub async fn seed_discovery_fixture() -> (SqlitePool, CoversTempDir) {
    let guard = CoversTempDir::new("discovery");
    let pool = crate::pool::init_db("sqlite::memory:").await.unwrap();
    crate::sync::replace_books(
        &pool,
        "/lib",
        vec![
            // Two-author book in Saga #1 with tag "fiction"
            indexed(
                "saga1.epub",
                Some("Saga: Book One"),
                &["Ada Lovelace", "Grace Hopper"],
                &["fiction", "classic"],
                Some(("Saga", "1")),
                None,
            ),
            // Sequel in Saga #2, same primary author + new tag
            indexed(
                "saga2.epub",
                Some("Saga: Book Two"),
                &["Ada Lovelace"],
                &["fiction"],
                Some(("Saga", "2")),
                None,
            ),
            // Standalone by Ada — no series
            indexed(
                "standalone.epub",
                Some("Standalone"),
                &["Ada Lovelace"],
                &["essay"],
                None,
                None,
            ),
            // Different-author, different-series book
            indexed(
                "other.epub",
                Some("Other Story"),
                &["Niklaus Wirth"],
                &["nonfiction"],
                Some(("Pioneers", "1")),
                None,
            ),
        ],
    )
    .await
    .unwrap();
    (pool, guard)
}

/// Look up an `authors.id` by name. Panics on miss — test helper only.
pub async fn author_id_by_name(pool: &SqlitePool, name: &str) -> i64 {
    sqlx::query_scalar::<_, i64>("SELECT id FROM authors WHERE name = ?")
        .bind(name)
        .fetch_one(pool)
        .await
        .unwrap()
}

/// Look up a `series.id` by name. Panics on miss — test helper only.
pub async fn series_id_by_name(pool: &SqlitePool, name: &str) -> i64 {
    sqlx::query_scalar::<_, i64>("SELECT id FROM series WHERE name = ?")
        .bind(name)
        .fetch_one(pool)
        .await
        .unwrap()
}

/// Seed `count` minimal `books` rows under `/lib`, all linked to one
/// author ("Prolific") and one series ("Mega"), via recursive CTEs.
/// Bypasses `replace_books`/the indexer — the discovery read caps only
/// depend on link rows existing — keeping the test fast even past the
/// 1k cap. Returns `(author_id, series_id)`.
pub async fn seed_books_for_one_author_and_series(pool: &SqlitePool, count: i64) -> (i64, i64) {
    sqlx::query("INSERT INTO scan_roots (path, display_name) VALUES ('/lib', 'lib')")
        .execute(pool)
        .await
        .unwrap();
    let lib_id: i64 = sqlx::query_scalar("SELECT id FROM scan_roots WHERE path = '/lib'")
        .fetch_one(pool)
        .await
        .unwrap();
    let author_id: i64 = sqlx::query_scalar(
        "INSERT INTO authors (name, sort) VALUES ('Prolific', 'Prolific') RETURNING id",
    )
    .fetch_one(pool)
    .await
    .unwrap();
    let series_id: i64 =
        sqlx::query_scalar("INSERT INTO series (name, sort) VALUES ('Mega', 'Mega') RETURNING id")
            .fetch_one(pool)
            .await
            .unwrap();
    sqlx::query(
        r"
        WITH RECURSIVE n(i) AS (
            SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < ?
        )
        INSERT INTO books (uuid, library_id, path, title, sort, series_index)
        SELECT 'uuid-' || i, ?, '/lib/b' || i, 'Title ' || i,
               'Title ' || printf('%010d', i), i
          FROM n
        ",
    )
    .bind(count)
    .bind(lib_id)
    .execute(pool)
    .await
    .unwrap();
    // Link every seeded book to the author and the series.
    sqlx::query(
        "INSERT INTO books_authors_link (book, author, position)
         SELECT id, ?, 0 FROM books",
    )
    .bind(author_id)
    .execute(pool)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO books_series_link (book, series)
         SELECT id, ? FROM books",
    )
    .bind(series_id)
    .execute(pool)
    .await
    .unwrap();
    (author_id, series_id)
}

// ---------------------------------------------------------------------------
// Cross-format attach / merge fixture seeders
// ---------------------------------------------------------------------------

/// Index one ebook under `/ebooks` through the real `sync_books` write
/// path and return its **minted** `books.uuid` (F2 — identity is no longer
/// path-derived, so we read it back by `scan_key`). Shared by the attach and
/// merge test suites so the seeding shape can't drift between them.
pub async fn seed_synced_ebook(
    pool: &SqlitePool,
    filename: &str,
    title: &str,
    author: &str,
) -> String {
    seed_indexed_ebook(
        pool,
        indexed(filename, Some(title), &[author], &[], None, None),
    )
    .await
}

/// Index a prepared `IndexedBook` under `/ebooks` and return its minted uuid.
pub async fn seed_indexed_ebook(pool: &SqlitePool, book: IndexedBook) -> String {
    let scan_key = crate::helpers::scan_key_for(&book.metadata.filename);
    crate::sync::sync_books(
        pool,
        "/ebooks",
        crate::sync::SyncPlan {
            new_books: vec![book],
            ..Default::default()
        },
    )
    .await
    .unwrap();
    uuid_by_scan_key(pool, &scan_key).await
}

/// Index an ebook under `/ebooks` whose cover is `png`, leaving its accent unset: its `(id, uuid)`.
/// The caller holds a [`CoversTempDir`].
pub async fn seed_book_with_cover(pool: &SqlitePool, png: &[u8]) -> (i64, String) {
    let book = indexed(
        "covered.epub",
        Some("Covered"),
        &["A"],
        &[],
        None,
        Some(("image/png", png)),
    );
    let uuid = seed_indexed_ebook(pool, book).await;
    let id = crate::books::resolve_book_id_by_uuid_exec(pool, &uuid)
        .await
        .unwrap()
        .expect("seeded book resolves");
    (id, uuid)
}

/// The accent color a book showing cover `png` is expected to get; panics on a cover with none.
pub fn accent_of(png: &[u8]) -> String {
    crate::ebook::extract_accent(png).expect("fixture cover has a color")
}

/// The accent color a client reads for book `id`.
pub async fn book_accent(pool: &SqlitePool, id: i64) -> Option<String> {
    crate::books::get_book(pool, id)
        .await
        .unwrap()
        .expect("book exists")
        .accent
}

/// Index one audiobook under `/audio` through the real `sync_audiobooks`
/// write path and return its **minted** `books.uuid` (read back by scan_key).
pub async fn seed_synced_audiobook(
    pool: &SqlitePool,
    group_path: &str,
    title: &str,
    author: &str,
) -> String {
    let ab = indexed_audiobook(group_path, title, Some(author));
    crate::sync::sync_audiobooks(
        pool,
        "/audio",
        crate::sync::AudiobookSyncPlan {
            new_books: vec![ab],
            ..Default::default()
        },
    )
    .await
    .unwrap();
    uuid_by_scan_key(pool, &crate::helpers::scan_key_for(group_path)).await
}

/// Read back the seeded book's identifier by its `scan_key` (the relative
/// path). For a native book that's the durable `books.uuid`; for a file that
/// auto-attached to an existing book (no own `books` row) it's the
/// `merged_uuids` ledger key — matching what the pre-F2 seeders returned, so
/// existing attach/merge assertions keep resolving through the same value.
pub async fn uuid_by_scan_key(pool: &SqlitePool, scan_key: &str) -> String {
    if let Some(uuid) = sqlx::query_scalar::<_, String>("SELECT uuid FROM books WHERE scan_key = ?")
        .bind(scan_key)
        .fetch_optional(pool)
        .await
        .unwrap()
    {
        return uuid;
    }
    sqlx::query_scalar::<_, String>("SELECT uuid FROM merged_uuids WHERE scan_key = ?")
        .bind(scan_key)
        .fetch_one(pool)
        .await
        .unwrap()
}

/// Save `overrides` on the book titled `title`, as `editor`. Panics on a missing title.
pub async fn set_overrides_by_title(
    pool: &SqlitePool,
    title: &str,
    overrides: &MetadataOverrides,
    editor: i64,
) {
    let uuid: String = sqlx::query_scalar("SELECT uuid FROM books WHERE title = ?")
        .bind(title)
        .fetch_one(pool)
        .await
        .unwrap();
    crate::upsert_metadata_overrides(pool, &uuid, overrides, false, editor)
        .await
        .unwrap();
}

/// One-scalar COUNT helper for table-shape assertions.
pub async fn count_rows(pool: &SqlitePool, sql: &str) -> i64 {
    sqlx::query_scalar(sql).fetch_one(pool).await.unwrap()
}

/// A provider's record of `title` by Susanna Clarke, with no cover to fetch.
pub fn external_meta(title: &str) -> omnibus_shared::ExternalBookMeta {
    omnibus_shared::ExternalBookMeta {
        isbn13: Some("9781635575637".into()),
        title: title.into(),
        authors: vec!["Susanna Clarke".into()],
        year: Some("2020".into()),
        pages: None,
        publisher: Some("Bloomsbury".into()),
        description: None,
        cover_url: None,
        series: None,
        first_publish_year: None,
        format: None,
        source: omnibus_shared::metadata_lookup::MetadataProvider::OpenLibrary,
    }
}

/// The cover-fetch terms with the loopback gates opened, so a test can point a
/// fetch at a `wiremock` origin; every other gate is production's.
pub fn loopback_cover_config() -> crate::author_photos::RemoteImageConfig {
    let mut config = crate::metadata_lookup::provider_cover_image_config(true);
    config.require_https = false;
    config.host_allowlist.push("127.0.0.1".into());
    config
}

/// Seed one EPUB book whose `book_file_path` resolves to a real file at
/// `lib/sub/book.epub`, so exporters/converters that write next to the EPUB
/// land inside `lib`. Returns `(books.id, books.uuid)`. Raw SQL (not the
/// `sync` path) so the caller controls the library root — `seed_synced_ebook`
/// hard-codes `/ebooks` and can't point at a tempdir.
pub async fn seed_epub_book_at(pool: &SqlitePool, lib: &Path) -> (i64, String) {
    let lib_str = lib.to_string_lossy().to_string();
    sqlx::query("INSERT INTO scan_roots (path, display_name) VALUES (?, 'lib')")
        .bind(&lib_str)
        .execute(pool)
        .await
        .unwrap();
    let lib_id: i64 = sqlx::query_scalar("SELECT id FROM scan_roots WHERE path = ?")
        .bind(&lib_str)
        .fetch_one(pool)
        .await
        .unwrap();
    // Old `last_modified` so a freshly-written cache always reads as fresh.
    sqlx::query(
        "INSERT INTO books (uuid, scan_key, library_id, path, title, last_modified)
         VALUES ('uuid-1', 'sub/book.epub', ?, 'sub', 'Title', '2000-01-01 00:00:00')",
    )
    .bind(lib_id)
    .execute(pool)
    .await
    .unwrap();
    let book_id: i64 = sqlx::query_scalar("SELECT id FROM books WHERE uuid = 'uuid-1'")
        .fetch_one(pool)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch)
         VALUES (?, 'EPUB', 'book', 4, 1)",
    )
    .bind(book_id)
    .execute(pool)
    .await
    .unwrap();
    std::fs::create_dir_all(lib.join("sub")).unwrap();
    std::fs::write(lib.join("sub").join("book.epub"), b"epub").unwrap();
    (book_id, "uuid-1".to_string())
}

// ---------------------------------------------------------------------------
// Error ring buffer
// ---------------------------------------------------------------------------

/// Clear the process-wide error ring buffer (`crate::error_ring`). Exposed
/// here (not just `#[cfg(test)]` inside that module) so the tracing `Layer`
/// tests in `server/`, which depend on this crate via the `test-support`
/// feature, can reset shared state between cases.
pub fn clear_error_ring() {
    crate::error_ring::clear();
}

// ---------------------------------------------------------------------------
// Users
// ---------------------------------------------------------------------------

/// Insert a non-admin user and return its id. Enough for the per-user data
/// tables (ratings, journals, read status), which only need the FK to resolve
/// — the hash is a deliberately unusable placeholder.
pub async fn seed_user(pool: &SqlitePool, username: &str) -> i64 {
    sqlx::query_scalar::<_, i64>(
        "INSERT INTO users (username, password_hash, is_admin, can_upload, can_edit, can_download)
         VALUES (?, '!x', 0, 0, 0, 1) RETURNING id",
    )
    .bind(username)
    .fetch_one(pool)
    .await
    .unwrap()
}

/// Put `user_id` into a live lockout window, written directly rather than
/// through failed logins, returning the `locked_until` it wrote.
pub async fn lock_account(pool: &SqlitePool, user_id: i64) -> i64 {
    let until = crate::auth::now_unix() + crate::auth::login::LOCKOUT_DURATION_SECS;
    sqlx::query("UPDATE users SET failed_login_count = ?, locked_until = ? WHERE id = ?")
        .bind(crate::auth::login::LOCKOUT_MIN_AFTER)
        .bind(until)
        .bind(user_id)
        .execute(pool)
        .await
        .unwrap();
    until
}

// ---------------------------------------------------------------------------
// Progress
// ---------------------------------------------------------------------------

/// Seed an epub position for `(user, uuid)` — the one shape every progress
/// fixture across `db`/`server` upserts (one CFI, no percent).
pub async fn seed_epub_position(pool: &SqlitePool, user: i64, uuid: &str) {
    crate::progress::upsert_progress(
        pool,
        user,
        &ProgressUpdate {
            book_uuid: uuid.to_string(),
            format: ProgressFormat::Epub,
            epub_cfi: Some("epubcfi(/6/4!/4/2/1:0)".into()),
            audio_position_seconds: None,
            progress_percent: None,
            kobo_location: None,
            book_file_id: None,
            client_updated_at: None,
            read_client_id: None,
        },
    )
    .await
    .expect("seed position");
}

/// Record a finished read of `uuid` ending at `finished_at` for `user`, with the
/// summary row a finish leaves: the two rows every completion is counted from.
pub async fn seed_finished_read(pool: &SqlitePool, user: i64, uuid: &str, finished_at: i64) {
    sqlx::query(
        "INSERT INTO reading_attempts (user_id, book_uuid, ended_at, outcome, origin)
         VALUES (?, ?, ?, 'finished', 'manual')",
    )
    .bind(user)
    .bind(uuid)
    .bind(finished_at)
    .execute(pool)
    .await
    .expect("seed finished read");
    sqlx::query(
        "INSERT INTO book_read_status
             (user_id, book_uuid, status, updated_at, finished_at, read_count)
         VALUES (?1, ?2, 'finished', ?3, ?3, 1)
         ON CONFLICT(user_id, book_uuid) DO UPDATE SET
             status = 'finished', updated_at = ?3, finished_at = ?3,
             read_count = book_read_status.read_count + 1",
    )
    .bind(user)
    .bind(uuid)
    .bind(finished_at)
    .execute(pool)
    .await
    .expect("seed finished status");
}

/// Drop `(user, uuid)`'s read status and reads and leave any position without
/// them: the state a position stored before positions marked their book
/// `reading` is in.
pub async fn forget_read_status(pool: &SqlitePool, user: i64, uuid: &str) {
    for table in ["book_read_status", "reading_attempts"] {
        sqlx::query(&format!(
            "DELETE FROM {table} WHERE user_id = ? AND book_uuid = ?"
        ))
        .bind(user)
        .bind(uuid)
        .execute(pool)
        .await
        .expect("forget read status");
    }
}

/// The uuid of the book titled `title`. Panics on miss.
pub async fn uuid_by_title(pool: &SqlitePool, title: &str) -> String {
    sqlx::query_scalar("SELECT uuid FROM books WHERE title = ?")
        .bind(title)
        .fetch_one(pool)
        .await
        .unwrap()
}

/// Set `(user, uuid)`'s read status through the public write path.
pub async fn mark_status(pool: &SqlitePool, user: i64, uuid: &str, status: ReadStatus) {
    crate::read_status::set_read_status(
        pool,
        user,
        &SetReadStatus::legacy(uuid.to_string(), status),
    )
    .await
    .unwrap();
}

/// Choose `status` for `(user, uuid)` through the public write path, as a client
/// sending both status fields would.
pub async fn choose_status(pool: &SqlitePool, user: i64, uuid: &str, status: ReadingStatus) {
    crate::read_status::set_read_status(pool, user, &SetReadStatus::new(uuid.to_string(), status))
        .await
        .unwrap();
}

/// Save an epub position at `percent`, stamped client time `at`, through the public write path.
pub async fn place_position(pool: &SqlitePool, user: i64, uuid: &str, percent: i64, at: i64) {
    crate::progress::upsert_progress(
        pool,
        user,
        &ProgressUpdate {
            book_uuid: uuid.to_string(),
            format: ProgressFormat::Epub,
            epub_cfi: Some("epubcfi(/6/4!/4/2/1:0)".into()),
            audio_position_seconds: None,
            progress_percent: Some(percent),
            kobo_location: None,
            book_file_id: None,
            client_updated_at: Some(at),
            read_client_id: None,
        },
    )
    .await
    .unwrap();
}

// ---------------------------------------------------------------------------
// Reviews
// ---------------------------------------------------------------------------

/// Stamp `user_id`'s review of `uuid` with `updated_at = ts`, to order reviews by hand.
pub async fn set_review_updated_at(pool: &SqlitePool, user_id: i64, uuid: &str, ts: i64) {
    sqlx::query("UPDATE reviews SET updated_at = ?1 WHERE user_id = ?2 AND book_uuid = ?3")
        .bind(ts)
        .bind(user_id)
        .bind(uuid)
        .execute(pool)
        .await
        .expect("set review updated_at");
}
