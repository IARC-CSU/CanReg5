# Architecture Decision: Keeping `CanReg5-RestAPI` Separate vs. Merging into `CanReg5`

**Status:** Discussion / Architecture Decision Record (ADR)  
**Date:** December 21, 2026  
**Scope:** `CanReg5` (`release/R46` / `develop` `5.00.47ALPHA1`) and `CanReg5-RestAPI`

---

## 1. Executive Summary & Recommendation

**Short answer: Separate the *runtime and deployment artifact*, not the *source lifecycle*.**

- **Do NOT** merge Spring Boot, Tomcat, Hibernate/JPA, and H2 directly into the standalone CanReg5 desktop installer.
- **Do NOT** leave `CanReg5-RestAPI` as an isolated repository that depends on a manually built, unpublished snapshot JAR (`fr.iarc:CanReg5:5.00.44h.restapi`).
- **Recommended path (Option 3):** Adopt a **shared-core / multi-module monorepo** (or, if you strongly prefer two repositories, automated versioned `canreg-core` publishing via GitHub Packages with cross-repo CI) that produces **two separate deliverables**:
  1. **Standalone CanReg5 Desktop Installer** — lean, offline-first, self-contained `jlink` Java 25 bundle with zero web-framework bloat or HTTP attack surface.
  2. **Standalone CanReg5 REST API Server** — headless Spring Boot service / Docker image built against the exact same `CanReg5` version, Derby driver, check rules, and schema logic.

---

## 2. Current State Analysis

Inspecting both repositories reveals why the current split is already showing real maintenance pain:

### What `CanReg5-RestAPI` currently is
- **Build & Stack:** Maven project targeting **Java 8**, built on:
  - `spring-boot-starter-parent` **`2.6.2`** *(end-of-life)*
  - `springfox-swagger2` / `springfox-swagger-ui` **`2.4.0`** *(end-of-life, incompatible with Spring Boot 3+ / Jakarta EE)*
  - `org.apache.derby:derbyclient` **`10.14.2.0`**
  - `org.bouncycastle:bcprov-jdk15on` **`1.64`**
  - `commons-csv` **`1.9.0`**, `commons-lang3` **`3.12.0`**
  - `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-boot-starter-security`, `spring-security-oauth2-client`
  - Embedded **H2** in-memory database (`jdbc:h2:mem:appDB`) for tracking async bulk import worker state (`BulkImportWorker`).
- **Dependency drift already visible:**
  - `pom.xml` depends on **`fr.iarc:CanReg5:5.00.44h.restapi`**, a custom JAR not published to Maven Central or GitHub Packages.
  - Meanwhile, `CanReg5` has moved to **`5.00.46BETA12`** (`release/R46`, Java 8) and **`5.00.47ALPHA1`** (`develop`, **Java 25 LTS**, **Derby `10.17.1.0`**, `Jackson 2.18.3`, `commons-csv 1.12.0`, `FlatLaf 3.5.4`).
  - Even minor Derby or XML/check changes (like the `MorphFam.txt` ICD-O-3.2 fix, `ResultSet` lifecycle fixes, or `Fellegi-Sunter` linkage settings) do not reach the REST API automatically.
- **Tight in-process coupling to CanReg5 internals:**
  - `AppConfiguration.java` instantiates `canreg.client.LocalSettings`, calls `canreg.common.Tools.setLocalSettings(...)`, constructs `SystemDescription`, `CanRegDAO`, and `CheckRecordService` directly in-process.
  - `HoldingDbHandler.java` calls `HoldingDbCommon.buildSystemDescriptionForHoldingDB(...)` and `CanRegServerImpl.getRegistryCodeForApiHolding(...)`, then opens and caches **one `CanRegDAO` per API user** in a `TreeMap` *(note: `TreeMap` is not thread-safe under concurrent API requests; `ConcurrentHashMap` should be used)*.
  - `CanregDbDetailService.java` authenticates against `canregDAO.getUserByUsername(...)` and checks `user.getUserRightLevel().name().equals(role)` (e.g., `role=ANALYST` in `application-local.properties`; the dedicated `REST-API` role noted in the README is still a `TODO`).
  - Requires **local filesystem access** to the registry XML, `dbConfigurationCanreg.properties`, and `settings.xml`, plus direct JDBC access to the Derby Network Server.
