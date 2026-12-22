/**
 * CanReg5 - a tool to input, store, check and analyse cancer registry data.
 * Copyright (C) 2008-2015  International Agency for Research on Cancer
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
 *
 * @author Morten Johannes Ervik, CSU/IARC, ervikm@iarc.fr
 */
package canreg.common;

import canreg.server.*;
import java.net.MalformedURLException;
import java.rmi.AlreadyBoundException;
import java.rmi.Naming;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Starts the CanRegLogin Service.
 * @author ervikm Ervik
 */
public class ServerLauncher {

    private static final Logger LOGGER = Logger.getLogger(ServerLauncher.class.getName());

    /**
     * Parsed command-line options for headless CanReg5 server startup.
     */
    public record ServerOptions(
            String registryCode,
            String host,
            int port,
            boolean startDbServer,
            String dbPasswordFile,
            boolean helpRequested) {
    }

    /**
     * Parses command-line arguments for {@link ServerLauncher#main(String[])}.
     *
     * Supports {@code -r/--registry <code>} (or a single positional registry code),
     * {@code -H/--host <address>}, {@code -p/--port <port>}, {@code --start-db-server},
     * {@code --db-password-file <path>}, and {@code -h/--help}.
     */
    public static ServerOptions parseArgs(String[] args) {
        String registryCode = null;
        String host = Globals.DEFAULT_SERVER_ADDRESS;
        int port = Globals.DEFAULT_PORT;
        boolean startDbServer = false;
        String dbPasswordFile = null;
        boolean helpRequested = false;

        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "-h", "--help" -> helpRequested = true;
                    case "--start-db-server" -> startDbServer = true;
                    case "-r", "--registry" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing value for " + arg);
                        }
                        registryCode = args[++i];
                    }
                    case "-H", "--host" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing value for " + arg);
                        }
                        host = args[++i];
                    }
                    case "-p", "--port" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing value for " + arg);
                        }
                        String rawPort = args[++i];
                        try {
                            port = Integer.parseInt(rawPort);
                        } catch (NumberFormatException ex) {
                            throw new IllegalArgumentException("Invalid port number: " + rawPort, ex);
                        }
                        if (port < 1 || port > 65535) {
                            throw new IllegalArgumentException("Port out of range (1-65535): " + port);
                        }
                    }
                    case "--db-password-file" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing value for " + arg);
                        }
                        dbPasswordFile = args[++i];
                    }
                    default -> {
                        if (arg.startsWith("-")) {
                            throw new IllegalArgumentException("Unknown option: " + arg);
                        }
                        if (registryCode == null) {
                            registryCode = arg;
                        } else {
                            throw new IllegalArgumentException("Unexpected argument: " + arg);
                        }
                    }
                }
            }
        }

        return new ServerOptions(registryCode, host, port, startDbServer, dbPasswordFile, helpRequested);
    }

    /**
     * Starts the CanReg5 RMI server and returns the server handle, or {@code null} if already bound
     * or startup failed.
     *
     * @param systemURL host/address for the RMI registry binding
     * @param systemCode registry code
     * @param port RMI registry port
     * @return started {@link CanRegServerInterface}, or {@code null}
     * @throws AlreadyBoundException if already bound
     */
    public static CanRegServerInterface startServer(String systemURL, String systemCode, int port)
            throws AlreadyBoundException {
        CanRegServerInterface server = null;
        LOGGER.log(Level.INFO, "Starting CanReg5 server for registry {0} on rmi://{1}:{2}",
                new Object[]{systemCode, systemURL, port});
        System.setProperty("java.security.auth.login.config", Globals.LOGIN_FILENAME);
        System.setProperty("java.security.policy", Globals.POLICY_FILENAME);
        System.setProperty("java.rmi.server.useCodebaseOnly", "true");
        // try to create the registry if needed
        try {
            LocateRegistry.createRegistry(port);
        } catch (RemoteException ex) {
            // if it is already running with another server that's fine
            LOGGER.log(Level.WARNING, "RMI registry on port " + port + " may already be running.", ex);
        }

        try {
            String rmiAddress = "rmi://" + systemURL + ":" + port + "/CanRegLogin" + systemCode;

            // assume already bound
            boolean alreadyBound = true;

            try {
                // Check to see if service is already bound
                Naming.lookup(rmiAddress);
            } catch (NotBoundException ex) {
                alreadyBound = false;
            }

            if (!alreadyBound) {
                server = new CanRegServerImpl(systemCode, false);
                CanRegLoginInterface service = new CanRegLoginImpl(server);
                Naming.bind(rmiAddress, service);
                return server;
            } else {
                LOGGER.log(Level.WARNING, "Service already bound at {0}", rmiAddress);
                return null;
            }

        } catch (MalformedURLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            return null;
        } catch (AlreadyBoundException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            if (server != null) {
                try {
                    server.shutDownServer();
                } catch (RemoteException | SecurityException ex1) {
                    LOGGER.log(Level.SEVERE, null, ex1);
                }
            }
            return null;
        } catch (RemoteException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            return null;
        }
    }

    /**
     * @param systemURL host/address for the RMI registry binding
     * @param systemCode registry code
     * @param port RMI registry port
     * @return {@code true} if the server started and bound successfully
     * @throws AlreadyBoundException
     */
    public static boolean start(String systemURL, String systemCode, int port) throws AlreadyBoundException {
        return startServer(systemURL, systemCode, port) != null;
    }

    private static void printUsage(java.io.PrintStream out) {
        out.println("Usage: CanRegServer.sh [options] [REGISTRY_CODE]");
        out.println();
        out.println("Options:");
        out.println("  -r, --registry <code>       CanReg5 registry code (required)");
        out.println("  -H, --host <address>        RMI host/address (default: " + Globals.DEFAULT_SERVER_ADDRESS + ")");
        out.println("  -p, --port <port>           RMI port (default: " + Globals.DEFAULT_PORT + ")");
        out.println("      --start-db-server       Start Derby Network Server on localhost:1528");
        out.println("      --db-password-file <p>  Path to file containing encrypted DB boot password");
        out.println("  -h, --help                  Show this help message and exit");
    }

    /**
     * Headless CLI entrypoint for CanReg5 server.
     *
     * @param args command line arguments
     */
    public static void main(String[] args) {
        ServerOptions opts;
        try {
            opts = parseArgs(args);
        } catch (IllegalArgumentException ex) {
            System.err.println("Error: " + ex.getMessage());
            System.err.println();
            printUsage(System.err);
            System.exit(2);
            return;
        }

        if (opts.helpRequested()) {
            printUsage(System.out);
            return;
        }

        if (opts.registryCode() == null || opts.registryCode().isBlank()) {
            System.err.println("Error: Missing required registry code.");
            System.err.println();
            printUsage(System.err);
            System.exit(2);
            return;
        }

        if (opts.dbPasswordFile() != null && !opts.dbPasswordFile().isBlank()) {
            System.setProperty(HeadlessPasswordProvider.PROP_DB_PASSWORD_FILE, opts.dbPasswordFile());
        }

        try {
            CanRegServerInterface server = startServer(opts.host(), opts.registryCode(), opts.port());
            if (server == null) {
                LOGGER.log(Level.SEVERE, "Failed to start CanReg5 server for registry {0}.", opts.registryCode());
                System.exit(1);
                return;
            }

            if (opts.startDbServer()) {
                server.startNetworkDBServer();
            }

            String rmiAddress = "rmi://" + opts.host() + ":" + opts.port() + "/CanRegLogin" + opts.registryCode();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                LOGGER.log(Level.INFO, "Shutting down CanReg5 server for registry {0}...", opts.registryCode());
                try {
                    Naming.unbind(rmiAddress);
                } catch (NotBoundException ignored) {
                    // Already unbound
                } catch (Exception ex) {
                    LOGGER.log(Level.WARNING, "Failed to unbind RMI endpoint " + rmiAddress, ex);
                }
                try {
                    server.shutDownServer();
                } catch (Exception ex) {
                    LOGGER.log(Level.WARNING, "Error during CanReg5 server shutdown.", ex);
                }
                LOGGER.log(Level.INFO, "CanReg5 server shutdown complete.");
            }, "canreg-server-shutdown"));

            LOGGER.log(Level.INFO,
                    "CanReg5 server READY (registry={0}, rmi={1}, derbyNetworkServer={2})",
                    new Object[]{opts.registryCode(), rmiAddress, opts.startDbServer() ? "localhost:1528" : "disabled"});
        } catch (AlreadyBoundException | RemoteException ex) {
            LOGGER.log(Level.SEVERE, "CanReg5 server startup failed.", ex);
            System.exit(1);
        }
    }
}
