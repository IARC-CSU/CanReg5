/**
 * CanReg5 - a tool to input, store, check and analyse cancer registry data.
 * Copyright (C) 2008-2026  International Agency for Research on Cancer
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package canreg.client.management;

import canreg.common.Globals;
import canreg.server.database.CanRegDAO;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Manages the lifecycle of the optional standalone CanReg5 REST API JAR as a localhost-only
 * child process spawned from the CanReg5 desktop client.
 */
public class RestApiProcessManager {

    private static final Logger LOGGER = Logger.getLogger(RestApiProcessManager.class.getName());

    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 8080;
    public static final int DEFAULT_DERBY_PORT = 1528;

    public static final String PROP_REST_API_JAR = "canreg.restapi.jar";
    public static final String ENV_REST_API_JAR = "CANREG_REST_API_JAR";
    public static final String PROP_REST_API_PORT = "canreg.restapi.port";

    private static final Pattern API_JAR_PATTERN =
            Pattern.compile("(?i)^(canreg5[-_]?rest[-_]?api|canreg[-_]?api).*\\.jar$");

    private static final int MAX_LOG_LINES = 100;
    private static final long STARTUP_TIMEOUT_MS = 30_000L;
    private static final long DERBY_WAIT_TIMEOUT_MS = 5_000L;
    private static final long SHUTDOWN_GRACE_SECONDS = 5L;

    private Process process;
    private Path tempDbConfigFile;
    private int activePort = DEFAULT_PORT;
    private boolean shutdownHookRegistered = false;
    private final Deque<String> recentLogLines = new ArrayDeque<>();

    /**
     * Searches default locations for the optional standalone CanReg5 REST API JAR.
     */
    public static Optional<Path> findRestApiJar() {
        String explicit = firstNonBlank(
                System.getProperty(PROP_REST_API_JAR),
                System.getenv(ENV_REST_API_JAR)
        );
        return findRestApiJar(defaultSearchDirectories(), explicit);
    }

    /**
     * Returns the ordered list of directories scanned for the optional REST API JAR.
     */
    public static List<Path> defaultSearchDirectories() {
        Path cwd = Paths.get("").toAbsolutePath().normalize();
        List<Path> dirs = new ArrayList<>();
        dirs.add(cwd.resolve("rest-api"));
        dirs.add(cwd.resolve("rest-api").resolve("target"));
        dirs.add(Paths.get(Globals.CANREG_SERVER_FOLDER, "rest-api"));
        dirs.add(cwd);
        Path parent = cwd.getParent();
        if (parent != null) {
            dirs.add(parent.resolve("rest-api").resolve("target"));
        }
        return dirs;
    }

    /**
     * Locates a runnable REST API JAR, honoring {@code explicitPath} if supplied and falling back
     * to scanning {@code searchDirs} in order. Excludes sources, javadoc, plain, and original JARs.
     */
    public static Optional<Path> findRestApiJar(List<Path> searchDirs, String explicitPath) {
        if (explicitPath != null && !explicitPath.isBlank()) {
            Path p = Paths.get(explicitPath.trim());
            if (Files.isRegularFile(p)) {
                return Optional.of(p.toAbsolutePath().normalize());
            }
        }
        if (searchDirs == null) {
            return Optional.empty();
        }
        for (Path dir : searchDirs) {
            if (dir == null || !Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> stream = Files.list(dir)) {
                Optional<Path> match = stream
                        .filter(Files::isRegularFile)
                        .filter(p -> isRunnableApiJarName(p.getFileName().toString()))
                        .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
                        .findFirst();
                if (match.isPresent()) {
                    return match.map(p -> p.toAbsolutePath().normalize());
                }
            } catch (IOException ex) {
                LOGGER.log(Level.FINE, "Could not scan directory for REST API JAR: " + dir, ex);
            }
        }
        return Optional.empty();
    }

