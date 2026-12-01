use std::path::PathBuf;

/// What the request handlers need. Everything else (`BIND`, `DATABASE_URL`, `EMAIL_MODE`,
/// `SMTP_*`, `BACKUP_DIR`) is read once in `main`.
#[derive(Debug, Clone)]
pub struct Config {
    pub server_secret: Vec<u8>,
    pub catalog_dir: PathBuf,
}

/// A set, non-empty environment variable.
pub fn env(key: &str) -> Option<String> {
    std::env::var(key).ok().filter(|v| !v.is_empty())
}

impl Config {
    pub fn from_env() -> anyhow::Result<Config> {
        let secret_hex = env("SERVER_SECRET")
            .ok_or_else(|| anyhow::anyhow!("SERVER_SECRET (hex) is required"))?;
        let server_secret = hex::decode(secret_hex.trim())
            .map_err(|_| anyhow::anyhow!("SERVER_SECRET must be hex"))?;
        if server_secret.len() < 16 {
            anyhow::bail!("SERVER_SECRET must decode to at least 16 bytes");
        }
        Ok(Config {
            server_secret,
            catalog_dir: env("CATALOG_DIR").unwrap_or_else(|| "catalog".into()).into(),
        })
    }
}
