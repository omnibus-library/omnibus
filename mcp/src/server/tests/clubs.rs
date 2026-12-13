//! The club family against a recording stub: tool listing (and the owner and
//! admin powers deliberately missing), the reads, each member write, the REST
//! rules surfacing as model-readable errors, the confirm gate on both sharing
//! tools, and the audience book_highlights shows them.

use std::sync::{Arc, Mutex};

use axum::extract::{Path, State};
use axum::http::StatusCode;
use axum::routing::{delete, get, post, put};
use axum::{Json as AxumJson, Router};
use rmcp::handler::server::wrapper::Parameters;

use omnibus_shared::{
    Club, ClubPerson, ClubRole, ClubSummary, ClubVisibility, Highlight, HighlightColor,
    NoteAudience, NoteClub, SharedNotes,
};

use super::super::*;
use super::{offline_server, ExpectErrData};
use crate::config::Config;
use crate::tools::clubs::{
    AnswerInvitationParams, ClubRef, NotesBookRef, RemoveSuggestionParams, ShareHighlightsParams,
    SuggestBookParams, WriteSharedNoteParams,
};
use crate::tools::read::BookRef;

/// Every club tool, by MCP tool name.
const EXPECTED_CLUB_TOOLS: &[&str] = &[
    "list_clubs",
    "get_club",
    "book_shared_notes",
    "club_shared_notes",
    "join_club",
    "leave_club",
    "answer_club_invitation",
    "suggest_club_book",
    "remove_club_suggestion",
    "share_highlights",
    "write_shared_note",
];

/// The private club the stub hides, as a server hides it from an outsider.
const PRIVATE_CLUB: i64 = 9;
/// The club the stub's caller owns, so leaving it is refused.
const OWNED_CLUB: i64 = 2;
/// A book on up next that another member suggested, so withdrawing it is refused.
const THEIR_SUGGESTION: &str = "their-book";
/// The club the stub's highlight is shared with.
const SHARED_WITH_CLUB: i64 = 4;

#[derive(Default)]
struct ClubStub {
    writes: Mutex<Vec<(String, Option<serde_json::Value>)>>,
}

fn summary(id: i64) -> ClubSummary {
    ClubSummary {
        id,
        name: "Sunday Readers".into(),
        description: String::new(),
        visibility: ClubVisibility::Open,
        owner: ClubPerson {
            user_id: 1,
            name: "reader".into(),
            has_avatar: false,
        },
        member_count: 3,
        your_role: ClubRole::Member,
        created_at: 1,
        current_book: None,
        books_read: 0,
        progress: vec![],
    }
}

fn highlight() -> Highlight {
    Highlight {
        id: 41,
        book_uuid: "book-1".into(),
        epub_cfi_range: Some("epubcfi(/6/2!/4/2,/1:0,/1:5)".into()),
        color: HighlightColor::Amber,
        note: Some("n".into()),
        note_html: None,
        text: Some("quote".into()),
        client_id: None,
        created_at: 1,
        created_at_iso: None,
        spine_index: None,
        chapter_title: None,
        percent_through_book: None,
        audience: NoteAudience::Everyone,
        clubs: Vec::new(),
        by_assistant: true,
    }
}

