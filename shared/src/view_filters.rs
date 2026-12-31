//! Library filter clauses: the persisted, per-library filter a reader builds
//! on All Books and shelves, shared by the web UI, the REST listing and the
//! db filter engine. Values OR within a clause; clauses AND together.

use serde::{Deserialize, Serialize};

use crate::ebook::EbookMetadata;
use crate::shelves::SHELF_RULE_VALUE_MAX_LEN;

#[cfg(test)]
mod tests;

/// The book attribute a `FilterClause` matches. The values of a `shelf` clause are shelf
/// ids written as decimal strings. The values of a `status` clause are reading statuses
/// (`unread`, `want_to_read`, `reading`, `rereading`, `finished`, `dnf`), matched against
/// the asking reader's own status; `unread` includes books they never touched. Stats
/// exclusions take no `status` clause.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[serde(rename_all = "snake_case")]
pub enum FilterField {
    Tag,
    Genre,
    Author,
    Series,
    Format,
    Shelf,
    Status,
}

/// Most clauses a [`ViewFilters`] may carry.
pub const MAX_FILTER_CLAUSES: usize = 16;

/// Most values one [`FilterClause`] may list.
pub const MAX_FILTER_VALUES: usize = 64;

/// Most values a [`ViewFilters`] may list across all its clauses. Four binds a value
/// (the stats-exclusion diff binds a shelf value twice, in two predicates) plus eight a
/// shelf clause keeps the stats-exclusion diff under SQLite's 999 binds.
pub const MAX_FILTER_TOTAL_VALUES: usize = 200;

/// Whether a clause keeps the books that match it or drops them.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[serde(rename_all = "snake_case")]
pub enum FilterMode {
    Include,
    Exclude,
}

/// One clause of a library filter. A book matches it when it carries any of `values`,
/// compared after trimming whitespace and ignoring ASCII letter case. Up to 64 values of
/// up to 512 characters each, none blank.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct FilterClause {
    pub field: FilterField,
    pub mode: FilterMode,
    pub values: Vec<String>,
}

impl FilterClause {
    /// A clause matching `field` against `values` in the given `mode`.
    pub fn new(field: FilterField, mode: FilterMode, values: &[&str]) -> Self {
        Self {
            field,
            mode,
            values: values.iter().map(|v| v.to_string()).collect(),
        }
    }

    /// The values that can match: trimmed, blanks dropped.
    pub fn usable_values(&self) -> impl Iterator<Item = &str> {
        self.values
            .iter()
            .map(|v| v.trim())
            .filter(|v| !v.is_empty())
    }
}

/// A library filter. A book passes when it matches every clause. Up to 16 clauses and 200
/// values in all.
/// Format values are lowercase, such as `epub` or `m4b`. On input it also takes the older
/// `authors`, `series`, `formats`, `tags` and `genres` lists, each read as an include
/// clause. Output carries `clauses` only.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[serde(from = "ViewFiltersWire")]
pub struct ViewFilters {
    pub clauses: Vec<FilterClause>,
}

/// Every key a stored or posted filter has ever carried.
#[derive(Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
struct ViewFiltersWire {
    #[serde(default)]
    clauses: Vec<FilterClause>,
    #[serde(default)]
    authors: Vec<String>,
    #[serde(default)]
    series: Vec<String>,
    #[serde(default)]
    formats: Vec<String>,
    #[serde(default)]
    tags: Vec<String>,
    #[serde(default)]
    genres: Vec<String>,
}

impl From<ViewFiltersWire> for ViewFilters {
    /// One include clause per legacy facet (author, series, format, tag, genre)
    /// that keeps a usable value, then `clauses` verbatim.
    fn from(wire: ViewFiltersWire) -> Self {
        let legacy = [
            (FilterField::Author, wire.authors),
            (FilterField::Series, wire.series),
            (FilterField::Format, wire.formats),
            (FilterField::Tag, wire.tags),
            (FilterField::Genre, wire.genres),
        ];
        let mut budget = MAX_FILTER_TOTAL_VALUES;
        let clauses = legacy
            .into_iter()
            .filter_map(|(field, values)| {
                let clause = legacy_clause(field, values, budget)?;
                budget -= clause.values.len();
                Some(clause)
            })
            .chain(wire.clauses)
            .collect();
        Self { clauses }
    }
}

/// An include clause over the values of a stored facet that [`ViewFilters::validate`]
/// would accept, so a stored legacy facet never loads into a filter the API rejects. It keeps
/// at most `budget` values, what is left of [`MAX_FILTER_TOTAL_VALUES`].
fn legacy_clause(field: FilterField, values: Vec<String>, budget: usize) -> Option<FilterClause> {
    let values: Vec<String> = values
        .into_iter()
        .filter(|v| !v.trim().is_empty() && v.chars().count() <= SHELF_RULE_VALUE_MAX_LEN)
        .take(MAX_FILTER_VALUES.min(budget))
        .collect();
    (!values.is_empty()).then_some(FilterClause {
        field,
        mode: FilterMode::Include,
        values,
    })
}

