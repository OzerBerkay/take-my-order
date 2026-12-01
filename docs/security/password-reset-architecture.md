# Password Reset Architecture & Secret-Backed Delivery

## 1. Executive Overview & Multi-Portal Motivation

In a multi-portal ecosystem serving **B2C Customers (`CUSTOMER`)**, **B2B Restaurant Partners (`MERCHANT`)**, and **Internal Backoffice Administrators (`INTERNAL`)** across isolated subdomains, password recovery is not merely an email trigger—it is a security-critical boundary intersecting **anti-enumeration guarantees**, **tenant/panel isolation**, **atomic single-use token state**, **SMTP failure resilience**, **instant session revocation**, and **zero-leak secret management**.

Consistent with the platform's **Headless IAM Facade** pattern ([Keycloak OIDC & Token Architecture](keycloak-architecture.md)), **Take My Order** implements a **backend-orchestrated, panel-isolated password reset flow** inside [Identity Service](../services/identity-service.md):

*   **Customer & Merchant Self-Service Only:** Public recovery endpoints are exposed exclusively for `CUSTOMER` and `MERCHANT` personas via dedicated route segments (`/auth/password/forgot/{customer,merchant}`, `/auth/password/reset/{customer,merchant}/validate`, `/auth/password/reset/{customer,merchant}`).
*   **Backoffice Exclusion by Design:** `INTERNAL` backoffice accounts are intentionally excluded from public self-service password reset (`UNSUPPORTED_USER_TYPE`) and remain governed exclusively by privileged administrative resets (`PUT /admin/users/{userId}/password`, `can_reset_password`).
*   **Hexagonal Ports & Adapters Isolation:** Core orchestration lives inside `PasswordResetCommandHandler` (`identity-application-service`), depending only on outbound ports (`PasswordResetTokenPort`, `EmailSenderPort`, `IdentityProviderPort`, `TokenRevocationPort`, `UserRepository`) implemented by concrete adapters in `identity-dataaccess` (`PasswordResetTokenRedisAdapter`, `TokenRevocationAdapter`) and `identity-infrastructure` (`SmtpEmailSenderAdapter`, `KeycloakIdentityProviderAdapter`).

---

## 2. Architectural Trade-Offs & Design Decisions

| Design Dimension | Rejected Alternative | Adopted Architecture |
| :--- | :--- | :--- |
| **Reset Orchestration & Email UI** | **Keycloak Hosted `execute-actions-email`:** Redirects end-users to Keycloak's web UI, breaks SPA branding, leaks Keycloak hostname to browsers, and struggles to cleanly isolate Customer vs. Merchant portal URLs. | **Headless Backend Flow (`identity-service`):** Native Angular SPA UX on each portal, portal-branded multipart HTML/plain-text emails via `SmtpEmailSenderAdapter`, and Keycloak used strictly via internal Admin API. |
| **Token Storage & Consumption** | **Plaintext Token Table in PostgreSQL:** Requires schema migrations, cleanup cron jobs, row locks against replay races, and leaves raw bearer tokens exposed if database backups leak. | **SHA-256 Hashed Tokens in Redis + Atomic `GETDEL`:** 256-bit `SecureRandom` tokens hashed with SHA-256 at rest, auto-expiring via native TTL (`15m`), consumed atomically via Redis `getAndDelete` with zero DB write load. |
| **Endpoint Topology** | **Single Shared `POST /auth/password/forgot`:** Forces the backend to infer or expose which portal owns an email address and increases cross-portal link confusion. | **Panel-Segregated Routes (`/customer` vs. `/merchant`):** Each portal calls its own route, enforces strict `UserType` isolation in both Redis keyspace and domain validation, and renders the matching portal origin URL. |
| **SMTP & Portal URL Configuration** | **Hardcoded Real Domains / Sender Emails in `application.yml` or ConfigMaps:** Leaks production email addresses, sender credentials, or live domains into Git history. | **Secret-Backed Config + Gitignored `local-env/.env`:** Production & K8s dev inject `MAIL_USERNAME`, `MAIL_PASSWORD`, `FRONTEND_CUSTOMER_URL`, and `FRONTEND_MERCHANT_URL` from Kubernetes `service-secrets`; local IDE developers copy the tracked `local-env/.env.example` template into a gitignored `local-env/.env`. |

