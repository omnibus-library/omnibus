//! The cover backfill followed by the accent backfill: a book that shows an
//! uploaded cover takes its color from that cover, never from its file's own.

use omnibus_shared::MetadataOverrides;

use super::backfill::seed_coverless_epub;
use crate::covers::backfill_accents;
use crate::metadata_overrides::{upsert_metadata_overrides, write_override_cover};
use crate::pool::init_db;
use crate::test_support::{
    accent_of, assemble_test_epub, book_accent, make_test_dir, seed_user, solid_color_png,
    CoversTempDir,
};

use super::super::*;

#[tokio::test]
async fn backfill_accents_gives_a_book_the_color_of_its_uploaded_cover_not_its_files_after_backfill_covers(
) {
    let _covers = CoversTempDir::new("accents_override_vs_file");
    let pool = init_db("sqlite::memory:").await.unwrap();
    let dir = make_test_dir("accents-override-vs-file");
    let red = solid_color_png(200, 60, 50, 64, 96);
    let epub = assemble_test_epub(
        &[("c1.xhtml", "<html/>")],
        r#"<item id="cv" href="cover.png" media-type="image/png" properties="cover-image"/>"#,
        "",
        &[("cover.png", red.clone())],
    );
    std::fs::write(dir.join("legacy.epub"), epub).unwrap();
    let uuid = seed_coverless_epub(&pool, "legacy", &dir).await;
    let id = crate::books::resolve_book_id_by_uuid_exec(&pool, &uuid)
        .await
        .unwrap()
        .unwrap();
    let user_id = seed_user(&pool, "admin").await;
    let blue = solid_color_png(40, 80, 200, 64, 96);
    write_override_cover(&uuid, "image/png", &blue).unwrap();
    upsert_metadata_overrides(&pool, &uuid, &MetadataOverrides::default(), true, user_id)
        .await
        .unwrap();
    // The state the old write path left: an uploaded cover shown, no color.
    sqlx::query("UPDATE books SET accent_color = NULL WHERE id = ?")
        .bind(id)
        .execute(&pool)
        .await
        .unwrap();

    backfill_covers(&pool, dir.to_str().unwrap(), |_, _, _| {})
        .await
        .unwrap();
    backfill_accents(&pool).await.unwrap();

    let (_, file_cover) =
        crate::covers::find_cover_file(&uuid).expect("the file's cover is stored");
    assert_ne!(
        accent_of(&file_cover),
        accent_of(&blue),
        "the two covers must differ in color for this test to tell them apart"
    );
    assert_eq!(book_accent(&pool, id).await, Some(accent_of(&blue)));

    let _ = std::fs::remove_dir_all(&dir);
}
