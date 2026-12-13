//! Cancelling a request and taking the cancel back: who may, the states that allow it, and
//! the grace that keeps the download going.

use super::*;

fn cancel_uri(id: i64) -> String {
    format!("/api/requests/{id}/cancel")
}

async fn set_state(pool: &SqlitePool, id: i64, state: &str) {
    sqlx::query("UPDATE book_requests SET state = ? WHERE id = ?")
        .bind(state)
        .bind(id)
        .execute(pool)
        .await
        .unwrap();
}

mod post_cancel_request {
    use super::*;

    #[tokio::test]
    async fn marks_the_request_cancelled_with_an_undo_deadline_and_wakes_the_poller() {
        let (app, state, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        set_state(&pool, id, "on_its_way").await;
        let before = store::unix_now();

        let res = send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::OK);
        let body: BookRequest = body_json(res).await;
        assert_eq!(body.state, RequestState::Cancelled);
        assert_eq!(body.cancelled_by, Some(ada));
        assert!(body.cancel_at.unwrap() >= before + store::CANCEL_GRACE_SECS);
        let woken = tokio::time::timeout(Duration::from_secs(1), state.request_kick().notified());
        assert!(woken.await.is_ok());
    }

    #[tokio::test]
    async fn cancels_a_stuck_request() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        set_state(&pool, id, "stuck").await;

        let res = send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::OK);
        let body: BookRequest = body_json(res).await;
        assert_eq!(body.state, RequestState::Cancelled);
        assert!(body.cancel_at.is_some());
    }

    #[tokio::test]
    async fn says_why_when_already_cancelled() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        let res = send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::CONFLICT);
        assert_eq!(
            body_text(res).await,
            "this request is already cancelled or downloaded"
        );
    }

    #[tokio::test]
    async fn lets_a_reader_who_can_neither_ask_nor_pick_cancel_their_own_request() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (plain, token) = reader(&pool, "plain").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, plain, &uuid).await;

        let res = send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::OK);
        let row = store::get(&pool, id).await.unwrap().unwrap();
        assert_eq!(row.cancelled_by, Some(plain));
    }

    #[tokio::test]
    async fn answers_403_to_another_reader_who_cannot_pick_versions() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, _) = requester(&pool, "ada").await;
        let (_, grace) = asker(&pool, "grace").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;

        let res = send(&app, "POST", &cancel_uri(id), Some(&grace), None).await;

        assert_eq!(res.status(), StatusCode::FORBIDDEN);
        let row = store::get(&pool, id).await.unwrap().unwrap();
        assert_eq!(row.state, RequestState::Looking);
    }

    #[tokio::test]
    async fn lets_a_chooser_and_an_admin_cancel_another_readers_request() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, _) = requester(&pool, "ada").await;
        let (_, picker) = chooser(&pool, "picker").await;
        let admin = admin_token(&pool).await;

        for (n, token) in [picker, admin].iter().enumerate() {
            let uuid = seed_book(&pool, &format!("Dracula {n}")).await;
            let id = seed_request(&pool, ada, &uuid).await;

            let res = send(&app, "POST", &cancel_uri(id), Some(token), None).await;

            assert_eq!(res.status(), StatusCode::OK);
            let row = store::get(&pool, id).await.unwrap().unwrap();
            assert!(row.cancelled_by.is_some_and(|by| by != ada), "token {n}");
        }
    }

    #[tokio::test]
    async fn answers_500_when_the_database_fails() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (_, token) = requester(&pool, "ada").await;
        pool.close().await;

        let res = send(&app, "POST", &cancel_uri(1), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
    }

    #[tokio::test]
    async fn answers_404_for_an_unknown_request_to_a_reader_who_cannot_pick_versions() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (_, token) = reader(&pool, "plain").await;

        let res = send(&app, "POST", &cancel_uri(999), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::NOT_FOUND);
    }
}

mod delete_cancel_request {
    use super::*;

