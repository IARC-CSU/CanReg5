# CanReg5 REST API — TODO & Roadmap

This document tracks pending work, known bugs, technical debt, and future roadmap items extracted from the REST API documentation and codebase review.

See also: [Architecture Decision: REST API & CanReg5](../../doc/rest-api-architecture-decision.md).

## Bulk Import

- [ ] **Implement remaining `BulkImportBehaviour` modes:** Only `CREATE_ONLY` is currently supported. Implement `REJECT`, `UPDATE`, and `OVERWRITE`.
- [ ] **Fix `BulkImportWorker` not persisting `write` mode:** `BulkImportWorker.setBulkImportContextProperties()` (`src/main/java/fr/iarc/canreg/restapi/model/BulkImportWorker.java`) does not copy `bulkImportContext.isWrite()` into `this.write`, causing queued async jobs to run in `TEST` mode even when `WRITE` is requested.
- [ ] **Fix `BulkImportWorker.variableNames` delimiter mismatch:** `setBulkImportContextProperties()` joins `variableNames` using `Collectors.joining()` (no separator), while `createBulkImportContextFromWorker()` splits on `","` (`this.variableNames.split(",")`). Join with `Collectors.joining(",")` (or store as a structured column).
- [ ] **Fix worker failure status persistence:** In `BulkImportWorkerController.scheduledFileImport()`, `worker.get().setStatus(BulkImportWorker.ERROR)` is called on `ServerException` without persisting via `bulkImportWorkerService.createOrUpdate(worker.get())`, and `IllegalArgumentException` does not set `ERROR` at all—leaving failed jobs stuck in `IN_PROGRESS`.
- [ ] **Persist the async worker queue & guard scheduled runs:** The worker queue currently uses an in-memory H2 database (`jdbc:h2:mem:appDB`), so queued and completed job records are lost on restart. Switch to persistent storage for production deployments and guard `@Scheduled(cron = "0 */5 * * * *")` against overlapping executions (especially if running multiple instances).

## Read (`GET`) Endpoints & Data Exposure

- [ ] **Enforce production policy for business `GET` endpoints:** `DataController` currently exposes development-only read endpoints:
  - `GET /api/patients/{recordID}`
  - `GET /api/tumours/{recordID}`
  - `GET /api/sources/{recordID}`
  - `GET /api/populations`
  - `GET /api/population/{populationID}`

  Decide whether to remove them, gate them behind a development-only Spring profile (e.g., `@Profile("local")`), or protect them with explicit read permissions to prevent unintended exposure of patient-level data.

## Validation & Error Reporting

- [ ] **Standardize validation error and warning responses:** Return structured validation errors and warning messages consistently across single-record endpoints (`POST` and `PUT`) and bulk imports. Currently, single-record `POST` endpoints return warnings in `format_errors` and errors via `ResponseStatusException`, whereas `PUT` endpoints and bulk imports do not share a uniform structured error/warning payload.

## Security & Auditing

- [ ] **Support token/API-key authentication:** Add scoped API keys and/or OAuth2/OIDC tokens alongside or replacing HTTP Basic Auth for hospital e-reporting integrations over HTTPS.
- [ ] **Disable H2 console outside local development:** Ensure `spring.h2.console.enabled=false` in non-local/production profiles and configuration templates.
- [ ] **Record real authenticated username on population audit entries:** Pass `Principal` into `DataController.createPopulation()` / `editPopulation()` and `DataService` so population dataset changes in `APP.AUDIT_LOG` log the actual API user instead of `"api"`.
- [ ] **Expose audit log review tooling:** Add read-only endpoints or desktop UI views so registry supervisors can inspect `APP.AUDIT_LOG` entries.

## Testing & Framework Maintenance

- [ ] **Migrate deprecated `@MockBean` usage:** Replace Spring Boot 3.5 deprecated `@MockBean` annotations in tests under `rest-api/src/test/` with `@MockitoBean`.

## Architecture & Interoperability Roadmap

- [ ] **Decouple API writes from direct `CanRegDAO` connections:** Route API writes through a cleaner server-side interface instead of opening direct per-user `CanRegDAO` / Derby Network Server connections from `HoldingDbHandler`.
- [ ] **Evaluate HL7 FHIR R4 e-reporting endpoints:** Explore adding inbound HL7 FHIR R4 (`mCODE` / HL7 Europe Cancer IG) endpoints that validate and stage incoming records directly into per-user Holding Databases.
