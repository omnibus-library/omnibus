//! The read-only tool family: every tool wraps one existing `GET /api/*`
//! endpoint and deserializes into the matching `omnibus_shared` wire type,
//! so a server-side shape change fails loudly here instead of drifting.
//! Descriptions are the model-facing API docs — keep them accurate.

use rmcp::handler::server::wrapper::Parameters;
use rmcp::{tool, tool_router, ErrorData, Json};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

use omnibus_shared::{
    AuthorDetail, AuthorSummary, BookProgress, BookReviews, Bookmark, EbookLibrary, EbookMetadata,
    GenreWeight, Highlight, HouseholdReader, JournalEntry, LibraryContents, PhysicalCopy,
    ProgressFormat, ReadStatusRecord, ReadingAttempt, ResumePoint, ReviewSummary, SeriesDetail,
    SeriesSummary, SessionLogPage, Shelf, ShelfSummary, SortDir, SortKey, StatsRange, StatsSummary,
    TagWeight,
};

use crate::client::ClientError;
use crate::server::OmnibusMcp;

pub mod views;

#[cfg(test)]
mod tests;

use views::{
    BookProgressView, BookmarkView, HighlightView, JournalEntryView, OwnReviewView,
    PhysicalCopyView, ProgressRecordView, ReadStatusView, ReadingAttemptView, ResumePointView,
    ReviewView, SessionLogEntryView, SessionLogPageView,
};

/// A single book handle, as returned in `unique_identifier` by the listing
/// and search tools.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct BookRef {
    /// The book's uuid (the `unique_identifier` field on book records).
    pub uuid: String,
}

/// Per-reader state `get_book` can fold into its answer, so "tell me about
/// this book for this reader" is one call rather than five.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum BookInclude {
    /// Saved positions, one per format the reader has opened.
    Progress,
    /// The reading status (unread, want_to_read, reading, rereading, finished, dnf) and
    /// the reader's reads of the book.
    ReadStatus,
    /// Kept lines with their notes.
    Highlights,
    /// Saved places.
    Bookmarks,
    /// The most recent recorded sittings on this book.
    Sessions,
    /// Physical copies on the shelf (library-wide, not per-reader).
    Copies,
}

/// Parameters for the single-book read.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct GetBookParams {
    /// The book's uuid (the `unique_identifier` field on book records).
    pub uuid: String,
    /// Which per-reader sections to fold in. Omit for metadata alone.
    #[serde(default)]
    pub include: Option<Vec<BookInclude>>,
}

/// One book's metadata plus whichever per-reader sections the caller asked
/// for. A section is absent when it was not requested; a requested section
/// that has nothing to report is present and empty (or `null`), so "not
/// asked" and "nothing there" stay distinguishable.
#[derive(Debug, Serialize, JsonSchema)]
pub struct BookDetail {
    pub book: EbookMetadata,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub progress: Option<Vec<ProgressRecordView>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub read_status: Option<Option<ReadStatusView>>,
    /// The reader's reads of the book, newest first; sent with `read_status`.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub reads: Option<Vec<ReadingAttemptView>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub highlights: Option<Vec<HighlightView>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub bookmarks: Option<Vec<BookmarkView>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub sessions: Option<Vec<SessionLogEntryView>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub copies: Option<Vec<PhysicalCopyView>>,
}

/// A numeric id handle for authors, series, and shelves.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct IdRef {
    /// The numeric `id` from the matching list tool.
    pub id: i64,
}

/// Parameters for the paginated book listing.
#[derive(Debug, Default, Deserialize, JsonSchema)]
pub struct ListBooksParams {
    /// Sort axis. Omit everything for the full (capped) library.
    pub sort: Option<SortKey>,
    /// Sort direction; required alongside `sort` when paginating.
    pub dir: Option<SortDir>,
    /// Page size.
    pub limit: Option<i64>,
    /// Opaque cursor from a previous result's `next_cursor`. Must be sent
    /// with the same `sort` and `dir` that produced it.
    pub cursor: Option<String>,
    /// Comma-separated lowercase format filter, e.g. `"epub"` or
    /// `"m4b,m4a,mp3"`.
    pub formats: Option<String>,
}

