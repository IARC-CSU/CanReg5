# CanReg5 REST API — Security Assessment Report

- **Date:** 2026-12-21
- **Scope:** `CanReg5/rest-api` (Spring Boot 3.5 / Java 25) and its integration boundary with `CanReg5` core (`CanRegDAO`, `PasswordService`, `CanRegLoginModule`, `CanRegServerImpl`).
- **Branch / Baseline:** `feature/rest-api-monorepo` (`cf4bd96c`)

## 1. Executive Summary

The CanReg5 REST API has a solid core isolation idea: incoming clinical submissions (`PATIENT`, `TUMOUR`, `SOURCE`) are staged in per-user holding databases (`HOLDING_<registryCode>_<userName>`) rather than written directly to the main registry database, and users with `UserRightLevels.API` are explicitly blocked from logging into the desktop client (`CanRegLoginModule`).

**However, the current implementation is not yet safe for production exposure over untrusted networks.** Several critical authorization bugs undermine that isolation—most notably, production-live `GET` endpoints that read directly from the main database, cross-user access to bulk import worker reports, and a path traversal vulnerability in the metadata endpoint—alongside weak credential hashing/transport assumptions and overly broad database/role privileges.

### Summary of Findings

| ID | Severity | Title | Primary Location | Key Remediation |
| --- | --- | --- | --- | --- |
| SEC-01 | **Critical** | Production-live `GET` endpoints expose entire main registry DB (BOLA/IDOR) | `DataController.java`, `DataService.java` | Remove or strictly isolate main-DB `GET` endpoints |
| SEC-02 | **Critical** | Cross-tenant exposure of bulk worker status & reports (BOLA) | `BulkImportWorkerController.java` | Verify `worker.getUserName().equals(apiUser.getName())` |
| SEC-03 | **Critical** | Path traversal in registry metadata XML endpoint | `MetaDataController.java`, `MetaDataService.java` | Allowlist `registryCode` + canonical path check |
| SEC-04 | **High** | Unsalted SHA-256/SHA-1 hashing, non-constant-time compare, no brute-force protection | `CustomPasswordEncoder.java`, `PasswordService.java`, `WebSecurityConfig.java` | Drop SHA-1, constant-time compare, rate limiting, plan BCrypt/Argon2id or tokens |
| SEC-05 | **High** | No role granularity; any API user can overwrite main-DB populations | `UserPrincipal.java`, `DataController.java`, `dbConfigurationCanreg.properties` | Restrict population writes to privileged role; log real `Principal` |
| SEC-06 | **High** | Incomplete upload filename sanitization & unencrypted PHI on disk | `FileStorageService.java` | Use UUID filenames, enforce path containment, auto-purge processed files |
| SEC-07 | **High** | Cleartext HTTP Basic transport risk & exposed dev tooling (H2 / Swagger) | `application-local.properties`, `WebSecurityConfig.java` | Enforce TLS/HSTS; disable `/h2-console` and Swagger UI in prod |
| SEC-08 | **Medium** | PHI logged to plaintext application logs | `DataController.java` | Remove full record/DTO logging at `INFO` level |
| SEC-09 | **Medium** | Error detail leakage, unhandled `VariableErrorException` on `PUT`, unfiltered DTO inputs | `DataController.java`, `DataDTO.java` | Sanitize errors, catch `VariableErrorException` on `PUT`, strip technical vars |
| SEC-10 | **Medium** | DoS surface on sync bulk import & volatile in-memory worker queue | `BulkImportController.java`, `BulkImportWorker.java` | Rate/concurrency limits; persistent queue; fix worker bugs |
| SEC-11 | **Medium** | Audit log gaps & silent audit failures | `AuditLogService.java`, `DataService.java` | Log real usernames, failed auth, and bulk actions; alert on audit failures |
| SEC-12 | **Low** | Unencrypted Derby transport, plaintext DB config, unused OAuth2 dep | `Dockerfile`, `rest-api/pom.xml`, DB config | Restrict config perms (`0400`), secure DB link, prune unused deps |

---

## 2. Should We Still Disallow Reading (`GET`) Patients from the DB?

**Short answer: Yes — keep `GET` on main production patient, tumour, and source records disallowed.** Remove (or hard-disable outside isolated local development) `GET /api/patients/{recordID}`, `GET /api/tumours/{recordID}`, and `GET /api/sources/{recordID}` before any production deployment.

