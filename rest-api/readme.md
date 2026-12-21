# CanReg5 REST API

A Spring Boot 3.5 (Java 25) HTTP service for submitting cancer registry data programmatically into CanReg5.

## How It Works

- **Holding Databases:** Patient, tumour, and source writes are staged in a per-user holding database rather than written directly to the main registry database, mirroring CanReg5's desktop import workflow. When the CanReg5 server starts, it creates a holding schema for each API user named:
  ```
  HOLDING_<registryCode>_<userName>
  ```
  (spaces and quotes removed; see `CanRegServerImpl.getRegistryCodeForApiHolding` in CanReg5). `HoldingDbHandler` caches one `CanRegDAO` per API user in a thread-safe `ConcurrentHashMap`.
- **Population Datasets:** `POST /api/populations` and `PUT /api/populations` write directly to the main CanReg5 database using the same JSON structure exported by CanReg5.
- **Audit Logging:** Write operations record an entry in CanReg5's append-only `APP.AUDIT_LOG` table via `AuditLogService`.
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
| `role` | Optional | `API` | CanReg5 user role allowed to authenticate against the REST API. |
| `bulkUploadDir` | Yes | `target/upload` | Directory for uploaded CSV/TSV files submitted to bulk import endpoints. |
| `bulkReportDir` | Yes | `${user.home}/.CanRegAPI/report` | Directory where bulk import text reports are written. |
| `bulkUploadDirDeleteOnStartup` | Optional | `true` (local) / `false` | Delete the contents of the upload directory on startup when `true`. |
| `server.error.include-message` | Recommended | `always` | Include `ResponseStatusException` messages in JSON error responses. |
| `spring.servlet.multipart.max-file-size` | Optional | `10MB` (local) | Maximum uploaded file size for bulk imports (`max-request-size=12MB`). |
| `spring.datasource.jdbcurl` | Yes (async worker) | `jdbc:h2:mem:appDB` | JDBC URL for the async bulk-import worker queue database (with `spring.datasource.name=appDatasource`, `spring.datasource.driverClassName=org.h2.Driver`, `spring.datasource.hikari.schema=CANREG_API`). |
| `spring.h2.console.enabled` | Optional | `true` (local) | H2 web console toggle (disable in production). |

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

Once running:

- **Swagger UI:** http://localhost:8080/swagger-ui/index.html
- **OpenAPI JSON:** http://localhost:8080/v3/api-docs

## Security & Authentication

- **Stateless HTTP Basic Authentication:** Configured with Spring Security 6 (`WebSecurityConfig`). Every request must authenticate; no HTTP session state is kept.
- **CanReg5 User Validation:** Credentials are verified against CanReg5's `passwords.properties` hashes (SHA-256 / legacy SHA) and restricted to the configured `role` (defaults to `API`).
- **Desktop Login Isolation:** CanReg5 enforces that users with the `API` role (`UserRightLevels.API`) cannot log in to the desktop client (`CanRegLoginModule`).
- **Production Recommendations:** Always terminate TLS (HTTPS) in front of the service (e.g., via a reverse proxy) when using HTTP Basic Auth, and set `spring.h2.console.enabled=false`.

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
| `POST` | `/api/populations` | Create a population dataset in the main database |
| `PUT` | `/api/populations` | Update an existing population dataset in the main database |
| `GET` | `/api/patients/{recordID}` | *Dev-only:* read a patient record |
| `GET` | `/api/tumours/{recordID}` | *Dev-only:* read a tumour record |
| `GET` | `/api/sources/{recordID}` | *Dev-only:* read a source record |
| `GET` | `/api/populations` | *Dev-only:* list all population datasets |
| `GET` | `/api/population/{populationID}` | *Dev-only:* read a population dataset |
| `POST` | `/bulk/import/{dataType}/{encodingName}/{separatorName}/{behaviour}/{writeOrTest}` | Run a synchronous CSV/TSV bulk import |
| `POST` | `/bulk/importWithWorker/{dataType}/{encodingName}/{separatorName}/{behaviour}/{writeOrTest}` | Queue an asynchronous CSV/TSV bulk import |
| `GET` | `/api/worker/status/{id}` | Check the status of an async bulk import job |
| `GET` | `/api/worker/report/{id}` | Retrieve the report of an async bulk import job |

---

### Metadata Endpoints

- `GET /api/meta/system/{registryCode}` — Returns `application/xml` (`200 OK`, or `404 Not Found`).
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
  - `404 Not Found`: Source not found.
  - `406 Not Acceptable`: Linked tumour not found.
  - `423 Locked`: Record is locked.
  - `500 Internal Server Error`: Error updating source.

#### Populations

Population datasets are written directly to the main CanReg5 database using the same JSON format as CanReg5's dataset export.

- **`POST /api/populations`** — Create a population dataset.
  - `201 Created`: Dataset created.
  - `409 Conflict`: Population dataset already exists.

- **`PUT /api/populations`** — Update an existing population dataset.
  - `200 OK`: Dataset updated.
  - `404 Not Found`: Population dataset does not exist.
  - `500 Internal Server Error`: Error replacing/updating population dataset.

### Development-Only Read Endpoints

> **Warning:** The following `GET` endpoints exist in `DataController` strictly for development and testing and are not intended to be exposed in production environments.

- `GET /api/patients/{recordID}`
- `GET /api/tumours/{recordID}`
- `GET /api/sources/{recordID}`
- `GET /api/populations`
- `GET /api/population/{populationID}`

### Bulk Import Endpoints

Both bulk import endpoints accept a `multipart/form-data` request containing the `csvFile` part and the following path parameters:

| Parameter | Allowed Values | Description |
| --- | --- | --- |
| `dataType` | `PATIENT`, `TUMOUR`, `SOURCE` | Record type in the file. |
| `encodingName` | Valid Java charset (e.g., `UTF-8`) | Character encoding of the uploaded file. |
| `separatorName` | `COMMA`, `TAB` | Column delimiter. |
| `behaviour` | `CREATE_ONLY` | Import mode (create new records only; no updates). |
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
  - Stores the uploaded file, queues a worker job with status `WAITING`, and returns the numeric worker ID (`200 OK`, e.g. `1`).
  - Returns `400 Bad Request` for invalid path parameters or `500 Internal Server Error` on server failure.
  - A scheduled task (`@Scheduled(cron = "0 */5 * * * *")`) polls every 5 minutes and processes the oldest `WAITING` job.

- **`GET /api/worker/status/{id}`**
  - `200 OK`: Returns the worker's current status (`WAITING`, `IN_PROGRESS`, `FINISHED`, or `ERROR`).
  - `404 Not Found`: Unknown worker ID.

- **`GET /api/worker/report/{id}`**
  - `200 OK`: Returns the plain-text import report:
    ```text
    Starting to import patients from randomPatientRecord.csv
    1: OK
    2: OK
    3: KO: Patient already exists with the same RegNo

    Finished: 3 items in input: 2 written, 1 skipped.
    ```
  - `404 Not Found`: Unknown worker ID.
  - `500 Internal Server Error`: Error reading the report file.

## Roadmap & Known Limitations

Pending tasks, known bugs (including current async worker caveats), and longer-term roadmap items are tracked in [doc/TODO.md](doc/TODO.md). For architectural background and the monorepo rationale, see [../doc/rest-api-architecture-decision.md](../doc/rest-api-architecture-decision.md).
