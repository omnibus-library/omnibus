//! The MCP service: one [`OmnibusMcp`] per process, serving the combined
//! tool router over stdio. Tool implementations live under [`crate::tools`],
//! one `#[tool_router(router = …)]` impl block per family; this module owns
//! the struct, the router combination, and the `ServerHandler` glue.

use std::sync::{Arc, OnceLock};

use base64::Engine as _;
use rmcp::handler::server::router::tool::ToolRouter;
use rmcp::model::{Icon, Implementation, ServerCapabilities, ServerConfig};
use rmcp::{tool_handler, ErrorData, ServerHandler};

use crate::client::{ClientError, OmnibusClient};

/// The Omnibus stoat mark (a vendored copy of `frontend-js/src/assets/
/// omnibus-stoat.svg` — in-crate so `cargo package` works), embedded at
/// compile time. A `data:` URI is the one icon source that works on both
/// transports: stdio has no origin to serve from, and `/mcp`'s bearer gate
/// would block a client UI's anonymous fetch.
const STOAT_SVG: &[u8] = include_bytes!("../assets/omnibus-stoat.svg");

/// The server icon advertised in `initialize`'s `serverInfo.icons`, encoded
/// once per process.
fn stoat_icon() -> Icon {
    static DATA_URI: OnceLock<String> = OnceLock::new();
    let src = DATA_URI.get_or_init(|| {
        format!(
            "data:image/svg+xml;base64,{}",
            base64::engine::general_purpose::STANDARD.encode(STOAT_SVG)
        )
    });
    Icon::new(src.clone())
        .with_mime_type("image/svg+xml")
        .with_sizes(vec!["any".to_string()])
}

/// The MCP server: a shared authenticated client plus the tool router.
#[derive(Clone)]
pub struct OmnibusMcp {
    pub(crate) client: Arc<OmnibusClient>,
    tool_router: ToolRouter<Self>,
}

impl OmnibusMcp {
    /// Build the service around an authenticated client.
    ///
    /// Later issues add further tool families as
    /// `#[tool_router(router = <name>)]` impl blocks under `crate::tools`
    /// and combine them here.
    pub fn new(client: Arc<OmnibusClient>) -> Self {
        Self {
            client,
            tool_router: Self::read_tools()
                + Self::checkin_tools()
                + Self::shelf_tools()
                + Self::metadata_tools()
                + Self::merge_tools()
                + Self::content_tools()
                + Self::club_tools(),
        }
    }
}

/// Tool failures surface as MCP errors; `ClientError`'s messages carry no
/// credentials (the password and token never appear in any error `Display`).
impl From<ClientError> for ErrorData {
    fn from(e: ClientError) -> Self {
        ErrorData::internal_error(e.to_string(), None)
    }
}

#[tool_handler(router = self.tool_router)]
impl ServerHandler for OmnibusMcp {
    fn get_info(&self) -> ServerConfig {
        // Not `Implementation::from_build_env()` alone — that reports the
        // rmcp crate's own name/version, not this binary's (the struct is
        // non-exhaustive, so mutate its fields instead).
        let mut implementation = Implementation::from_build_env();
        implementation.name = env!("CARGO_PKG_NAME").to_string();
        implementation.version = env!("CARGO_PKG_VERSION").to_string();
        implementation.icons = Some(vec![stoat_icon()]);
        ServerConfig::new(ServerCapabilities::builder().enable_tools().build())
            .with_server_info(implementation)
            .with_instructions(
                "Access to an Omnibus ebook/audiobook library. Read-only tools browse \
                 and search books, explore authors/series/tags/genres and shelves, and \
                 read the signed-in user's stats, progress, highlights, bookmarks, and \
                 journal entries; books are identified by the uuid field returned by \
                 the listing and search tools. list_household_readers names the readers \
                 who share their stats with the signed-in user; pass one's id as \
                 user_id to reading_stats or reading_sessions to read theirs — sharing \
                 is each reader's own setting, and no tool changes it. Book text is \
                 readable too: list_chapters \
                 maps a book's chapters to spine indexes, read_chapter_text reads one \
                 chapter as bounded plain-text slices (page via next_offset), and \
                 search_book_content full-text-searches the library's book text — \
                 distinct from search_books, which matches metadata only — citing each \
                 hit back to a book and chapter. list_book_images lists an EPUB's images, \
                 such as maps and illustrations, with the spine documents that show each, \
                 and read_book_image returns one image's media type and size plus a \
                 download URL for its original that expires after 15 minutes. Hand that \
                 URL to the user to save the file. A raster image also comes with a \
                 downscaled viewable copy; an SVG comes as the URL only. The \
                 physical-collection tools resolve \
                 ISBNs and title searches against the library and the external \
                 metadata providers (always relay which provider answered), check in \
                 physical copies, and manage the wishlist and copy notes; \
                 check_in_physical_book and remove_physical_copy have lasting effects, \
                 so they require confirm=true — resolve first, show the user the \
                 target, and confirm only with their approval. The shelf tools author \
                 shelves for the signed-in user: iterate a smart rule with \
                 preview_shelf_rule (which creates nothing) before create_shelf, and \
                 delete_shelf requires confirm=true after explicit user confirmation. \
                 Metadata repair follows a dry-run workflow: propose_metadata_changes \
                 computes a per-book before/after diff without writing; \
                 apply_metadata_changes and revert_metadata_overrides write metadata \
                 overrides — library-wide state every user sees — and refuse to run \
                 until called with confirm: true after the user has approved the diff. \
                 Duplicate resolution needs the edit permission (can_edit) and is the strongest write here: \
                 merge_books deletes the source book's row and retargets every reader's \
                 state onto the target, undo_merge reverses a merge via its returned \
                 merge_log_id, and both refuse to run without confirm: true — fetch both \
                 books with get_book and present them to the user first. The club \
                 tools read the user's book clubs (list_clubs, get_club) and the shared \
                 notes they have unlocked (book_shared_notes, club_shared_notes; a \
                 locked note is only counted, never described), and act as a member: \
                 join_club, leave_club, answer_club_invitation, suggest_club_book and \
                 remove_club_suggestion (the user's own suggestions only). \
                 Joining or accepting shares the user's progress on the club's book, so \
                 say so first. share_highlights and write_shared_note make the user's \
                 words visible to others: private, one or more clubs at once (club_ids), \
                 or everyone, which never combines with clubs. Any audience but private \
                 needs confirm: true \
                 after the user approved exactly what is shared and with whom; a note \
                 write_shared_note makes is labelled as written by the assistant. Running \
                 a club (creating, inviting, removing members, starting books) is the \
                 owner's, in the app. Settings and reading positions are never modified."
                    .to_string(),
            )
    }
}

#[cfg(test)]
mod tests;
