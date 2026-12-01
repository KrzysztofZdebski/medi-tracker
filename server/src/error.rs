use axum::{
    http::StatusCode,
    response::{IntoResponse, Response},
    Json,
};
use serde_json::json;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ApiError {
    InvalidInput,
    InvalidCode,
    InvalidCredentials,
    Unauthorized,
    InvalidToken,
    InvalidRecovery,
    Conflict { epoch: i64, version: Option<i64> },
    TooLarge,
    RateLimited,
    Internal,
}

impl ApiError {
    /// HTTP status and the `error` code of the JSON body.
    pub fn parts(&self) -> (StatusCode, &'static str) {
        match self {
            ApiError::InvalidInput => (StatusCode::BAD_REQUEST, "invalid_input"),
            ApiError::InvalidCode => (StatusCode::BAD_REQUEST, "invalid_code"),
            ApiError::InvalidCredentials => (StatusCode::UNAUTHORIZED, "invalid_credentials"),
            ApiError::Unauthorized => (StatusCode::UNAUTHORIZED, "unauthorized"),
            ApiError::InvalidToken => (StatusCode::UNAUTHORIZED, "invalid_token"),
            ApiError::InvalidRecovery => (StatusCode::UNAUTHORIZED, "invalid_recovery"),
            ApiError::Conflict { .. } => (StatusCode::CONFLICT, "conflict"),
            ApiError::TooLarge => (StatusCode::PAYLOAD_TOO_LARGE, "too_large"),
            ApiError::RateLimited => (StatusCode::TOO_MANY_REQUESTS, "rate_limited"),
            ApiError::Internal => (StatusCode::INTERNAL_SERVER_ERROR, "internal"),
        }
    }
}

impl IntoResponse for ApiError {
    fn into_response(self) -> Response {
        let (status, code) = self.parts();
        let body = match &self {
            ApiError::Conflict { epoch, version } => {
                json!({ "error": code, "epoch": epoch, "version": version })
            }
            _ => json!({ "error": code }),
        };
        (status, Json(body)).into_response()
    }
}

impl From<sqlx::Error> for ApiError {
    fn from(_: sqlx::Error) -> Self {
        // Deliberately not logging the error: query errors may embed user data.
        tracing::error!("database error");
        ApiError::Internal
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn statuses_and_codes_match_contract() {
        let cases = [
            (ApiError::InvalidInput, 400, "invalid_input"),
            (ApiError::InvalidCode, 400, "invalid_code"),
            (ApiError::InvalidCredentials, 401, "invalid_credentials"),
            (ApiError::Unauthorized, 401, "unauthorized"),
            (ApiError::InvalidToken, 401, "invalid_token"),
            (ApiError::InvalidRecovery, 401, "invalid_recovery"),
            (ApiError::Conflict { epoch: 1, version: None }, 409, "conflict"),
            (ApiError::TooLarge, 413, "too_large"),
            (ApiError::RateLimited, 429, "rate_limited"),
            (ApiError::Internal, 500, "internal"),
        ];
        for (e, status, code) in cases {
            let (s, c) = e.parts();
            assert_eq!((s.as_u16(), c), (status, code));
        }
    }
}