async fn club_stub_service() -> (OmnibusMcp, Arc<ClubStub>) {
    async fn login() -> AxumJson<serde_json::Value> {
        AxumJson(serde_json::json!({
            "user": {
                "id": 1, "username": "reader", "is_admin": false,
                "can_upload": false, "can_edit": false, "can_download": true
            },
            "token": "token-1",
        }))
    }
    async fn mine() -> AxumJson<Vec<ClubSummary>> {
        AxumJson(vec![summary(1)])
    }
    async fn invitations() -> AxumJson<serde_json::Value> {
        AxumJson(serde_json::json!([]))
    }
    async fn browse() -> AxumJson<Vec<ClubSummary>> {
        AxumJson(vec![summary(5)])
    }
    async fn one(Path(id): Path<i64>) -> axum::response::Response {
        use axum::response::IntoResponse;
        if id == PRIVATE_CLUB {
            return (StatusCode::NOT_FOUND, "club not found").into_response();
        }
        AxumJson(Club {
            summary: summary(id),
            members: vec![],
            invitations: vec![],
            past_books: vec![],
            up_next: vec![],
        })
        .into_response()
    }
    async fn locked_notes() -> AxumJson<SharedNotes> {
        AxumJson(SharedNotes {
            notes: vec![],
            locked_count: 3,
        })
    }
    async fn record(
        State(stub): State<Arc<ClubStub>>,
        req: axum::http::Request<axum::body::Body>,
    ) -> (StatusCode, &'static str) {
        let path = req.uri().path().to_string();
        let bytes = axum::body::to_bytes(req.into_body(), usize::MAX)
            .await
            .unwrap();
        let body = serde_json::from_slice(&bytes).ok();
        stub.writes.lock().unwrap().push((path.clone(), body));
        if path == format!("/api/clubs/{PRIVATE_CLUB}/join") {
            return (StatusCode::NOT_FOUND, "club not found");
        }
        if path.ends_with(&format!("/suggestions/{THEIR_SUGGESTION}")) {
            return (StatusCode::FORBIDDEN, "you can't do that in this club");
        }
        if path == format!("/api/clubs/{OWNED_CLUB}/leave") {
            return (
                StatusCode::BAD_REQUEST,
                "hand ownership to another member or delete the club before leaving",
            );
        }
        (StatusCode::NO_CONTENT, "")
    }
    async fn quoted(
        State(stub): State<Arc<ClubStub>>,
        AxumJson(body): AxumJson<serde_json::Value>,
    ) -> axum::response::Response {
        use axum::response::IntoResponse;
        let rejected = body["quote"] == "nowhere";
        stub.writes
            .lock()
            .unwrap()
            .push(("/api/books/book-1/notes/quoted".into(), Some(body)));
        if rejected {
            return (StatusCode::BAD_REQUEST, "the quote isn't in that chapter").into_response();
        }
        (StatusCode::CREATED, AxumJson(highlight())).into_response()
    }

    async fn club_highlights() -> AxumJson<Vec<Highlight>> {
        AxumJson(vec![Highlight {
            audience: NoteAudience::Club,
            clubs: vec![
                NoteClub {
                    id: SHARED_WITH_CLUB,
                    name: "Alpha".into(),
                },
                NoteClub {
                    id: SHARED_WITH_CLUB + 1,
                    name: "Beta".into(),
                },
            ],
            by_assistant: false,
            ..highlight()
        }])
    }

    let stub = Arc::new(ClubStub::default());
    let app = Router::new()
        .route("/api/auth/login", post(login))
        .route("/api/clubs", get(mine))
        .route("/api/club-invitations", get(invitations))
        .route("/api/club-invitations/{id}", post(record))
        .route("/api/clubs/browse", get(browse))
        .route("/api/clubs/{id}", get(one))
        .route("/api/clubs/{id}/notes", get(locked_notes))
        .route("/api/clubs/{id}/join", post(record))
        .route("/api/clubs/{id}/leave", post(record))
        .route("/api/clubs/{id}/suggestions", post(record))
        .route("/api/clubs/{id}/suggestions/{uuid}", delete(record))
        .route("/api/highlights/book/{uuid}", get(club_highlights))
        .route("/api/books/{uuid}/shared-notes", get(locked_notes))
        .route("/api/books/{uuid}/notes/quoted", post(quoted))
        .route("/api/highlights/audience", put(record))
        .with_state(stub.clone());
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    tokio::spawn(async move {
        axum::serve(listener, app).await.unwrap();
    });
    let client = OmnibusClient::new(Config {
        base_url: format!("http://{addr}"),
        username: "reader".into(),
        password: "correct horse battery".into(),
    })
    .unwrap();
    (OmnibusMcp::new(Arc::new(client)), stub)
}

#[test]
fn club_tools_router_lists_every_expected_tool_with_a_description() {
    let tools = OmnibusMcp::club_tools().list_all();
    let names: Vec<&str> = tools.iter().map(|t| t.name.as_ref()).collect();
    for expected in EXPECTED_CLUB_TOOLS {
        assert!(names.contains(expected), "missing tool {expected}");
    }
    assert_eq!(
        tools.len(),
        EXPECTED_CLUB_TOOLS.len(),
        "extra tools: {names:?}"
    );
    assert!(tools
        .iter()
        .all(|t| t.description.as_deref().unwrap_or_default().len() > 20));
}

