//! Background upkeep: purging expired rows and nightly database backups.

use std::path::{Path, PathBuf};

use sqlx::SqlitePool;

use crate::AppState;

const UNVERIFIED_TTL_SECS: i64 = 24 * 3600;

/// Deletes accounts that never verified their email within 24 h (their codes cascade) and
/// sessions and reset tokens whose `expires_at` has passed.
pub async fn purge(db: &SqlitePool, now: i64) -> Result<(), sqlx::Error> {
    for (sql, cutoff) in [
        (
            "DELETE FROM users WHERE email_verified_at IS NULL AND created_at < ?",
            now - UNVERIFIED_TTL_SECS,
        ),
        ("DELETE FROM sessions WHERE expires_at < ?", now),
        ("DELETE FROM reset_tokens WHERE expires_at < ?", now),
    ] {
        sqlx::query(sql).bind(cutoff).execute(db).await?;
    }
    Ok(())
}

/// Writes a consistent copy of the database to `<dir>/<weekday>.db` (UTC, 0 = Sunday), replacing
/// last week's copy only once the new one is complete.
// ponytail: retention is a fixed 7 slots, one per weekday. Dated `YYYY-MM-DD.db` files written
// before this naming are never pruned (delete them by hand). Configurable retention would need
// the directory scan back.
pub async fn backup_db(db: &SqlitePool, dir: &Path, now: i64) -> anyhow::Result<PathBuf> {
    tokio::fs::create_dir_all(dir).await?;
    let weekday: String = sqlx::query_scalar("SELECT strftime('%w', ?, 'unixepoch')")
        .bind(now)
        .fetch_one(db)
        .await?;
    let path = dir.join(format!("{weekday}.db"));
    // VACUUM INTO refuses to overwrite an existing file (e.g. one left by an interrupted run).
    let tmp = dir.join("backup.tmp");
    let _ = tokio::fs::remove_file(&tmp).await;
    let sql = format!("VACUUM INTO '{}'", tmp.to_string_lossy().replace('\'', "''"));
    sqlx::query(&sql).execute(db).await?;
    tokio::fs::rename(&tmp, &path).await?;
    Ok(path)
}

/// Spawns the hourly purge and the daily backup tasks.
pub fn spawn(state: AppState, backup_dir: PathBuf) {
    let purge_state = state.clone();
    tokio::spawn(async move {
        let mut tick = tokio::time::interval(std::time::Duration::from_secs(3600));
        loop {
            tick.tick().await;
            if purge(&purge_state.db, (purge_state.clock)()).await.is_err() {
                tracing::error!("purging unverified accounts and expired rows failed");
            }
        }
    });
    tokio::spawn(async move {
        // The first tick fires immediately: one backup at startup, then every 24 h.
        let mut tick = tokio::time::interval(std::time::Duration::from_secs(86_400));
        loop {
            tick.tick().await;
            match backup_db(&state.db, &backup_dir, (state.clock)()).await {
                Ok(_) => tracing::info!("database backup written"),
                Err(_) => tracing::error!("database backup failed"),
            }
        }
    });
}