/// Parameters for full-text search.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct SearchParams {
    /// Search query. Matches title, author, series, and other metadata
    /// (not book text).
    pub q: String,
}

/// Parameters for the stats summary.
#[derive(Debug, Default, Deserialize, JsonSchema)]
pub struct StatsParams {
    /// Reporting window; defaults to the current calendar month.
    pub range: Option<StatsRange>,
    /// Another reader's id from list_household_readers; omit for the signed-in reader.
    pub user_id: Option<i64>,
}

/// Parameters for the reading-session log.
#[derive(Debug, Default, Deserialize, JsonSchema)]
pub struct SessionLogParams {
    /// Scope to one book uuid.
    pub book: Option<String>,
    /// Page size (server-clamped).
    pub limit: Option<i64>,
    /// The previous page's `next_before` cursor, echoed back verbatim.
    pub before: Option<String>,
    /// Another reader's id from list_household_readers; omit for the signed-in reader.
    pub user_id: Option<i64>,
}

/// How much of each book a feed entry carries.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum Verbosity {
    /// Enough to name the book and fetch the rest: uuid, title, creators,
    /// cover_url, formats, series.
    #[default]
    Stub,
    /// The whole book record, `get_book`-shaped — description, every
    /// identifier, every on-disk file.
    Full,
}

/// Parameters for the recent-progress feed.
#[derive(Debug, Default, Deserialize, JsonSchema)]
pub struct RecentProgressParams {
    /// How many resume points to return (default 1, server-capped).
    pub limit: Option<i64>,
    /// Book projection per entry; defaults to `stub`. Reach for `full` only
    /// when you need a field the stub omits from every entry — otherwise
    /// call `get_book` on the one book you care about.
    pub verbosity: Option<Verbosity>,
}

/// Parameters for a single book's progress read.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct BookProgressParams {
    /// The book's uuid.
    pub uuid: String,
    /// Narrow the response to one format. Omit it — the default returns
    /// every format the reader holds a position in, which is the only way
    /// to see that the two disagree.
    pub format: Option<ProgressFormat>,
}

/// One page of books plus the pagination metadata the REST endpoint carries
/// in headers (`X-Next-Cursor` / `X-Total-Count`).
#[derive(Debug, Serialize, JsonSchema)]
pub struct BookPage {
    /// The books plus the library path/error context.
    pub library: EbookLibrary,
    /// Cursor for the next page; absent at end of stream or when the request
    /// was unpaginated.
    pub next_cursor: Option<String>,
    /// Total matching books before the server's response cap.
    pub total: Option<i64>,
}

// Every answer below wraps a list or a nullable in an object: MCP requires an
// `outputSchema` root of `type: "object"`, and strict clients enforce it.

/// `list_authors`' answer.
#[derive(Debug, Serialize, JsonSchema)]
pub struct AuthorList {
    pub authors: Vec<AuthorSummary>,
}

/// `list_series`' answer.
#[derive(Debug, Serialize, JsonSchema)]
pub struct SeriesList {
    pub series: Vec<SeriesSummary>,
}

/// `list_tags`' answer.
#[derive(Debug, Serialize, JsonSchema)]
pub struct TagList {
    pub tags: Vec<TagWeight>,
}

/// `list_genres`' answer.
#[derive(Debug, Serialize, JsonSchema)]
pub struct GenreList {
    pub genres: Vec<GenreWeight>,
}

/// `list_shelves`' answer.
#[derive(Debug, Serialize, JsonSchema)]
pub struct ShelfList {
    pub shelves: Vec<ShelfSummary>,
}

/// `list_household_readers`' answer: the signed-in reader first, then each reader who shares.
#[derive(Debug, Serialize, JsonSchema)]
pub struct HouseholdReaderList {
    pub readers: Vec<HouseholdReader>,
}

/// `shelves_containing_book`'s answer.
#[derive(Debug, Serialize, JsonSchema)]
pub struct ContainingShelves {
    pub shelf_ids: Vec<i64>,
}

