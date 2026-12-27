use std::time::{Duration, Instant};

use chrono::Utc;
use shared_types::{DependencyHealth, HealthData};
use sqlx::{postgres::PgPoolOptions, PgPool};
use tokio::time::timeout;

use crate::{
    config::AppConfig,
    error::AppResult,
};

const HEALTH_PROBE_TIMEOUT: Duration = Duration::from_secs(3);

#[derive(Clone)]
pub struct DatabasePools {
    pub pg_pool: PgPool,
    pub redis_client: redis::Client,
    pub redis_conn: redis::aio::ConnectionManager,
}

impl DatabasePools {
    pub async fn connect(config: &AppConfig) -> AppResult<Self> {
        let pg_pool = PgPoolOptions::new()
            .max_connections(config.db_max_connections)
            .min_connections(2)
            .acquire_timeout(Duration::from_secs(5))
            .idle_timeout(Duration::from_secs(300))
            .max_lifetime(Duration::from_secs(1800))
            .connect_lazy(&config.database_url)?;

        let redis_client = redis::Client::open(config.redis_url.as_str())?;
        let redis_conn = redis::aio::ConnectionManager::new(redis_client.clone()).await?;

        Ok(Self {
            pg_pool,
            redis_client,
            redis_conn,
        })
    }

    pub fn redis(&self) -> redis::aio::ConnectionManager {
        self.redis_conn.clone()
    }

    pub async fn check_postgres(&self) -> DependencyHealth {
        let started = Instant::now();
        let probe = timeout(
            HEALTH_PROBE_TIMEOUT,
            sqlx::query_scalar::<_, i32>("SELECT 1").fetch_one(&self.pg_pool),
        )
        .await;

        let latency_ms = u64::try_from(started.elapsed().as_millis()).unwrap_or(u64::MAX);

        match probe {
            Ok(Ok(_)) => DependencyHealth {
                connected: true,
                latency_ms: Some(latency_ms),
                error: None,
            },
            Ok(Err(err)) => {
                tracing::warn!(error = %err, "PostgreSQL health probe failed");
                DependencyHealth {
                    connected: false,
                    latency_ms: Some(latency_ms),
                    error: Some("postgresql_unreachable".to_string()),
                }
            }
            Err(_) => {
                tracing::warn!("PostgreSQL health probe timed out");
                DependencyHealth {
                    connected: false,
                    latency_ms: Some(latency_ms),
                    error: Some("postgresql_timeout".to_string()),
                }
            }
        }
    }

    pub async fn check_redis(&self) -> DependencyHealth {
        let started = Instant::now();
        let probe = timeout(HEALTH_PROBE_TIMEOUT, async {
            let mut conn = self.redis_conn.clone();
            redis::cmd("PING").query_async::<String>(&mut conn).await
        })
        .await;

        let latency_ms = u64::try_from(started.elapsed().as_millis()).unwrap_or(u64::MAX);

        match probe {
            Ok(Ok(pong)) if pong.eq_ignore_ascii_case("PONG") => DependencyHealth {
                connected: true,
                latency_ms: Some(latency_ms),
                error: None,
            },
            Ok(Ok(unexpected)) => {
                tracing::warn!(response = %unexpected, "Unexpected Redis PING response");
                DependencyHealth {
                    connected: false,
                    latency_ms: Some(latency_ms),
                    error: Some("redis_unexpected_response".to_string()),
                }
            }
            Ok(Err(err)) => {
                tracing::warn!(error = %err, "Redis health probe failed");
                DependencyHealth {
                    connected: false,
                    latency_ms: Some(latency_ms),
                    error: Some("redis_unreachable".to_string()),
                }
            }
            Err(_) => {
                tracing::warn!("Redis health probe timed out");
                DependencyHealth {
                    connected: false,
                    latency_ms: Some(latency_ms),
                    error: Some("redis_timeout".to_string()),
                }
            }
        }
    }

    pub async fn check_health(&self) -> HealthData {
        let (postgres, redis) = tokio::join!(self.check_postgres(), self.check_redis());
        let status = if postgres.connected && redis.connected {
            "healthy"
        } else {
            "degraded"
        };

        HealthData {
            status: status.to_string(),
            service: env!("CARGO_PKG_NAME").to_string(),
            version: env!("CARGO_PKG_VERSION").to_string(),
            postgres,
            redis,
            timestamp: Utc::now(),
        }
    }
}
