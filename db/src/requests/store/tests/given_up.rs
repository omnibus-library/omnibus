//! `given_up_guids`: which versions a request tried and gave up, read for the search.

use super::*;

mod given_up_guids {
    use super::*;

    #[tokio::test]
    async fn lists_the_versions_the_request_gave_up_and_no_others() {
        let pool = pool().await;
        let id = start_looking(&pool).await;
        seed_result(&pool, id, "gave up", 0.0, 1).await;
        seed_result(&pool, id, "dropped", 0.0, 1).await;
        seed_result(&pool, id, "offered", 800.0, 0).await;
        sqlx::query("UPDATE book_request_results SET tried = 1 WHERE guid = 'gave up'")
            .execute(&pool)
            .await
            .unwrap();

        let given_up = given_up_guids(&pool, id).await.unwrap();

        assert_eq!(given_up, ["gave up"]);
    }

    #[tokio::test]
    async fn propagates_a_db_error_when_the_pool_is_closed() {
        let pool = pool().await;
        pool.close().await;

        let result = given_up_guids(&pool, 1).await;

        assert!(matches!(result, Err(RequestError::Db(_))));
    }
}