---

## 3. End-to-End Lifecycle & Security Invariants

The password reset journey spans three stateless HTTP stages routed through [Gateway Service](../services/gateway-service.md) to `UserAuthController` in `identity-service`:

```mermaid
sequenceDiagram
    autonumber
    actor User as Customer / Merchant
    participant SPA as Angular Portal<br/>(Customer or Partners)
    participant ID as Identity Service<br/>(PasswordResetCommandHandler)
    participant DB as PostgreSQL<br/>(identity.users)
    participant Redis as Redis<br/>(Token & Rate Limit)
    participant SMTP as Gmail SMTP<br/>(STARTTLS :587)
    participant KC as Keycloak Admin API<br/>(Internal :8080)

    Note over User,SMTP: Stage 1 — Forgot Password Request (Anti-Enumeration)
    User->>SPA: Submits email on portal forgot-password screen
    SPA->>ID: POST /auth/password/forgot/{customer|merchant}
    ID->>Redis: Check cooldown (60s) & hourly cap (5/hr) via sha256(email)
    ID->>DB: findByEmailIgnoreCase(normalizedEmail)
    alt Rate-limited, unknown email, wrong UserType, or BANNED/BLOCKED
        ID-->>SPA: 200 OK (Generic anti-enumeration message)
    else Eligible Account
        ID->>Redis: Delete prior unused reset link (if any) & SET pwd_reset:token + pwd_reset:user (TTL 15m)
        ID->>SMTP: Send portal-branded multipart HTML/text reset link
        alt SMTP Dispatch Fails (e.g., transient 421 / network error)
            ID->>Redis: Rollback invalidateToken(rawToken) (skip cooldown)
            ID-->>SPA: 500 Internal Server Error
        else SMTP Dispatch Succeeds
            ID->>Redis: Best-effort recordResetRequest (60s cooldown + 1h counter)
            ID-->>SPA: 200 OK (Generic anti-enumeration message)
        end
    end

    Note over User,DB: Stage 2 — Link Open Pre-Validation (Read-Only)
    User->>SPA: Clicks email link (/reset-password?token=...)
    SPA->>ID: GET /auth/password/reset/{customer|merchant}/validate?token=...
    ID->>Redis: GET pwd_reset:token:{TYPE}:{sha256(token)}
    ID->>DB: Verify user still exists, matches panel, and is not BANNED/BLOCKED
    ID-->>SPA: 200 OK { valid: true } or 400 Bad Request (INVALID_RESET_TOKEN)

    Note over User,KC: Stage 3 — Atomic Reset Completion & Global Session Revocation
    User->>SPA: Submits newPassword & newPasswordConfirm
    SPA->>ID: POST /auth/password/reset/{customer|merchant}
    Note over ID: Pre-check @ValidPassword & newPassword == newPasswordConfirm<br/>BEFORE consuming Redis token
    ID->>Redis: Atomic GETDEL pwd_reset:token:{TYPE}:{sha256(token)}
    ID->>DB: Re-verify user exists, matches panel, and status != BANNED/BLOCKED
    ID->>KC: Admin API resetPassword(externalId, newPassword, temporary=false)
    ID->>Redis: invalidateAllUserTokens(userId, panel)
    ID->>Redis: revokeAllTokens(userId) -> SET user:{userId}:revoke (TTL 7d)
    ID-->>SPA: 204 No Content
```

