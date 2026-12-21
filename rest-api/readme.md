# CanReg5 REST API

A Spring Boot 3.5 (Java 25) HTTP service for submitting cancer registry data programmatically into CanReg5.

## How It Works

- **Holding Databases:** Patient, tumour, and source writes are staged in a per-user holding database rather than written directly to the main registry database, mirroring CanReg5's desktop import workflow. When the CanReg5 server starts, it creates a holding schema for each API user named:
  ```
  HOLDING_<registryCode>_<userName>
  ```
  (spaces and quotes removed; see `CanRegServerImpl.getRegistryCodeForApiHolding` in CanReg5). `HoldingDbHandler` caches one `CanRegDAO` per API user in a thread-safe `ConcurrentHashMap`.
- **Population Datasets:** `POST /api/populations` and `PUT /api/populations` write directly to the main CanReg5 database using the same JSON structure exported by CanReg5.
- **Audit Logging:** Write operations, failed authentication attempts (`API_AUTH_FAILURE`), bulk imports (`API_BULK_IMPORT`, `API_BULK_IMPORT_QUEUED`), and worker report reads (`API_WORKER_REPORT_READ`) are recorded in CanReg5's append-only `APP.AUDIT_LOG` table via `AuditLogService`.
- **Automatic Technical IDs:** Technical record IDs (`prid` for patients, `trid` for tumours, `srid` for sources) are stripped on incoming `POST` requests and generated automatically by CanReg5.

## Prerequisites & Building

- **Java 25 LTS**
- **Maven 3.9+**

The API depends on `fr.iarc:CanReg5:5.00.47ALPHA1`, which can be resolved in either of two ways:

1. **Local monorepo build (no GitHub token required):**
   From the `CanReg5` repository root:
   ```bash
   ant jar
   mvn -B install:install-file -Dfile=dist/CanReg.jar -DpomFile=pom.xml
   mvn -B -f rest-api/pom.xml clean package
   ```
2. **GitHub Packages:**
   Configure a GitHub token with `read:packages` scope in `~/.m2/settings.xml` for `https://maven.pkg.github.com/IARC-CSU/CanReg5`, then run:
   ```bash
   mvn -B -f rest-api/pom.xml clean package
   ```

## Configuration

Configuration properties are bound via `AppProperties` and standard Spring Boot properties. See [`src/main/resources/application-local.properties`](src/main/resources/application-local.properties) for a working local example.

