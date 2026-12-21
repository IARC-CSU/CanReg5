package fr.iarc.canreg.restapi.service;

import fr.iarc.canreg.restapi.AppProperties;
import fr.iarc.canreg.restapi.exception.ServerException;
import fr.iarc.canreg.restapi.model.BulkImportContext;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.UUID;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Service to handle the file storage.
 */
@Service
public class FileStorageService {

    private static final Logger LOGGER = LoggerFactory.getLogger(FileStorageService.class);
    private static final Set<PosixFilePermission> DIR_PERMISSIONS = PosixFilePermissions.fromString("rwx------");
    private static final Set<PosixFilePermission> FILE_PERMISSIONS = PosixFilePermissions.fromString("rw-------");

    private final Path fileStorageLocation;

    private final Path reportStorageLocation;

    /**
     * Constructor.
     * @param config appProperties
     */
    public FileStorageService(AppProperties config) {
        if (config.getBulkUploadDir() == null || config.getBulkUploadDir().isEmpty()) {
            config.setBulkUploadDir("target/upload");
        }
        if (config.getBulkReportDir() == null || config.getBulkReportDir().isEmpty()) {
            config.setBulkReportDir(System.getProperty("user.home") + "/.CanRegAPI/report");
        }
        this.fileStorageLocation = Paths.get(config.getBulkUploadDir())
                .toAbsolutePath().normalize();
        this.reportStorageLocation = Paths.get(config.getBulkReportDir()).toAbsolutePath().normalize();
        try {
            if(config.isBulkUploadDirDeleteOnStartup()) {
                FileUtils.deleteDirectory(this.fileStorageLocation.toFile());
                FileUtils.deleteDirectory(this.reportStorageLocation.toFile());
            }
            Files.createDirectories(this.fileStorageLocation);
            Files.createDirectories(this.reportStorageLocation);
            applyRestrictivePermissions(this.fileStorageLocation, true);
            applyRestrictivePermissions(this.reportStorageLocation, true);
        } catch (IOException e) {
            throw new ServerException("Creation of upload dir failed.", e);
        }
    }

    /**
     * Store a file in the upload dir.
     * @param multipartFile multipartFile
     * @param userId user id
     * @return file path
     */
    public BulkImportContext storeFile(MultipartFile multipartFile, String userId) {
        String originalFileName = checkInputFileName(multipartFile);
        String safeUserDir = sanitizeUserDirectory(userId);
        String storedFileName = UUID.randomUUID() + ".upload";

        try {
            Path userDir = this.fileStorageLocation.resolve(safeUserDir).toAbsolutePath().normalize();
            if (!userDir.startsWith(this.fileStorageLocation)) {
                throw new IllegalArgumentException("Invalid user directory");
            }
            Path targetLocation = userDir.resolve(storedFileName).toAbsolutePath().normalize();
            if (!targetLocation.startsWith(userDir)) {
                throw new IllegalArgumentException("Invalid upload target path");
            }
            Files.createDirectories(userDir);
            applyRestrictivePermissions(userDir, true);
            Files.copy(multipartFile.getInputStream(), targetLocation, StandardCopyOption.REPLACE_EXISTING);
            applyRestrictivePermissions(targetLocation, false);

            return new BulkImportContext(targetLocation, originalFileName);
        } catch (IOException ex) {
            throw new ServerException("Error while storing file " + storedFileName, ex);
        }
    }

    private String sanitizeUserDirectory(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("the user id is not set");
        }
        String sanitized = userId.replaceAll("[^A-Za-z0-9_-]", "_");
        if (sanitized.isEmpty() || ".".equals(sanitized) || "..".equals(sanitized)) {
            throw new IllegalArgumentException("Invalid user id");
        }
        return sanitized;
    }

    private String checkInputFileName(MultipartFile multipartFile) {
        if (multipartFile == null) {
            throw new IllegalArgumentException("the file is not set");
        }
        String rawName = multipartFile.getOriginalFilename();
        if (rawName == null || rawName.isBlank()) {
            throw new IllegalArgumentException("the file name is not set");
        }
        if (rawName.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("The filename contains invalid characters");
        }
        // Remove CR/LF control characters to prevent log/report injection
        String cleaned = rawName.replace('\r', ' ').replace('\n', ' ');
        // Normalize and reject traversal segments
        String normalized = StringUtils.cleanPath(cleaned);
        if (normalized.contains("..")) {
            throw new IllegalArgumentException("The filename contains invalid characters '..': "
                    + normalized);
        }
        // Strip any directory prefix across Unix and Windows separators
        int lastSlash = Math.max(normalized.lastIndexOf('/'), normalized.lastIndexOf('\\'));
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        if (baseName.isBlank() || ".".equals(baseName) || "..".equals(baseName)) {
            throw new IllegalArgumentException("The filename is invalid");
        }
        return baseName;
    }


    /**
     * Create a report file for uploaded csv file.
     * @param inputFilePath the path of the input file
     * @return file path
     */
    public Path createReportFile(Path inputFilePath, String userName) {
        String safeUserDir = sanitizeUserDirectory(userName);
        String inputBaseName = inputFilePath.getFileName().toString();
        int dotIndex = inputBaseName.lastIndexOf('.');
        String stem = dotIndex > 0 ? inputBaseName.substring(0, dotIndex) : inputBaseName;
        String reportFileName = "report-" + stem + ".log";

        Path userReportDir = this.reportStorageLocation.resolve(safeUserDir).toAbsolutePath().normalize();
        if (!userReportDir.startsWith(this.reportStorageLocation)) {
            throw new IllegalArgumentException("Invalid user report directory");
        }
        Path reportFileLocation = userReportDir.resolve(reportFileName).toAbsolutePath().normalize();
        if (!reportFileLocation.startsWith(userReportDir)) {
            throw new IllegalArgumentException("Invalid report target path");
        }
        try {
            Files.createDirectories(userReportDir);
            applyRestrictivePermissions(userReportDir, true);
            try (BufferedWriter writer = Files.newBufferedWriter(reportFileLocation, StandardCharsets.UTF_8)) {
                writer.write("File stored, waiting for import.");
            }
            applyRestrictivePermissions(reportFileLocation, false);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Error while creating the report file", e);
        }
        return reportFileLocation;
    }

    /**
     * Deletes a processed upload file inside {@code fileStorageLocation}, ignoring paths outside it.
     * @param inputFilePath path to delete
     */
    public void deleteUploadFileQuietly(Path inputFilePath) {
        if (inputFilePath == null) {
            return;
        }
        Path normalized = inputFilePath.toAbsolutePath().normalize();
        if (!normalized.startsWith(this.fileStorageLocation)) {
            LOGGER.warn("Refusing to delete file outside upload directory");
            return;
        }
        try {
            Files.deleteIfExists(normalized);
        } catch (IOException e) {
            LOGGER.warn("Failed to delete processed upload file {}: {}", normalized.getFileName(), e.getMessage());
        }
    }

    private void applyRestrictivePermissions(Path path, boolean isDirectory) {
        try {
            Files.setPosixFilePermissions(path, isDirectory ? DIR_PERMISSIONS : FILE_PERMISSIONS);
        } catch (UnsupportedOperationException e) {
            // Non-POSIX filesystem (e.g. Windows)
        } catch (IOException e) {
            LOGGER.warn("Could not apply restrictive permissions to {}: {}", path.getFileName(), e.getMessage());
        }
    }

}