### 3.1 Anti-Enumeration & Input Normalization
*   **Constant Public Contract (`200 OK`):** `POST /auth/password/forgot/{customer,merchant}` always returns HTTP `200 OK` with the identical message (`"If an account exists for this email, a password reset link has been sent."`) whether the email is unregistered, belongs to the opposite panel, belongs to a `BANNED`/`BLOCKED` user, or is currently rate-limited. Expected rejections are logged internally at `WARN` level without stack traces.
*   **Whitespace-Safe Deserialization:** `ForgotPasswordCommand` uses a `@JsonCreator(mode = JsonCreator.Mode.PROPERTIES)` constructor to `.trim()` leading/trailing whitespace **before** Jakarta `@Email` bean validation executes, preventing accidental `400 Bad Request` rejections when users paste emails with stray spaces. `PasswordResetCommandHandler` then lowercases with `Locale.ROOT` and queries PostgreSQL case-insensitively (`UserJpaRepository.findFirstByEmailIgnoreCase`).

### 3.2 Panel Isolation & Account Eligibility Guards
*   **Strict `UserType` Partitioning:** A `CUSTOMER` account calling `/auth/password/forgot/merchant` (or presenting a customer reset token against `/auth/password/reset/merchant`) is blocked at both the Redis keyspace level (`pwd_reset:token:CUSTOMER:*` vs. `pwd_reset:token:MERCHANT:*`) and the domain handler level (`user.getUserType() != targetUserType`).
*   **Restricted Account Blocking:** Accounts in `AccountStatus.BANNED` or `AccountStatus.BLOCKED` cannot receive reset links (silent `200 OK`), cannot pass token validation (`400 INVALID_RESET_TOKEN`), and cannot complete a reset even if banned after the email was dispatched (`400 ACCOUNT_RESTRICTED`).

### 3.3 Pre-Consumption Validation & Single-Use Atomicity
*   **Protect Valid Links Against Form Typos:** In `PasswordResetCommandHandler.resetPassword()`, Bean Validation (`@ValidPassword`: 8–40 characters with at least one uppercase letter, one lowercase letter, one digit, and one special character `@$!%*?&+-#._`, supporting Turkish alphabet characters) and `newPassword.equals(newPasswordConfirm)` (`PASSWORD_MISMATCH`) are evaluated **before** `passwordResetTokenPort.consumeToken(...)` is called. A user who mistypes their confirmation field does not burn their one-time link.
*   **Race-Free Consumption (`GETDEL`):** Once inputs are validated, `PasswordResetTokenRedisAdapter.consumeToken()` executes Redis's atomic `getAndDelete` on `pwd_reset:token:{TYPE}:{tokenHash}`. Under concurrent double-clicks or replay attacks, exactly one request retrieves the payload while all others receive `Optional.empty()` (`400 INVALID_RESET_TOKEN`).

---

## 4. Redis Token Storage, Cryptography & Rate-Limiting Schema

All ephemeral password-reset state is managed by `PasswordResetTokenRedisAdapter` (`identity-dataaccess`) using `StringRedisTemplate`—completely segregated from the JWT revocation keyspace (`user:`, `sid:`, `role:`):

| Redis Key Pattern | Stored Value | TTL | Purpose & Security Guarantee |
| :--- | :--- | :---: | :--- |
| `pwd_reset:token:{USER_TYPE}:{sha256(rawToken)}` | JSON `{userId, email, userType}` | **15 min** | Authoritative token record; consumed atomically via `GETDEL`. Raw token is never persisted in Redis or emitted to logs. |
| `pwd_reset:user:{USER_TYPE}:{userId}` | Active `tokenHash` (SHA-256 hex) | **15 min** | **Single Active Link Invariant:** Issuing a new reset link for the same user and panel immediately deletes the prior unconsumed token hash before storing the new one. |
| `pwd_reset:cooldown:{USER_TYPE}:{sha256(email)}` | `"1"` | **60 sec** | Short-window anti-spam shield preventing rapid repeated SMTP dispatches for the same address. |
| `pwd_reset:hourly:{USER_TYPE}:{sha256(email)}` | Integer counter (`INCR`) | **1 hour** | Fixed-window hourly cap (default **`5`** requests/hour per email per panel), guarded with a `-1` TTL self-healing check so keys can never become permanent. |

