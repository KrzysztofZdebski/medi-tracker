mod common;

use common::T0;
use meditracker_server::maintenance;

#[tokio::test]
async fn purge_removes_only_expired_sessions_and_reset_tokens() {
    let app = common::spawn().await;
    sqlx::query("INSERT INTO users (id, email, created_at, kdf) VALUES ('u','e@x',1,'{}')")
        .execute(&app.db)
        .await
        .unwrap();
    for (hash, exp) in [(b"a", 100i64), (b"b", 300)] {
        for table in ["sessions", "reset_tokens"] {
            sqlx::query(&format!("INSERT INTO {table} VALUES (?, 'u', ?)"))
                .bind(&hash[..])
                .bind(exp)
                .execute(&app.db)
                .await
                .unwrap();
        }
    }
    maintenance::purge(&app.db, 200).await.unwrap();
    for table in ["sessions", "reset_tokens"] {
        let left: Vec<i64> = sqlx::query_scalar(&format!("SELECT expires_at FROM {table}"))
            .fetch_all(&app.db)
            .await
            .unwrap();
        assert_eq!(left, vec![300], "{table}");
    }
    // The owner is unverified but younger than 24 h at t=200, so it stays.
    assert_eq!(app.count("users").await, 1);
}

#[tokio::test]
async fn backup_db_writes_one_copy_per_weekday_and_overwrites_last_weeks() {
    // VACUUM INTO is a no-op on in-memory databases, so use a real file.
    let dir = std::env::temp_dir().join(format!("meditracker-backup-test-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();
    let src_url = format!("sqlite:{}", dir.join("src.db").display());
    let src = meditracker_server::init_db(&src_url).await.unwrap();
    sqlx::query("INSERT INTO users (id, email, created_at, kdf) VALUES ('u','e@x',1,'{}')")
        .execute(&src)
        .await
        .unwrap();

    let bdir = dir.join("backups");
    std::fs::create_dir_all(&bdir).unwrap();
    // Last week's copy in the same slot, and a dated file from before weekday naming.
    std::fs::write(bdir.join("2.db"), b"old").unwrap();
    std::fs::write(bdir.join("2020-01-01.db"), b"old").unwrap();

    // T0 is 2023-11-14, a Tuesday.
    let path = maintenance::backup_db(&src, &bdir, T0).await.unwrap();
    assert_eq!(path.file_name().unwrap(), "2.db");
    // running again the same day overwrites instead of failing
    maintenance::backup_db(&src, &bdir, T0).await.unwrap();
    let next = maintenance::backup_db(&src, &bdir, T0 + 86_400).await.unwrap();
    assert_eq!(next.file_name().unwrap(), "3.db");

    let copy = sqlx::SqlitePool::connect(&format!("sqlite:{}", path.display())).await.unwrap();
    let n: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM users").fetch_one(&copy).await.unwrap();
    assert_eq!(n, 1);
    copy.close().await;

    let mut left: Vec<String> = std::fs::read_dir(&bdir)
        .unwrap()
        .map(|e| e.unwrap().file_name().to_string_lossy().into_owned())
        .collect();
    left.sort();
    assert_eq!(left, ["2.db", "2020-01-01.db", "3.db"]);
    src.close().await;
    std::fs::remove_dir_all(&dir).unwrap();
}
