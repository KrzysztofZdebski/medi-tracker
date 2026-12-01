mod common;

use axum::http::StatusCode;
use base64::{engine::general_purpose::STANDARD, Engine};
use common::{b64, kdf, reg_body, register_verified as account, KEY, T0};
use meditracker_server::secrets::fake_salt;
use serde_json::{json, Value};

const DAY: i64 = 24 * 3600;

/// Registers without verifying; returns once the verification mail is recorded.
async fn register_unverified(app: &common::TestApp, email: &str) {
    let (status, _) = app.post_json("/auth/register", reg_body(email, KEY), None).await;
    assert_eq!(status, StatusCode::ACCEPTED);
    app.wait_mails(1).await;
}

async fn prelogin(app: &common::TestApp, email: &str) -> (StatusCode, Value) {
    app.post_json("/auth/prelogin", json!({ "email": email }), None)
        .await
}

#[tokio::test]
async fn prelogin_unknown_email_returns_stable_fake_salt() {
    let app = common::spawn().await;
    let (s1, a) = prelogin(&app, "nobody@example.com").await;
    let (s2, b) = prelogin(&app, "nobody@example.com").await;
    let (_, c) = prelogin(&app, "other@example.com").await;
    assert_eq!(s1, StatusCode::OK);
    assert_eq!(s2, StatusCode::OK);
    assert_eq!(a, b);
    assert_eq!(STANDARD.decode(a["salt_pw"].as_str().unwrap()).unwrap().len(), 16);
    assert_eq!(a["kdf"], kdf());
    assert_ne!(a["salt_pw"], c["salt_pw"]);
}

#[tokio::test]
async fn prelogin_known_email_returns_registered_salt() {
    let app = common::spawn().await;
    account(&app, "a@example.com").await;
    let (status, body) = prelogin(&app, " A@Example.com").await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(body["salt_pw"], b64(&[1u8; 16]));
    assert_eq!(body["kdf"], kdf());
}

#[tokio::test]
async fn login_returns_slot1_and_bumps_epoch() {
    let app = common::spawn().await;
    account(&app, "a@example.com").await;
    let (status, body) = app.login("a@example.com", KEY).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(body["epoch"], 1);
    assert_eq!(body["slot1"], b64(&[3u8; 60]));
    assert!(body["backup_version"].is_null());
    assert!(!body["token"].as_str().unwrap().is_empty());
    assert!(!body["user_id"].as_str().unwrap().is_empty());
    let (_, body) = app.login("a@example.com", KEY).await;
    assert_eq!(body["epoch"], 2);
}

#[tokio::test]
async fn login_reports_backup_version() {
    let app = common::spawn().await;
    account(&app, "a@example.com").await;
    let (_, body) = app.login("a@example.com", KEY).await;
    let user_id = body["user_id"].as_str().unwrap().to_string();
    sqlx::query("INSERT INTO backups (user_id, version) VALUES (?, 7)")
        .bind(&user_id)
        .execute(&app.db)
        .await
        .unwrap();
    let (_, body) = app.login("a@example.com", KEY).await;
    assert_eq!(body["backup_version"], 7);
}

#[tokio::test]
async fn login_wrong_key_and_unknown_email_identical() {
    let app = common::spawn().await;
    account(&app, "a@example.com").await;
    let wrong = app.login("a@example.com", &[9u8; 32]).await;
    let unknown = app.login("nobody@example.com", KEY).await;
    assert_eq!(wrong.0, StatusCode::UNAUTHORIZED);
    assert_eq!(wrong.1, json!({"error": "invalid_credentials"}));
    assert_eq!(wrong, unknown);
}

#[tokio::test]
async fn login_unverified_correct_key_is_401_and_sends_no_mail() {
    let app = common::spawn().await;
    register_unverified(&app, "a@example.com").await;
    let (status, body) = app.login("a@example.com", KEY).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body, json!({"error": "invalid_credentials"}));
    // Give a wrongly-sent detached mail a chance to show up before asserting there is none.
    tokio::time::sleep(std::time::Duration::from_millis(100)).await;
    assert_eq!(app.mailer.sent.lock().unwrap().len(), 1);
}

