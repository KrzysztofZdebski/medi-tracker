use axum::{body::Bytes, extract::State, http::StatusCode};
use serde::Deserialize;

use super::{check_auth_key, decode_b64, parse_json};
use crate::{error::ApiError, session::Session, AppState};

#[derive(Deserialize)]
struct DeleteReq {
    auth_key: String,
}

/// Deletes the account after re-checking the auth key; FK cascades remove sessions, codes,
/// reset tokens and the backup.
pub(super) async fn delete_account(
    State(state): State<AppState>,
    session: Session,
    body: Bytes,
) -> Result<StatusCode, ApiError> {
    let req: DeleteReq = parse_json(&body)?;
    let auth_key = decode_b64(&req.auth_key)?;
    let now = (state.clock)();
    state
        .limits
        .check(&format!("delete:{}", session.user_id), 10, 900, now)?;

    check_auth_key(&state, &session.user_id, &auth_key).await?;
    sqlx::query("DELETE FROM users WHERE id = ?")
        .bind(&session.user_id)
        .execute(&state.db)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}
