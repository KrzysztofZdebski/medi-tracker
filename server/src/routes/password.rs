use axum::{body::Bytes, extract::State, http::StatusCode};
use serde::Deserialize;

use super::{check_auth_key, decode_b64, parse_json, Kdf, NewCredentials};
use crate::{error::ApiError, session::Session, AppState};

#[derive(Deserialize)]
struct PasswordReq {
    old_auth_key: String,
    salt_pw: String,
    kdf: Kdf,
    auth_key: String,
    slot1: String,
}

/// Swaps the password slot after re-checking the old auth key. slot2 and the recovery proof
/// stay; every session except the caller's is revoked.
pub(super) async fn change_password(
    State(state): State<AppState>,
    session: Session,
    body: Bytes,
) -> Result<StatusCode, ApiError> {
    let req: PasswordReq = parse_json(&body)?;
    let old_key = decode_b64(&req.old_auth_key)?;
    let creds = NewCredentials::parse(&req.kdf, &req.salt_pw, &req.auth_key, &req.slot1)?;
    let now = (state.clock)();
    state
        .limits
        .check(&format!("password:{}", session.user_id), 10, 900, now)?;

    check_auth_key(&state, &session.user_id, &old_key).await?;

    let mut tx = state.db.begin().await?;
    creds.apply(&mut tx, &session.user_id).await?;
    sqlx::query("DELETE FROM sessions WHERE user_id = ? AND token_hash != ?")
        .bind(&session.user_id)
        .bind(session.token_hash.to_vec())
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