- **Current API surface (`readme.md`):**
  - Metadata: `GET /api/meta/system/{registryCode}`, `/api/meta/dictionary/{dictionaryId}`, `/api/meta/dictionary/all`
  - Holding DB & Population writes: `POST/PUT /api/patients`, `POST /api/tumour`, `PUT /api/tumours`, `POST /api/source`, `PUT /api/sources`, `POST/PUT /api/population`
  - Bulk CSV import & async workers: `POST /bulk/import/...`, `POST /bulk/importWithWorker/...`, `GET /api/worker/status/{id}`, `GET /api/worker/report/{id}`
  - Business `GET` endpoints are intentionally unimplemented for now to prevent accidental data leaks outside CanReg5.

### What `CanReg5` currently is
- **Standalone desktop-first tool** distributed primarily via NetBeans Ant (`build.xml` + `lib/`) and GitHub Actions self-contained installers (`CanReg5-Setup.exe`, `CanReg5-with-R-Setup.exe`, `CanReg5-macOS.dmg`, Linux zip).
- Heavily used in **offline / low-resource (LMIC) cancer registries** where installer size, simplicity, and minimal IT administration are critical.

---

## 3. Option 1: Keep Completely Separate Repositories & Deployments

Keep `CanReg5` and `CanReg5-RestAPI` as two independent Git repositories with separate builds, releases, and deployments.

### Pros
- **Lean desktop installers:** Standalone users never download Tomcat, Spring, Hibernate, H2, or Swagger dependencies.
- **Security isolation:** Web-framework CVEs (Spring, Tomcat, Jackson/Swagger advisories) only affect servers running the REST API, not offline desktop installations.
- **Clean server operations:** Easy to containerize (`Dockerfile`), run behind Nginx/Traefik with TLS, scale or restart independently, and manage via standard Maven/Spring Boot conventions.
- **Independent release cadence:** API-only bugfixes, auth changes, or Swagger tweaks can ship without rebuilding desktop installers or R bundles.
- **Clear team boundaries:** Server/integration developers can work in Spring Boot without needing NetBeans GUI forms or Swing context.

### Cons
- **Version & ABI drift (already happening):** The API is still pinned to `5.00.44h.restapi` and Derby `10.14.2.0` while CanReg5 is moving to `5.00.46` / `5.00.47ALPHA1` (Java 25 + Derby `10.17.1.0`).
- **Fragile internal coupling without a contract:** Because the API directly imports `CanRegDAO`, `LocalSettings` (from `canreg.client`), `Tools`, and `CanRegServerImpl`, any internal refactor in CanReg5 can silently break compilation or runtime behavior in the API.
- **Manual build friction:** Developers must manually build and `mvn install` a custom CanReg5 JAR whenever core checks, dictionary logic, or schema rules change.
- **Bypassed server state:** Opening separate `CanRegDAO` connections directly from the API process bypasses `CanRegServerImpl`'s in-memory record locks, caches, and any future server-side audit logging (`AUDIT_LOG`).
- **No joint CI:** PRs in `CanReg5` cannot automatically verify they didn't break `CanReg5-RestAPI`.

---

## 4. Option 2: Merge Directly into the Single CanReg5 Desktop Monolith

Pull the Spring Boot REST API source code and all its JARs directly into the main `CanReg5` Ant project (`src/` and `lib/`).

### Pros
- **Single codebase & single version:** Every check rule, `MorphFam.txt` update, Derby upgrade, and Java 25 change is instantly shared — zero version drift.
- **Unified CI & refactoring:** One test suite and IDE workspace; internal refactors update the API in the same commit.
- **Potential single-process server:** If embedded directly inside `CanRegServerImpl`, the API could share the exact same DAO pool, record locks, user session model, and audit trail.

### Cons
- **Heavy desktop bloat:** Bundling Spring Boot + embedded Tomcat + Spring Data JPA/Hibernate + H2 + Spring Security + OpenAPI adds roughly **40–60 MB** of JARs to every standalone desktop installer — directly hurting offline/LMIC downloads and `jlink` bundle size.
- **Unnecessary CVE churn for offline users:** Every Spring or Tomcat security advisory forces a full desktop CanReg5 release even for registries that never enable the API.
- **Ant `lib/` dependency hell:** Spring Boot relies on transitive dependency management (BOMs) and auto-configuration that map poorly onto NetBeans Ant's flat `lib/` directory.
- **Poor deployment fit:** Server admins would have to deploy a Swing desktop package just to run a headless API container on Linux.
- **Increased attack surface & accidental exposure:** Shipping an HTTP server inside the core desktop executable requires careful opt-in defaults and firewall guidance.

> **Note on a lightweight embedded alternative:** If you ever wanted a tiny opt-in HTTP endpoint *inside* `CanRegServerImpl` itself (for example, local automation or a single-machine bridge), using the JDK 25 built-in `HttpServer` (or a minimal library like Javalin) plus the **already-bundled `Jackson 2.18.3`** would avoid Spring/Hibernate bloat — though you would have to build auth, OpenAPI docs, and async job queues yourself instead of reusing Spring Security/Springdoc.

