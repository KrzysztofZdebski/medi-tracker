mod account;
mod backup;
mod login;
mod password;
mod register;
mod reset;

use axum::{
    body::Bytes,
    extract::DefaultBodyLimit,
    routing::{delete, get, post},
    Router,
};
use base64::{engine::general_purpose::STANDARD, Engine};
use serde::{de::DeserializeOwned, Deserialize};
use sqlx::{Row, SqliteConnection};

use crate::{
    error::ApiError,
    secrets::{ct_eq, hash_secret, hmac_code, new_code, new_token},
    AppState,
};

pub const CODE_TTL_SECS: i64 = 15 * 60;
pub const SESSION_TTL_SECS: i64 = 90 * 24 * 3600;
pub const MAX_CODE_ATTEMPTS: i64 = 5;

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/auth/register", post(register::register))
        .route("/auth/verify", post(register::verify))
        .route("/auth/verify/resend", post(register::resend))
        .route("/auth/prelogin", post(login::prelogin))
        .route("/auth/login", post(login::login))
        .route("/auth/logout", post(login::logout))
        .route("/auth/password", post(password::change_password))
        .route("/auth/reset/request", post(reset::request))
        .route("/auth/reset/verify", post(reset::verify))
        .route("/auth/reset/complete", post(reset::complete))
        .route("/auth/reset/wipe", post(reset::wipe))
        .route(
            "/backup",
            get(backup::get_backup)
                .put(backup::put_backup)
                .layer(DefaultBodyLimit::max(backup::MAX_BACKUP_REQUEST_BYTES)),
        )
        .route("/backup/takeover", post(backup::takeover))
        .route("/account", delete(account::delete_account))
}

/// Parses a JSON body, mapping every failure (malformed, missing fields) to `invalid_input`.
pub fn parse_json<T: DeserializeOwned>(body: &Bytes) -> Result<T, ApiError> {
    serde_json::from_slice(body).map_err(|_| ApiError::InvalidInput)
}

/// Canonical email form used for storage, lookups and rate-limit keys.
pub fn normalize_email(email: &str) -> String {
    email.trim().to_lowercase()
}

/// lettre (which also sends the mail) parses the address; on top of that: a length cap, a
/// single `@`, no whitespace or control characters anywhere, and a dotted domain.
pub fn valid_email(email: &str) -> bool {
    email.len() <= 254
        && email.matches('@').count() == 1
        && !email.chars().any(|c| c.is_whitespace() || c.is_control())
        && email.parse::<lettre::Address>().is_ok_and(|a| a.domain().contains('.'))
}

pub fn decode_b64(s: &str) -> Result<Vec<u8>, ApiError> {
    STANDARD.decode(s).map_err(|_| ApiError::InvalidInput)
}

/// Replaces any existing code for (user_id, purpose), resets attempts and emails the new code.
/// Mail delivery failures are logged (without addresses) but not surfaced, so responses
/// never depend on whether an address exists or is deliverable.
pub async fn issue_code(
    state: &AppState,
    user_id: &str,
    purpose: &str,
    email: &str,
) -> Result<(), ApiError> {
    let code = new_code();
    let now = (state.clock)();
    sqlx::query(
        "INSERT INTO email_codes (user_id, purpose, code_hash, expires_at, attempts)
         VALUES (?, ?, ?, ?, 0)
         ON CONFLICT(user_id, purpose) DO UPDATE SET
           code_hash = excluded.code_hash, expires_at = excluded.expires_at, attempts = 0",
    )
    .bind(user_id)
    .bind(purpose)
    .bind(hmac_code(&state.config.server_secret, &code).to_vec())
    .bind(now + CODE_TTL_SECS)
    .execute(&state.db)
    .await?;
    let (subject, body) = match purpose {
        "reset" => (
            "mediTracker: kod resetowania hasła",
            format!(
                "Cześć!\n\n\
                 Otrzymaliśmy prośbę o zresetowanie hasła do Twojego konta mediTracker. \
                 Oto Twój kod:\n\n\
                 {code}\n\n\
                 Wpisz go w aplikacji. Kod wygasa za 15 minut.\n\n\
                 Jeśli to nie Ty, zignoruj tę wiadomość. Twoje hasło pozostaje bez zmian.\n\n\
                 Pozdrawiamy,\n\
                 mediTracker"
            ),
        ),
        _ => (
            "mediTracker: kod potwierdzający",
            format!(
                "Cześć!\n\n\
                 Dziękujemy za założenie konta w mediTracker. \
                 Oto kod, który potwierdza Twój adres e-mail:\n\n\
                 {code}\n\n\
                 Wpisz go w aplikacji, żeby dokończyć rejestrację. Kod wygasa za 15 minut.\n\n\
                 Jeśli to nie Ty zakładasz konto, zignoruj tę wiadomość.\n\n\
                 Pozdrawiamy,\n\
                 mediTracker"
            ),
        ),
    };
    send_mail_detached(state, email, subject, body);
    Ok(())
}

/// Claims one of the (user, purpose) code's attempts atomically and returns its stored hash.
/// Claiming before comparing means concurrent guesses can't exceed the cap. A missing,
/// expired or exhausted code is `invalid_code`.
pub async fn claim_code_attempt(
    state: &AppState,
    user_id: &str,
    purpose: &str,
    now: i64,
) -> Result<Vec<u8>, ApiError> {
    let row = sqlx::query(
        "UPDATE email_codes SET attempts = attempts + 1
         WHERE user_id = ? AND purpose = ? AND attempts < ? AND expires_at >= ?
         RETURNING code_hash",
    )
    .bind(user_id)
    .bind(purpose)
    .bind(MAX_CODE_ATTEMPTS)
    .bind(now)
    .fetch_optional(&state.db)
    .await?
    .ok_or(ApiError::InvalidCode)?;
    Ok(row.get("code_hash"))
}

