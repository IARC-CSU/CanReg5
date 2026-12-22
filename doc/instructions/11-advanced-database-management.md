*[← Previous: 10. Migrating from CanReg4](10-migrating-from-canreg4.md) · [Table of Contents](README.md) · [Next: 12. Technical Details on the Table Builder →](12-table-builder-technical-details.md)*

---

# 11. Advanced Database Management

This appendix covers advanced database management, probabilistic record linkage configuration, and programmatic REST API integration.

## The System Definition File & Person Search

### Fellegi-Sunter Probabilistic Record Linkage (`5.00.47ALPHA`)

CanReg5 retains full backward compatibility with legacy `<ns3:weigth>` and `<ns3:minimum_match>` settings in the registry XML file (`DefaultPersonSearch`), while introducing an experimental **Fellegi-Sunter (FS)** probabilistic record linkage engine (`FellegiSunterPersonSearch`).

Key concepts:

- **Log-likelihood ratio scoring:** For each configured variable, the comparator classifies a pair into discrete levels (`EXACT`, `HIGH_PARTIAL`, `LOW_PARTIAL`, `DISAGREE`, or `MISSING`, plus date/numeric tiers). Each non-missing level contributes a Bayes weight `w_i = log2(m_i / u_i)` in bits; missing values contribute `0` (neutral). Total weights convert via the prior match rate `lambda` to a posterior match probability in `[0, 100]`.
- **Unsupervised EM estimation:** `FellegiSunterTrainer` estimates `u` probabilities using unblocked random-pair sampling and fits `m` probabilities and `lambda` using multi-block de-biased Expectation-Maximization (EM) — no manual labeled feedback loop is required. When a registry has too few records or candidate pairs (`< 50`), CanReg5 automatically uses curated cancer-registry **cold-start priors**.
- **Term-frequency (TF) adjustment:** Optional `use_term_frequency` builds frequency tables over `APP.PATIENT` so agreement on rare names scores higher than agreement on common names.
- **Multi-pass disjunctive (`OR`) blocking:** Generates candidate pairs across multiple blocking passes with bucket-size guardrails to avoid missing true matches caused by typos in a single blocking field.
- **Dual thresholds:** Pairs below the lower threshold are discarded; pairs between the lower and upper thresholds enter the **Clerical review** zone; pairs at or above the upper threshold are surfaced first as **Probable matches** (human registrar confirmation is still required).

For the full mathematical specification, XML configuration options, and architecture diagrams, see [`doc/record-linkage-fellegi-sunter.md`](../record-linkage-fellegi-sunter.md).

### Legacy XML Person Search Fields

For registries using the legacy `DefaultPersonSearch` algorithm:

- **Weight:** Score awarded on a 100% match (normalized across all configured variables). Partial-match algorithms scale the score between `0` and `100`.
- **Threshold:** Minimum match percentage (`0` to `100`) required for a candidate pair to appear in Person Search results.
- **Discriminatory power, Reliability, Presence:** Reserved XML attributes from the legacy engine; superseded by EM-estimated `m`/`u` probabilities and term-frequency tables in the Fellegi-Sunter engine.

## CanReg5 REST API (Programmatic E-Reporting) (`5.00.47ALPHA`)

CanReg5 `5.00.47ALPHA` includes a standalone Spring Boot 3.5 / Java 25 HTTP REST API (`rest-api/`, released as `CanReg5-RestAPI-<version>.jar`) for programmatic submission of cancer registry records from hospitals, laboratories, and external reporting systems.

### Holding-Database Staging Model

- Clinical record writes (`PATIENT`, `TUMOUR`, `SOURCE`) are staged into a **per-user holding database** rather than written directly to the main production database:
  ```text
  HOLDING_<registryCode>_<userName>
  ```
- Registrars review, validate, and promote approved batches in CanReg5 desktop using **Holding Databases -> Move Into Main DB** (see Chapter 5).
- Technical database IDs (`prid`, `trid`, `srid`) are stripped on incoming `POST` requests and generated automatically by CanReg5.

### Quick Setup Prerequisites

