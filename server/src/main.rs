use std::{net::SocketAddr, sync::Arc};

use meditracker_server::{
    app,
    config::{env, Config},
    init_db,
    limits::Limits,
    mailer::{LogMailer, Mailer, SmtpMailer},
    maintenance, system_clock, AppState,
};

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    tracing_subscriber::fmt()
        .with_env_filter(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "info".into()),
        )
        .init();

    let config = Config::from_env()?;
    let bind: SocketAddr = env("BIND").unwrap_or_else(|| "0.0.0.0:8080".into()).parse()?;
    let mailer: Arc<dyn Mailer> = match env("EMAIL_MODE").as_deref().unwrap_or("log") {
        "log" => Arc::new(LogMailer),
        "smtp" => {
            let need = |name: &str| {
                env(name).ok_or_else(|| anyhow::anyhow!("{name} is required when EMAIL_MODE=smtp"))
            };
            Arc::new(SmtpMailer::new(
                &need("SMTP_HOST")?,
                &need("SMTP_USER")?,
                &need("SMTP_PASS")?,
                &need("SMTP_FROM")?,
            )?)
        }
        other => anyhow::bail!("EMAIL_MODE must be 'log' or 'smtp', got '{other}'"),
    };
    let db = init_db(&env("DATABASE_URL").unwrap_or_else(|| "sqlite:meditracker.db".into())).await?;
    let state = AppState {
        db,
        config: Arc::new(config),
        mailer,
        limits: Arc::new(Limits::default()),
        clock: system_clock(),
    };
    let backup_dir = std::path::PathBuf::from(
        std::env::var("BACKUP_DIR").unwrap_or_else(|_| "/data/backups".into()),
    );
    maintenance::spawn(state.clone(), backup_dir);
    let listener = tokio::net::TcpListener::bind(bind).await?;
    tracing::info!("listening on {bind}");
    axum::serve(listener, app(state)).await?;
    Ok(())
}
