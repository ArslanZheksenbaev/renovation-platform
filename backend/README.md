# StroyCheck KZ — Backend API

> Marketplace platform connecting customers with construction brigades in Kazakhstan.  
> Features escrow payments via Kaspi, AI-powered contract generation, SMS-based digital signing, milestone tracking, and dispute resolution.

---

## Table of Contents

- [Tech Stack](#tech-stack)
- [Architecture Overview](#architecture-overview)
- [Project Structure](#project-structure)
- [Prerequisites](#prerequisites)
- [Getting Started](#getting-started)
  - [1. Start Infrastructure](#1-start-infrastructure)
  - [2. Run the Backend](#2-run-the-backend)
  - [3. Access Swagger UI](#3-access-swagger-ui)
- [Environment Variables](#environment-variables)
- [API Reference](#api-reference)
  - [Auth](#auth)
  - [Users](#users)
  - [Brigades](#brigades)
  - [Orders](#orders)
  - [Milestones](#milestones)
  - [Contracts](#contracts)
  - [Invoices](#invoices)
  - [Disputes](#disputes)
  - [Admin](#admin)
  - [Kaspi Webhooks](#kaspi-webhooks)
- [Authentication & Authorization](#authentication--authorization)
- [Database Migrations](#database-migrations)
- [Background Jobs](#background-jobs)
- [Error Handling](#error-handling)
- [Docker Deployment](#docker-deployment)

---

## Tech Stack

| Layer | Technology |
|---|---|
| **Language** | Java 21 |
| **Framework** | Spring Boot 3.3.5 |
| **Database** | PostgreSQL 16 |
| **Caching** | Redis 7 |
| **Object Storage** | MinIO (S3-compatible) |
| **Migrations** | Flyway |
| **Auth** | JWT (jjwt 0.12.6) + BCrypt |
| **API Docs** | Springdoc OpenAPI 2.6.0 (Swagger UI) |
| **AI** | OpenAI GPT-4o (contract generation) |
| **SMS** | SMSC.kz (with stub for dev) |
| **Email** | SMTP (with stub for dev) |
| **PDF** | Apache PDFBox 3.0.3 |
| **Mapping** | MapStruct 1.5.5 |
| **Build** | Maven |
| **Runtime** | Docker (Eclipse Temurin 21, ZGC) |

---

## Architecture Overview

```
┌──────────────┐     ┌──────────────────┐     ┌───────────────┐
│   PWA/App    │────▶│  Spring Boot API  │────▶│  PostgreSQL   │
│  (Frontend)  │     │    :8081          │     │  :5433        │
└──────────────┘     └────────┬─────────┘     └───────────────┘
                              │
                    ┌─────────┼──────────┐
                    ▼         ▼          ▼
              ┌─────────┐ ┌──────┐ ┌─────────┐
              │  Redis   │ │MinIO │ │ OpenAI  │
              │  :6379   │ │:9000 │ │  API    │
              └─────────┘ └──────┘ └─────────┘
```

The backend follows a **layered architecture**:

- **Controller** → Request handling, validation, OpenAPI annotations
- **Service** → Business logic, transaction management
- **Repository** → Data access (Spring Data JPA)
- **Entity** → JPA entities with Lombok
- **DTO** → Request/response data transfer objects (Java records)
- **Security** → JWT filter, token service, security utilities
- **Config** → Spring configuration classes
- **Exception** → Global error handling with structured error codes
- **Scheduler** → Periodic background tasks

---

## Project Structure

```
backend/
├── Dockerfile
├── pom.xml
└── src/main/
    ├── java/kz/stroycheck/
    │   ├── StroycheckApplication.java       # Entry point
    │   ├── config/
    │   │   ├── SecurityConfig.java          # Spring Security (stateless JWT)
    │   │   ├── OpenApiConfig.java           # Swagger UI configuration
    │   │   ├── RedisConfig.java             # Redis cache setup
    │   │   ├── MinioConfig.java             # S3 storage buckets
    │   │   ├── OpenAiConfig.java            # GPT-4o client
    │   │   ├── JwtConfig.java               # Token expiry settings
    │   │   ├── SmsConfig.java               # SMS provider selection
    │   │   ├── EmailVerificationConfig.java # Email verification settings
    │   │   └── AuditingConfig.java          # JPA auditing (createdAt, updatedAt)
    │   ├── controller/
    │   │   ├── AuthController.java          # Register, login, refresh, logout
    │   │   ├── UserController.java          # Profile management, avatars
    │   │   ├── BrigadeController.java       # Brigade catalog & profiles
    │   │   ├── OrderController.java         # Full order lifecycle
    │   │   ├── MilestoneController.java     # Milestone tracking & media
    │   │   ├── ContractController.java      # AI contract generation & SMS signing
    │   │   ├── InvoiceController.java       # Kaspi invoice management
    │   │   ├── DisputeController.java       # Dispute arbitration
    │   │   ├── ReviewController.java        # Post-completion reviews
    │   │   ├── AdminController.java         # Admin panel endpoints
    │   │   └── KaspiWebhookController.java  # Payment webhook receiver
    │   ├── service/                         # 21 service classes
    │   ├── repository/                      # Spring Data JPA repositories
    │   ├── entity/                          # 27 JPA entities & enums
    │   ├── dto/                             # 32 request/response DTOs
    │   ├── security/
    │   │   ├── JwtAuthFilter.java           # JWT authentication filter
    │   │   ├── JwtService.java              # Token generation & validation
    │   │   ├── SecurityUtils.java           # Current user extraction
    │   │   └── UserDetailsServiceImpl.java  # UserDetails adapter
    │   ├── exception/
    │   │   ├── GlobalExceptionHandler.java  # @RestControllerAdvice
    │   │   ├── ErrorCode.java               # Enumerated error codes
    │   │   ├── BusinessException.java       # Domain-level exceptions
    │   │   ├── ResourceNotFoundException.java
    │   │   └── ForbiddenException.java
    │   └── scheduler/
    │       └── AutoConfirmScheduler.java    # Auto-confirm & invoice expiry
    └── resources/
        ├── application.yml                  # Main config
        ├── application-dev.yml              # Dev profile overrides
        ├── application-prod.yml             # Production overrides
        └── db/migration/
            ├── V1__init_schema.sql           # Core tables
            ├── V2__seed_admin.sql            # Default admin user
            ├── V3__add_indexes.sql           # Performance indexes
            ├── V4__convert_array_columns...  # Schema refinement
            ├── V5__create_invoices_table.sql # Kaspi invoices
            ├── V6__convert_enums_to_varchar  # Enum migration
            ├── V7__create_contracts_and...   # Contracts + SMS verification
            └── V8__create_email_verifications.sql
```

---

## Prerequisites

- **Java 21** (Eclipse Temurin recommended)
- **Maven 3.9+**
- **Docker & Docker Compose** (for infrastructure services)

---

## Getting Started

### 1. Start Infrastructure

From the project root (`StroyCheckKZ/`), start PostgreSQL, Redis, and MinIO:

```bash
docker compose up -d postgres redis minio minio-init
```

This provisions:
| Service | Port | Credentials |
|---|---|---|
| PostgreSQL | `5433` | `stroycheck / stroycheck_dev_password` |
| Redis | `6379` | No auth |
| MinIO API | `9000` | `minioadmin / minioadmin123` |
| MinIO Console | `9001` | Same as above |
| Adminer (DB UI) | `8080` | Use PG credentials |

MinIO init automatically creates three buckets: `stroycheck-documents`, `stroycheck-media`, `stroycheck-avatars`.

### 2. Run the Backend

```bash
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

The server starts on **http://localhost:8081**.

### 3. Access Swagger UI

Open **http://localhost:8081/swagger-ui.html** in your browser.

All endpoints are documented with interactive "Try it out" functionality. Use the 🔒 **Authorize** button to paste your JWT access token.

---

## Environment Variables

All config is defined in `application.yml` with sensible defaults for local development. Override via environment variables for production:

### Required

| Variable | Description | Default |
|---|---|---|
| `SPRING_DATASOURCE_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:5433/stroycheck` |
| `SPRING_DATASOURCE_USERNAME` | DB username | `stroycheck` |
| `SPRING_DATASOURCE_PASSWORD` | DB password | `stroycheck_dev_password` |
| `JWT_SECRET` | Base64-encoded JWT signing key | Dev key (change in production!) |

### Optional

| Variable | Description | Default |
|---|---|---|
| `SPRING_DATA_REDIS_HOST` | Redis hostname | `localhost` |
| `SPRING_DATA_REDIS_PORT` | Redis port | `6379` |
| `MINIO_ENDPOINT` | MinIO S3 endpoint | `http://localhost:9000` |
| `MINIO_ACCESS_KEY` | MinIO access key | `minioadmin` |
| `MINIO_SECRET_KEY` | MinIO secret key | `minioadmin123` |
| `OPENAI_API_KEY` | OpenAI API key (for contract AI) | `sk-placeholder` |
| `SMS_PROVIDER` | SMS provider: `stub` or `smsc` | `stub` |
| `SMS_SMSC_LOGIN` | SMSC.kz login | — |
| `SMS_SMSC_PASSWORD` | SMSC.kz password | — |
| `SPRING_MAIL_HOST` | SMTP host | `stub` |
| `SPRING_MAIL_PORT` | SMTP port | `587` |
| `SPRING_MAIL_USERNAME` | SMTP username | — |
| `SPRING_MAIL_PASSWORD` | SMTP password | — |
| `EMAIL_VERIFICATION_ENABLED` | Enable email verification | `true` |
| `FRONTEND_URL` | Frontend base URL (for email links) | `http://localhost:3000` |
| `SPRING_PROFILES_ACTIVE` | Active Spring profile | — |

> **Note:** In `stub` mode, SMS codes and emails are logged to console instead of being sent.

---

## API Reference

Base URL: `http://localhost:8081/api/v1`

All responses follow a unified envelope:

```json
{
  "success": true,
  "data": { ... },
  "message": "Optional message"
}
```

### Auth

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `POST` | `/auth/register` | — | Register new user (CUSTOMER or BRIGADE) |
| `POST` | `/auth/login` | — | Login with email + password |
| `POST` | `/auth/refresh` | — | Refresh access token |
| `POST` | `/auth/logout` | 🔒 | Revoke all refresh tokens |
| `GET` | `/auth/me` | 🔒 | Get current user profile |
| `POST` | `/auth/verify-email?token=...` | — | Verify email address |
| `POST` | `/auth/resend-verification` | 🔒 | Resend verification email |

### Users

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `GET` | `/users/me` | 🔒 | Get own profile |
| `PUT` | `/users/me` | 🔒 | Update own profile |
| `POST` | `/users/me/avatar` | 🔒 | Upload avatar (multipart) |

### Brigades

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `GET` | `/brigades` | — | Browse brigade catalog (public) |
| `GET` | `/brigades/{id}` | — | Get brigade profile (public) |
| `PUT` | `/brigades/me` | 🔒 BRIGADE | Update own brigade profile |
| `POST` | `/brigades/me/docs` | 🔒 BRIGADE | Upload verification documents |
| `PUT` | `/brigades/{id}/verify` | 🔒 ADMIN | Verify a brigade |

### Orders

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `POST` | `/orders` | 🔒 CUSTOMER | Create new order |
| `GET` | `/orders` | 🔒 | List current user's orders (paginated) |
| `GET` | `/orders/{id}` | 🔒 | Get order details |
| `PUT` | `/orders/{id}` | 🔒 CUSTOMER | Update order (DRAFT only) |
| `DELETE` | `/orders/{id}` | 🔒 CUSTOMER | Delete order (DRAFT only) |
| `POST` | `/orders/{id}/assign-brigade` | 🔒 CUSTOMER | Assign brigade to order |
| `POST` | `/orders/{id}/accept` | 🔒 BRIGADE | Accept assigned order |
| `POST` | `/orders/{id}/reject` | 🔒 BRIGADE | Reject assigned order |
| `POST` | `/orders/{id}/cancel` | 🔒 CUSTOMER | Cancel order |
| `POST` | `/orders/{id}/contract` | 🔒 CUSTOMER | Upload PDF contract (multipart) |
| `POST` | `/orders/{id}/parse-contract` | 🔒 CUSTOMER | AI-parse contract into milestones |

### Milestones

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `GET` | `/orders/{orderId}/milestones` | 🔒 | List order milestones |
| `POST` | `/orders/{orderId}/milestones` | 🔒 CUSTOMER | Create milestones |
| `GET` | `/orders/{orderId}/milestones/{id}` | 🔒 | Get milestone details |
| `POST` | `/orders/{orderId}/milestones/{id}/submit` | 🔒 BRIGADE | Submit milestone for review |
| `POST` | `/orders/{orderId}/milestones/{id}/confirm` | 🔒 CUSTOMER | Confirm milestone completion |
| `POST` | `/orders/{orderId}/milestones/{id}/dispute` | 🔒 CUSTOMER | Open dispute for milestone |
| `POST` | `/orders/{orderId}/milestones/{id}/media` | 🔒 BRIGADE | Upload milestone media (multipart) |

### Contracts

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `POST` | `/orders/{orderId}/contracts/generate` | 🔒 | Generate contract via AI (RU + KZ) |
| `GET` | `/orders/{orderId}/contracts` | 🔒 | List contracts for an order |
| `GET` | `/orders/{orderId}/contracts/{id}` | 🔒 | Get contract details |
| `GET` | `/orders/{orderId}/contracts/{id}/preview` | 🔒 | Preview generated text |
| `POST` | `/orders/{orderId}/contracts/{id}/sign/request` | 🔒 | Request SMS code for signing |
| `POST` | `/orders/{orderId}/contracts/{id}/sign/verify` | 🔒 | Verify SMS code and sign |
| `GET` | `/orders/{orderId}/contracts/{id}/pdf` | 🔒 | Get signed contract PDF URL |

### Invoices

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `POST` | `/invoices/milestone/{milestoneId}` | 🔒 BRIGADE | Issue Kaspi Invoice |
| `GET` | `/invoices/milestone/{milestoneId}` | 🔒 | Get invoice by milestone |

### Disputes

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `GET` | `/disputes` | 🔒 | List disputes (role-based) |
| `GET` | `/disputes/{id}` | 🔒 | Dispute details |
| `POST` | `/disputes/{id}/messages` | 🔒 | Send message in dispute chat |
| `POST` | `/disputes/{id}/resolve` | 🔒 ADMIN | Resolve dispute (moderators only) |

### Admin

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `GET` | `/admin/brigades/pending` | 🔒 ADMIN | List brigades pending verification |
| `POST` | `/admin/brigades/{id}/verify` | 🔒 ADMIN | Approve brigade profile |

### Kaspi Webhooks

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `POST` | `/webhooks/kaspi/payment-success` | — | Receive Kaspi payment notification |

---

## Authentication & Authorization

The API uses **stateless JWT authentication**:

1. **Register** or **Login** → receive `accessToken` + `refreshToken`
2. Include the access token in subsequent requests:
   ```
   Authorization: Bearer <accessToken>
   ```
3. When the access token expires (15 min), use the refresh token (valid 30 days) to get a new pair
4. **Logout** revokes all refresh tokens for the user

### Roles

| Role | Description |
|---|---|
| `CUSTOMER` | End user who creates orders and hires brigades |
| `BRIGADE` | Construction team that fulfills orders |
| `ADMIN` | Platform moderator — resolves disputes, verifies brigades |
| `SUPER_ADMIN` | Full administrative access |

### Public Endpoints (no auth required)

- `POST /auth/register`, `/auth/login`, `/auth/refresh`, `/auth/verify-email`
- `GET /brigades`, `/brigades/{id}` (brigade catalog)
- `GET /swagger-ui/**`, `/v3/api-docs/**`
- `GET /actuator/**`
- `POST /webhooks/kaspi/payment-success`

---

## Database Migrations

Database schema is managed by **Flyway**. Migrations run automatically on application startup.

| Migration | Description |
|---|---|
| `V1__init_schema.sql` | Core tables: users, orders, milestones, disputes, reviews, etc. |
| `V2__seed_admin.sql` | Default admin user seed |
| `V3__add_indexes.sql` | Performance indexes |
| `V4` | Array column type refinements |
| `V5` | Kaspi invoices table |
| `V6` | Enum columns → VARCHAR conversion |
| `V7` | Contracts and SMS verification tables |
| `V8` | Email verification tokens table |

---

## Background Jobs

The `AutoConfirmScheduler` runs two periodic jobs:

| Job | Default Interval | Description |
|---|---|---|
| **Auto-confirm milestones** | Every 1 hour | Milestones in `SUBMITTED` status for >48 hours are auto-confirmed |
| **Expire invoices** | Every 1 hour | Unpaid Kaspi invoices past their expiry date are marked `EXPIRED` |

Configure intervals via:
```yaml
app:
  scheduling:
    auto-confirm-rate: 3600000    # ms
    expire-invoice-rate: 3600000  # ms
```

---

## Error Handling

All errors return a structured JSON response:

```json
{
  "success": false,
  "error": {
    "code": "ORDER_NOT_FOUND",
    "message": "Order with the given ID was not found",
    "status": 404
  }
}
```

Common error codes are defined in `ErrorCode.java` and handled by `GlobalExceptionHandler`.

---

## Docker Deployment

### Full Stack (with backend)

```bash
docker compose up -d
```

This starts all services: PostgreSQL, Redis, MinIO, Adminer, and the backend on port `8081`.

### Backend Image

The backend uses a **multi-stage Docker build**:

- **Build stage**: Maven + Temurin 21 (compiles and packages)
- **Runtime stage**: Temurin 21 JRE Alpine (lightweight ~200MB)
- Runs as non-root user (`appuser`)
- JVM flags: ZGC garbage collector, 75% max RAM

```bash
cd backend
docker build -t stroycheck-backend .
docker run -p 8081:8081 \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://host:5432/stroycheck \
  -e JWT_SECRET=<your-base64-secret> \
  stroycheck-backend
```

---

## License

Private project — all rights reserved.
