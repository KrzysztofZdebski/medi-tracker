use std::sync::Mutex;

use async_trait::async_trait;
use lettre::{
    message::{Mailbox, MultiPart},
    transport::smtp::authentication::Credentials,
    AsyncSmtpTransport, AsyncTransport, Message, Tokio1Executor,
};

#[async_trait]
pub trait Mailer: Send + Sync {
    async fn send(&self, to: &str, subject: &str, body: &str) -> anyhow::Result<()>;
}

/// `EMAIL_MODE=log`: prints the message (including codes) to the log.
pub struct LogMailer;

#[async_trait]
impl Mailer for LogMailer {
    async fn send(&self, to: &str, subject: &str, body: &str) -> anyhow::Result<()> {
        tracing::info!("EMAIL to={to} subject={subject}\n{body}");
        Ok(())
    }
}

/// Test mailer: records (to, subject, body).
#[derive(Default)]
pub struct MemoryMailer {
    pub sent: Mutex<Vec<(String, String, String)>>,
}

#[async_trait]
impl Mailer for MemoryMailer {
    async fn send(&self, to: &str, subject: &str, body: &str) -> anyhow::Result<()> {
        self.sent
            .lock()
            .unwrap()
            .push((to.to_string(), subject.to_string(), body.to_string()));
        Ok(())
    }
}

/// `EMAIL_MODE=smtp`: STARTTLS to `host:587` with username/password credentials.
pub struct SmtpMailer {
    transport: AsyncSmtpTransport<Tokio1Executor>,
    from: Mailbox,
}

impl SmtpMailer {
    pub fn new(host: &str, user: &str, pass: &str, from: &str) -> anyhow::Result<Self> {
        let from: Mailbox = from
            .parse()
            .map_err(|_| anyhow::anyhow!("SMTP_FROM is not a valid mailbox"))?;
        let transport = AsyncSmtpTransport::<Tokio1Executor>::starttls_relay(host)?
            .port(587)
            .timeout(Some(std::time::Duration::from_secs(10)))
            .credentials(Credentials::new(user.to_string(), pass.to_string()))
            .build();
        Ok(Self { transport, from })
    }
}

#[async_trait]
impl Mailer for SmtpMailer {
    async fn send(&self, to: &str, subject: &str, body: &str) -> anyhow::Result<()> {
        let msg = Message::builder()
            .from(self.from.clone())
            .to(to.parse()?)
            .subject(subject)
            .multipart(MultiPart::alternative_plain_html(body.to_string(), to_html(body)))?;
        self.transport.send(msg).await?;
        Ok(())
    }
}

fn escape_html(s: &str) -> String {
    s.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;")
}

/// HTML twin of a plain-text mail: blank-line-separated paragraphs, and a paragraph that is
/// only a 6-digit code is shown large. Sending both parts makes the mail look less like spam.
pub fn to_html(text: &str) -> String {
    let paragraphs: String = text
        .split("\n\n")
        .map(str::trim)
        .filter(|p| !p.is_empty())
        .map(|p| {
            if p.len() == 6 && p.chars().all(|c| c.is_ascii_digit()) {
                format!(
                    "<p style=\"margin:8px 0 24px;font-size:32px;font-weight:bold;\
                     letter-spacing:8px;font-family:'Courier New',monospace\">{p}</p>"
                )
            } else {
                let lines: Vec<String> = p.lines().map(escape_html).collect();
                format!(
                    "<p style=\"margin:0 0 16px;font-size:15px;line-height:1.5\">{}</p>",
                    lines.join("<br>")
                )
            }
        })
        .collect();
    format!(
        "<!doctype html><html lang=\"pl\"><head><meta charset=\"utf-8\"></head>\
         <body style=\"margin:0;padding:24px;background:#f4f5f7;\
         font-family:Arial,Helvetica,sans-serif;color:#1f2933\">\
         <div style=\"max-width:480px;margin:0 auto;background:#ffffff;border-radius:8px;\
         padding:24px\">{paragraphs}</div></body></html>"
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn html_escapes_and_highlights_code() {
        let html = to_html("Cześć <b>&\n\n123456\n\nPozdrawiamy,\nmediTracker");
        assert!(html.contains("Cześć &lt;b&gt;&amp;"));
        assert!(html.contains("font-size:32px"));
        assert!(html.contains(">123456</p>"));
        assert!(html.contains("Pozdrawiamy,<br>mediTracker"));
    }

    #[tokio::test]
    async fn smtp_mailer_constructs_from_config() {
        assert!(SmtpMailer::new("smtp.example.com", "u", "p", "mediTracker <no-reply@example.com>").is_ok());
        assert!(SmtpMailer::new("smtp.example.com", "u", "p", "not a mailbox").is_err());
    }
}
