# Platform Visual Showcase & Guided Walkthrough

This guided visual tour walks through the live **Take My Order** ecosystem—from B2C customer discovery and wallet checkout, to B2B kitchen SAGA orchestration, escrow settlements, dynamic branch-scoped RBAC, centralized OpenAPI contracts, native ARM64 Jenkins CI/CD, and live Grafana/Zipkin observability.

Every screenshot below is captured directly from the running multi-portal platform and mapped to the underlying microservice, event contract, and architectural pattern powering that screen. **Click any screenshot to open the fullscreen inspector** *(use `←` / `→` arrow keys to step through the gallery and `Esc` to close)*.

!!! info "UI Locale & Privacy Hygiene Note"
    The Angular frontend portals support full bilingual switching (**Turkish `TR`** and **English `EN`**); the captures below were taken in the live `TR` locale with personal contact details and production domain strings sanitized for public portfolio display. Every caption annotates the exact English architectural workflow and backend contracts behind the screen.

---

## 1. B2C Customer Portal (`<domain>.com`)

The Customer Portal connects to `api.<domain>.com` via Spring Cloud Gateway, consuming public catalog APIs ([Restaurant Service](../services/restaurant-service.md)), multi-restaurant cart and SAGA order APIs ([Order Service](../services/order-service.md)), wallet APIs ([Payment Service](../services/payment-service.md)), and headless IAM/revocation APIs ([Identity Service](../services/identity-service.md)).

### 1.1 Discovery, Multi-Facet Filtering & Live Restaurant Menu

<div class="showcase-grid" markdown="1">
<figure class="showcase-card" markdown="1">
![Customer Portal Homepage — Cuisine Carousel, Multi-Facet Filtering and Restaurant Grid](../assets/showcase/customer/customer-home.png){ loading=lazy }
<figcaption markdown="1">**Discovery Homepage:** Multi-facet sorting (rating, review count, ETA, delivery fee), cuisine carousel, and live open/closed availability served directly from `restaurant-service` public catalog endpoints.</figcaption>
</figure>

<figure class="showcase-card" markdown="1">
![Restaurant Menu & Live Mini-Cart](../assets/showcase/customer/customer-restaurant-menu.png){ loading=lazy }
<figcaption markdown="1">**Restaurant Menu & Sticky Mini-Cart:** Versioned menu categories, real-time stock/availability badges, and live cart totals synchronized before checkout.</figcaption>
</figure>
</div>

### 1.2 Multi-Restaurant Checkout & Live 10-State SAGA Tracking

Checkout submits an IETF `Idempotency-Key` header to `POST /orders` (`order-service`), initiating the forward SAGA across `payment-service` (escrow hold) and `restaurant-service` (validate-first stock reservation) without synchronous inter-service HTTP calls ([SAGA Orchestration](../distributed-systems/saga-orchestration.md)).

<div class="showcase-grid" markdown="1">
<figure class="showcase-card" markdown="1">
![Multi-Restaurant Cart Switcher & Wallet Balance Checkout](../assets/showcase/customer/customer-multi-cart.png){ loading=lazy }
<figcaption markdown="1">**Multi-Cart Checkout & Wallet Verification:** Independent per-restaurant carts, structured delivery address selection (`identity.user_addresses`), and real-time wallet balance check before firing the Order SAGA.</figcaption>
</figure>

<figure class="showcase-card" markdown="1">
![Live SAGA Order Progress Tracker](../assets/showcase/customer/customer-live-tracking.png){ loading=lazy }
<figcaption markdown="1">**Live SAGA Order Tracker:** Real-time vertical timeline visualizing the 8 forward stages of the 10-state order FSM (`PENDING` → `PAID` → `WAITING_FOR_APPROVAL` → `APPROVED` → **`PREPARING`** → `READY_FOR_PICKUP` → `IN_DELIVERY` → `DELIVERED`, alongside the `CANCELLING` → `CANCELLED` rollback path).</figcaption>
</figure>
</div>

### 1.3 Multi-State Order History & Digital Wallet (`TAKEMYORDER PAY`)