    #[tokio::test]
    async fn restores_the_request_while_the_grace_lasts() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        set_state(&pool, id, "on_its_way").await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        let res = send(&app, "DELETE", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::OK);
        let body: BookRequest = body_json(res).await;
        assert_eq!(body.state, RequestState::OnItsWay);
        assert_eq!(body.cancel_at, None);
    }

    #[tokio::test]
    async fn answers_409_once_the_grace_has_ended() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;
        sqlx::query("UPDATE book_requests SET cancel_at = ? WHERE id = ?")
            .bind(store::unix_now() - 1)
            .bind(id)
            .execute(&pool)
            .await
            .unwrap();

        let res = send(&app, "DELETE", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::CONFLICT);
    }

    #[tokio::test]
    async fn searches_again_for_a_request_cancelled_while_looking() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        let res = send(&app, "DELETE", &cancel_uri(id), Some(&token), None).await;

        let body: BookRequest = body_json(res).await;
        assert_eq!(body.state, RequestState::Looking);
        // No Prowlarr is set up, so the new search ends stuck.
        wait_for_request_state(&pool, id, RequestState::Stuck).await;
    }

    #[tokio::test]
    async fn answers_403_to_a_reader_who_can_neither_ask_nor_pick_undoing_their_own_cancel() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (plain, token) = reader(&pool, "plain").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, plain, &uuid).await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        let res = send(&app, "DELETE", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::FORBIDDEN);
        let row = store::get(&pool, id).await.unwrap().unwrap();
        assert_eq!(row.state, RequestState::Cancelled);
    }

    #[tokio::test]
    async fn lets_a_reader_who_can_ask_undo_their_own_cancel() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, token) = asker(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        set_state(&pool, id, "on_its_way").await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        let res = send(&app, "DELETE", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::OK);
    }

    #[tokio::test]
    async fn answers_429_and_leaves_it_cancelled_when_the_reader_started_too_many_lately() {
        let (app, state, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;
        for _ in 0..10 {
            state.request_starts().record(ada);
        }

        let res = send(&app, "DELETE", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::TOO_MANY_REQUESTS);
        let row = store::get(&pool, id).await.unwrap().unwrap();
        assert_eq!(row.state, RequestState::Cancelled);
    }

    #[tokio::test]
    async fn restores_a_stuck_request_though_the_reader_started_too_many_lately() {
        let (app, state, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        set_state(&pool, id, "stuck").await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;
        for _ in 0..10 {
            state.request_starts().record(ada);
        }

        let res = send(&app, "DELETE", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::OK);
        let body: BookRequest = body_json(res).await;
        assert_eq!(body.state, RequestState::Stuck);
    }

    #[tokio::test]
    async fn answers_403_to_another_reader_who_cannot_pick_versions() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let (_, grace) = asker(&pool, "grace").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        let res = send(&app, "DELETE", &cancel_uri(id), Some(&grace), None).await;

        assert_eq!(res.status(), StatusCode::FORBIDDEN);
    }

    #[tokio::test]
    async fn lets_a_chooser_undo_another_readers_cancel() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let (_, picker) = chooser(&pool, "picker").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;

        let res = send(&app, "DELETE", &cancel_uri(id), Some(&picker), None).await;

        assert_eq!(res.status(), StatusCode::OK);
    }

    #[tokio::test]
    async fn charges_the_new_search_to_the_start_cap() {
        let (app, state, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;
        for _ in 0..9 {
            state.request_starts().record(ada);
        }

        send(&app, "DELETE", &cancel_uri(id), Some(&token), None).await;

        assert!(!state.request_starts().has_room(ada));
    }

    #[tokio::test]
    async fn answers_409_once_the_reader_started_another_request_for_the_book() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (ada, token) = requester(&pool, "ada").await;
        let uuid = seed_book(&pool, "Dracula").await;
        let id = seed_request(&pool, ada, &uuid).await;
        send(&app, "POST", &cancel_uri(id), Some(&token), None).await;
        seed_request(&pool, ada, &uuid).await;

        let res = send(&app, "DELETE", &cancel_uri(id), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::CONFLICT);
    }

    #[tokio::test]
    async fn answers_500_when_the_database_fails() {
        let (app, _, pool) = fixture_book_requests(true).await;
        let (_, token) = requester(&pool, "ada").await;
        pool.close().await;

        let res = send(&app, "DELETE", &cancel_uri(1), Some(&token), None).await;

        assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
    }
}