| Property | Required | Default / Example | Description |
| --- | --- | --- | --- |
| `registryFilesFolder` | Yes | `src/test/resources/testFiles` | Folder containing CanReg5 registry XML definition files. |
| `registryCode` | Yes | `TRN-E` | Registry code identifying the target CanReg5 registry. |
| `dbConfigFilePath` | Yes | `.../dbConfigurationCanreg.properties` | Path to the CanReg5 database configuration file. |
| `holdingDbConfigFilePath` | Optional | — | Path to a separate holding database configuration file, if used. |
| `settingsFilePath` | Optional | `.../settings.xml` | Full path to CanReg5's `settings.xml`. If omitted or missing, the API runs headless without loading desktop `LocalSettings` (recommended for servers/Docker). |
| `role` | Optional | `API` | Comma-separated CanReg5 user role(s) allowed to authenticate against the REST API (e.g. `API` or `API,SUPERVISOR`). |
| `populationWriteEnabled` | Optional | `false` | Allow non-`SUPERVISOR` API users to create/edit population datasets in the main database. Keep `false` for hospital-facing instances. |
| `rateLimitRequestsPerMinute` | Optional | `120` | Per-IP fixed-window request limit per minute applied before authentication (`0` disables rate limiting). |
| `bulkUploadDir` | Yes | `target/upload` | Directory for uploaded CSV/TSV files submitted to bulk import endpoints (stored under server-generated UUID filenames). |
| `bulkReportDir` | Yes | `${user.home}/.CanRegAPI/report` | Directory where bulk import text reports are written. |
| `bulkUploadDirDeleteOnStartup` | Optional | `true` (local) / `false` | Delete the contents of the upload directory on startup when `true`. |
| `bulkUploadDeleteAfterImport` | Optional | `true` | Delete uploaded CSV/TSV files containing PHI after sync or async bulk import completes. |
| `bulkImportMaxRows` | Optional | `50000` | Maximum number of data rows allowed per bulk import file (`0` disables the limit). |
| `server.error.include-message` | Optional | `never` (prod) / `always` (local) | Include `ResponseStatusException` messages in JSON error responses. |
| `spring.servlet.multipart.max-file-size` | Optional | `10MB` (local) | Maximum uploaded file size for bulk imports (`max-request-size=12MB`). |
| `spring.datasource.jdbcurl` | Optional | file-backed H2 (prod) / `jdbc:h2:mem:appDB` (local) | JDBC URL for the async bulk-import worker queue database (defaults to `jdbc:h2:file:${bulkReportDir:${user.home}/.CanRegAPI/report}/worker-queue`). |
| `spring.h2.console.enabled` | Optional | `false` (prod) / `true` (local) | H2 web console toggle (disabled by default in production; also relaxes `X-Frame-Options` to `sameOrigin` only when `true`). |
| `springdoc.api-docs.enabled` | Optional | `false` (prod) / `true` (local) | OpenAPI JSON endpoint toggle (`/v3/api-docs`). |
| `springdoc.swagger-ui.enabled` | Optional | `false` (prod) / `true` (local) | Swagger UI toggle (`/swagger-ui/index.html`). |

## Running the API

### Local (Maven or IDE)

Run with the `local` Spring profile so `application-local.properties` is loaded:

```bash
mvn -f rest-api/pom.xml spring-boot:run -Dspring-boot.run.profiles=local
```

Or run the main class `fr.iarc.canreg.restapi.CanRegApiApplication` from your IDE with the VM option:

```
-Dspring.profiles.active=local
```

### Executable JAR

```bash
java -jar rest-api/target/canreg-api-*.jar \
  --spring.config.additional-location=optional:file:/path/to/config/
```

### Docker

Build the executable JAR and Docker image from `rest-api/`:

```bash
mvn -B package -DskipTests
docker build -t canreg5-rest-api:5.00.47ALPHA1 .
```

Run the container with read-only configuration mounted at `/config` (loaded via `SPRING_CONFIG_ADDITIONAL_LOCATION=optional:file:/config/`) and writable upload/report storage mounted at `/data`:

```bash
docker run -d --name canreg5-rest-api -p 8080:8080 \
  -v /path/to/config:/config:ro \
  -v /path/to/data:/data \
  canreg5-rest-api:5.00.47ALPHA1
```

The container runs as the non-root `canreg` user on port `8080`. JVM flags can be tuned via `-e JAVA_OPTS="-Xms256m -Xmx1024m"`.

### Interactive API Docs (Swagger UI / OpenAPI)

Enabled when running with `-Dspring.profiles.active=local` (disabled by default in production `application.properties`):

- **Swagger UI:** http://localhost:8080/swagger-ui/index.html
- **OpenAPI JSON:** http://localhost:8080/v3/api-docs

## Security & Authentication