### Rationale (Population-Based Cancer Registry Threat Model)

1. **Drop-box vs. regional PHI vault:** A population-based cancer registry aggregates longitudinal sensitive health records across *all* reporting hospitals, pathology laboratories, and death registries. Turning a write-only submission API into a read API means a **single compromised hospital credential** becomes full-registry PHI exfiltration.
2. **No row-level tenant isolation in the main DB:** `DataService.getPatient()`, `getTumour()`, and `getSource()` query `canRegDAO` (the main production DB), not the caller's holding DB. Because records from multiple reporting institutions are linked and merged in the main DB, there is no built-in way to restrict a caller to only records it submitted. Sequential integer `recordID`s make automated enumeration trivial (`GET /api/patients/1`, `/2`, ...).
3. **Silent exfiltration:** None of the `GET` endpoints write entries to `APP.AUDIT_LOG`, leaving no audit trail of bulk reads or enumeration.
4. **Authentication mismatch:** HTTP Basic Auth backed by unsalted SHA-256 hashes, with no MFA, token expiry, or rate limiting, does not meet typical regulatory security expectations (e.g., GDPR Art. 32, HIPAA, EHDS) for programmatic read access to identifiable health data.

### Recommended 3-Tier Read Policy

| Tier | Data Scope | Recommendation | Conditions / Notes |
| --- | --- | --- | --- |
| **Tier 1** | Main production DB (`PATIENT`, `TUMOUR`, `SOURCE`) | **Disallow `GET`** | Delete from `DataController` or isolate strictly behind a non-production profile that is never enabled in prod. |
| **Tier 2** | Caller's own holding DB (`HOLDING_<registryCode>_<userName>`) | **Optional / Conditional** | Only add if a hospital HIS specifically needs submission verification/idempotency. Always resolve via `holdingDbHandler.getDaoForApiUser(principal.getName())`, never `canRegDAO`, and prefer returning minimal status/IDs rather than full PHI. |
| **Tier 3** | Non-PHI reference & aggregate data (`/api/meta/...`, `GET /api/populations`) | **Allow** | Safe once SEC-03 (path traversal on `/api/meta/system/{registryCode}`) is fixed, as dictionaries, XML schemas, and aggregate population tables contain no individual PHI. |

---

## 3. Detailed Findings

### SEC-01 — Critical: Production-Live `GET` Endpoints Expose Entire Main Registry DB (OWASP API1: BOLA/IDOR)

- **Location:**
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/controller/DataController.java` (`getPatient`, `getSource`, `getTumour`)
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/service/DataService.java` (`getPatient`, `getSource`, `getTumour`)
- **Current Behavior:** Although documented as "development-only", these endpoints have no `@Profile` restriction and are active in every deployment. They query `canRegDAO` (the main production database) using sequential integer `recordID`s, and `WebSecurityConfig` checks only `.anyRequest().authenticated()`.
- **Risk / Impact:** Any authenticated API user (e.g., any hospital submission account) can iterate through `recordID` values and dump all patient, tumour, and source records across the entire registry without generating a single `APP.AUDIT_LOG` record.
- **Recommended Fix:** Remove `getPatient`, `getSource`, and `getTumour` from `DataController` (or move them into a dedicated `@Profile("local")` controller excluded from production builds). If submission confirmation is ever required, serve it strictly from the caller's own holding database (Tier 2 above) and audit reads.

### SEC-02 — Critical: Cross-Tenant Exposure of Bulk Import Worker Status & Reports (OWASP API1: BOLA)

- **Location:** `rest-api/src/main/java/fr/iarc/canreg/restapi/controller/BulkImportWorkerController.java` (`getBulkImportWorkerStatus`, `getBulkImportWorkerReport`)
- **Current Behavior:** Both endpoints take a sequential `@GeneratedValue` numeric `id` and do not accept a `Principal` or check whether `worker.getUserName()` matches the authenticated caller.
- **Risk / Impact:** Any API user can enumerate worker IDs (`1`, `2`, `3`, ...) to inspect other institutions' upload statuses, original filenames, and plain-text import reports. Validation failure lines in those reports echo clinical field values (such as dates, codes, and record identifiers).
- **Recommended Fix:** Inject `Principal apiUser` into both methods and return `404 Not Found` (avoiding existence leakage) if `!apiUser.getName().equals(worker.get().getUserName())`. Consider using random UUIDs for public job IDs.