---

## 5. Option 3 (Recommended): Shared Core / Multi-Module Monorepo with Separate Deliverables

Keep the **runtime artifacts completely separate**, while bringing the **source lifecycle and CI together** around a clean core boundary.

```mermaid
flowchart LR
    Core["canreg-core\n(Models, XML/Schema, Checks,\nConverters, Lookup Tables, Derby DAO)"]
    Desktop["canreg-desktop\n(Swing UI, R Table Builder,\njlink Installers: Win/macOS/Linux)"]
    Server["CanRegServer\n(RMI Server & Derby Host)"]
    Api["canreg-rest-api\n(Spring Boot, OpenAPI, Security,\nDocker / Headless Server JAR)"]
    Clients["Hospital / Lab E-Reporting\n& FHIR / Automation Clients"]

    Core --> Desktop
    Core --> Server
    Core --> Api
    Clients -->|"HTTPS / JSON / CSV"| Api
    Api -->|"RMI / Holding DB"| Server
    Desktop -->|"RMI / Embedded DB"| Server
```

### How this can be structured

- **Option 3A — Multi-module Monorepo (Strongest long-term):**
  Move `CanReg5-RestAPI` into a subdirectory (e.g., `rest-api/`) in the `CanReg5` repository, with its own `pom.xml` (or alongside a gradual Maven/Gradle migration). GitHub Actions builds and tests **both** artifacts on every release tag:
  - `CanReg5-Setup.exe` / `CanReg5-macOS.dmg` / `CanReg5-Linux.zip` *(no Spring/Tomcat inside)*
  - `canreg-rest-api-<version>.jar` + `ghcr.io/iarc-csu/canreg5-rest-api:<version>` Docker image *(headless server only)*
- **Option 3B — Two Repos, Automated Contract (Lowest short-term disruption):**
  Keep `CanReg5-RestAPI` in its own repo, **but** stop using manual `5.00.44h.restapi` JARs:
  1. Have `CanReg5`'s GitHub Actions publish a headless `canreg-core` (or `CanReg.jar` with a Maven `pom.xml`) to **GitHub Packages** on every release/beta/alpha tag.
  2. Point `CanReg5-RestAPI/pom.xml` at that published artifact with **aligned versions** (e.g., `5.00.47ALPHA1`).
  3. Add a `workflow_dispatch` / CI smoke check triggering `CanReg5-RestAPI` builds when `CanReg5` cuts a release.

### Comparison Matrix

| Criterion | Option 1: Isolated Repos (Current) | Option 2: Single Monolith | Option 3: Shared Core + Separate Artifacts |
| :--- | :--- | :--- | :--- |
| **Desktop installer size** | Lean | Bloated (+40–60 MB) | **Lean** |
| **Server / Docker operability** | Good | Poor | **Excellent** |
| **Version / rule drift** | High *(already at `5.00.44h`)* | None | **None (3A) / Low (3B)** |
| **Desktop CVE isolation** | Excellent | Poor | **Excellent** |
| **Build complexity (Ant vs Maven)** | Low per repo, high manual glue | Very high (Spring in Ant `lib/`) | Moderate (clean module split) |
| **Shared locks / `AUDIT_LOG`** | Bypassed today | Easy | **Clean once routed via Server/API** |
| **Readiness for FHIR R4 / EHDS** | Fragmented | Heavy desktop | **Strong** |

---

## 6. Strategic Considerations & Modernization Roadmap

Regardless of whether you choose **Option 3A** (monorepo) or **Option 3B** (two repos + GitHub Packages), four technical issues in `CanReg5-RestAPI` should be addressed before deploying it broadly alongside CanReg5 `5.00.46` / `5.00.47`:

1. **Modernize the REST API stack for Java 25:**
   - Upgrade Spring Boot `2.6.2` → **Spring Boot 3.4+/3.5+ (or 4.x)** on **Java 25 LTS** (Jakarta EE namespace).
   - Replace EOL `springfox-swagger2 2.4.0` → **`springdoc-openapi`**.
   - Upgrade `derbyclient 10.14.2.0` → **`10.17.1.0`** to match `develop` (`5.00.47ALPHA1`). *(Derby 10.14 client cannot safely talk to a 10.17 server without testing/alignment.)*
   - Upgrade or remove `bcprov-jdk15on 1.64` where standard Java 25 `java.security` / `javax.crypto` suffices.
   - Replace `new TreeMap<>()` in `HoldingDbHandler` with `ConcurrentHashMap<>()` for thread safety.