### 4.1 Cryptographic Token Generation & PII Protection
*   **256-Bit Entropy:** `generateRawToken()` draws `32` cryptographically strong random bytes from `java.security.SecureRandom` and encodes them as URL-safe Base64 without padding (`43` characters), safely URL-encoded in `?token=...`.
*   **Hashed At Rest:** Only the 64-character lowercase SHA-256 hex digest (`sha256Hex`) is stored as the Redis token key and user pointer. Likewise, rate-limiting keys hash the normalized email address (`sha256(normalizedEmail)`) so raw user email PII is not exposed in Redis key listings (`KEYS` / `SCAN` telemetry).

---

## 5. SMTP Delivery, Failure Isolation & Health Probe Decoupling

Outbound reset emails are dispatched synchronously through `SmtpEmailSenderAdapter` (`identity-infrastructure`, powered by `spring-boot-starter-mail` over STARTTLS on port `587` with explicit `5000 ms` connect, read, and write timeouts).

### 5.1 Portal-Branded Multipart Emails & XSS Protection
*   **Multipart UTF-8 Payload:** Every email carries both a plain-text fallback and a responsive inline-CSS HTML template (`MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED`, `UTF-8`), branded distinctly per portal:
    *   **Customer Portal:** Sender display name `Take My Order`, badge `CUSTOMER ACCOUNT`, accent `#ea580c`.
    *   **Merchant Portal:** Sender display name `Take My Order Partners`, badge `PARTNER PORTAL`, accent `#0f766e`.
*   **HTML Escaping:** User-controlled fields (`firstName`) and generated URLs (`resetLink`) pass through Spring's `HtmlUtils.htmlEscape(...)` prior to HTML interpolation to eliminate HTML/attribute injection vectors.

### 5.2 Isolated SMTP Rollback vs. Best-Effort Rate-Limit Recording
`PasswordResetCommandHandler.requestPasswordReset()` intentionally splits post-token operations into **two separate `try/catch` boundaries**:

1.  **SMTP Dispatch Boundary (Strict Rollback):** If `emailSenderPort.sendPasswordResetEmail(...)` throws (for example, a transient Gmail `421 4.3.0 Temporary System Problem` deferral or network timeout), the `catch` block immediately invokes `passwordResetTokenPort.invalidateToken(rawToken, targetUserType)` and skips `recordResetRequest(...)` before re-throwing. This prevents dangling unusable tokens and allows the user to retry immediately without hitting the 60-second cooldown.
2.  **Rate-Limit Recording Boundary (Best-Effort):** Once SMTP confirms delivery, `passwordResetTokenPort.recordResetRequest(...)` runs inside its own `try/catch` block logging only a `WARN`. A transient Redis blip after email dispatch will **never** roll back or invalidate a reset link that has already been delivered to the user's inbox.

### 5.3 Kubernetes Actuator Health Probe Decoupling
Spring Boot Actuator automatically enables `MailHealthIndicator` when `spring-boot-starter-mail` is on the classpath, probing the external SMTP server on every `/actuator/health` call. Because Kubernetes `livenessProbe` and `readinessProbe` in `infrastructure/k8s/base/services/identity.yaml` poll `/actuator/health` every 10 seconds, a brief Gmail SMTP hiccup would otherwise mark `identity-service` pods `DOWN` and trigger cascading pod restarts—taking down login and RBAC across the entire platform.

To prevent external email availability from impacting core IAM availability, `identity-service/identity-container/src/main/resources/application.yml` explicitly disables the mail health contributor:

```yaml
management:
  health:
    mail:
      enabled: false
```

---

## 6. Post-Reset Session Revocation & Clock-Skew Coordination

Immediately after `KeycloakIdentityProviderAdapter.resetPassword(externalId, newPassword)` updates the user's credential in Keycloak (`CredentialRepresentation.setTemporary(false)` so the user can sign in immediately without a forced Keycloak web prompt), `PasswordResetCommandHandler` executes two cleanup calls:

1.  `passwordResetTokenPort.invalidateAllUserTokens(userId, targetUserType)` — ensures no active reset pointer remains in Redis.
2.  `tokenRevocationPort.revokeAllTokens(userId)` — writes `user:{userId}:revoke` with `{"type":"all_tokens","iat":<epoch_sec>}` (`7d` TTL) into Redis. Every active access token across all devices and every outstanding refresh token (`POST /auth/refresh`) issued prior to the reset is immediately rejected with HTTP `401 Unauthorized` (`ALL_TOKENS_REVOKED`) ([Token Lifecycle & Revocation](token-lifecycle-and-revocation.md)).

!!! note "5-Second NTP Clock-Skew Grace Window After Reset"
    Per [ADR-008](../devops/architectural-decision-records.md#adr-008-o1-role-redis-revocation-vs-on-fan-out), both `JwtAuthenticationFilter` and `JwtSecurityFilter` enforce a `+5s` clock-skew tolerance (`iat <= revokedIat + 5`) on timestamped `user:{userId}:revoke` markers. If a user submits a brand-new login within `<= 5 seconds` of completing a password reset and immediately calls a protected API, the fresh token falls inside the grace boundary and returns `401 ALL_TOKENS_REVOKED`. Frontend portals should clear local auth state on `204 No Content`, show a brief confirmation screen before redirecting to login, or handle an immediate post-reset login retry cleanly.

---

## 7. Zero-Leak Configuration & Secret-Backed Environment Strategy

A core security rule of **Take My Order** is that **neither SMTP credentials nor live production portal domains are committed to Git** (including `application.yml`, `config-maps.yaml`, or Kustomize patches). Configuration is split cleanly across three runtime contexts:

```mermaid
flowchart LR
    subgraph Local["Mode A: Local IDE (IntelliJ / Maven)"]
        Tpl["local-env/.env.example<br/><i>Tracked Template (Placeholders Only)</i>"] -.->|"Developer copies once"| DotEnv["local-env/.env<br/><i>Gitignored Real Local Secrets</i>"]
        DotEnv -->|"spring.config.import (optional)<br/>active on profile '!test'"| AppLocal["identity-service (:8184)<br/><i>Zero IDE Env Var Duplication</i>"]
    end

    subgraph Tests["Automated Tests (mvn test)"]
        TestProf["@ActiveProfiles('test')<br/><i>Skips local-env/.env import</i>"] --> AppTest["Deterministic Defaults<br/><i>localhost URLs & empty SMTP creds</i>"]
    end

    subgraph K8s["Mode B (Dev K8s) & Production (2x OCI K3s)"]
        SecEnv["central-secrets.env<br/><i>dev: tracked placeholders<br/>central-hub: gitignored real prod</i>"] --> K8sSec["K8s Secret: service-secrets<br/><i>MAIL_USERNAME, MAIL_PASSWORD<br/>FRONTEND_CUSTOMER_URL, FRONTEND_MERCHANT_URL</i>"]
        CM["K8s ConfigMap: service-config<br/><i>SMTP host/port, reset path, TTL, rate limits</i>"] --> AppK8s["identity-service Pod<br/><i>optional:file:local-env/.env skipped safely</i>"]
        K8sSec --> AppK8s
    end
```

### 7.1 Configuration Ownership Matrix

| Environment Variable | Spring Property (`application.yml`) | Source in K8s (`identity.yaml`) | Local Mode A Source | Default Fallback |
| :--- | :--- | :--- | :--- | :--- |
| `MAIL_USERNAME` | `spring.mail.username` | `secretKeyRef: service-secrets` *(optional)* | `local-env/.env` | `""` *(fail-fast on send)* |
| `MAIL_PASSWORD` | `spring.mail.password` | `secretKeyRef: service-secrets` *(optional)* | `local-env/.env` | `""` |
| `FRONTEND_CUSTOMER_URL` | `identity-service.password-reset.customer-base-url` | `secretKeyRef: service-secrets` *(optional)* | `local-env/.env` | `http://localhost:4200` |
| `FRONTEND_MERCHANT_URL` | `identity-service.password-reset.merchant-base-url` | `secretKeyRef: service-secrets` *(optional)* | `local-env/.env` | `http://localhost:4201` |
| `SPRING_MAIL_HOST` | `spring.mail.host` | `configMapKeyRef: service-config` *(optional)* | `application.yml` | `smtp.gmail.com` |
| `SPRING_MAIL_PORT` | `spring.mail.port` | `configMapKeyRef: service-config` *(optional)* | `application.yml` | `587` |
| `FRONTEND_RESET_PASSWORD_PATH` | `identity-service.password-reset.reset-path` | `configMapKeyRef: service-config` *(optional)* | `application.yml` | `/reset-password` |
| `PASSWORD_RESET_TOKEN_EXPIRATION_MINUTES` | `identity-service.password-reset.token-expiration-minutes` | `configMapKeyRef: service-config` *(optional)* | `application.yml` | `15` |
| `PASSWORD_RESET_COOLDOWN_SECONDS` | `identity-service.password-reset.request-cooldown-seconds` | `configMapKeyRef: service-config` *(optional)* | `application.yml` | `60` |
| `PASSWORD_RESET_HOURLY_MAX_REQUESTS` | `identity-service.password-reset.hourly-max-requests` | `configMapKeyRef: service-config` *(optional)* | `application.yml` | `5` |

### 7.2 Profile-Gated Optional `.env` Loading
At the tail of `identity-service/identity-container/src/main/resources/application.yml`, a second YAML document handles automatic local `.env` loading safely across working directories (repo root vs. `identity-service/identity-container`):

```yaml
---
spring:
  config:
    activate:
      on-profile: "!test"
    import:
      - optional:file:local-env/.env[.properties]
      - optional:file:../../local-env/.env[.properties]
```

*   **Zero Production Risk:** Because both imports are prefixed with `optional:` and `local-env/.env` is excluded by `.gitignore` and never copied into Docker images, production containers ignore the absent file silently and consume Kubernetes `service-secrets` environment variables (which also take higher Spring precedence than imported property files).
*   **Deterministic Test Isolation:** Guarding the import with `on-profile: "!test"` ensures `mvn test` (`@ActiveProfiles("test")` in `PasswordResetConfigBindingTest` and `PasswordResetFlowIntegrationTest`) never accidentally binds a developer's local Gmail password or database port.

---

## 8. Defense-in-Depth Perimeter (API Gateway + Identity Service)

Public accessibility of password reset routes is enforced at **two distinct layers** so an expired Bearer header in browser storage never blocks recovery, while sensitive password endpoints stay locked down:

| Route | `gateway-service` (`@Order(0)`) | `identity-service` (`SecurityConfig`) | Expected Result |
| :--- | :--- | :--- | :--- |
| `POST /auth/password/forgot/{customer,merchant}` | Public bypass (`/auth/**`) | Explicitly `permitAll()` | `200 OK` (`PasswordResetResponse`) |
| `GET /auth/password/reset/{customer,merchant}/validate` | Public bypass (`/auth/**`) | Explicitly `permitAll()` | `200 OK` or `400 INVALID_RESET_TOKEN` |
| `POST /auth/password/reset/{customer,merchant}` | Public bypass (`/auth/**`) | Explicitly `permitAll()` | `204 No Content` or `400` validation/token error |
| `PUT /auth/password` *(Authenticated Self Change)* | Public bypass (`/auth/**`), forwards `Authorization` | **Authenticated (`anyRequest().authenticated()`)** | `401 Unauthorized` without valid Bearer JWT |
| `POST /auth/password/forgot/internal` *(Unsupported)* | Public bypass (`/auth/**`) | **Authenticated (`anyRequest().authenticated()`)** | `401 Unauthorized` (unexposed to public) |

Both layers are verified continuously through automated test suites (`PasswordResetGatewaySecurityTest`, `UserAuthSecurityConfigTest`, `UserAuthControllerTest`, `PasswordResetCommandHandlerTest`, `PasswordResetTokenRedisAdapterTest`, `SmtpEmailSenderAdapterTest`, `PasswordResetConfigBindingTest`, and `PasswordResetFlowIntegrationTest`).