- **Stateless HTTP Basic Authentication:** Configured with Spring Security 6 (`WebSecurityConfig`). Every request must authenticate; no HTTP session state is kept.
- **Role-Based Access & Rate Limiting:** Credentials are verified against CanReg5's `passwords.properties` hashes (`SHA-256` only, using constant-time comparison; legacy `SHA-1` hashes are rejected for API accounts) and restricted to the configured comma-separated `role` list (default `API`). Each authenticated user receives `ROLE_<UserRightLevel>`. A per-IP `RateLimitingFilter` (`rateLimitRequestsPerMinute`, default `120`) runs before Basic Authentication and returns `429 Too Many Requests` when exceeded.
- **Desktop Login Isolation:** CanReg5 enforces that users with the `API` role (`UserRightLevels.API`) cannot log in to the desktop client (`CanRegLoginModule`).
- **Clinical Read Protection & Tenant Isolation:** Main-DB clinical read endpoints (`GET /api/patients/{id}`, `GET /api/tumours/{id}`, `GET /api/sources/{id}`) have been removed. Async bulk worker status/report endpoints verify ownership against the authenticated `Principal`.
- **Population Write Protection:** `POST /api/populations` and `PUT /api/populations` require `ROLE_SUPERVISOR` unless `populationWriteEnabled=true` is explicitly set.
- **Production Defaults:** `application.properties` disables `/h2-console`, Swagger UI, OpenAPI docs, and error message/stacktrace leakage by default. Always terminate TLS (HTTPS) in front of the service (e.g., via a reverse proxy) when using HTTP Basic Auth. See [doc/SECURITY_ASSESSMENT.md](doc/SECURITY_ASSESSMENT.md) for the full security review and remaining Phase B/C roadmap items.

## API Reference