<div class="showcase-grid" markdown="1">
<figure class="showcase-card is-tall" markdown="1">
![Customer Order History Across Active, Delivered and Cancelled States](../assets/showcase/customer/customer-order-history.png){ loading=lazy }
<figcaption markdown="1">**Unified Order History (Click to inspect full height):** Active orders across all 5 live stages alongside completed orders (with 7-day verified review triggers) and cancelled orders displaying exact merchant/logistics cancellation reasons.</figcaption>
</figure>

<figure class="showcase-card is-tall" markdown="1">
![Customer Digital Wallet & Immutable Transaction Ledger](../assets/showcase/customer/customer-wallet.png){ loading=lazy }
<figcaption markdown="1">**Customer Wallet & Immutable Ledger (Click to inspect full height):** `TAKEMYORDER PAY` balance card, deposit/withdrawal flows, and auditable transaction entries (`ORDER_PAYMENT`, `ORDER_REFUND`, `DEPOSIT`, `WITHDRAW`) backed by pessimistic row locking in [Payment Service](../services/payment-service.md).</figcaption>
</figure>
</div>

### 1.4 Verified Reviews & Instant Multi-Device Session Revocation

<div class="showcase-grid" markdown="1">
<figure class="showcase-card is-tall" markdown="1">
![Verified Restaurant Reviews with Masked Names and Official Replies](../assets/showcase/customer/customer-reviews.png){ loading=lazy }
<figcaption markdown="1">**Verified Reviews & Official Replies:** Only `DELIVERED` orders within 7 days can submit reviews; reviewer names are automatically masked (`B*** Ö***`) and restaurant ratings replicate asynchronously via Kafka ([Verified Review & Rating Engine](../services/restaurant-rating-system.md)).</figcaption>
</figure>

<figure class="showcase-card is-tall" markdown="1">
![Account Security & Multi-Device Redis Token Revocation](../assets/showcase/customer/customer-security-sessions.png){ loading=lazy }
<figcaption markdown="1">**Password & Multi-Device Session Revocation:** Authenticated password rotation (`PUT /auth/password`) paired with single-device logout (`sid:{sid}:revoke`) and global kill-switch logout (`user:{userId}:revoke`, 7-day TTL) enforced across all microservices ([Token Lifecycle & Revocation](../security/token-lifecycle-and-revocation.md)).</figcaption>
</figure>
</div>

---

## 2. B2B Merchant & Kitchen Partners Portal (`partners.<domain>.com`)

Completely isolated onto its own subdomain and Angular bundle, the Partners Portal authorizes every branch operation through the **Stateless Zero-SQL IDOR Shield** (JWT `role_ids` + L1 Caffeine-cached `roles_replica`) so staff permissions never bleed across branches ([Subdomains & Multi-Portal](subdomain-and-portals.md)).

### 2.1 Branch Command Hub & Live Kitchen Order Board

<div class="showcase-grid" markdown="1">
<figure class="showcase-card is-tall" markdown="1">
![Partners Branch Command Hub](../assets/showcase/partners/partners-branch-overview.png){ loading=lazy }
<figcaption markdown="1">**Branch Command Hub:** Live store open/close switch, operational KPI strip, quick links to Kitchen Orders, Menu, Categories, Reviews, Finance, Staff, and Settings, plus active branch role badge (`RESTAURANT_OWNER`).</figcaption>
</figure>

<figure class="showcase-card is-tall" markdown="1">
![Real-Time Kitchen Operations Board Across All Order States](../assets/showcase/partners/partners-kitchen-orders.png){ loading=lazy }
<figcaption markdown="1">**Live Kitchen Operations Board (Click to inspect full height):** Real-time cards spanning every kitchen and transit state (`Approve`, `Start Preparing`, `Ready for Pickup`, `Start Delivery`, `Deliver`) and cancelled orders tagged with inventory fate (*Record as Waste*).</figcaption>
</figure>
</div>

### 2.2 State-Aware Cancel SAGA (Stock Restore vs. Waste & Delivery Rollback)

Cancelling an active order triggers `order-service`'s **Parallel Fork-Join Cancel SAGA** with In-Place Outbox Re-Arming—simultaneously refunding escrow funds in `payment-service` and either restoring inventory or recording kitchen waste in `restaurant-service` ([Cancel SAGA Deep-Dive](../distributed-systems/cancel-saga-deep-dive.md)).

