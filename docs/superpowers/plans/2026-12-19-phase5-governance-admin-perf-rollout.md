# Phase 5: Reports + Private R2 Evidence, Reversible Ban Cascade, Admin Governance + AOP Audit Logs, JMeter Scripts & Production Rollout

> **For agentic workers:** Execute tasks inline (`native`) with strict TDD (failing test first -> minimal implementation -> full test pass), committing and pushing to `origin/main` after each task, followed by one fresh whole-branch code review, fix pass, CI verification (0 skipped), and live production rollout of Phases 3–5.

**Goal:** Deliver the complete campus governance, safety, observability, and performance-verification layer: Spring AOP `@AdminAudit` automatic audit logging (`audit_logs`), public/admin management for colleges/categories/pickup points/announcements, reversible user ban cascade (immediate session revocation + item off-shelf + active order cancellation preserving banned seller `OFF_SHELF` state while restoring innocent counterparty stock), student reporting with Turnstile verification and 5-minute private R2 (`campus-evidence-private`) presigned GET URLs, Vue 3 report dialog & `/admin` governance console, JMeter load-test plans (`perf/`), and live production rollout to HK ECS (`campus-api.zguigo.shop`) and Cloudflare Workers Static Assets (`campus.zguigo.shop`).

---

## Task 1: AOP Admin Audit Logging (`audit_logs`) & Reference / Announcements Management

**Files:**
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/audit/AuditLogEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/audit/AuditLogMapper.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/audit/AuditLogData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/audit/AuditLogService.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/audit/AdminAudit.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/audit/AdminAuditAspect.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/reference/AnnouncementEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/reference/AnnouncementMapper.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/reference/GovernanceReferenceService.java`
- Modify: `backend/campus-api/src/main/java/com/campus/trading/api/controller/ReferenceController.java` (add public `GET /api/reference/announcements`)
- Modify: `backend/campus-api/src/main/java/com/campus/trading/api/config/SecurityConfig.java` (permit public `GET /api/reference/announcements`)
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/AdminGovernanceController.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/audit/AdminAuditAspectTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/controller/AdminGovernanceControllerTest.java`

**Verification:** `mvn -f backend/pom.xml test -B` passes; commit & push.

---

## Task 2: Reversible User Ban Cascade & Admin Moderation

**Files:**
- Modify: `backend/campus-domain/src/main/java/com/campus/trading/domain/auth/AuthService.java` (add `markUserBanned` & `markUserUnbanned` syncing MySQL + `redis-state`)
- Modify: `backend/campus-domain/src/main/java/com/campus/trading/domain/item/ItemMapper.java` (add `offShelfActiveItemsBySeller`, `forceRemoveItem`)
- Modify: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/OrderMapper.java` (add `forceCancelActiveOrder`)
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/governance/AdminUserSummaryData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/governance/BanCascadeResult.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/governance/AdminModerationService.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/AdminModerationController.java`
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/governance/AdminModerationServiceTest.java`

**Verification:** `mvn -f backend/pom.xml test -B` passes; commit & push.

---

## Task 3: Reports & Private R2 Evidence Presigned GET (`reports`)

**Files:**
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/report/ReportTargetType.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/report/ReportStatus.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/report/ReportResolutionAction.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/report/ReportEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/report/ReportMapper.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/report/ReportData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/report/ReportService.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/ReportController.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/AdminReportController.java`
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/report/ReportServiceTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/controller/ReportControllerTest.java`

**Verification:** `mvn -f backend/pom.xml test -B` passes; commit & push.

---

## Task 4: Vue 3 Frontend — Report Submission, Announcements Banner & `/admin` Governance Console

**Files:**
- Create: `frontend/src/api/reports.ts`
- Create: `frontend/src/api/admin.ts`
- Modify: `frontend/src/api/reference.ts` (add `fetchAnnouncementsApi`)
- Create: `frontend/src/components/ReportDialog.vue`
- Create: `frontend/src/views/AdminConsoleView.vue`
- Modify: `frontend/src/views/HomeView.vue` (add campus announcements banner)
- Modify: `frontend/src/views/ItemDetailView.vue` (add report item button + dialog)
- Modify: `frontend/src/views/OrderDetailView.vue` (add report order button + dialog)
- Modify: `frontend/src/layouts/MainLayout.vue` (add admin nav link for `auth.isAdmin`)
- Modify: `frontend/src/router/index.ts` (register `/admin` with `requiresAdmin: true` guard)
- Create: `frontend/src/views/__tests__/adminGuard.spec.ts`

**Verification:** `npm --prefix frontend run type-check && npm --prefix frontend test && npm --prefix frontend run build`; commit & push.

---

## Task 5: JMeter Performance Load-Test Scripts & Runbook (`perf/`)

**Files:**
- Create: `perf/campus-item-detail-cache-test.jmx`
- Create: `perf/campus-order-spike-zero-oversell.jmx`
- Create: `perf/README.md`

**Verification:** XML well-formed check + commit & push.

---

## Task 6: Whole-Branch Review, Fix Pass, Full CI Verification & Live Production Rollout (Phases 3–5)

- Run fresh whole-branch code review (`Model: "pro"`) on `6dcdb54..HEAD`.
- Fix all Critical & Important issues in ONE TDD pass, push, and confirm GitHub Actions CI passes with **0 skipped**.
- Configure R2 CORS on `campus-evidence-private` for `https://campus.zguigo.shop`.
- Roll out latest GHCR backend image to HK ECS (`47.239.57.187`) and latest frontend bundle to Cloudflare Workers Static Assets (`https://campus.zguigo.shop`), verifying live health, WebSocket readiness, announcements, and zero exposed ECS business ports.
