#![allow(dead_code)]

use std::{
    path::PathBuf,
    sync::{
        atomic::{AtomicI64, Ordering},
        Arc, Mutex,
    },
};

use axum::{
    body::Body,
    http::{header, Method, Request, StatusCode},
    Router,
};
use base64::{engine::general_purpose::STANDARD, Engine};
use meditracker_server::{
    app, config::Config, init_db, limits::Limits, mailer::Mailer, AppState,
};
use serde_json::{json, Value};
use sqlx::SqlitePool;
use tower::ServiceExt;

/// Where the test clock starts.
pub const T0: i64 = 1_700_000_000;
/// Auth key of accounts made by `reg_body` callers that don't care about the key.
pub const KEY: &[u8] = &[2u8; 32];

pub struct TestApp {
    pub router: Router,
    pub mailer: Arc<RecordingMailer>,
    pub db: SqlitePool,
    time: Arc<AtomicI64>,
}

/// Records (to, subject, body), after an optional delay that emulates a slow SMTP server.
#[derive(Default)]
pub struct RecordingMailer {
    pub sent: Mutex<Vec<(String, String, String)>>,
    delay: std::time::Duration,
}

#[async_trait::async_trait]
impl Mailer for RecordingMailer {
    async fn send(&self, to: &str, subject: &str, body: &str) -> anyhow::Result<()> {
        tokio::time::sleep(self.delay).await;
        self.sent
            .lock()
            .unwrap()
            .push((to.to_string(), subject.to_string(), body.to_string()));
        Ok(())
    }
}

pub async fn spawn() -> TestApp {
    spawn_with_mail_delay(0).await
}

pub async fn spawn_with_mail_delay(delay_ms: u64) -> TestApp {
    spawn_full(delay_ms, PathBuf::from("../catalog")).await
}

pub async fn spawn_with_catalog(dir: PathBuf) -> TestApp {
    spawn_full(0, dir).await
}

async fn spawn_full(delay_ms: u64, catalog_dir: PathBuf) -> TestApp {
    let db = init_db("sqlite::memory:").await.expect("db init");
    let mailer = Arc::new(RecordingMailer {
        delay: std::time::Duration::from_millis(delay_ms),
        ..Default::default()
    });
    let time = Arc::new(AtomicI64::new(T0));
    let clock_time = time.clone();
    let state = AppState {
        db: db.clone(),
        config: Arc::new(Config {
            server_secret: vec![7u8; 32],
            catalog_dir,
        }),
        mailer: mailer.clone(),
        limits: Arc::new(Limits::default()),
        clock: Arc::new(move || clock_time.load(Ordering::SeqCst)),
    };
    TestApp {
        router: app(state),
        mailer,
        db,
        time,
    }
}

impl TestApp {
    /// Mails are sent off the request path; waits until at least `n` have been recorded.
    pub async fn wait_mails(&self, n: usize) {
        for _ in 0..200 {
            if self.mailer.sent.lock().unwrap().len() >= n {
                return;
            }
            tokio::time::sleep(std::time::Duration::from_millis(10)).await;
        }
        panic!("expected {n} mails");
    }

    /// The 6-digit code of the most recent mail.
    pub fn last_code(&self) -> String {
        let sent = self.mailer.sent.lock().unwrap();
        find_code(&sent.last().expect("no mail sent").2).expect("no code in mail")
    }

    pub fn set_time(&self, t: i64) {
        self.time.store(t, Ordering::SeqCst);
    }

    pub async fn count(&self, table: &str) -> i64 {
        sqlx::query_scalar(&format!("SELECT COUNT(*) FROM {table}"))
            .fetch_one(&self.db)
            .await
            .unwrap()
    }

    async fn send(
        &self,
        method: Method,
        path: &str,
        json: Option<Value>,
        token: Option<&str>,
    ) -> (StatusCode, Value) {
        let mut req = Request::builder().method(method).uri(path);
        if let Some(t) = token {
            req = req.header(header::AUTHORIZATION, format!("Bearer {t}"));
        }
        let body = match json {
            Some(v) => {
                req = req.header(header::CONTENT_TYPE, "application/json");
                Body::from(v.to_string())
            }
            None => Body::empty(),
        };
        let resp = self
            .router
            .clone()
            .oneshot(req.body(body).unwrap())
            .await
            .unwrap();
        let status = resp.status();
        let bytes = axum::body::to_bytes(resp.into_body(), usize::MAX).await.unwrap();
        // Non-JSON bodies (e.g. "ok") come back as a JSON string.
        let value = serde_json::from_slice(&bytes)
            .unwrap_or_else(|_| Value::String(String::from_utf8_lossy(&bytes).into_owned()));
        (status, value)
    }