/// `recent_progress`' answer, most recent first.
#[derive(Debug, Serialize, JsonSchema)]
pub struct ResumeFeed {
    pub entries: Vec<ResumePointView>,
}

/// `book_progress`' answer; `progress` is null when the uuid names no book.
#[derive(Debug, Serialize, JsonSchema)]
pub struct BookProgressAnswer {
    pub progress: Option<BookProgressView>,
}

/// `book_read_status`' answer; `read_status` is null when there is none yet.
#[derive(Debug, Serialize, JsonSchema)]
pub struct ReadStatusAnswer {
    pub read_status: Option<ReadStatusView>,
    /// The reader's reads of the book, newest first; deleted reads are left out.
    pub reads: Vec<ReadingAttemptView>,
}

/// `book_highlights`' answer.
#[derive(Debug, Serialize, JsonSchema)]
pub struct HighlightList {
    pub highlights: Vec<HighlightView>,
}

/// `book_bookmarks`' answer.
#[derive(Debug, Serialize, JsonSchema)]
pub struct BookmarkList {
    pub bookmarks: Vec<BookmarkView>,
}

/// `book_reviews`' answer.
#[derive(Debug, Serialize, JsonSchema)]
pub struct BookReviewsAnswer {
    /// The signed-in user's review; null when they haven't reviewed the book.
    pub mine: Option<OwnReviewView>,
    /// Other readers' reviews: with text first, newest first by when the text was first
    /// written, then bare ratings, most recently rated first.
    pub others: Vec<ReviewView>,
    /// Every reader's stars summed up; null until two readers have rated the book.
    pub summary: Option<ReviewSummary>,
}

/// `book_journal_entries`' answer, newest first.
#[derive(Debug, Serialize, JsonSchema)]
pub struct JournalEntryList {
    pub entries: Vec<JournalEntryView>,
}

fn not_found(what: &str) -> ErrorData {
    ErrorData::invalid_params(format!("{what} not found"), None)
}

/// The contract's 404 body for a reader who doesn't share their stats, or doesn't exist.
const NOT_SHARING: &str = "this reader isn't sharing their stats";