impl ViewFilters {
    /// `true` when no clause has a usable value, so the filter keeps every book.
    pub fn is_empty(&self) -> bool {
        self.clauses
            .iter()
            .all(|clause| clause.usable_values().next().is_none())
    }

    /// Whether `book` passes every clause, over metadata with overrides already
    /// merged. A clause it can decide rules a book out even when a shelf or status
    /// clause is present; `None` when the rest pass and one remains, since those are
    /// the server's to answer and a guess would read as fact.
    pub fn matches(&self, book: &EbookMetadata) -> Option<bool> {
        let mut undecided = false;
        for clause in &self.clauses {
            match clause_matches(clause, book) {
                Some(false) => return Some(false),
                Some(true) => {}
                None => undecided = true,
            }
        }
        (!undecided).then_some(true)
    }

    /// Reject filters over the clause, value or total-value caps, or a clause no
    /// book could be matched by.
    pub fn validate(&self) -> Result<(), String> {
        if self.clauses.len() > MAX_FILTER_CLAUSES {
            return Err(format!(
                "a filter may have at most {MAX_FILTER_CLAUSES} clauses"
            ));
        }
        if self.clauses.iter().map(|c| c.values.len()).sum::<usize>() > MAX_FILTER_TOTAL_VALUES {
            return Err(format!(
                "a filter may have at most {MAX_FILTER_TOTAL_VALUES} values in all"
            ));
        }
        self.clauses.iter().try_for_each(validate_clause)
    }

    /// The `?filter=` value: a JSON array of [`FilterClause`], `None` when empty.
    /// Not percent-encoded.
    pub fn to_query_param(&self) -> Option<String> {
        if self.is_empty() {
            return None;
        }
        serde_json::to_string(&self.clauses).ok()
    }

    /// Parse and validate a `?filter=` value.
    pub fn from_query_param(raw: &str) -> Result<ViewFilters, String> {
        let clauses: Vec<FilterClause> = serde_json::from_str(raw).map_err(|e| e.to_string())?;
        let filters = ViewFilters { clauses };
        filters.validate()?;
        Ok(filters)
    }
}

/// Mirrors the db engine: values are trimmed, compared ASCII-case-insensitively,
/// and a clause with no usable value matches every book.
fn clause_matches(clause: &FilterClause, book: &EbookMetadata) -> Option<bool> {
    if matches!(clause.field, FilterField::Shelf | FilterField::Status) {
        return None;
    }
    if clause.usable_values().next().is_none() {
        return Some(true);
    }
    let carries_one = clause
        .usable_values()
        .any(|wanted| holds(book, clause.field, wanted));
    Some(carries_one == (clause.mode == FilterMode::Include))
}

/// Whether `book` carries `wanted` under `field`. Always `false` for a shelf or a
/// status, which the book alone can't answer; `clause_matches` settles those first.
fn holds(book: &EbookMetadata, field: FilterField, wanted: &str) -> bool {
    let is_wanted = |held: &str| held.eq_ignore_ascii_case(wanted);
    match field {
        FilterField::Tag => book.subjects.iter().any(|v| is_wanted(v)),
        FilterField::Genre => book.genres.iter().any(|v| is_wanted(v)),
        FilterField::Format => book.formats.iter().any(|v| is_wanted(v)),
        FilterField::Author => book.creators.iter().any(|c| is_wanted(&c.name)),
        FilterField::Series => book.series.as_deref().is_some_and(is_wanted),
        FilterField::Shelf | FilterField::Status => false,
    }
}

fn validate_clause(clause: &FilterClause) -> Result<(), String> {
    if clause.values.is_empty() {
        return Err("a filter clause needs at least one value".into());
    }
    if clause.values.len() > MAX_FILTER_VALUES {
        return Err(format!(
            "a filter clause may have at most {MAX_FILTER_VALUES} values"
        ));
    }
    clause
        .values
        .iter()
        .try_for_each(|value| validate_value(clause.field, value))
}

fn validate_value(field: FilterField, value: &str) -> Result<(), String> {
    if value.trim().is_empty() {
        return Err("a filter value must not be blank".into());
    }
    if value.chars().count() > SHELF_RULE_VALUE_MAX_LEN {
        return Err(format!(
            "a filter value must be ≤ {SHELF_RULE_VALUE_MAX_LEN} characters"
        ));
    }
    if field == FilterField::Shelf && value.trim().parse::<i64>().is_err() {
        return Err("a shelf filter value must be a shelf id".into());
    }
    if field == FilterField::Status && status_token(value).is_none() {
        return Err(format!("unknown reading status {:?}", value.trim()));
    }
    Ok(())
}

/// The reading status a `status` clause value names, trimmed and ignoring ASCII case.
pub fn status_token(value: &str) -> Option<crate::ReadingStatus> {
    crate::ReadingStatus::from_str(&value.trim().to_ascii_lowercase())
}
