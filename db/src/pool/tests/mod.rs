//! Tests for pool init and migrations, split by sub-topic into the sibling
//! modules below: `init_db` error surfacing and the migrator's bookkeeping,
//! per-migration correctness checks against a fresh `sqlite::memory:`
//! database, the pinned migration checksums, the derived-key resets, and the
//! boot-time repair passes and the wishlist-shelf sweep.

mod boot;
mod boot_repair;
mod migration_lock;
mod migrations;
mod norm_reset;
mod wishlist_sweep;