<div class="showcase-grid" markdown="1">
<figure class="showcase-card" markdown="1">
![Cancel SAGA Modal — Stage APPROVED with Explicit Stock vs Waste Choice](../assets/showcase/partners/partners-cancel-saga-stock-or-waste.png){ loading=lazy }
<figcaption markdown="1">**Cancel SAGA (Stage: `APPROVED`):** Context-aware cancellation modal requiring kitchen staff to explicitly declare inventory fate—**Restore to Menu Stock** vs. **Record as Waste**—before launching parallel Kafka compensation.</figcaption>
</figure>

<figure class="showcase-card" markdown="1">
![Cancel SAGA Modal — Stage IN_DELIVERY with Logistics Reasons](../assets/showcase/partners/partners-cancel-saga-delivery.png){ loading=lazy }
<figcaption markdown="1">**Cancel SAGA (Stage: `IN_DELIVERY`):** Dynamically adapts allowed reasons to delivery logistics (*Logistics Failure*, *Customer Unreachable*, *Invalid Address*) while enforcing automatic domain waste rules on prepared food.</figcaption>
</figure>
</div>

### 2.3 Order Escrow Custody, Financial Settlement & Live Menu Management

<div class="showcase-grid" markdown="1">
<figure class="showcase-card" markdown="1">
![Partner Escrow Custody & Settlement Ledger Dashboard](../assets/showcase/partners/partners-escrow-wallet.png){ loading=lazy }
<figcaption markdown="1">**Escrow Pool & Financial Settlement:** Separates *Withdrawable Net Balance* from **Pending Escrow Custody (`HOLDING`)**. Funds remain protected per order in `payment.order_escrows` and settle automatically to the merchant wallet upon `order-delivered` ([Order Escrow & Settlement](../distributed-systems/escrow-and-settlement.md)).</figcaption>
</figure>

<figure class="showcase-card" markdown="1">
![Branch Menu & Live Inventory Manager](../assets/showcase/partners/partners-menu-management.png){ loading=lazy }
<figcaption markdown="1">**Menu & Live Inventory Manager:** Manage categories, real-time stock quantities, out-of-stock toggles, and visibility flags in [Restaurant Service](../services/restaurant-service.md)—propagated asynchronously to `order-service` read replicas over Kafka.</figcaption>
</figure>
</div>

### 2.4 Dynamic Branch-Scoped RBAC, Subset Delegation & Review Replies

<div class="showcase-grid" markdown="1">
<figure class="showcase-card" markdown="1">
![Dynamic Branch-Scoped RBAC Role Matrix](../assets/showcase/partners/partners-rbac-roles.png){ loading=lazy }
<figcaption markdown="1">**Branch-Scoped Dynamic RBAC Matrix:** Separates immutable static owner roles (`Restoran Sahibi · 28 permissions`) from custom branch roles (`Garson · 12 permissions`). Mutations publish `RoleEventAvroModel` via Transactional Outbox and execute `O(1)` Redis role revocation ([Multi-Tier RBAC Governance](../security/rbac-governance.md)).</figcaption>
</figure>

<figure class="showcase-card" markdown="1">
![Fine-Grained Permission Builder Enforcing Subset Delegation](../assets/showcase/partners/partners-rbac-permission-modal.png){ loading=lazy }
<figcaption markdown="1">**Fine-Grained Permission Builder:** Domain-grouped permission catalog (Order Operations, Menu & Products, Staff & HR) enforcing **Subset Delegation**—preventing any manager from granting permissions they do not hold.</figcaption>
</figure>
</div>

<figure class="showcase-card" markdown="1">
![Merchant Review Management with 7-Day Reply Window Guard](../assets/showcase/partners/partners-reviews-reply.png){ loading=lazy }
<figcaption markdown="1">**Merchant Review Moderation & 7-Day Reply Window:** Displays verified restaurant average rating (`4.6 / 5.0`), enforces the 7-day single-reply business invariant, and renders published official merchant responses directly back onto the public customer menu.</figcaption>
</figure>