#[test]
fn no_tool_exercises_an_owner_or_admin_power() {
    let combined = offline_server().tool_router.list_all();
    let names: Vec<&str> = combined.iter().map(|t| t.name.as_ref()).collect();
    for forbidden in [
        "create_club",
        "update_club",
        "delete_club",
        "invite_to_club",
        "remove_club_member",
        "transfer_club_ownership",
        "start_club_book",
        "finish_club_book",
        "reorder_club_suggestions",
        "set_clubs_enabled",
    ] {
        assert!(!names.contains(&forbidden), "{forbidden} must not exist");
    }
    assert!(!crate::client::WRITE_ALLOWLIST.iter().any(|e| {
        e.contains("/owner")
            || e.contains("/suggestions/order")
            || e.contains("/members/")
            || e.contains("/invitations")
            || e.starts_with("POST /api/clubs/{id}/books")
            || e.contains("/api/settings/clubs")
            || *e == "POST /api/clubs"
    }));
}

#[tokio::test]
async fn list_clubs_gathers_mine_invitations_and_open_clubs() {
    let (service, _) = club_stub_service().await;
    let list = service.list_clubs().await.unwrap().0;
    assert_eq!(list.clubs[0].id, 1);
    assert!(list.invitations.is_empty());
    assert_eq!(list.open_clubs[0].id, 5);
}

#[tokio::test]
async fn get_club_reports_a_private_club_as_not_found_for_an_outsider() {
    let (service, _) = club_stub_service().await;
    let club = service
        .get_club(Parameters(ClubRef { club_id: 1 }))
        .await
        .unwrap();
    assert_eq!(club.0.summary.id, 1);
    let err = service
        .get_club(Parameters(ClubRef {
            club_id: PRIVATE_CLUB,
        }))
        .await
        .expect_err_data();
    assert!(err.message.contains("not found"));
}

#[tokio::test]
async fn shared_note_reads_return_locked_notes_only_as_a_count() {
    let (service, _) = club_stub_service().await;
    let book = service
        .book_shared_notes(Parameters(NotesBookRef {
            uuid: "book-1".into(),
        }))
        .await
        .unwrap();
    assert!(book.0.notes.is_empty());
    assert_eq!(book.0.locked_count, 3);
    let club = service
        .club_shared_notes(Parameters(ClubRef { club_id: 1 }))
        .await
        .unwrap();
    assert_eq!(club.0.locked_count, 3);
}

#[tokio::test]
async fn member_writes_post_to_their_routes() {
    let (service, stub) = club_stub_service().await;
    service
        .join_club(Parameters(ClubRef { club_id: 1 }))
        .await
        .unwrap();
    service
        .leave_club(Parameters(ClubRef { club_id: 1 }))
        .await
        .unwrap();
    service
        .answer_club_invitation(Parameters(AnswerInvitationParams {
            club_id: 3,
            accept: true,
        }))
        .await
        .unwrap();
    service
        .suggest_club_book(Parameters(SuggestBookParams {
            club_id: 1,
            book_uuid: "book-1".into(),
        }))
        .await
        .unwrap();
    let writes = stub.writes.lock().unwrap();
    let paths: Vec<&str> = writes.iter().map(|(p, _)| p.as_str()).collect();
    assert_eq!(
        paths,
        [
            "/api/clubs/1/join",
            "/api/clubs/1/leave",
            "/api/club-invitations/3",
            "/api/clubs/1/suggestions"
        ]
    );
    assert_eq!(writes[2].1.as_ref().unwrap()["accept"], true);
    assert_eq!(writes[3].1.as_ref().unwrap()["book_uuid"], "book-1");
}

#[tokio::test]
async fn member_writes_surface_the_rules_the_server_refuses() {
    let (service, _) = club_stub_service().await;
    let join = service
        .join_club(Parameters(ClubRef {
            club_id: PRIVATE_CLUB,
        }))
        .await
        .expect_err_data();
    assert!(join.message.contains("404"));
    let leave = service
        .leave_club(Parameters(ClubRef {
            club_id: OWNED_CLUB,
        }))
        .await
        .expect_err_data();
    assert!(leave.message.contains("hand ownership"));
}

#[tokio::test]
async fn remove_club_suggestion_deletes_the_users_own_suggestion() {
    let (service, stub) = club_stub_service().await;
    let ack = service
        .remove_club_suggestion(Parameters(RemoveSuggestionParams {
            club_id: 1,
            book_uuid: "book-1".into(),
        }))
        .await
        .unwrap();
    assert!(ack.0.done);
    let writes = stub.writes.lock().unwrap();
    assert_eq!(writes[0].0, "/api/clubs/1/suggestions/book-1");
}

