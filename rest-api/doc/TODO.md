# CanReg5 REST API — TODO & Roadmap

This document tracks pending work, known bugs, technical debt, and future roadmap items extracted from the REST API documentation and codebase review.

See also: [Security Assessment Report](SECURITY_ASSESSMENT.md) and [Architecture Decision: REST API & CanReg5](../../doc/rest-api-architecture-decision.md).

## Bulk Import

- [ ] **Implement remaining `BulkImportBehaviour` modes:** Only `CREATE_ONLY` is currently supported. Implement `REJECT`, `UPDATE`, and `OVERWRITE`.
- [ ] **Fix `BulkImportWorker` not persisting `write` mode:** `BulkImportWorker.setBulkImportContextProperties()` (`src/main/java/fr/iarc/canreg/restapi/model/BulkImportWorker.java`) does not copy `bulkImportContext.isWrite()` into `this.write`, causing queued async jobs to run in `TEST` mode even when `WRITE` is requested.
- [ ] **Fix `BulkImportWorker.variableNames` delimiter mismatch:** `setBulkImportContextProperties()` joins `variableNames` using `Collectors.joining()` (no separator), while `createBulkImportContextFromWorker()` splits on `","` (`this.variableNames.split(",")`). Join with `Collectors.joining(",")` (or store as a structured column).
- [ ] **Fix worker failure status persistence:** In `BulkImportWorkerController.scheduledFileImport()`, `worker.get().setStatus(BulkImportWorker.ERROR)` is called on `ServerException` without persisting via `bulkImportWorkerService.createOrUpdate(worker.get())`, and `IllegalArgumentException` does not set `ERROR` at all—leaving failed jobs stuck in `IN_PROGRESS`.
- [ ] **Persist the async worker queue & guard scheduled runs:** The worker queue currently uses an in-memory H2 database (`jdbc:h2:mem:appDB`), so queued and completed job records are lost on restart. Switch to persistent storage for production deployments and guard `@Scheduled(cron = "0 */5 * * * *")` against overlapping executions (especially if running multiple instances).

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
- [ ] **Auto-purge processed bulk upload files:** Delete uploaded CSV/TSV files on a short retention policy after import completion.
- [ ] **Expose audit log review tooling:** Add read-only endpoints or desktop UI views so registry supervisors can inspect `APP.AUDIT_LOG` entries.

## Testing & Framework Maintenance

- [ ] **Migrate deprecated `@MockBean` usage:** Replace Spring Boot 3.5 deprecated `@MockBean` annotations in tests under `rest-api/src/test/` with `@MockitoBean`.

## Architecture & Interoperability Roadmap

- [ ] **Decouple API writes from direct `CanRegDAO` connections:** Route API writes through a cleaner server-side interface instead of opening direct per-user `CanRegDAO` / Derby Network Server connections from `HoldingDbHandler`.
- [ ] **Evaluate HL7 FHIR R4 e-reporting endpoints:** Explore adding inbound HL7 FHIR R4 (`mCODE` / HL7 Europe Cancer IG) endpoints that validate and stage incoming records directly into per-user Holding Databases.