    /// Raw GET: status plus the unparsed body bytes.
    pub async fn get_raw(&self, path: &str) -> (StatusCode, Vec<u8>) {
        let req = Request::builder().uri(path).body(Body::empty()).unwrap();
        let resp = self.router.clone().oneshot(req).await.unwrap();
        let status = resp.status();
        let bytes = axum::body::to_bytes(resp.into_body(), usize::MAX).await.unwrap();
        (status, bytes.to_vec())
    }

    pub async fn get(&self, path: &str, token: Option<&str>) -> (StatusCode, Value) {
        self.send(Method::GET, path, None, token).await
    }

    pub async fn post_json(
        &self,
        path: &str,
        json: Value,
        token: Option<&str>,
    ) -> (StatusCode, Value) {
        self.send(Method::POST, path, Some(json), token).await
    }

    pub async fn put(&self, path: &str, json: Value, token: Option<&str>) -> (StatusCode, Value) {
        self.send(Method::PUT, path, Some(json), token).await
    }

    pub async fn delete(
        &self,
        path: &str,
        json: Option<Value>,
        token: Option<&str>,
    ) -> (StatusCode, Value) {
        self.send(Method::DELETE, path, json, token).await
    }

    pub async fn login(&self, email: &str, auth_key: &[u8]) -> (StatusCode, Value) {
        self.post_json(
            "/auth/login",
            json!({"email": email, "auth_key": b64(auth_key)}),
            None,
        )
        .await
    }
}

pub fn b64(bytes: &[u8]) -> String {
    STANDARD.encode(bytes)
}

pub fn kdf() -> Value {
    json!({"m": 65536, "t": 3, "p": 1})
}

/// Registration body: salt [1; 16], slot1 [3; 60], slot2 [4; 60], recovery proof [5; 32].
pub fn reg_body(email: &str, auth_key: &[u8]) -> Value {
    json!({
        "email": email,
        "kdf": kdf(),
        "salt_pw": b64(&[1u8; 16]),
        "auth_key": b64(auth_key),
        "slot1": b64(&[3u8; 60]),
        "slot2": b64(&[4u8; 60]),
        "recovery_auth": b64(&[5u8; 32]),
    })
}

pub fn put_body(epoch: i64, base: Option<i64>, ct: &[u8]) -> Value {
    json!({"epoch": epoch, "base_version": base, "nonce": b64(&[9u8; 12]), "ciphertext": b64(ct)})
}

/// The first run of six digits in a mail body.
pub fn find_code(body: &str) -> Option<String> {
    let chars: Vec<char> = body.chars().collect();
    chars
        .windows(6)
        .find_map(|w| w.iter().all(|c| c.is_ascii_digit()).then(|| w.iter().collect()))
}

/// Registers and verifies an account with `KEY` and the `reg_body` defaults.
pub async fn register_verified(app: &TestApp, email: &str) {
    let (status, _) = app.post_json("/auth/register", reg_body(email, KEY), None).await;
    assert_eq!(status, StatusCode::ACCEPTED);
    let n = app.mailer.sent.lock().unwrap().len() + 1;
    app.wait_mails(n).await;
    let (status, _) = app
        .post_json(
            "/auth/verify",
            json!({"email": email, "code": app.last_code(), "auth_key": b64(KEY)}),
            None,
        )
        .await;
    assert_eq!(status, StatusCode::OK);
}

/// Logs in with `KEY`; returns (token, user_id, epoch). Each login bumps the epoch.
pub async fn login_session(app: &TestApp, email: &str) -> (String, String, i64) {
    let (status, body) = app.login(email, KEY).await;
    assert_eq!(status, StatusCode::OK);
    (
        body["token"].as_str().unwrap().to_string(),
        body["user_id"].as_str().unwrap().to_string(),
        body["epoch"].as_i64().unwrap(),
    )
}
