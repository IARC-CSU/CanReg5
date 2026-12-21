# CanReg5 REST API — TODO & Roadmap

This document tracks pending work, known bugs, technical debt, and future roadmap items extracted from the REST API documentation and codebase review.

See also: [Security Assessment Report](SECURITY_ASSESSMENT.md) and [Architecture Decision: REST API & CanReg5](../../doc/rest-api-architecture-decision.md).

## Bulk Import

- [x] **Implement remaining `BulkImportBehaviour` modes:** Enabled and implemented `REJECT`, `UPDATE`, and `OVERWRITE` alongside `CREATE_ONLY` in `BulkImportBehaviour`, `DataService` (`upsertPatient`/`upsertTumour`/`upsertSource`), and `BulkImportService`.
- [x] **Fix `BulkImportWorker` not persisting `write` mode (Phase B, SEC-10):** `BulkImportWorker.setBulkImportContextProperties()` now copies `bulkImportContext.isWrite()` into `this.write`.
- [x] **Fix `BulkImportWorker.variableNames` delimiter mismatch (Phase B, SEC-10):** `setBulkImportContextProperties()` now joins with `","`, and `createBulkImportContextFromWorker()` handles null/blank values safely.
- [x] **Fix worker failure status persistence & overlap guard (Phase B, SEC-10):** `BulkImportWorkerController.scheduledFileImport()` now guards against overlapping executions (`AtomicBoolean`), catches failures without throwing `ResponseStatusException` from `@Scheduled`, and persists `ERROR` status and message via `bulkImportWorkerService.createOrUpdate(...)`.
- [x] **Persist the async worker queue by default (Phase B, SEC-10):** `application.properties` now defaults to a file-backed H2 queue (`jdbc:h2:file:${bulkReportDir:...}/worker-queue`), while `local`/`junit` profiles stay in-memory. Multi-instance coordination remains a future enhancement if scaling horizontally.

## Read (`GET`) Endpoints & Data Exposure

- [x] **Remove main-DB clinical `GET` endpoints (Phase A, SEC-01):** Removed `GET /api/patients/{recordID}`, `GET /api/tumours/{recordID}`, and `GET /api/sources/{recordID}` from `DataController` and `DataService`. Aggregate `GET /api/populations` and `GET /api/population/{populationID}` remain available.
- [ ] **Optional Tier 2 holding-DB status check:** Only if a hospital HIS needs idempotent submission verification, design a minimal read/status endpoint scoped strictly to the caller's own holding database (`holdingDbHandler.getDaoForApiUser(principal.getName())`), never `canRegDAO`.

## Validation & Error Reporting

- [ ] **Standardize validation error and warning responses:** Return structured validation errors and warning messages consistently across single-record endpoints (`POST` and `PUT`) and bulk imports. Currently, single-record `POST` endpoints return warnings in `format_errors` and errors via `ResponseStatusException`, whereas `PUT` endpoints and bulk imports do not share a uniform structured error/warning payload.

## Security & Auditing

- [x] **Disable H2 console & Swagger UI outside local development (Phase A, SEC-07):** Set safe defaults in `src/main/resources/application.properties` (`spring.h2.console.enabled=false`, `springdoc.api-docs.enabled=false`, `springdoc.swagger-ui.enabled=false`, `server.error.include-message=never`, `server.error.include-stacktrace=never`) and enabled them only in `application-local.properties`. `X-Frame-Options: sameOrigin` is now applied only when the H2 console is enabled.
- [x] **Record real authenticated username on population audit entries (Phase A, SEC-05/SEC-11):** Passed `Authentication` into `DataController.createPopulation()` / `editPopulation()` and `DataService`, restricting writes to `ROLE_SUPERVISOR` unless `populationWriteEnabled=true`.
- [x] **Enforce worker ownership & metadata/upload path hardening (Phase A, SEC-02/SEC-03/SEC-06):** Restricted `/api/worker/status/{id}` and `/api/worker/report/{id}` to the owning user, allowlisted `registryCode` with canonical path checks in `MetaDataService`, and hardened `FileStorageService` with UUID filenames and path containment checks.
- [x] **Strip PHI from `INFO` logs & add per-IP rate limiting (Phase A, SEC-08/SEC-04):** Removed full DTO/record logging from `DataController` and added `RateLimitingFilter` before `BasicAuthenticationFilter` (`rateLimitRequestsPerMinute`, default `120`).
- [ ] **Support token/API-key authentication:** Add scoped API keys and/or OAuth2/OIDC tokens alongside or replacing HTTP Basic Auth for hospital e-reporting integrations over HTTPS.
- [x] **Auto-purge processed bulk upload files (Phase B, SEC-06):** Controlled by `bulkUploadDeleteAfterImport=true`; both sync and async bulk imports delete uploaded files in `finally` blocks after verifying path containment, and POSIX `0700`/`0600` permissions are enforced.
- [ ] **Expose audit log review tooling:** Add read-only endpoints or desktop UI views so registry supervisors can inspect `APP.AUDIT_LOG` entries.

## Testing & Framework Maintenance

- [x] **Migrate deprecated `@MockBean` usage:** Replaced all `@MockBean` annotations under `rest-api/src/test/` with Spring Boot 3.5 `@MockitoBean` (and removed `static` from test `CanRegDAO` fields).

## Architecture & Interoperability Roadmap

- [ ] **Decouple API writes from direct `CanRegDAO` connections:** Route API writes through a cleaner server-side interface instead of opening direct per-user `CanRegDAO` / Derby Network Server connections from `HoldingDbHandler`.
- [ ] **Evaluate HL7 FHIR R4 e-reporting endpoints:** Explore adding inbound HL7 FHIR R4 (`mCODE` / HL7 Europe Cancer IG) endpoints that validate and stage incoming records directly into per-user Holding Databases.
