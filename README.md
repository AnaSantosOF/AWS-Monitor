# NimbusOps — AWS Infrastructure Monitor

> Real-time monitoring of AWS resources with a Spring Boot 3 backend and a modern light-mode dashboard. Tracks EC2, RDS, Lambda, ECS and S3 with live CloudWatch metrics, WebSocket push updates, and intelligent threshold alerting.

![Java](https://img.shields.io/badge/Java-21-orange?style=flat-square&logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2-6DB33F?style=flat-square&logo=spring)
![AWS SDK](https://img.shields.io/badge/AWS%20SDK-v2-FF9900?style=flat-square&logo=amazonaws)
![License](https://img.shields.io/badge/license-MIT-blue?style=flat-square)

---

## Overview

NimbusOps continuously scans your AWS infrastructure, collects CloudWatch metrics every 60 seconds, evaluates thresholds, raises alerts, and streams everything to connected browsers over WebSocket — no page refresh needed.

The frontend is a zero-dependency HTML/CSS/JS dashboard that works out of the box; open `frontend/index.html` directly or serve it behind Nginx.

---

## Architecture

```
                         ┌─────────────────────────────────────┐
                         │              Nginx                   │
                         │   /          → Frontend (HTML)       │
                         │   /api/**    → Spring Boot :8080     │
                         │   /ws/**     → WebSocket (STOMP)     │
                         └──────────────┬──────────────────────┘
                                        │
           ┌────────────────────────────▼────────────────────────────┐
           │               Spring Boot 3.2  (Java 21)                │
           │                                                          │
           │   REST  /api/v1/**           WebSocket /topic/*         │
           │   ├─ ResourceController      ├─ /topic/metrics          │
           │   └─ AlertController         ├─ /topic/alerts           │
           │                              └─ /topic/resources        │
           │   Services                                               │
           │   ├─ Ec2Service              circuit-broken, cached     │
           │   ├─ AlertService            threshold eval + WS push   │
           │   └─ MetricCollectionScheduler   @Scheduled every 60s   │
           │                                                          │
           │   Infrastructure                                         │
           │   ├─ AWS SDK v2              EC2, CloudWatch, RDS …     │
           │   ├─ Resilience4j            circuit breaker + retry    │
           │   ├─ Caffeine                60-second TTL cache        │
           │   └─ Virtual Threads         Java 21 Project Loom       │
           └──────┬────────────────────────────────┬─────────────────┘
                  │                                │
         ┌────────▼────────┐             ┌─────────▼──────────┐
         │   PostgreSQL    │             │     AWS APIs        │
         │   alerts +      │             │  EC2, CloudWatch,   │
         │   metric series │             │  RDS, Lambda, ECS   │
         └─────────────────┘             └────────────────────┘
```

---

## Java 21 Features Used

| Feature | Location | Purpose |
|---|---|---|
| **Sealed classes** | `AwsResource` hierarchy | Exhaustive pattern matching across all resource types — the compiler enforces every case is handled |
| **Records** | All DTOs and message types | Immutable value objects with zero boilerplate |
| **Virtual threads** | `AsyncConfig` + service layer | Hundreds of concurrent AWS API calls without thread pool sizing |
| **Pattern matching switch** | Status mapping, alert routing | Readable, exhaustive switching on sealed types |
| **Text blocks** | JPQL queries | Multiline strings without concatenation noise |

---

## Project Structure

```
nimbusops/
├── backend/
│   ├── Dockerfile                         Multi-stage build (Maven → JRE 21)
│   ├── pom.xml                            Spring Boot 3.2, AWS SDK v2, Resilience4j
│   └── src/main/java/com/awsmonitor/
│       ├── AwsMonitorApplication.java     Entry point
│       ├── config/
│       │   ├── AsyncConfig.java           Virtual thread executor (Java 21 Loom)
│       │   ├── AwsClientConfig.java       AWS SDK v2 clients + credential chain
│       │   └── WebSocketConfig.java       STOMP over SockJS
│       ├── controller/
│       │   └── ResourceController.java    REST API — resources + alerts
│       ├── exception/
│       │   └── GlobalExceptionHandler.java  RFC 7807 Problem Details
│       ├── model/
│       │   ├── AwsResource.java           Sealed hierarchy (EC2, RDS, Lambda, ECS, S3)
│       │   ├── Alert.java                 JPA entity — alert history
│       │   ├── MetricDataPoint.java       JPA entity — time-series metrics
│       │   └── ResourceStatus.java        Enum with helper predicates
│       ├── repository/
│       │   ├── AlertRepository.java       JPA + custom JPQL queries
│       │   └── MetricDataPointRepository.java
│       └── service/
│           ├── Ec2Service.java            AWS SDK calls, batch CloudWatch, circuit breaker
│           ├── AlertService.java          Threshold evaluation + WebSocket broadcasting
│           └── MetricCollectionScheduler.java  60-second collection cycle
│
├── frontend/
│   └── index.html                         Full dashboard — zero framework
│
├── .github/
│   ├── workflows/ci.yml                   Build → test → Docker push on main
│   └── PULL_REQUEST_TEMPLATE.md
│
├── docker-compose.yml                     Backend + Nginx + PostgreSQL + Redis
├── nginx.conf                             Reverse proxy + WebSocket passthrough
├── .env.example                           Required environment variables (template)
└── README.md
```

---

## Getting Started

### Prerequisites

- Java 21
- Maven 3.9+
- Docker & Docker Compose
- AWS credentials (see below)

### AWS Credentials

The application uses the AWS SDK v2 default credential chain, resolving in this order:

1. Environment variables (`AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY`)
2. Java system properties
3. AWS profile (`~/.aws/credentials`)
4. EC2 instance profile / ECS task role (**recommended for production**)
5. Container credentials

Minimum IAM permissions required:

```json
{
  "Effect": "Allow",
  "Action": [
    "ec2:DescribeInstances",
    "cloudwatch:GetMetricData",
    "cloudwatch:ListMetrics",
    "rds:DescribeDBInstances",
    "lambda:ListFunctions",
    "lambda:GetFunctionConfiguration",
    "ecs:ListClusters",
    "ecs:DescribeServices",
    "s3:ListAllMyBuckets"
  ],
  "Resource": "*"
}
```

### Run with Docker Compose

```bash
# 1. Clone
git clone https://github.com/your-username/nimbusops.git
cd nimbusops

# 2. Configure
cp .env.example .env
# Edit .env — add your AWS credentials and a DB password

# 3. Start everything
docker compose up --build

# Dashboard → http://localhost
# API       → http://localhost/api/v1/health
```

### Run Without Docker (development)

```bash
# Backend — uses H2 in-memory DB (no PostgreSQL needed)
cd backend
mvn spring-boot:run

# Frontend — open directly in browser
open frontend/index.html
```

Without valid AWS credentials the circuit breaker opens gracefully and the app falls back to empty lists — no crash.

---

## API Reference

All error responses follow [RFC 7807 Problem Details](https://www.rfc-editor.org/rfc/rfc7807).

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/resources/ec2` | List EC2 instances. Optional `?status=running&region=us-east-1` |
| `GET` | `/api/v1/resources/ec2/{id}` | Single instance with latest metrics |
| `GET` | `/api/v1/resources/summary` | Dashboard KPIs (counts + avg CPU) |
| `GET` | `/api/v1/alerts` | All alerts. Optional `?status=active` |
| `POST` | `/api/v1/alerts/{id}/acknowledge` | Acknowledge an alert |
| `POST` | `/api/v1/alerts/{id}/resolve` | Resolve an alert |
| `GET` | `/api/v1/health` | Liveness check |

### WebSocket Topics (STOMP)

Connect to `ws://localhost:8080/ws` — SockJS fallback is available for restricted environments.

| Topic | Payload | Triggered |
|---|---|---|
| `/topic/metrics` | `MetricUpdateMessage` | Every 60 s |
| `/topic/alerts` | `Alert` | On every state change |
| `/topic/resources` | `ResourceSummaryMessage` | Every 60 s |

---

## Configuration

| Property | Default | Description |
|---|---|---|
| `aws.region` | `us-east-1` | Primary AWS region |
| `aws.regions` | `us-east-1,us-west-2,eu-west-1` | All monitored regions |
| `monitor.collection-interval-ms` | `60000` | Metric poll frequency (ms) |
| `monitor.alert-retention-days` | `30` | How long resolved alerts are kept |

---

## AWS SDK v2 Highlights

**Batch metric queries** — a single `GetMetricData` call fetches CPU, NetworkIn and NetworkOut for all running instances simultaneously, rather than N individual calls.

**Credential chain** — six providers are tried in priority order. In production, attach an IAM role to your ECS task or EC2 instance and leave the key variables empty.

**Resilience4j circuit breaker** — each AWS service has an independent breaker. After 50% failure rate over a 10-call sliding window, the breaker opens for 30 seconds and returns the last cached result. This prevents cascade failures during regional outages or API throttling.

**Exponential backoff with full jitter** — follows AWS's own recommendation to avoid thundering-herd problems during throttling events.

---

## Production Checklist

- [ ] Set `SPRING_PROFILES_ACTIVE=prod` (switches datasource to PostgreSQL)
- [ ] Store secrets in AWS Secrets Manager or Parameter Store — not env vars
- [ ] Attach an IAM role instead of using static access keys
- [ ] Enable HTTPS on Nginx (Certbot / AWS ACM)
- [ ] Point Prometheus at `/actuator/prometheus`
- [ ] Set up log aggregation (CloudWatch Logs / ELK)

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 21 (LTS) |
| Framework | Spring Boot 3.2 |
| AWS integration | AWS SDK for Java v2.25 |
| Concurrency | Java 21 Virtual Threads (Project Loom) |
| Resilience | Resilience4j 2.x (circuit breaker + retry) |
| Real-time | Spring WebSocket + STOMP over SockJS |
| ORM | Spring Data JPA + Hibernate 6 |
| Database | PostgreSQL 16 (prod) / H2 (dev) |
| Cache | Caffeine (in-process, 60-second TTL) |
| Build | Maven 3.9 |
| Runtime | Eclipse Temurin 21 |
| Frontend | Vanilla HTML/CSS/JS — zero framework |
| Proxy | Nginx 1.25 |
| Containers | Docker + Docker Compose |
| CI/CD | GitHub Actions |

---

## Contributing

1. Fork the repository
2. Create a feature branch: `git checkout -b feat/your-feature`
3. Commit using [Conventional Commits](https://www.conventionalcommits.org/): `git commit -m 'feat: add your feature'`
4. Push and open a Pull Request

---

## License

MIT — see [LICENSE](LICENSE) for details.
