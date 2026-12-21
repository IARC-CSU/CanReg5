package fr.iarc.canreg.restapi;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Application Properties.
 */
@Getter
@Setter
@ConfigurationProperties()
public class AppProperties {
    /** The folder with the registry files (xml) */
    private String registryFilesFolder;

    /** The registry code. */
    private String registryCode;

    /** Path of the configuration file for the CanReg database. */
    private String dbConfigFilePath;

    /** Path of the configuration file for the CanReg holding database. */
    private String holdingDbConfigFilePath;

    /** Full path of the settings file. */
    private String settingsFilePath;

    /** Role(s) allowed to connect to Canreg for the rest api (comma-separated, default API) */
    private String role;

    /** Allow non-SUPERVISOR API users to create/edit population datasets in the main database. */
    private boolean populationWriteEnabled = false;

    /** Per-IP request limit per minute (0 to disable). */
    private int rateLimitRequestsPerMinute = 120;

    /** Upload dir for bulk import. */
    private String bulkUploadDir;

    /** Upload dir for bulk import reports. */
    private String bulkReportDir;

    /** Delete the content of the directory on startup. */
    private boolean bulkUploadDirDeleteOnStartup;

    /** Delete uploaded CSV/TSV files containing PHI after bulk import completes. */
    private boolean bulkUploadDeleteAfterImport = true;

    /** Maximum number of data rows allowed per bulk import file (0 to disable limit). */
    private int bulkImportMaxRows = 50_000;

}