### Endpoint Summary

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/meta/system/{registryCode}` | Retrieve registry XML definition |
| `GET` | `/api/meta/dictionary/{dictionaryId}` | Retrieve a single dictionary as JSON |
| `GET` | `/api/meta/dictionary/all` | Retrieve all dictionaries as JSON |
| `POST` | `/api/patients` | Create a patient in the holding database |
| `PUT` | `/api/patients` | Update an existing patient in the holding database |
| `POST` | `/api/tumours` | Create a tumour in the holding database |
| `PUT` | `/api/tumours` | Update an existing tumour in the holding database |
| `POST` | `/api/sources` | Create a source in the holding database |
| `PUT` | `/api/sources` | Update an existing source in the holding database |
| `POST` | `/api/populations` | Create a population dataset in the main database (`SUPERVISOR` or `populationWriteEnabled=true`) |
| `PUT` | `/api/populations` | Update an existing population dataset in the main database (`SUPERVISOR` or `populationWriteEnabled=true`) |
| `GET` | `/api/populations` | List all population datasets (aggregate, non-PHI) |
| `GET` | `/api/population/{populationID}` | Read a population dataset (aggregate, non-PHI) |
| `POST` | `/bulk/import/{dataType}/{encodingName}/{separatorName}/{behaviour}/{writeOrTest}` | Run a synchronous CSV/TSV bulk import |
| `POST` | `/bulk/importWithWorker/{dataType}/{encodingName}/{separatorName}/{behaviour}/{writeOrTest}` | Queue an asynchronous CSV/TSV bulk import |
| `GET` | `/api/worker/status/{id}` | Check the status of an async bulk import job (owner only) |
| `GET` | `/api/worker/report/{id}` | Retrieve the report of an async bulk import job (owner only) |

---

### Metadata Endpoints

- `GET /api/meta/system/{registryCode}` — Returns `application/xml` (`200 OK`, `400 Bad Request` on invalid code syntax, or `404 Not Found` if missing or not matching the configured `registryCode`).
- `GET /api/meta/dictionary/{dictionaryId}` — Returns `application/json` (`200 OK`, or `404 Not Found`).
- `GET /api/meta/dictionary/all` — Returns a map of dictionary IDs to dictionaries as `application/json` (`200 OK`, or `404 Not Found`).

### Record Write Endpoints

#### Patients

- **`POST /api/patients`** — Create a patient in the caller's holding database.
  - `201 Created`: Returns the created `PatientDTO` with generated IDs and any non-blocking warnings in `format_errors`:
    ```json
    "format_errors": [
      {
        "variableName": "birthd",
        "variableValue": "",
        "message": "this variable is mandatory",
        "error": false
      }
    ]
    ```
  - `400 Bad Request`: Validation error:
    ```json
    {
      "timestamp": 1645170918683,
      "status": 400,
      "error": "Bad Request",
      "message": "Validation failed: [{level='error', variable='birthd', value='1920-01-20', message='this date is not a valid date yyyyMMdd'}]",
      "path": "/api/patients"
    }
    ```
  - `409 Conflict`: A patient already exists with the same `RegNo` or `PatientRecordID`:
    ```json
    {
      "timestamp": 1645171082093,
      "status": 409,
      "error": "Conflict",
      "message": "Patient already exists with the same RegNo",
      "path": "/api/patients"
    }
    ```

- **`PUT /api/patients`** — Update an existing patient in the caller's holding database.
  - `200 OK`: Patient updated.
  - `300 Multiple Choices`: Multiple matching records found.
  - `400 Bad Request`: Validation error.
  - `404 Not Found`: Patient not found.
  - `423 Locked`: Record is locked.
  - `500 Internal Server Error`: Unexpected server error.

#### Tumours

- **`POST /api/tumours`** — Create a tumour in the caller's holding database.
  - `201 Created`: Tumour created.
  - `400 Bad Request`: Validation error.
  - `404 Not Found`: Linked patient/record not found.
  - `409 Conflict`: Tumour already exists.
  - `423 Locked`: Record is locked.

- **`PUT /api/tumours`** — Update an existing tumour in the caller's holding database.
  - `200 OK`: Tumour updated.
  - `300 Multiple Choices`: Multiple matching tumours found.
  - `400 Bad Request`: Validation error.
  - `404 Not Found`: Tumour not found.
  - `406 Not Acceptable`: Linked patient not found.
  - `423 Locked`: Record is locked.
  - `500 Internal Server Error`: Error updating tumour.

#### Sources

- **`POST /api/sources`** — Create a source in the caller's holding database.
  - `201 Created`: Source created.
  - `400 Bad Request`: Validation error.
  - `404 Not Found`: Linked tumour/record not found.
  - `409 Conflict`: Source already exists.
  - `423 Locked`: Record is locked.

- **`PUT /api/sources`** — Update an existing source in the caller's holding database.
  - `200 OK`: Source updated.
  - `300 Multiple Choices`: Multiple matching sources found.
  - `400 Bad Request`: Validation error.
  - `404 Not Found`: Source not found.
  - `406 Not Acceptable`: Linked tumour not found.
  - `423 Locked`: Record is locked.
  - `500 Internal Server Error`: Error updating source.

#### Populations

Population datasets are read from and written to the main CanReg5 database using the same JSON format as CanReg5's dataset export. Write operations require `ROLE_SUPERVISOR` unless `populationWriteEnabled=true` is explicitly configured.

- **`GET /api/populations`** — List all population datasets (`200 OK`).
- **`GET /api/population/{populationID}`** — Read a single population dataset (`200 OK`, or `404 Not Found`).

- **`POST /api/populations`** — Create a population dataset.
  - `201 Created`: Dataset created.
  - `403 Forbidden`: Caller lacks `SUPERVISOR` role and `populationWriteEnabled` is `false`.
  - `409 Conflict`: Population dataset already exists.

- **`PUT /api/populations`** — Update an existing population dataset.
  - `200 OK`: Dataset updated.
  - `403 Forbidden`: Caller lacks `SUPERVISOR` role and `populationWriteEnabled` is `false`.
  - `404 Not Found`: Population dataset does not exist.
  - `500 Internal Server Error`: Error replacing/updating population dataset.

### Clinical Record Reads

> **Note:** Direct `GET` endpoints for main-database clinical records (`PATIENT`, `TUMOUR`, `SOURCE`) are intentionally disallowed to prevent bulk PHI exposure. See [doc/SECURITY_ASSESSMENT.md](doc/SECURITY_ASSESSMENT.md) for the rationale and 3-tier read policy.

### Bulk Import Endpoints

Both bulk import endpoints accept a `multipart/form-data` request containing the `csvFile` part and the following path parameters:

| Parameter | Allowed Values | Description |
| --- | --- | --- |
| `dataType` | `PATIENT`, `TUMOUR`, `SOURCE` | Record type in the file. |
| `encodingName` | Valid Java charset (e.g., `UTF-8`) | Character encoding of the uploaded file. |
| `separatorName` | `COMMA`, `TAB` | Column delimiter. |
| `behaviour` | `CREATE_ONLY`, `REJECT`, `UPDATE`, `OVERWRITE` | `CREATE_ONLY`/`REJECT`: create new records and skip existing ones. `UPDATE`: create or update only non-empty input fields. `OVERWRITE`: create or replace all non-internal fields (including empty values). |
| `writeOrTest` | `WRITE`, `TEST` | `WRITE` persists records; `TEST` validates without writing. |

#### Synchronous Bulk Import

- **`POST /bulk/import/{dataType}/{encodingName}/{separatorName}/{behaviour}/{writeOrTest}`**
  - `200 OK`: File processed (with or without warnings/errors). Returns a plain-text report:
    ```text
    Starting to import patients from sources_small.tsv
    1: OK
    2: KO: Tumour does not exist: INSERT on table 'SOURCE' caused a violation of foreign key constraint 'SQL220209160256010' for key (200662160101).  The statement has been rolled back.
    3: KO: [{level='error', variable='date', value='1945-01-13', message='this date is not a valid date yyyyMMdd'}, {level='error', variable='source', value='062', message='this code is not in the dictionary'}]

    Finished: 3 items in input: 1 written, 2 skipped.
    ```
  - `400 Bad Request`: Invalid path parameter or input error:
    ```json
    {
      "timestamp": 1645721039266,
      "status": 400,
      "error": "Bad Request",
      "message": "behaviour must be a valid value, like: CREATE_ONLY",
      "path": "/bulk/import/SOURCE/UTF-8/TAB/CREATE_ONLY2/WRITE"
    }
    ```
  - `500 Internal Server Error`: Error importing or reading the file.

#### Asynchronous Bulk Import & Worker Polling

- **`POST /bulk/importWithWorker/{dataType}/{encodingName}/{separatorName}/{behaviour}/{writeOrTest}`**
  - Stores the uploaded file, queues a worker job with status `WAITING`, and returns an unpredictable UUID public worker ID (`200 OK`, e.g. `3f2a9c4e-...`).
  - Returns `400 Bad Request` for invalid path parameters or `500 Internal Server Error` on server failure.
  - A scheduled task (`@Scheduled(cron = "0 */5 * * * *")`) polls every 5 minutes and processes the oldest `WAITING` job.

- **`GET /api/worker/status/{id}`** *(owner only, UUID `id`)*
  - `200 OK`: Returns the worker's current status (`WAITING`, `IN_PROGRESS`, `FINISHED`, or `ERROR`).
  - `404 Not Found`: Unknown worker ID or worker belongs to another user.

- **`GET /api/worker/report/{id}`** *(owner only, UUID `id`)*
  - `200 OK`: Returns the plain-text import report:
    ```text
    Starting to import patients from randomPatientRecord.csv
    1: OK
    2: OK
    3: KO: Patient already exists with the same RegNo

    Finished: 3 items in input: 2 written, 1 skipped.
    ```
  - `404 Not Found`: Unknown worker ID or worker belongs to another user.
  - `500 Internal Server Error`: Error reading the report file.

## Roadmap & Known Limitations

Pending tasks, known bugs (including current async worker caveats), and longer-term roadmap items are tracked in [doc/TODO.md](doc/TODO.md). For architectural background and the monorepo rationale, see [../doc/rest-api-architecture-decision.md](../doc/rest-api-architecture-decision.md).