#[tokio::test]
async fn prelogin_unverified_returns_fake_salt() {
    let app = common::spawn().await;
    register_unverified(&app, "a@example.com").await;
    let (status, body) = prelogin(&app, "a@example.com").await;
    assert_eq!(status, StatusCode::OK);
    let expected = fake_salt(&[7u8; 32], "a@example.com");
    assert_eq!(body["salt_pw"], b64(&expected));
    assert_ne!(body["salt_pw"], b64(&[1u8; 16]));
    assert_eq!(body["kdf"], kdf());
}

#[tokio::test]
async fn register_probe_cannot_distinguish_verified_from_unknown() {
    let app = common::spawn().await;
    account(&app, "v@example.com").await;
    // Attacker registers both addresses with its own salt S ([6u8; 16]) and key K ([8u8; 32]).
    // Registering the verified one only sends a notice and leaves the account untouched.
    for email in ["v@example.com", "u@example.com"] {
        let mut body = reg_body(email, &[8u8; 32]);
        body["salt_pw"] = json!(b64(&[6u8; 16]));
        let (status, _) = app.post_json("/auth/register", body, None).await;
        assert_eq!(status, StatusCode::ACCEPTED);
    }
    let (_, pv) = prelogin(&app, "v@example.com").await;
    let (_, pu) = prelogin(&app, "u@example.com").await;
    assert_ne!(pv["salt_pw"], b64(&[6u8; 16]));
    assert_ne!(pu["salt_pw"], b64(&[6u8; 16]));
    let lv = app.login("v@example.com", &[8u8; 32]).await;
    let lu = app.login("u@example.com", &[8u8; 32]).await;
    assert_eq!(lv, lu);
}

#[tokio::test]
async fn logout_revokes_token() {
    let app = common::spawn().await;
    account(&app, "a@example.com").await;
    let (_, body) = app.login("a@example.com", KEY).await;
    let token = body["token"].as_str().unwrap().to_string();
    let (status, _) = app.get("/backup", Some(&token)).await;
    assert_eq!(status, StatusCode::OK);
    let (status, _) = app.post_json("/auth/logout", json!({}), Some(&token)).await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    let (status, body) = app.get("/backup", Some(&token)).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body, json!({"error": "unauthorized"}));
}

#[tokio::test]
async fn missing_or_garbage_token_is_unauthorized() {
    let app = common::spawn().await;
    let (status, body) = app.get("/backup", None).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert_eq!(body["error"], "unauthorized");
    let (status, _) = app.get("/backup", Some("garbage")).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn session_expires_after_90_days_idle() {
    let app = common::spawn().await;
    account(&app, "a@example.com").await;
    app.set_time(T0);
    let (_, body) = app.login("a@example.com", KEY).await;
    let token = body["token"].as_str().unwrap().to_string();
    app.set_time(T0 + 90 * DAY + 1);
    let (status, _) = app.get("/backup", Some(&token)).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn session_use_extends_expiry() {
    let app = common::spawn().await;
    account(&app, "a@example.com").await;
    app.set_time(T0);
    let (_, body) = app.login("a@example.com", KEY).await;
    let token = body["token"].as_str().unwrap().to_string();

    app.set_time(T0 + 89 * DAY);
    let (status, _) = app.get("/backup", Some(&token)).await;
    assert_eq!(status, StatusCode::OK);
    // The use at +89d slid the expiry to +179d, so +90d+1 is still valid.
    app.set_time(T0 + 90 * DAY + 1);
    let (status, _) = app.get("/backup", Some(&token)).await;
    assert_eq!(status, StatusCode::OK);
    // Idle for more than 90 days from the last use.
    app.set_time(T0 + 180 * DAY + 2);
    let (status, _) = app.get("/backup", Some(&token)).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn login_rate_limited() {
    let app = common::spawn().await;
    for _ in 0..10 {
        let (status, _) = app.login("nobody@example.com", KEY).await;
        assert_eq!(status, StatusCode::UNAUTHORIZED);
    }
    let (status, _) = app.login(" Nobody@example.com", KEY).await;
    assert_eq!(status, StatusCode::TOO_MANY_REQUESTS);
}

#[tokio::test]
async fn prelogin_rate_limited() {
    let app = common::spawn().await;
    for _ in 0..30 {
        let (status, _) = prelogin(&app, "x@example.com").await;
        assert_eq!(status, StatusCode::OK);
    }
    let (status, _) = prelogin(&app, "x@example.com").await;
    assert_eq!(status, StatusCode::TOO_MANY_REQUESTS);
}