/// Re-checks a session holder's auth key against the stored hash (constant time);
/// a mismatch is `invalid_credentials`.
pub async fn check_auth_key(
    state: &AppState,
    user_id: &str,
    auth_key: &[u8],
) -> Result<(), ApiError> {
    let stored: Option<Vec<u8>> = sqlx::query("SELECT auth_hash FROM users WHERE id = ?")
        .bind(user_id)
        .fetch_one(&state.db)
        .await?
        .get("auth_hash");
    if stored.is_some_and(|h| ct_eq(&hash_secret(auth_key), &h)) {
        Ok(())
    } else {
        Err(ApiError::InvalidCredentials)
    }
}

/// Makes the caller the active device: bumps the user's epoch and returns it together with
/// the current backup version.
pub async fn bump_epoch(
    conn: &mut SqliteConnection,
    user_id: &str,
) -> Result<(i64, Option<i64>), ApiError> {
    let epoch: i64 = sqlx::query_scalar(
        "UPDATE users SET active_epoch = active_epoch + 1 WHERE id = ? RETURNING active_epoch",
    )
    .bind(user_id)
    .fetch_one(&mut *conn)
    .await?;
    let version: Option<i64> = sqlx::query_scalar("SELECT version FROM backups WHERE user_id = ?")
        .bind(user_id)
        .fetch_optional(&mut *conn)
        .await?;
    Ok((epoch, version))
}

#[derive(Deserialize)]
pub struct Kdf {
    m: u32,
    t: u32,
    p: u32,
}

/// New password-slot material shared by register, change-password and reset, validated.
pub struct NewCredentials {
    pub salt_pw: Vec<u8>,
    pub kdf: String,
    pub auth_hash: Vec<u8>,
    pub slot1: Vec<u8>,
}

impl NewCredentials {
    pub fn parse(kdf: &Kdf, salt_pw: &str, auth_key: &str, slot1: &str) -> Result<Self, ApiError> {
        if kdf.m == 0 || kdf.t == 0 || kdf.p == 0 {
            return Err(ApiError::InvalidInput);
        }
        let salt_pw = decode_b64(salt_pw)?;
        let auth_key = decode_b64(auth_key)?;
        let slot1 = decode_b64(slot1)?;
        if salt_pw.len() != 16 || auth_key.is_empty() || slot1.is_empty() {
            return Err(ApiError::InvalidInput);
        }
        Ok(Self {
            salt_pw,
            kdf: serde_json::json!({"m": kdf.m, "t": kdf.t, "p": kdf.p}).to_string(),
            auth_hash: hash_secret(&auth_key).to_vec(),
            slot1,
        })
    }

    /// Replaces the user's password slot (salt, KDF, auth hash, slot 1).
    pub async fn apply(&self, conn: &mut SqliteConnection, user_id: &str) -> Result<(), ApiError> {
        sqlx::query("UPDATE users SET salt_pw = ?, kdf = ?, auth_hash = ?, slot1 = ? WHERE id = ?")
            .bind(&self.salt_pw)
            .bind(&self.kdf)
            .bind(&self.auth_hash)
            .bind(&self.slot1)
            .bind(user_id)
            .execute(conn)
            .await?;
        Ok(())
    }
}

/// Sends a mail off the request path, so response timing doesn't reveal whether a mail was sent.
/// Failures are logged without addresses and not surfaced.
pub fn send_mail_detached(state: &AppState, to: &str, subject: &'static str, body: String) {
    let mailer = state.mailer.clone();
    let to = to.to_string();
    tokio::spawn(async move {
        if mailer.send(&to, subject, &body).await.is_err() {
            tracing::error!("sending email failed");
        }
    });
}

/// Creates a 90-day session and returns the raw bearer token (only its hash is stored).
pub async fn create_session(
    conn: &mut SqliteConnection,
    now: i64,
    user_id: &str,
) -> Result<String, ApiError> {
    let token = new_token();
    sqlx::query("INSERT INTO sessions (token_hash, user_id, expires_at) VALUES (?, ?, ?)")
        .bind(hash_secret(token.as_bytes()).to_vec())
        .bind(user_id)
        .bind(now + SESSION_TTL_SECS)
        .execute(conn)
        .await?;
    Ok(token)
}

/// Recovery slot material (`slot2` and the recovery proof's hash), validated.
pub struct RecoveryMaterial {
    pub slot2: Vec<u8>,
    pub recovery_auth_hash: Vec<u8>,
}

impl RecoveryMaterial {
    pub fn parse(slot2: &str, recovery_auth: &str) -> Result<Self, ApiError> {
        let slot2 = decode_b64(slot2)?;
        let recovery_auth = decode_b64(recovery_auth)?;
        if slot2.is_empty() || recovery_auth.is_empty() {
            return Err(ApiError::InvalidInput);
        }
        Ok(Self {
            slot2,
            recovery_auth_hash: hash_secret(&recovery_auth).to_vec(),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::valid_email;

    #[test]
    fn valid_email_keeps_the_strict_rules() {
        for ok in ["a@example.com", "anna.nowak+tag@poczta.example.pl"] {
            assert!(valid_email(ok), "{ok:?}");
        }
        let long = format!("{}@example.com", "a".repeat(250));
        for bad in [
            "", "nope", "a@", "@b.com", "a b@c.com", "a@localhost", "a@.b.com", "a@b.com.",
            "a@b@c.com", "\"a b\"@c.com", "\"a@b\"@c.com", "a@b.com\n", long.as_str(),
        ] {
            assert!(!valid_email(bad), "{bad:?}");
        }
    }
}