!!! note "Third Portal: Internal Admin Backoffice (`backoffice.<domain>.com`)"
    A third role-isolated Angular portal serves `INTERNAL` platform administrators for platform-wide user lifecycle governance (`ACTIVE` / `BLOCKED` / `BANNED`), global RBAC catalog management, cross-branch order `force-cancel` auditing, and review moderation—operating strictly over the same Headless IAM Gateway facade with public self-service password reset disabled by design.

---

## 3. Centralized OpenAPI Hub, ARM64 Jenkins CI/CD & Live Observability

Beyond user-facing portals, the platform exposes production-grade API discovery, zero-registry ARM64 deployment automation, and real-time Prometheus + Zipkin telemetry inside the 7-node cross-tenancy K3s cluster.

### 3.1 Centralized Read-Only Swagger UI Hub & Native ARM64 Jenkins

<figure class="showcase-card" markdown="1">
![Centralized Read-Only OpenAPI 3.1 Swagger Hub on Gateway Service](../assets/showcase/devops/devops-swagger-hub.png){ loading=lazy }
<figcaption markdown="1">**Centralized OpenAPI 3.1 Swagger Hub (`api.<domain>.com/swagger-ui.html`):** Reactive [Gateway Service](../services/gateway-service.md) aggregates all 5 specifications (`00 - Architecture & Security Hub`, `Identity API`, `Order API`, `Payment API`, `Restaurant API`) behind a single dropdown in production *Read-Only Showcase Mode*.</figcaption>
</figure>

<figure class="showcase-card" markdown="1">
![Native ARM64 Self-Hosted Jenkins Multi-Pipeline Controller](../assets/showcase/devops/devops-jenkins-pipelines.png){ loading=lazy }
<figcaption markdown="1">**Native ARM64 Self-Hosted Jenkins CI/CD:** Dedicated `devops-jenkins-server` orchestrating both `take-my-order-backend` (native ARM64 Maven + private SSH `k3s ctr images import` + auto-rollback) and `take-my-order-frontend` (path-filtered Angular builds + private `rsync` to Edge Nginx) with zero external registry dependency ([Native ARM64 Jenkins CI/CD](../devops/jenkins-ci-cd-pipeline.md)).</figcaption>
</figure>

### 3.2 Live Production Observability (Grafana · Prometheus · Zipkin)

Captured directly from `k8s-worker-obs` (`grafana-service` scraping internal `ClusterIP` `prometheus-service:9090` and `zipkin:9411` across the private OCI LPG mesh):

<div class="showcase-grid" markdown="1">
<figure class="showcase-card" markdown="1">
![Grafana Spring Boot 3.x Statistics Dashboard for order-service](../assets/showcase/devops/devops-grafana-prometheus-overview.png){ loading=lazy }
<figcaption markdown="1">**Spring Boot 3.x Live Telemetry (`order-service`):** Steady `34.1%` JVM heap, flat `17.9%` non-heap, `~3%` CPU on a 1 OCPU OCI Ampere ARM64 worker, stable open file descriptors, and healthy Eden/Survivor/Tenured GC behavior over a 6-hour production window.</figcaption>
</figure>

<figure class="showcase-card" markdown="1">
![Grafana JVM GC Stop-the-World Duration and HikariCP Connection Pool Statistics](../assets/showcase/devops/devops-grafana-jvm-hikaricp.png){ loading=lazy }
<figcaption markdown="1">**JVM GC & Bare-Metal PostgreSQL HikariCP Pool:** Zero Major GCs, sub-millisecond Minor GC pauses (`208 µs` mean), zero HikariCP timeouts, and `~250 µs` connection acquire time over private OCI Local Peering Gateway VCN peering ([Cross-Tenancy Topology](../devops/cross-tenancy-topology.md)).</figcaption>
</figure>
</div>

<figure class="showcase-card" markdown="1">
![Grafana Zipkin Cross-Service Distributed Trace Waterfall](../assets/showcase/devops/devops-grafana-zipkin-trace.png){ loading=lazy }
<figcaption markdown="1">**Zipkin Cross-Service Distributed Trace Waterfall:** End-to-end trace propagation (`gateway-service` → `identity-service`, 11 spans) via Micrometer Tracing Bridge Brave, demonstrating sub-millisecond reactive Gateway security filters (`768 µs`) and Identity servlet security filters (`688 µs`).</figcaption>
</figure>