1. **Create an `API` user:** In CanReg5 desktop (**Management -> Users**), add a user, change its **User Right Level** to **`API`** (note: new users default to `ANALYST`), set a password (stored as SHA-256), and click **Update user**. Users with the `API` role are blocked from logging in to the desktop client.
2. **Start Derby Network Server:** In CanReg5 desktop (as a Supervisor), click **Management -> Advanced -> Start Database Server** so Derby listens on `localhost:1528`.
3. **Run the REST API:**
   - **Standalone JAR (Java 25+):**
     ```bash
     java -jar CanReg5-RestAPI-5.00.47ALPHA2.jar \
       --spring.config.additional-location=optional:file:/path/to/config/
     ```
   - **Local development (from source, enables Swagger UI):**
     ```bash
     mvn -f rest-api/pom.xml spring-boot:run -Dspring-boot.run.profiles=local
     ```
   - **Docker:** Runs headless as non-root user `canreg` on port `8080` with `/config:ro` and `/data` mounts (`settingsFilePath` is optional in headless/Docker deployments).

### Endpoint Overview

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/meta/system/{registryCode}` | Retrieve registry XML definition |
| `GET` | `/api/meta/dictionary/{dictionaryId}` | Retrieve a single dictionary as JSON |
| `GET` | `/api/meta/dictionary/all` | Retrieve all dictionaries as JSON |
| `POST` / `PUT` | `/api/patients` | Create or update a patient in the caller's holding DB |
| `POST` / `PUT` | `/api/tumours` | Create or update a tumour in the caller's holding DB |
| `POST` / `PUT` | `/api/sources` | Create or update a source in the caller's holding DB |
| `GET` | `/api/populations`, `/api/population/{id}` | Read aggregate population datasets |
| `POST` / `PUT` | `/api/populations` | Create/update main-DB populations (`ROLE_SUPERVISOR` required unless `populationWriteEnabled=true`) |
| `POST` | `/bulk/import/{dataType}/{encoding}/{separator}/{behaviour}/{writeOrTest}` | Synchronous CSV/TSV bulk import (`CREATE_ONLY`, `REJECT`, `UPDATE`, `OVERWRITE`) |
| `POST` | `/bulk/importWithWorker/{dataType}/{encoding}/{separator}/{behaviour}/{writeOrTest}` | Queue async bulk import; returns an unpredictable UUID worker ID |
| `GET` | `/api/worker/status/{id}`, `/api/worker/report/{id}` | Poll async job status/report (owner only, UUID `id`) |

When running locally with `-Dspring.profiles.active=local`, interactive Swagger UI docs are available at `http://localhost:8080/swagger-ui/index.html`. (Swagger UI and `/h2-console` are disabled by default in production.)

### Security & Audit Logging

- **No main-DB clinical reads:** `GET` endpoints for main-DB `PATIENT`, `TUMOUR`, and `SOURCE` records are intentionally disallowed to prevent bulk PHI exposure.
- **Authentication & rate limiting:** Stateless HTTP Basic Auth validated with constant-time `SHA-256` comparison (legacy `SHA-1` hashes are rejected for API accounts), role filtering via `role` (default `API`, comma-separated e.g. `API,SUPERVISOR`), and per-IP rate limiting (`rateLimitRequestsPerMinute=120`).
- **Transport & storage:** Always terminate **TLS (HTTPS)** at a reverse proxy in production. Uploaded bulk CSV/TSV files are stored under UUID filenames with owner-only POSIX permissions (`0700`/`0600`), capped by `bulkImportMaxRows` (default `50000`) and a per-user sync concurrency guard, and automatically deleted after import (`bulkUploadDeleteAfterImport=true`).
- **Append-only `APP.AUDIT_LOG`:** Records single-record writes, population edits (with real caller username), bulk imports, queued jobs, worker report reads, and failed authentication attempts (`API_AUTH_FAILURE`).

For full configuration details, Docker instructions, and security assessment notes, see [`rest-api/readme.md`](../../rest-api/readme.md) and [`rest-api/doc/SECURITY_ASSESSMENT.md`](../../rest-api/doc/SECURITY_ASSESSMENT.md).

---

*[← Previous: 10. Migrating from CanReg4](10-migrating-from-canreg4.md) | [Table of Contents](README.md) | [Next: 12. Technical Details on the Table Builder →](12-table-builder-technical-details.md)*