2. **Finish the security model:**
   - Complete the dedicated **`REST-API`** user role in CanReg5 so API service accounts cannot log into the Swing desktop client (and normal registrars cannot be used as API credentials).
   - Replace or supplement Basic Auth with scoped API keys / OAuth2 tokens for hospital/laboratory e-reporting over HTTPS.
3. **Eliminate direct `LocalSettings` / `CanRegDAO` coupling:**
   - Move `CanRegDAO` creation and Holding DB operations behind a clean server interface (either calling `CanRegServerImpl` over RMI/internal service layer, or running as a dedicated headless server companion). That guarantees **record locks, validation checks, and the planned EHDS immutable `AUDIT_LOG`** are enforced consistently for both desktop and API writes.
4. **Align with the HL7 FHIR R4 / OMOP / EHDS Roadmap:**
   - The REST API's existing Holding DB ingestion pipeline (`POST /api/patients`, `/api/tumour`, `/api/source`, `/bulk/import`) is the **exact right home** for future **HL7 FHIR R4 (`mCODE` / HL7 Europe Cancer IG)** e-reporting endpoints (e.g., `POST /api/fhir/Bundle`), keeping hospital-facing HTTP ingestion cleanly separated from the desktop registrar GUI.

### Recommended Phased Plan
1. **Short term (Low risk):** Keep the two runtime artifacts separate. Pick **Option 3B** immediately if you want fast progress: publish `CanReg5` core JAR to GitHub Packages from `.github/workflows/release.yml` and remove the manual `5.00.44h.restapi` dependency.
2. **Medium term (`5.00.47` series):** Upgrade `CanReg5-RestAPI` to **Java 25 + Spring Boot 3.x + Springdoc + Derby 10.17**, add the dedicated `REST-API` role, fix `HoldingDbHandler` thread safety, and ship a `Dockerfile` + systemd/compose guide for registry servers.
3. **Long term (`5.00.47+` / EHDS):** Consider moving `CanReg5-RestAPI` into a `rest-api/` module inside the `CanReg5` monorepo (**Option 3A**) as part of aligning the `canreg-core` boundary with FHIR R4 inbound e-reporting, OMOP CDM v5.4 export, and `AUDIT_LOG` governance.

---

## References
- `CanReg5-RestAPI/pom.xml`, `readme.md`, `src/main/java/fr/iarc/canreg/restapi/configuration/AppConfiguration.java`, `service/HoldingDbHandler.java`, `security/service/CanregDbDetailService.java`
- `CanReg5`: `doc/java25-migration.md`, `src/canreg/server/CanRegServerImpl.java`, `src/canreg/common/database/HoldingDbCommon.java`, `src/canreg/common/checks/CheckRecordService.java`

---

## Implementation Status (Updated Dec 21, 2026)

- **Phase 1 (`develop` `86104a2f`):** Modernized `pom.xml` (`5.00.47ALPHA1`, Java 25, GitHub Packages `<distributionManagement>`), automated `mvn deploy:deploy-file` in `.github/workflows/release.yml`, and enforced server-side rejection of `UserRightLevels.API` desktop logins in `CanRegLoginModule` (+ `CanRegLoginModuleApiRoleTest`).
- **Phase 2 (`CanReg5-RestAPI` `develop` `5f1d460`):** Upgraded to Java 25, Spring Boot `3.5.16`, `springdoc-openapi 2.8.17`, Derby `10.17.1.0`, Lombok `1.18.48`, `ConcurrentHashMap` in `HoldingDbHandler`, `role=API` default, fixed `bulkReportDir` NPE, added `Dockerfile` (`eclipse-temurin:25-jre-alpine`), and verified `55/55` tests passing + fat JAR build.
- **Phase 3 (`feature/rest-api-monorepo`):**
  - Added immutable append-only `APP.AUDIT_LOG` table (`AuditLogEntry`, `QueryGenerator`, `CanRegDAO` with lazy auto-migration + `AuditLogTest`).
  - Imported `CanReg5-RestAPI` into `CanReg5/rest-api/` while keeping desktop `lib/` / `jlink` installers 100% Spring-free.
  - Decoupled optional `LocalSettings` in `AppConfiguration` for headless server runs and wired `AuditLogService` into `DataService` (+ `AuditLogServiceTest`).
  - Added joint CI workflow (`.github/workflows/rest-api-ci.yml`) and attached the separate headless `CanReg5-RestAPI-<version>.jar` to `.github/workflows/release.yml`.
