//! The clubs a highlight is shared with, as its author sees them: every club
//! linked in `annotation_clubs`, by name then id. Which of them another reader
//! is shown is the shared-notes gate's business, never this one's.

use std::collections::HashMap;

use omnibus_shared::{Highlight, NoteAudience, NoteClub};
use sqlx::{QueryBuilder, Sqlite, SqlitePool};

/// Ids per `IN (...)` list, well under SQLite's bound-parameter cap.
const CHUNK: usize = 500;

/// Fill `clubs` on every club-audience highlight in `highlights`.
pub(super) async fn attach_clubs(
    pool: &SqlitePool,
    highlights: &mut [Highlight],
) -> Result<(), sqlx::Error> {
    let ids: Vec<i64> = highlights
        .iter()
        .filter(|h| h.audience == NoteAudience::Club)
        .map(|h| h.id)
        .collect();
    let mut by_id: HashMap<i64, Vec<NoteClub>> = HashMap::new();
    for chunk in ids.chunks(CHUNK) {
        let mut q: QueryBuilder<Sqlite> = QueryBuilder::new(
            "SELECT ac.annotation_id, c.id, c.name FROM annotation_clubs ac
             JOIN clubs c ON c.id = ac.club_id
             WHERE ac.annotation_id IN (",
        );
        let mut list = q.separated(", ");
        for id in chunk {
            list.push_bind(id);
        }
        q.push(") ORDER BY c.name COLLATE NOCASE, c.id");
        let rows: Vec<(i64, i64, String)> = q.build_query_as().fetch_all(pool).await?;
        for (annotation_id, id, name) in rows {
            by_id
                .entry(annotation_id)
                .or_default()
                .push(NoteClub { id, name });
        }
    }
    for h in highlights {
        h.clubs = by_id.remove(&h.id).unwrap_or_default();
    }
    Ok(())
}