    private static boolean isRunnableApiJarName(String name) {
        if (name == null || !API_JAR_PATTERN.matcher(name).matches()) {
            return false;
        }
        String lower = name.toLowerCase();
        return !lower.endsWith("-sources.jar")
                && !lower.endsWith("-javadoc.jar")
                && !lower.endsWith("-plain.jar")
                && !lower.endsWith(".original");
    }

    /**
     * Creates a restrictive temporary DB properties file pointing to Derby Network Server on
     * {@code localhost:<derbyPort>} using CanReg5's bundled {@code dbConfiguration.properties}.
     */
    public static Path createTempDbConfigFile(int derbyPort) throws IOException {
        Properties baseProps = new Properties();
        try (InputStream in = CanRegDAO.class.getResourceAsStream(Globals.DATABASE_CONFIG)) {
            if (in != null) {
                baseProps.load(in);
            }
        }
        return createTempDbConfigFile(derbyPort, baseProps);
    }

    /**
     * Testable overload creating a temporary {@code 0600} DB properties file containing every key
     * required by {@link canreg.server.database.PoolConnection#DbDatasource(String, Properties)}.
     */
    public static Path createTempDbConfigFile(int derbyPort, Properties baseDbProps) throws IOException {
        Path tempFile = Files.createTempFile("canreg-restapi-db-", ".properties");
        restrictOwnerOnlyPermissions(tempFile);

        String user = baseDbProps != null ? baseDbProps.getProperty("user", "") : "";
        String password = baseDbProps != null ? baseDbProps.getProperty("password", "") : "";

        Properties clientProps = new Properties();
        clientProps.setProperty("dataSourceClassName", "org.apache.derby.jdbc.ClientDriver");
        clientProps.setProperty("derby.url", "jdbc:derby://localhost:" + derbyPort + "/");
        clientProps.setProperty("user", user);
        clientProps.setProperty("password", password);
        clientProps.setProperty("initialPoolSize", "0");
        clientProps.setProperty("maximumPoolSize", "20");
        clientProps.setProperty("maxIdleConnection", "5");
        clientProps.setProperty("connectionTimeout", "10000");
        clientProps.setProperty("maxLifetime", "1800000");
        clientProps.setProperty("schema", "APP");
        clientProps.setProperty("table", "PATIENT");

        try (OutputStream out = Files.newOutputStream(tempFile)) {
            clientProps.store(out, "Temporary CanReg5 REST API Derby Network Server configuration");
        }
        return tempFile;
    }