#[tokio::test]
async fn remove_club_suggestion_surfaces_the_refusal_for_someone_elses_suggestion() {
    let (service, _) = club_stub_service().await;
    let err = service
        .remove_club_suggestion(Parameters(RemoveSuggestionParams {
            club_id: 1,
            book_uuid: THEIR_SUGGESTION.into(),
        }))
        .await
        .expect_err_data();
    assert!(err.message.contains("403"), "{}", err.message);
}

#[tokio::test]
async fn book_highlights_shows_every_club_a_highlight_is_shared_with() {
    let (service, _) = club_stub_service().await;
    let highlights = service
        .book_highlights(Parameters(BookRef {
            uuid: "book-1".into(),
        }))
        .await
        .unwrap()
        .0
        .highlights;
    let shared = serde_json::to_value(&highlights[0]).unwrap();
    assert_eq!(shared["audience"], "club");
    assert_eq!(shared["clubs"][0]["id"], SHARED_WITH_CLUB);
    assert_eq!(shared["clubs"][1]["name"], "Beta");
    assert_eq!(shared["by_assistant"], false);
}

#[tokio::test]
async fn share_highlights_refuses_without_confirm_and_sends_nothing() {
    let (service, stub) = club_stub_service().await;
    let err = service
        .share_highlights(Parameters(ShareHighlightsParams {
            highlight_ids: vec![1, 2],
            audience: NoteAudience::Club,
            club_ids: vec![1],
            confirm: false,
        }))
        .await
        .expect_err_data();
    assert!(err.message.contains("confirm: true"));
    assert!(stub.writes.lock().unwrap().is_empty());
}

#[tokio::test]
async fn share_highlights_sends_every_club_once_confirmed() {
    let (service, stub) = club_stub_service().await;
    service
        .share_highlights(Parameters(ShareHighlightsParams {
            highlight_ids: vec![1, 2],
            audience: NoteAudience::Club,
            club_ids: vec![1, 3],
            confirm: true,
        }))
        .await
        .unwrap();
    // Making highlights private again needs no confirmation.
    service
        .share_highlights(Parameters(ShareHighlightsParams {
            highlight_ids: vec![1],
            audience: NoteAudience::Private,
            club_ids: vec![],
            confirm: false,
        }))
        .await
        .unwrap();
    let writes = stub.writes.lock().unwrap();
    let body = writes[0].1.as_ref().unwrap();
    assert_eq!(body["audience"], "club");
    assert_eq!(body["club_ids"], serde_json::json!([1, 3]));
    assert_eq!(body["highlight_ids"], serde_json::json!([1, 2]));
}

fn note(quote: &str, confirm: bool) -> WriteSharedNoteParams {
    WriteSharedNoteParams {
        book_uuid: "book-1".into(),
        spine_index: 2,
        quote: quote.into(),
        note: "The whole book in one line".into(),
        color: None,
        audience: NoteAudience::Everyone,
        club_ids: vec![],
        confirm,
    }
}

#[tokio::test]
async fn write_shared_note_refuses_without_confirm() {
    let (service, stub) = club_stub_service().await;
    let err = service
        .write_shared_note(Parameters(note("quote", false)))
        .await
        .expect_err_data();
    assert!(err.message.contains("confirm: true"));
    assert!(stub.writes.lock().unwrap().is_empty());
}

#[tokio::test]
async fn write_shared_note_returns_the_assistant_marked_highlight_once_confirmed() {
    let (service, stub) = club_stub_service().await;
    let made = service
        .write_shared_note(Parameters(note("quote", true)))
        .await
        .unwrap();
    assert!(made.0.by_assistant);
    let writes = stub.writes.lock().unwrap();
    assert_eq!(writes[0].1.as_ref().unwrap()["spine_index"], 2);
}

#[tokio::test]
async fn write_shared_note_surfaces_a_rejected_quote() {
    let (service, _) = club_stub_service().await;
    let err = service
        .write_shared_note(Parameters(note("nowhere", true)))
        .await
        .expect_err_data();
    assert!(err.message.contains("isn't in that chapter"));
}