#[tool_router(router = read_tools, vis = "pub(crate)")]
impl OmnibusMcp {
    #[tool(
        description = "Overview of what is on disk: file counts per format for the ebook and audiobook libraries, with each library's configured path (admin accounts only). Cheap sanity check that the instance has content; use list_books for the actual catalog."
    )]
    pub async fn library_overview(&self) -> Result<Json<LibraryContents>, ErrorData> {
        Ok(Json(self.client.get_json("/api/library", &[]).await?))
    }

    #[tool(
        description = "List the books in the library with full metadata (title, creators, series, subjects, genres, identifiers, formats). With no parameters returns the whole (capped) library; pass sort+dir+limit to paginate and feed next_cursor back for the following page. Book records carry the uuid handle (unique_identifier) the per-book tools take."
    )]
    pub async fn list_books(
        &self,
        Parameters(p): Parameters<ListBooksParams>,
    ) -> Result<Json<BookPage>, ErrorData> {
        let mut query: Vec<(&str, String)> = Vec::new();
        if let Some(sort) = p.sort {
            query.push(("sort", sort.as_wire().to_string()));
        }
        if let Some(dir) = p.dir {
            query.push(("dir", dir.as_wire().to_string()));
        }
        if let Some(limit) = p.limit {
            query.push(("limit", limit.to_string()));
        }
        if let Some(cursor) = p.cursor {
            query.push(("cursor", cursor));
        }
        if let Some(formats) = p.formats {
            query.push(("formats", formats));
        }
        let (library, meta) = self
            .client
            .get_json_with_meta("/api/ebooks", &query)
            .await?;
        Ok(Json(BookPage {
            library,
            next_cursor: meta.next_cursor,
            total: meta.total,
        }))
    }

    #[tool(
        description = "Fetch one book's full metadata by uuid, including its on-disk files (book_files) with per-file formats, sizes, and — for audio files — `duration_seconds`, the file's playing time in whole seconds. Pass include to fold this reader's state into the same answer — any of progress, read_status, highlights, bookmarks, sessions, copies — instead of making a call per section. Every timestamp comes back as an ISO 8601 string with its unix-seconds twin alongside it under the same name plus _epoch."
    )]
    pub async fn get_book(
        &self,
        Parameters(p): Parameters<GetBookParams>,
    ) -> Result<Json<BookDetail>, ErrorData> {
        let path = format!("/api/ebooks/{}", p.uuid);
        let book: Option<EbookMetadata> = self.client.get_json_opt(&path, &[]).await?;
        let book = book.ok_or_else(|| not_found("book"))?;

        let include = p.include.unwrap_or_default();
        let mut detail = BookDetail {
            book,
            progress: None,
            read_status: None,
            reads: None,
            highlights: None,
            bookmarks: None,
            sessions: None,
            copies: None,
        };

        if include.contains(&BookInclude::Progress) {
            detail.progress = Some(self.progress_every_format(&p.uuid).await?);
        }
        if include.contains(&BookInclude::ReadStatus) {
            let answer = self.read_status_and_reads(&p.uuid).await?;
            detail.read_status = Some(answer.read_status);
            detail.reads = Some(answer.reads);
        }
        if include.contains(&BookInclude::Highlights) {
            let path = format!("/api/highlights/book/{}", p.uuid);
            let rows: Vec<Highlight> = self.client.get_json(&path, &[]).await?;
            detail.highlights = Some(rows.into_iter().map(Into::into).collect());
        }
        if include.contains(&BookInclude::Bookmarks) {
            let path = format!("/api/bookmarks/book/{}", p.uuid);
            let rows: Vec<Bookmark> = self.client.get_json(&path, &[]).await?;
            detail.bookmarks = Some(rows.into_iter().map(Into::into).collect());
        }
        if include.contains(&BookInclude::Sessions) {
            let page: SessionLogPage = self
                .client
                .get_json("/api/stats/sessions", &[("book", p.uuid.clone())])
                .await?;
            detail.sessions = Some(page.entries.into_iter().map(Into::into).collect());
        }
        if include.contains(&BookInclude::Copies) {
            let path = format!("/api/physical/{}/copies", p.uuid);
            let rows: Vec<PhysicalCopy> = self.client.get_json(&path, &[]).await?;
            detail.copies = Some(rows.into_iter().map(Into::into).collect());
        }
        Ok(Json(detail))
    }

    /// GET path; a 404 for another reader's user_id becomes the "not sharing" tool error.
    async fn get_user_scoped<T: serde::de::DeserializeOwned>(
        &self,
        path: &str,
        query: &[(&str, String)],
        user_id: Option<i64>,
    ) -> Result<T, ErrorData> {
        match self.client.get_json(path, query).await {
            Err(ClientError::Status { status: 404, .. }) if user_id.is_some() => {
                Err(ErrorData::invalid_params(NOT_SHARING, None))
            }
            result => result.map_err(Into::into),
        }
    }

    /// The reader's status on one book and their reads of it, newest first. An unknown
    /// uuid answers no status and no reads.
    async fn read_status_and_reads(&self, uuid: &str) -> Result<ReadStatusAnswer, ErrorData> {
        let record: Option<ReadStatusRecord> = self
            .client
            .get_json(&format!("/api/read-status/{uuid}"), &[])
            .await?;
        let reads: Option<Vec<ReadingAttempt>> = self
            .client
            .get_json_opt(&format!("/api/read-status/{uuid}/reads"), &[])
            .await?;
        Ok(ReadStatusAnswer {
            read_status: record.map(Into::into),
            reads: reads
                .unwrap_or_default()
                .into_iter()
                .map(Into::into)
                .collect(),
        })
    }

    /// Every format's saved position for one book, skipping the formats the
    /// reader has never opened. One read: the endpoint answers with the whole
    /// envelope unless a `format` narrows it deliberately.
    async fn progress_every_format(
        &self,
        uuid: &str,
    ) -> Result<Vec<ProgressRecordView>, ErrorData> {
        let path = format!("/api/progress/{uuid}");
        let envelope: Option<BookProgress> = self.client.get_json(&path, &[]).await?;
        Ok(envelope
            .map(|e| e.records.into_iter().map(Into::into).collect())
            .unwrap_or_default())
    }

    #[tool(
        description = "Full-text search over book metadata (title, author, series, subjects — not book text). Returns matching books ranked by relevance; total is the full hit count before the response cap."
    )]
    pub async fn search_books(
        &self,
        Parameters(p): Parameters<SearchParams>,
    ) -> Result<Json<BookPage>, ErrorData> {
        let (library, meta) = self
            .client
            .get_json_with_meta("/api/search", &[("q", p.q)])
            .await?;
        Ok(Json(BookPage {
            library,
            next_cursor: None,
            total: meta.total,
        }))
    }

    #[tool(
        description = "List every author across both libraries with book counts. Author ids feed get_author."
    )]
    pub async fn list_authors(&self) -> Result<Json<AuthorList>, ErrorData> {
        let authors = self.client.get_json("/api/authors", &[]).await?;
        Ok(Json(AuthorList { authors }))
    }

    #[tool(
        description = "Fetch one author's detail page by id: their books across both libraries plus roles and series involvement."
    )]
    pub async fn get_author(
        &self,
        Parameters(p): Parameters<IdRef>,
    ) -> Result<Json<AuthorDetail>, ErrorData> {
        let path = format!("/api/authors/{}", p.id);
        let author: Option<AuthorDetail> = self.client.get_json_opt(&path, &[]).await?;
        author.map(Json).ok_or_else(|| not_found("author"))
    }

    #[tool(
        description = "List every series across both libraries with book counts and primary author. Series ids feed get_series."
    )]
    pub async fn list_series(&self) -> Result<Json<SeriesList>, ErrorData> {
        let series = self.client.get_json("/api/series", &[]).await?;
        Ok(Json(SeriesList { series }))
    }

    #[tool(description = "Fetch one series' detail by id: its books in series order.")]
    pub async fn get_series(
        &self,
        Parameters(p): Parameters<IdRef>,
    ) -> Result<Json<SeriesDetail>, ErrorData> {
        let path = format!("/api/series/{}", p.id);
        let series: Option<SeriesDetail> = self.client.get_json_opt(&path, &[]).await?;
        series.map(Json).ok_or_else(|| not_found("series"))
    }

    #[tool(
        description = "The weighted tag cloud: every subject/tag in the library with how many books carry it."
    )]
    pub async fn list_tags(&self) -> Result<Json<TagList>, ErrorData> {
        let tags = self.client.get_json("/api/tags", &[]).await?;
        Ok(Json(TagList { tags }))
    }

    #[tool(
        description = "The weighted genre cloud: every user-assigned genre with how many books carry it. Genres are user-curated (unlike tags, which come from the files)."
    )]
    pub async fn list_genres(&self) -> Result<Json<GenreList>, ErrorData> {
        let genres = self.client.get_json("/api/genres", &[]).await?;
        Ok(Json(GenreList { genres }))
    }

    #[tool(
        description = "List every shelf visible to the signed-in user, with kind (manual or smart/rule-based), visibility, live book counts, and favorite (whether the user favorited it, which puts it on their Library row). Shelf ids feed get_shelf."
    )]
    pub async fn list_shelves(&self) -> Result<Json<ShelfList>, ErrorData> {
        let rows: Vec<serde_json::Value> = self.client.get_json("/api/shelves", &[]).await?;
        // An older server still lists the retired `wishlist` kind; any other unreadable row is drift.
        let shelves = rows
            .into_iter()
            .filter(|row| row["kind"] != "wishlist")
            .map(|row| {
                serde_json::from_value(row).map_err(|e| ClientError::Decode {
                    path: "/api/shelves".into(),
                    message: e.to_string(),
                })
            })
            .collect::<Result<_, _>>()?;
        Ok(Json(ShelfList { shelves }))
    }

    #[tool(
        description = "Fetch one shelf by id, including its smart-shelf rules (field/op/value with match mode) when it is rule-based."
    )]
    pub async fn get_shelf(
        &self,
        Parameters(p): Parameters<IdRef>,
    ) -> Result<Json<Shelf>, ErrorData> {
        let path = format!("/api/shelves/{}", p.id);
        let shelf: Option<Shelf> = self.client.get_json_opt(&path, &[]).await?;
        shelf.map(Json).ok_or_else(|| not_found("shelf"))
    }

    #[tool(
        description = "Which visible hand-picked shelves contain this book — returns their ids as shelf_ids."
    )]
    pub async fn shelves_containing_book(
        &self,
        Parameters(p): Parameters<BookRef>,
    ) -> Result<Json<ContainingShelves>, ErrorData> {
        let path = format!("/api/shelves/containing/{}", p.uuid);
        let shelf_ids = self.client.get_json(&path, &[]).await?;
        Ok(Json(ContainingShelves { shelf_ids }))
    }

    #[tool(
        description = "The household's readers whose reading stats you can read: the signed-in reader first (is_you: true), then every other reader who shares their stats, ordered by name. Pass a reader's id as user_id to reading_stats or reading_sessions to read theirs; readers who don't share are not listed."
    )]
    pub async fn list_household_readers(&self) -> Result<Json<HouseholdReaderList>, ErrorData> {
        let readers = self.client.get_json("/api/users", &[]).await?;
        Ok(Json(HouseholdReaderList { readers }))
    }

    #[tool(
        description = "Reading/listening stats over a window (week, month, year, all_time) — the signed-in user's, or another household reader's when user_id is given (ids from list_household_readers): totals, streaks, per-day activity, top books/authors, superlatives, and goal progress. Every finished read counts as a completion, so a reread book counts twice in books_finished and appears twice in finished_books; dnf_reads lists the reads the reader gave up on (did not finish) in the window, with furthest_percent (how far they got, absent when no position was recorded) — they never count as finished, though their reading time does. A reader who doesn't share their stats answers with an error saying so. Day-granularity fields (as_of_day, busiest_week_start, every heatmap day) are already YYYY-MM-DD; the exceptions are finished_books[].finished_at and dnf_reads[].ended_at, which are unix seconds (dnf_reads[].ended_at_iso carries the ISO form)."
    )]
    pub async fn reading_stats(
        &self,
        Parameters(p): Parameters<StatsParams>,
    ) -> Result<Json<StatsSummary>, ErrorData> {
        let mut query: Vec<(&str, String)> = Vec::new();
        if let Some(range) = p.range {
            query.push(("range", range.as_query().to_string()));
        }
        if let Some(user_id) = p.user_id {
            query.push(("user_id", user_id.to_string()));
        }
        Ok(Json(
            self.get_user_scoped("/api/stats", &query, p.user_id)
                .await?,
        ))
    }

    #[tool(
        description = "The reading-session log, newest first — the signed-in user's, or another household reader's when user_id is given (ids from list_household_readers; a reader who doesn't share their stats answers with an error saying so). One entry per recorded sitting with book, format, and duration. Paginate by echoing next_before back as before, keeping the same user_id; optionally scope to one book uuid. A sitting's format is reading | listening | mixed, which is deliberately wider than the epub | audio a progress record carries: a sitting can span both formats, a saved position cannot. The mapping is reading=epub, listening=audio, and mixed=both in one sitting. started_at and ended_at are ISO 8601, with unix seconds alongside under started_at_epoch / ended_at_epoch; seconds is time actually recorded, not ended_at minus started_at."
    )]
    pub async fn reading_sessions(
        &self,
        Parameters(p): Parameters<SessionLogParams>,
    ) -> Result<Json<SessionLogPageView>, ErrorData> {
        let mut query: Vec<(&str, String)> = Vec::new();
        if let Some(book) = p.book {
            query.push(("book", book));
        }
        if let Some(limit) = p.limit {
            query.push(("limit", limit.to_string()));
        }
        if let Some(before) = p.before {
            query.push(("before", before));
        }
        if let Some(user_id) = p.user_id {
            query.push(("user_id", user_id.to_string()));
        }
        let page: SessionLogPage = self
            .get_user_scoped("/api/stats/sessions", &query, p.user_id)
            .await?;
        Ok(Json(page.into()))
    }

    #[tool(
        description = "The signed-in user's most recent in-progress books — the 'pick up where you left off' feed. Each entry carries the position record (with its `total_duration_seconds` and `resolved` chapter block, same shape book_progress returns) and `audio_part`/`audio_part_count`. `audio_part` is a STRUCTURAL part of an audiobook file, not a book chapter: a 65-chapter novel stored as a 4-part M4B reports part 4 of 4, which does not mean the reader is near the end. For chapters, read `record.resolved`.\n\nThe book comes back as a stub by default (uuid, title, creators, cover_url, formats, series); call get_book on a uuid for the rest, or pass verbosity: \"full\" to inline every book record. A progress record's format is epub | audio — narrower than a reading session's reading | listening | mixed, because a saved position belongs to one format. Timestamps are ISO 8601 with unix seconds alongside under the same name plus _epoch."
    )]
    pub async fn recent_progress(
        &self,
        Parameters(p): Parameters<RecentProgressParams>,
    ) -> Result<Json<ResumeFeed>, ErrorData> {
        let mut query: Vec<(&str, String)> = Vec::new();
        if let Some(limit) = p.limit {
            query.push(("limit", limit.to_string()));
        }
        let points: Vec<ResumePoint> = self.client.get_json("/api/progress/recent", &query).await?;
        let full = p.verbosity.unwrap_or_default() == Verbosity::Full;
        let entries = points
            .into_iter()
            .map(|point| ResumePointView::project(point, full))
            .collect();
        Ok(Json(ResumeFeed { entries }))
    }

    #[tool(
        description = "The signed-in user's saved position in one book. By default this returns EVERY format they have a position in, not just the ebook: `records` holds one entry per format, and `furthest` names the one that represents where the reader actually is. Read `furthest` — a reader 87% through the audiobook and 47% through the EPUB is 87% through the book, and answering from the EPUB record alone is how you tell them the wrong thing. Pass `format` only to narrow to one side deliberately. Each record carries the position as stored (`epub_cfi` or `audio_position_seconds`), a whole-book `progress_percent` (computed for audio, so no runtime is ever needed out of band), `total_duration_seconds` for audio, and a `resolved` block naming the place: `chapter_title`, 1-based `chapter_ordinal` of `chapters_total`, `percent_through_chapter`, `percent_through_book`, and `spine_index` for ebooks. `resolved.confidence` is `high` or `low` — `low` means the structure behind it is coarse (a percent-only position, or audio marks that are one-per-file rather than real chapters), so report it as approximate rather than exact. Never reverse-engineer a CFI or divide seconds by a guessed runtime; the answer is in `resolved`. The envelope also carries `linked` and, for a linked book, the `cross_format` candidate for picking up in the other format. A record's `format` is epub | audio — narrower than a reading session's reading | listening | mixed, because a saved position belongs to one format; the mapping is reading=epub and listening=audio, and mixed has no progress-record equivalent. Timestamps are ISO 8601 with unix seconds alongside under the same name plus _epoch. Prefer get_book with include when you want more than one section of a book's reader state. The envelope comes back under `progress`, which is null when the uuid names no book; a real book the reader has never opened returns an empty `records`."
    )]
    pub async fn book_progress(
        &self,
        Parameters(p): Parameters<BookProgressParams>,
    ) -> Result<Json<BookProgressAnswer>, ErrorData> {
        // Exhaustive match rather than a serde round-trip: a new variant
        // fails the build here instead of silently narrowing to the wrong one.
        let query: Vec<(&str, String)> = match p.format {
            Some(ProgressFormat::Epub) => vec![("format", "epub".to_string())],
            Some(ProgressFormat::Audio) => vec![("format", "audio".to_string())],
            None => Vec::new(),
        };
        let path = format!("/api/progress/{}", p.uuid);
        let envelope: Option<BookProgress> = self.client.get_json(&path, &query).await?;
        Ok(Json(BookProgressAnswer {
            progress: envelope.map(Into::into),
        }))
    }

    #[tool(
        description = "The signed-in user's reading status for one book and every time they have read it. `reading_status` is unread, want_to_read, reading, rereading (reading again after a finish), finished or dnf (did not finish); `status` is the same in three values. `has_finished_read` says whether any read finished. `reads` lists each read newest first with its number (1 is the oldest), outcome (open, finished or dnf), start and end (absent when unknown or still open), seconds read, and for a DNF read how far it got as furthest_percent. `read_status` is null when the book has no state yet — treat that as unread. Ratings and reviews come from book_reviews. Timestamps are ISO 8601, with unix seconds alongside under the same name plus _epoch. Read-only: nothing here changes a status or a read."
    )]
    pub async fn book_read_status(
        &self,
        Parameters(p): Parameters<BookRef>,
    ) -> Result<Json<ReadStatusAnswer>, ErrorData> {
        Ok(Json(self.read_status_and_reads(&p.uuid).await?))
    }

    #[tool(
        description = "The signed-in user's highlights in one book: highlighted text with color, optional note, EPUB CFI location, who it is shared with (audience, and for a club audience the clubs, one or more, each with id and name), and whether the assistant wrote it. created_at is ISO 8601, with unix seconds alongside under created_at_epoch."
    )]
    pub async fn book_highlights(
        &self,
        Parameters(p): Parameters<BookRef>,
    ) -> Result<Json<HighlightList>, ErrorData> {
        let path = format!("/api/highlights/book/{}", p.uuid);
        let rows: Vec<Highlight> = self.client.get_json(&path, &[]).await?;
        let highlights = rows.into_iter().map(Into::into).collect();
        Ok(Json(HighlightList { highlights }))
    }

    #[tool(
        description = "The signed-in user's bookmarks in one book — reader positions (EPUB CFI) or audiobook timestamps (seconds). created_at is ISO 8601, with unix seconds alongside under created_at_epoch."
    )]
    pub async fn book_bookmarks(
        &self,
        Parameters(p): Parameters<BookRef>,
    ) -> Result<Json<BookmarkList>, ErrorData> {
        let path = format!("/api/bookmarks/book/{}", p.uuid);
        let rows: Vec<Bookmark> = self.client.get_json(&path, &[]).await?;
        let bookmarks = rows.into_iter().map(Into::into).collect();
        Ok(Json(BookmarkList { bookmarks }))
    }

    #[tool(
        description = "Reviews of one book: the signed-in user's own (stars from 0.5 to 5 in half steps, Markdown text, private notes only they see, spoiler flag), every other reader's stars and text, and a summary (average, count, half-star buckets) once two readers have rated it. A review flagged as a spoiler gives away the plot in its text, never in its stars. Timestamps are ISO 8601, with unix seconds alongside under the same name plus _epoch."
    )]
    pub async fn book_reviews(
        &self,
        Parameters(p): Parameters<BookRef>,
    ) -> Result<Json<BookReviewsAnswer>, ErrorData> {
        let path = format!("/api/reviews/{}", p.uuid);
        let reviews: Option<BookReviews> = self.client.get_json_opt(&path, &[]).await?;
        let reviews = reviews.ok_or_else(|| not_found("book"))?;
        Ok(Json(BookReviewsAnswer {
            mine: reviews.mine.map(Into::into),
            others: reviews.others.into_iter().map(Into::into).collect(),
            summary: reviews.summary,
        }))
    }

    #[tool(
        description = "Journal entries for one book, newest first: every user's published entries plus the signed-in user's own drafts, with rendered HTML bodies. created_at and updated_at are ISO 8601, with unix seconds alongside under the same name plus _epoch."
    )]
    pub async fn book_journal_entries(
        &self,
        Parameters(p): Parameters<BookRef>,
    ) -> Result<Json<JournalEntryList>, ErrorData> {
        let path = format!("/api/journals/book/{}", p.uuid);
        let rows: Vec<JournalEntry> = self.client.get_json(&path, &[]).await?;
        let entries = rows.into_iter().map(Into::into).collect();
        Ok(Json(JournalEntryList { entries }))
    }
}