    private static void restrictOwnerOnlyPermissions(Path path) {
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            try {
                Set<PosixFilePermission> perms = EnumSet.of(
                        PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_WRITE
                );
                Files.setPosixFilePermissions(path, perms);
                return;
            } catch (IOException | UnsupportedOperationException ex) {
                LOGGER.log(Level.FINE, "Could not set POSIX 0600 permissions on " + path, ex);
            }
        }
        File file = path.toFile();
        file.setReadable(false, false);
        file.setReadable(true, true);
        file.setWritable(false, false);
        file.setWritable(true, true);
    }

    /**
     * Builds the command line to launch the standalone REST API JAR bound strictly to
     * {@code 127.0.0.1} with Swagger UI enabled, H2 console disabled, and main-DB population
     * writes disabled for non-supervisors.
     */
    public static List<String> buildCommand(
            Path javaExecutable,
            Path apiJar,
            String registryCode,
            Path registryFilesFolder,
            Path dbConfigFile,
            Path settingsFile,
            Path uploadDir,
            Path reportDir,
            int port) {

        List<String> cmd = new ArrayList<>();
        cmd.add(javaExecutable.toString());
        cmd.add("-Djava.awt.headless=true");
        cmd.add("-jar");
        cmd.add(apiJar.toString());
        cmd.add("--server.address=" + DEFAULT_HOST);
        cmd.add("--server.port=" + port);
        cmd.add("--registryCode=" + registryCode);
        cmd.add("--registryFilesFolder=" + registryFilesFolder.toAbsolutePath().normalize());
        cmd.add("--dbConfigFilePath=" + dbConfigFile.toAbsolutePath().normalize());
        if (settingsFile != null && Files.exists(settingsFile)) {
            cmd.add("--settingsFilePath=" + settingsFile.toAbsolutePath().normalize());
        }
        cmd.add("--bulkUploadDir=" + uploadDir.toAbsolutePath().normalize());
        cmd.add("--bulkReportDir=" + reportDir.toAbsolutePath().normalize());
        cmd.add("--bulkUploadDirDeleteOnStartup=false");
        cmd.add("--bulkUploadDeleteAfterImport=true");
        cmd.add("--springdoc.swagger-ui.enabled=true");
        cmd.add("--springdoc.api-docs.enabled=true");
        cmd.add("--spring.h2.console.enabled=false");
        cmd.add("--populationWriteEnabled=false");
        cmd.add("--role=API");
        return cmd;
    }

    /**
     * Resolves the current JVM's {@code java} binary.
     */
    public static Path currentJavaExecutable() {
        String javaHome = System.getProperty("java.home");
        boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
        String execName = isWindows ? "java.exe" : "java";
        if (javaHome != null && !javaHome.isBlank()) {
            Path candidate = Paths.get(javaHome, "bin", execName);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return Paths.get(execName);
    }

    /**
     * Starts the REST API child process on {@code 127.0.0.1:<port>} and waits until it accepts
     * connections.
     */
    public synchronized void start(
            String registryCode,
            Path registryFilesFolder,
            Path settingsFile,
            int port) throws IOException {

        if (isRunning()) {
            throw new IllegalStateException("REST API is already running on " + getBaseUrl());
        }

        Path apiJar = findRestApiJar().orElseThrow(() -> new FileNotFoundException(
                "Could not find CanReg5-RestAPI JAR. Place CanReg5-RestAPI-<version>.jar in one of:\n"
                        + formatSearchDirs()
        ));

        if (isPortReachable(DEFAULT_HOST, port, 250)) {
            throw new IOException("Port " + port + " on " + DEFAULT_HOST
                    + " is already in use. Stop the existing service or set -D"
                    + PROP_REST_API_PORT + "=<port>.");
        }

        if (!waitForPort(DEFAULT_HOST, DEFAULT_DERBY_PORT, DERBY_WAIT_TIMEOUT_MS)) {
            throw new IOException("Derby Network Server is not reachable on "
                    + DEFAULT_HOST + ":" + DEFAULT_DERBY_PORT + ".");
        }

        Path baseDir = Paths.get(Globals.CANREG_SERVER_FOLDER, "rest-api");
        Path uploadDir = baseDir.resolve("upload");
        Path reportDir = baseDir.resolve("report");
        Files.createDirectories(uploadDir);
        Files.createDirectories(reportDir);

        Path dbConfig = createTempDbConfigFile(DEFAULT_DERBY_PORT);
        List<String> command = buildCommand(
                currentJavaExecutable(),
                apiJar,
                registryCode,
                registryFilesFolder,
                dbConfig,
                settingsFile,
                uploadDir,
                reportDir,
                port
        );

        synchronized (recentLogLines) {
            recentLogLines.clear();
        }

        LOGGER.log(Level.INFO, "Starting CanReg5 REST API from {0} on {1}:{2}",
                new Object[]{apiJar, DEFAULT_HOST, port});

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        Process started;
        try {
            started = pb.start();
        } catch (IOException ex) {
            deleteQuietly(dbConfig);
            throw ex;
        }

        this.process = started;
        this.tempDbConfigFile = dbConfig;
        this.activePort = port;

        registerShutdownHookIfNeeded();
        startLogDrainer(started);

        long deadline = System.currentTimeMillis() + STARTUP_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            if (!started.isAlive()) {
                int exitCode = started.exitValue();
                cleanupAfterExit();
                throw new IOException("REST API process exited prematurely (code " + exitCode + ").\n"
                        + getRecentLogs());
            }
            if (isPortReachable(DEFAULT_HOST, port, 250)) {
                LOGGER.log(Level.INFO, "CanReg5 REST API is ready at {0}", getBaseUrl());
                return;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                stop();
                throw new IOException("Interrupted while waiting for REST API startup.", ie);
            }
        }

        String logs = getRecentLogs();
        stop();
        throw new IOException("REST API did not start listening on " + DEFAULT_HOST + ":" + port
                + " within " + (STARTUP_TIMEOUT_MS / 1000) + " seconds.\n" + logs);
    }

    /**
     * Stops the REST API child process cleanly and deletes the temporary DB config file.
     */
    public synchronized void stop() {
        Process p = this.process;
        if (p != null) {
            LOGGER.log(Level.INFO, "Stopping CanReg5 REST API process...");
            if (p.isAlive()) {
                p.destroy();
                try {
                    if (!p.waitFor(SHUTDOWN_GRACE_SECONDS, TimeUnit.SECONDS)) {
                        LOGGER.log(Level.WARNING, "REST API did not exit gracefully; forcing termination.");
                        p.destroyForcibly();
                        p.waitFor(SHUTDOWN_GRACE_SECONDS, TimeUnit.SECONDS);
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    p.destroyForcibly();
                }
            }
        }
        cleanupAfterExit();
    }

    private void cleanupAfterExit() {
        if (this.tempDbConfigFile != null) {
            deleteQuietly(this.tempDbConfigFile);
            this.tempDbConfigFile = null;
        }
        this.process = null;
    }

    public synchronized boolean isRunning() {
        if (process != null && process.isAlive()) {
            return true;
        }
        if (process != null && !process.isAlive()) {
            cleanupAfterExit();
        }
        return false;
    }

    public synchronized String getBaseUrl() {
        return "http://" + DEFAULT_HOST + ":" + activePort;
    }

    public synchronized String getSwaggerUrl() {
        return getBaseUrl() + "/swagger-ui/index.html";
    }

    public String getRecentLogs() {
        synchronized (recentLogLines) {
            return String.join("\n", recentLogLines);
        }
    }

    private void registerShutdownHookIfNeeded() {
        if (!shutdownHookRegistered) {
            shutdownHookRegistered = true;
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    stop();
                } catch (Exception ex) {
                    LOGGER.log(Level.WARNING, "Error stopping REST API during JVM shutdown.", ex);
                }
            }, "canreg-restapi-shutdown"));
        }
    }

    private void startLogDrainer(Process proc) {
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new java.io.InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    LOGGER.log(Level.INFO, "[REST API] {0}", line);
                    synchronized (recentLogLines) {
                        if (recentLogLines.size() >= MAX_LOG_LINES) {
                            recentLogLines.removeFirst();
                        }
                        recentLogLines.addLast(line);
                    }
                }
            } catch (IOException ex) {
                LOGGER.log(Level.FINE, "REST API log stream closed.", ex);
            }
        }, "canreg-restapi-log");
        thread.setDaemon(true);
        thread.start();
    }

    private static boolean waitForPort(String host, int port, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (isPortReachable(host, port, 250)) {
                return true;
            }
            try {
                Thread.sleep(150);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    private static boolean isPortReachable(String host, int port, int timeoutMs) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING, "Could not delete temporary file: " + path, ex);
        }
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        if (second != null && !second.isBlank()) {
            return second;
        }
        return null;
    }

    private static String formatSearchDirs() {
        StringBuilder sb = new StringBuilder();
        for (Path dir : defaultSearchDirectories()) {
            sb.append("  - ").append(dir).append('\n');
        }
        return sb.toString();
    }
}