### SEC-03 — Critical: Path Traversal in Registry Metadata XML Endpoint

- **Location:**
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/controller/MetaDataController.java` (`getMetaData`)
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/service/MetaDataService.java` (`getXmlRegistryFileContent`)
- **Current Behavior:** `getXmlRegistryFileContent(String registryCode)` constructs `new File(registryFilesFolder, registryCode + ".xml")` directly from the URL path variable without allowlisting or canonical path containment checks.
- **Risk / Impact:** Depending on servlet/proxy path normalization (e.g., encoded slashes or `..`), a caller could attempt to read arbitrary `.xml` files outside `registryFilesFolder` (such as other registries' XML definitions or `settings.xml`).
- **Recommended Fix:** Allow only the configured `AppProperties.getRegistryCode()` (or validate against `^[A-Za-z0-9_-]+$` and verify `file.toPath().toRealPath().startsWith(baseDir.toRealPath())` before reading).

### SEC-04 — High: Weak Password Hashing, Non-Constant-Time Comparison & No Brute-Force Protection

- **Location:**
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/security/password/CustomPasswordEncoder.java`
  - `src/canreg/common/PasswordService.java`
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/security/config/WebSecurityConfig.java`
- **Current Behavior:**
  - `CustomPasswordEncoder.matches()` hashes passwords using `PasswordService.encrypt()` with unsalted `SHA-256` and falls back to unsalted legacy `SHA` (`SHA-1`). Notably, `PasswordService.java` contains an unimplemented `//step 3 add the salt` comment.
  - Hash comparison uses `String.equals()` rather than a constant-time comparison (`MessageDigest.isEqual`).
  - `CustomPasswordEncoder.encode()` returns plaintext unchanged.
  - Stateless HTTP Basic Auth has no account lockout, delay, or rate limiting.
- **Risk / Impact:** Offline brute-forcing of leaked hashes is fast without per-user salts or slow KDFs; online password guessing is unthrottled; legacy SHA-1 weakens credential storage further.
- **Recommended Fix:**
  - Use `MessageDigest.isEqual` (on UTF-8 bytes) for hash comparison and disable legacy `SHA` fallback for API authentication.
  - Enforce rate limiting and IP-based blocking (reverse proxy / WAF / `fail2ban` or application-level limiter).
  - Plan migration to BCrypt/Argon2id in CanReg5 core and/or scoped, revocable API keys / OAuth2/OIDC tokens for machine-to-machine hospital integrations.

### SEC-05 — High: Lack of Role Granularity & Direct Main-DB Population Overwrites

- **Location:**
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/security/user/UserPrincipal.java`
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/controller/DataController.java` (`createPopulation`, `editPopulation`)
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/service/DataService.java` (`createPopulation`, `editPopulation`)
  - `dbConfigurationCanreg.properties`
- **Current Behavior:**
  - `UserPrincipal.getAuthorities()` grants the identical authority (`"User"`) to every authenticated API user.
  - Any API user can call `POST /api/populations` and `PUT /api/populations`, which write directly to the **main production DB** (`canRegDAO`) rather than a holding DB, and those audit entries hardcode `"api"` instead of the caller's username.
  - The API process uses a single shared database credential configured in `dbConfigurationCanreg.properties` with broad access across `APP` (including user records) and all `HOLDING_*` schemas.
- **Risk / Impact:** A compromised hospital e-reporting credential can silently alter or corrupt national/regional population denominator datasets, skewing all incidence rates across the registry without attribution to the offending account.
- **Recommended Fix:** Restrict `POST`/`PUT /api/populations` to a dedicated privileged role (or disable them on hospital-facing API instances via configuration/profile). Pass `Principal` to `DataService.createPopulation()` / `editPopulation()` so `APP.AUDIT_LOG` records the real username. Scope the DB credential to the minimum required schema/table permissions where feasible.

### SEC-06 — High: Incomplete Upload Filename Sanitization & Unencrypted PHI Retention on Disk

- **Location:** `rest-api/src/main/java/fr/iarc/canreg/restapi/service/FileStorageService.java`
- **Current Behavior:**
  - `checkInputFileName()` only rejects `originalFileName.contains("..")`; it does not strip path separators (`/` or `\`) or verify that `targetLocation.normalize()` remains under `this.fileStorageLocation.resolve(userId)`.
  - `createReportFile()` strips the last 3 characters (`length() - 3`) assuming a 3-character extension, which fails unexpectedly on short/no-extension names.
  - Uploaded CSV/TSV files containing raw PHI remain unencrypted on disk indefinitely unless `bulkUploadDirDeleteOnStartup=true` is set (which wipes *all* users' files and reports on every restart).
- **Risk / Impact:** Crafted filenames could cause unexpected file placement or write failures; resting files widen the blast radius of host/volume compromise and complicate GDPR data-minimization obligations.
- **Recommended Fix:** Store uploaded and report files using generated UUID filenames (recording the sanitized basename only as metadata in DB/logs). Assert `targetLocation.toAbsolutePath().normalize().startsWith(userDir.toAbsolutePath().normalize())` for every write/read. Implement automatic cleanup/deletion of processed upload files after a short retention window and restrict filesystem permissions (`0700` / `0600`).

### SEC-07 — High: Cleartext Transport Risk (HTTP Basic) & Exposed Dev Tooling (H2 Console / Swagger UI)

- **Location:**
  - `rest-api/src/main/resources/application-local.properties`
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/security/config/WebSecurityConfig.java`
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/configuration/Swagger2Configuration.java`
- **Current Behavior:**
  - HTTP Basic sends Base64-encoded credentials on every request; the Spring Boot app itself does not force TLS.
  - `application-local.properties` enables `/h2-console` (`spring.h2.console.enabled=true`), and `WebSecurityConfig` relaxes `X-Frame-Options` to `sameOrigin` to accommodate it.
  - `springdoc-openapi` Swagger UI (`/swagger-ui/index.html`, `/v3/api-docs`) is active by default unless explicitly disabled.
- **Risk / Impact:** Without mandatory HTTPS termination, credentials and PHI travel in cleartext. If the `local` profile or `spring.h2.console.enabled=true` is accidentally deployed in production, any authenticated API user gains direct SQL access to the H2 worker queue (and all users' job metadata/file paths). Publicly accessible Swagger UI eases API reconnaissance.
- **Recommended Fix:** Terminate TLS 1.2+/1.3 with HSTS at a reverse proxy (and bind the app to localhost/internal network only). Ensure production configuration explicitly sets:
  ```properties
  spring.h2.console.enabled=false
  springdoc.api-docs.enabled=false
  springdoc.swagger-ui.enabled=false
  ```

### SEC-08 — Medium: PHI Logged to Plaintext Application Logs

- **Location:** `rest-api/src/main/java/fr/iarc/canreg/restapi/controller/DataController.java`
- **Current Behavior:** `DataController` logs full objects at `INFO` level:
  - `LOGGER.info("dbRecord : {} ", dbRecord);` (`getTumour`)
  - `LOGGER.info("source : {} ", result);` (`createSource`)
  - `LOGGER.info("PopulationDataset : {} ", result);` (`createPopulation`, `editPopulation`)
- **Risk / Impact:** Clinical and identifiable variables are copied into stdout/log aggregators, which typically have broader access and longer retention than the registry database.
- **Recommended Fix:** Log only non-PHI metadata (operation name, authenticated username, record type, and internal status/ID) at `INFO` level.

### SEC-09 — Medium: Error Detail Leakage, Unhandled `VariableErrorException` on `PUT`, & Unfiltered DTO Inputs

- **Location:**
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/controller/DataController.java`
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/model/DataDTO.java`
  - `rest-api/src/main/resources/application-local.properties` (`server.error.include-message=always`)
- **Current Behavior:**
  - `server.error.include-message=always` combined with raw Derby `SQLException`/constraint text discloses internal schema/table/constraint names and key values.
  - `PUT /api/patients`, `PUT /api/tumours`, and `PUT /api/sources` do not catch `VariableErrorException`, so validation failures bubble up as HTTP `500` instead of `400`.
  - `DataDTO.removeTechnicalVariables()` exists but is never called on incoming request payloads; keys such as `NEXT_RECORD_DB_ID`, `LAST_RECORD_DB_ID`, `raw_data`, or arbitrary variable names are passed into `DatabaseRecord.setVariable()`.
- **Positive Verification (SQL Injection):** Spot-checked `CanRegDAO` query methods used by the API (`getUserByUsername`, `countPatientByPatientID`, `countPatientByPatientRecordID`, `countTumourByTumourID`, `countSourceBySourceRecordID`, `getPatientByPatientRecordID`)—all use `PreparedStatement` with bound parameters.
- **Recommended Fix:** Disable raw internal error leakage in production responses (map exceptions via `@RestControllerAdvice` to sanitized client messages with correlation IDs), catch `VariableErrorException` on `PUT` endpoints (`400 Bad Request`), and call `removeTechnicalVariables()` (or allowlist known variable names from `SystemDescription`) before populating `DatabaseRecord`.

### SEC-10 — Medium: DoS Surface on Synchronous Bulk Import & Volatile Worker Queue

- **Location:**
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/controller/BulkImportController.java`
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/controller/BulkImportWorkerController.java`
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/model/BulkImportWorker.java`
- **Current Behavior:**
  - Synchronous `POST /bulk/import/...` executes entire file imports on Tomcat request threads with no per-user concurrency cap or row-count limit.
  - Async worker jobs are stored in an in-memory H2 database (`jdbc:h2:mem:appDB`), so restarts lose all pending/completed job records.
  - Existing bugs in `BulkImportWorker` (missing `write` flag copy, missing `","` separator when joining `variableNames`, and unpersisted `ERROR` status—see [TODO.md](TODO.md)) can leave jobs silently running in `TEST` mode or stuck in `IN_PROGRESS`.
- **Recommended Fix:** Apply per-user rate/concurrency limits and max row counts on bulk uploads; persist the worker queue in durable storage (e.g., PostgreSQL or file-backed DB); and resolve the worker bugs listed in [TODO.md](TODO.md).

### SEC-11 — Medium: Audit Log Gaps & Silent Audit Failures

- **Location:**
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/service/AuditLogService.java`
  - `rest-api/src/main/java/fr/iarc/canreg/restapi/service/DataService.java`
- **Current Behavior:**
  - `AuditLogService` is `@Autowired(required = false)` and swallows all exceptions as `WARN` logs.
  - Population dataset writes hardcode `"api"` as the username instead of the authenticated caller.
  - Failed authentication attempts, `GET` requests, bulk upload events, and worker report downloads are not written to `APP.AUDIT_LOG`.
- **Recommended Fix:** Record the real `Principal` on all operations (including populations and bulk uploads/downloads), log authentication failures (via Spring Security `AuthenticationFailureBadCredentialsEvent`), and monitor/alert on `AuditLogService` write failures rather than silently degrading.

### SEC-12 — Low / Hardening: Deployment, Database Transport, & Dependency Surface

- **Positive Baseline:** The `Dockerfile` already runs as a non-root `canreg` user on `eclipse-temurin:25-jre-alpine` and mounts configuration read-only (`/config:ro`).
- **Remaining Gaps:**
  - Derby Network Server JDBC URLs (`jdbc:derby://localhost:1528/`) are unencrypted if API and Derby run on separate hosts (use TLS/VPN/SSH tunnel or loopback only).
  - Plaintext DB passwords in `dbConfigurationCanreg.properties` should be protected with strict filesystem permissions (`0400`) or injected via environment variables / secret manager.
  - `rest-api/pom.xml` includes `spring-security-oauth2-client` even though OAuth2 is not currently configured; remove it until OAuth2/OIDC is actually implemented to reduce dependency CVE surface.

---

## 4. Prioritized Remediation Roadmap

### Phase A — Blockers Before Any Production Exposure *(Implemented 2026-12-21)*
1. ~~Remove or profile-gate `GET /api/patients/{recordID}`, `GET /api/tumours/{recordID}`, and `GET /api/sources/{recordID}` (SEC-01).~~ **Done** — removed from `DataController` and `DataService`.
2. ~~Enforce `Principal` ownership checks on `/api/worker/status/{id}` and `/api/worker/report/{id}` (SEC-02).~~ **Done** — returns `404` for non-owners.
3. ~~Fix path traversal in `MetaDataService.getXmlRegistryFileContent()` (SEC-03) and harden `FileStorageService` with UUID filenames + canonical path containment (SEC-06).~~ **Done** — allowlisted `registryCode` + `toRealPath()` containment in `MetaDataService`; UUID filenames, prefix/CR-LF sanitization, and safe report paths in `FileStorageService` *(auto-purge retention remains in Phase B)*.
4. ~~Strip PHI from `INFO` logs in `DataController` (SEC-08); disable `/h2-console` and Swagger UI in production profiles; mandate HTTPS/TLS + rate limiting at the reverse proxy (SEC-07, SEC-04).~~ **Done in app** — removed PHI logs, populated secure defaults in `application.properties`, gated `X-Frame-Options: sameOrigin` on H2 console flag, and added `RateLimitingFilter` (`rateLimitRequestsPerMinute=120`). *Reverse-proxy TLS termination / HSTS remains a deployment requirement.*
5. ~~Restrict `POST`/`PUT /api/populations` to a privileged role (or disable on hospital-facing instances) and record the real `Principal` in `APP.AUDIT_LOG` (SEC-05, SEC-11).~~ **Done** — `UserPrincipal` now maps `ROLE_<UserRightLevel>`, `CanregDbDetailService` supports comma-separated `role` lists, population writes require `ROLE_SUPERVISOR` unless `populationWriteEnabled=true`, and audit entries record the caller's username.

### Phase B — Short-Term Hardening *(Implemented 2026-12-21)*
1. ~~Catch `VariableErrorException` on `PUT` endpoints, sanitize error responses with `@RestControllerAdvice`, and call `DataDTO.removeTechnicalVariables()` on incoming payloads (SEC-09).~~ **Done** — `PUT /api/patients`, `/tumours`, and `/sources` return `400 Bad Request` on validation errors; `editPatient` no longer returns raw `ServerException` text; `ApiExceptionHandler` returns sanitized `500` responses with correlation `ref:`; `DataService` strips technical variables and rejects null `variables`.
2. ~~Auto-purge processed bulk upload files and restrict permissions on config/data directories (SEC-06, SEC-12).~~ **Done** — `bulkUploadDeleteAfterImport=true` deletes processed uploads in `finally` blocks (sync and async) with path-containment verification; `FileStorageService` and `Dockerfile` enforce POSIX `0700`/`0600` permissions.
3. ~~Switch `CustomPasswordEncoder` to constant-time comparison and drop legacy `SHA` (SHA-1) fallback for API accounts (SEC-04).~~ **Done** — `CustomPasswordEncoder` uses `MessageDigest.isEqual`, accepts `SHA-256` only, and hashes inside `encode()`.
4. ~~Fix the `BulkImportWorker` bugs tracked in [TODO.md](TODO.md) and move the worker queue off in-memory H2 (SEC-10).~~ **Done** — copies `write` flag, joins/splits `variableNames` with `","`, guards `@Scheduled` against overlapping runs with `AtomicBoolean`, persists `ERROR` + message on failure, and defaults `application.properties` to a file-backed H2 worker queue (`local`/`junit` remain in-memory).
5. ~~Remove unused `spring-security-oauth2-client` until needed (SEC-12).~~ **Done** — removed from `rest-api/pom.xml`.

### Remaining Code-Level Quick Wins *(Implemented 2026-12-21)*
- ~~Audit log coverage & failure observability (SEC-11).~~ **Done** — `SecurityAuditEventListener` records `API_AUTH_FAILURE` with sanitized usernames; `BulkImportController` and `BulkImportWorkerController` record `API_BULK_IMPORT`, `API_BULK_IMPORT_QUEUED`, and `API_WORKER_REPORT_READ`; `AuditLogService` logs write failures at `ERROR` level and tracks `failedAuditCount`.
- ~~Synchronous bulk import DoS guards (SEC-10).~~ **Done** — `bulkImportMaxRows` (default `50000`) enforced in `BulkImportService.prepareRead()`, and per-user concurrency guard returns `429 Too Many Requests` when a sync import is already running for that user.
- ~~Unpredictable worker public IDs (SEC-02 defense-in-depth).~~ **Done** — `BulkImportWorker` exposes a unique UUID `publicId` while keeping internal `id` for JPA; `/api/worker/status/{id}` and `/api/worker/report/{id}` look up by `publicId` and still enforce owner checks.

### Phase C — Long-Term Architecture
1. Replace HTTP Basic Auth + unsalted SHA-256 with scoped, revocable API keys or OAuth2/OIDC tokens (and upgrade CanReg5 password hashing to BCrypt/Argon2id).
2. Route REST API writes through a dedicated CanReg5 server boundary rather than direct shared-credential `CanRegDAO` connections (see [Architecture Decision: REST API & CanReg5](../../doc/rest-api-architecture-decision.md)).
