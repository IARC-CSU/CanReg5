/**
 * CanReg5 - a tool to input, store, check and analyse cancer registry data.
 * Copyright (C) 2008-2020 International Agency for Research on Cancer
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <http://www.gnu.org/licenses/>.
 *
 * @author Morten Johannes Ervik, CSU/IARC, ervikm@iarc.fr
 */
package canreg.server.database;

import canreg.common.Tools;
import canreg.common.database.User;
import canreg.common.database.AuditLogEntry;
import canreg.common.database.Patient;
import canreg.common.database.PopulationDatasetsEntry;
import canreg.common.database.Tumour;
import canreg.common.database.PopulationDataset;
import canreg.common.database.Source;
import canreg.common.database.NameSexRecord;
import canreg.common.database.Dictionary;
import canreg.common.database.DictionaryEntry;
import canreg.common.database.AgeGroupStructure;
import canreg.common.database.DatabaseRecord;
import canreg.common.DatabaseDictionaryListElement;
import canreg.common.DatabaseFilter;
import canreg.common.DatabaseVariablesListElement;
import canreg.common.GlobalToolBox;
import canreg.common.Globals;
import canreg.common.cachingtableapi.DistributedTableDataSource;
import canreg.common.cachingtableapi.DistributedTableDescription;
import canreg.common.cachingtableapi.DistributedTableDescriptionException;
import canreg.server.DatabaseStats;
import org.w3c.dom.Document;

import javax.sql.DataSource;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.rmi.RemoteException;
import java.sql.*;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 *
 * @author ervikm (based on code by John O'Conner)
 */
public class CanRegDAO {

    private static final Logger LOGGER = Logger.getLogger(CanRegDAO.class.getName());
    private static final boolean DEBUG = false;
    private static final String BOOT_PASSWORD = "bootPassword";
    private static final String SHUT_DOWN = "shutdown";
    private static final String PAPER_31_PDF = "http://www.who.int/healthinfo/paper31.pdf";

    private final DatabaseVariablesListElement[] variables;
    private final Map<String, DatabaseVariablesListElement[]> tableVariablesMap;
    private final Map<String, PreparedStatement> statementCache = new HashMap<String, PreparedStatement>();
    private final boolean isAdHocDB;
    private String lastAllocatedPatientID = null;
    StringBuilder counterStringBuilder = new StringBuilder();
    StringBuilder getterStringBuilder = new StringBuilder();
    StringBuilder filterStringBuilder = new StringBuilder();

    /**
     * The dataSource is used only for access to a remote database (localhost and port), <br>
     * on a Canreg server with the database server started (NetworkServerControl), <br>
     * and with multiple connections (pool).<br>
     * <br>
     * It must remain null on Canreg5 Server
     * = use the unique connection dbConnection on the server.<br>
     * (an embedded connection must be unique and connot be handled in a pool,
     * and a remote connection cannot work if the NetworkServerControl is not started automatically)
     */
    private DataSource dbDatasource;

    /**
     * Constructor for local dao on Canreg server.
     *
     * @param registryCode registry code
     * @param doc          doc
     * @param holding      true if holding db
     */
    public CanRegDAO(String registryCode, Document doc, boolean holding) {
        this(registryCode, doc, holding, false);
    }

    /**
     * Constructor for local dao on Canreg server.
     *
     * @param registryCode registry code
     * @param doc          doc
     * @param holding      true if holding db
     * @param isAdHocDB    true if ad-hoc db
     */
    public CanRegDAO(String registryCode, Document doc, boolean holding, boolean isAdHocDB) {
        this(doc, registryCode, holding, isAdHocDB);
        setDBSystemDir();
        dbProperties = loadDBProperties();
        if (!dbExists()) {
            createDatabase();
            tableOfDictionariesFilled = false;
            tableOfPopulationDataSets = false;
        }
        // In this local mode, dbDatasource must be null
        dbDatasource = null;
    }

    /**
     * Constructor for a remote dao.
     *
     * @param registryCode       registry code
     * @param doc                doc
     * @param databaseProperties database properties with user, password, bootPassword if required, pool properties...
     */
    public CanRegDAO(String registryCode, Document doc, Properties databaseProperties) {
        this(doc, registryCode, false, false);
        dbProperties = databaseProperties;
        this.bootPassword = databaseProperties.getProperty(BOOT_PASSWORD);
        // Initialize the datasource
        initDataSource(databaseProperties);
    }

    /**
     * Constructor
     *
     * @param doc          doc
     * @param registryCode registry code
     * @param holding      true if holding db
     * @param isAdHocDB    true if ad-hoc db
     */
    private CanRegDAO(Document doc, String registryCode, boolean holding, boolean isAdHocDB) {
        this.doc = doc;
        this.isAdHocDB = isAdHocDB;

        this.registryCode = registryCode;

        globalToolBox = new GlobalToolBox(doc);

        variables = globalToolBox.getVariables();

        Map<String, List<DatabaseVariablesListElement>> tempMap = new HashMap<String, List<DatabaseVariablesListElement>>();
        for (DatabaseVariablesListElement variable : variables) {
            String tableNameDB = variable.getDatabaseTableName().toUpperCase();
            List<DatabaseVariablesListElement> list = tempMap.get(tableNameDB);
            if (list == null) {
                list = new ArrayList<DatabaseVariablesListElement>();
                tempMap.put(tableNameDB, list);
            }
            list.add(variable);
        }
        tableVariablesMap = new HashMap<String, DatabaseVariablesListElement[]>();
        for (Map.Entry<String, List<DatabaseVariablesListElement>> entry : tempMap.entrySet()) {
            tableVariablesMap.put(entry.getKey(), entry.getValue().toArray(new DatabaseVariablesListElement[entry.getValue().size()]));
        }

        distributedDataSources = new LinkedHashMap<String, DistributedTableDataSource>();
        activeStatements = new LinkedHashMap<String, Statement>();
        dictionaryMap = buildDictionaryMap(doc);

        locksMap = new TreeMap<String, Set<Integer>>();

        debugOut(canreg.server.xml.Tools.getTextContent(
                new String[]{ns + "canreg", ns + "general", ns + "registry_name"}, doc));

        patientIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(
                Globals.StandardVariableNames.PatientID.toString()).getDatabaseVariableName();
        patientRecordIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(
                Globals.StandardVariableNames.PatientRecordID.toString()).getDatabaseVariableName();

        tumourIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(
                Globals.StandardVariableNames.TumourID.toString()).getDatabaseVariableName();

        sourceRecordIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(
                Globals.StandardVariableNames.SourceRecordID.toString()).getDatabaseVariableName();

        // Prepare the SQL strings
        strSavePatient = QueryGenerator.strSavePatient(doc);
        strSaveTumour = QueryGenerator.strSaveTumour(doc);
        strSaveSource = QueryGenerator.strSaveSource(doc);
        strEditPatient = QueryGenerator.strEditPatient(doc);
        strEditTumour = QueryGenerator.strEditTumour(doc);
        strEditSource = QueryGenerator.strEditSource(doc);
        strSaveDictionary = QueryGenerator.strSaveDictionary();
        strSaveDictionaryEntry = QueryGenerator.strSaveDictionaryEntry();
        strSavePopoulationDataset = QueryGenerator.strSavePopoulationDataset();
        strSavePopoulationDatasetsEntry = QueryGenerator.strSavePopoulationDatasetsEntry();
        strSaveNameSexRecord = QueryGenerator.strSaveNameSexEntry();
        strDeleteNameSexRecord = QueryGenerator.strDeleteNameSexEntry();
        strGetPatientsAndTumours = QueryGenerator.strGetPatientsAndTumours(globalToolBox);
        strGetSourcesAndTumours = QueryGenerator.strGetSourcesAndTumours(globalToolBox);
        strCountPatientsAndTumours = QueryGenerator.strCountPatientsAndTumours(globalToolBox);
        strCountSourcesAndTumours = QueryGenerator.strCountSourcesAndTumours(globalToolBox);
        strGetSourcesAndTumoursAndPatients = QueryGenerator.strGetRecordsAllTables(globalToolBox);
        strCountSourcesAndTumoursAndPatients = QueryGenerator.strCountRecordsAllTables(globalToolBox);
        strGetHighestPatientID = QueryGenerator.strGetHighestPatientID(globalToolBox);
        strGetHighestTumourID = QueryGenerator.strGetHighestTumourID(globalToolBox);
        strGetHighestPatientRecordID = QueryGenerator.strGetHighestPatientRecordID(globalToolBox);
        strGetHighestSourceRecordID = QueryGenerator.strGetHighestSourceRecordID(globalToolBox);
        strMaxNumberOfSourcesPerTumourRecord = QueryGenerator.strMaxNumberOfSourcesPerTumourRecord(globalToolBox);
        strCountPatientByRegistryNumber = QueryGenerator.strCountPatientByRegistryNumber(patientIDVariableName);
        strCountPatientByRecordID = QueryGenerator.strCountPatientByRecordID(patientRecordIDVariableName);
        strCountTumourByTumourID = QueryGenerator.strCountTumourByTumourID(Globals.StandardVariableNames.TumourID.toString());
        strCountSourceByRecordID = QueryGenerator.strCountSourceByRecordID(Globals.StandardVariableNames.SourceRecordID.toString());
        /* We don't use tumour record ID...
         strGetHighestTumourRecordID = QueryGenerator.strGetHighestTumourRecordID(globalToolBox);
         */
    }

    /**
     * Wrap the unique connection.<br>
     * See DbConnectionWrapper
     *
     * @param connection new connection
     * @return DbConnectionWrapper
     */
    private DbConnectionWrapper wrapUniqueConnection(Connection connection) {
        return new DbConnectionWrapper(connection);
    }

    /**
     * Open the unique connection (embedded) and sets dbConnection.
     *
     * @param dbUrl database url
     * @throws SQLException SQLException
     */
    private void openUniqueConnection(String dbUrl) throws SQLException {
        dbConnection = wrapUniqueConnection(DriverManager.getConnection(dbUrl, dbProperties));
    }

    /**
     * Get the connection from the dataSource
     *
     * @return a connection
     * @throws SQLException SQLException
     */
    public Connection getDbConnection() throws SQLException {
        if (dbDatasource == null) {
            // Unique embedded connection on Canreg server
            return dbConnection;
        }
        // create a new connection for a remote access
        return dbDatasource.getConnection();
    }

    /**
     * Retrieve or create a cached PreparedStatement for the current connection.
     *
     * @param connection the database connection
     * @param sql the SQL string to prepare
     * @param returnGeneratedKeys whether generated keys should be returned
     * @return the prepared statement
     * @throws SQLException if a database access error occurs
     */
    public synchronized PreparedStatement getCachedPreparedStatement(Connection connection, String sql, boolean returnGeneratedKeys) throws SQLException {
        if (dbDatasource != null) {
            return returnGeneratedKeys ? connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)
                    : connection.prepareStatement(sql);
        }
        String key = (returnGeneratedKeys ? "GK:" : "NO:") + sql;
        PreparedStatement stmt = statementCache.get(key);
        if (stmt == null || stmt.isClosed()) {
            stmt = returnGeneratedKeys ? connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)
                    : connection.prepareStatement(sql);
            statementCache.put(key, stmt);
        }
        return stmt;
    }

    /**
     * Invalidate and close a cached PreparedStatement if an error occurs.
     *
     * @param sql the SQL query
     * @param returnGeneratedKeys whether generated keys were requested
     */
    public synchronized void invalidatePreparedStatement(String sql, boolean returnGeneratedKeys) {
        String key = (returnGeneratedKeys ? "GK:" : "NO:") + sql;
        PreparedStatement stmt = statementCache.remove(key);
        if (stmt != null) {
            try {
                if (!stmt.isClosed()) {
                    stmt.close();
                }
            } catch (SQLException ignore) {
            }
        }
    }

    /**
     * Clear all cached PreparedStatements and reset cached sequence counters.
     */
    public synchronized void clearStatementCache() {
        for (PreparedStatement stmt : statementCache.values()) {
            if (stmt != null) {
                try {
                    if (!stmt.isClosed()) {
                        stmt.close();
                    }
                } catch (SQLException ignore) {
                }
            }
        }
        statementCache.clear();
        lastAllocatedPatientID = null;
    }

    /**
     * Formats the initial PatientRecordID for a brand new PatientID (patientID + "0...01")
     * without requiring a full-table query against APP.PATIENT.
     *
     * @param patientID the patient ID
     * @return formatted initial patient record ID
     */
    public String formatInitialPatientRecordID(String patientID) {
        String patientRecordID = patientID;
        int patientRecordIDlength = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientRecordID.toString()).getVariableLength();
        while (patientRecordID.length() < patientRecordIDlength - 1) {
            patientRecordID += "0";
        }
        if (patientRecordID.length() == patientRecordIDlength - 1) {
            patientRecordID += "1";
        }
        return patientRecordID;
    }

    /**
     * Create a datasource with a connection pool FOR REMOTE ACCESS only.<br>
     * The Connection pool allows handling simultaneous multiple connection from the server to the database
     * each connection is treated separately.
     *
     * @param databaseProperties database properties with user, password, bootPassword if required, pool properties...
     * @return a data source
     */
    public DataSource initDataSource(Properties databaseProperties) {
        String dbUrl = getDatabaseUrl();
        dbDatasource = PoolConnection.DbDatasource(dbUrl, databaseProperties);
        LOGGER.log(Level.INFO, String.format("DataSource created\n %s", databaseProperties.toString()));
        return dbDatasource;
    }

    public synchronized Map<Integer, Dictionary> getDictionary() {
        ResultSet results;

        // rebuild dictionary map
        dictionaryMap = buildDictionaryMap(doc);

        try (Connection connection = getDbConnection();
             Statement queryStatement = connection.createStatement()) {
            results = queryStatement.executeQuery("SELECT * FROM APP.DICTIONARY ORDER BY ID");
            while (results.next()) {
                int id = results.getInt(1);
                Integer dictionary = results.getInt(2);
                String code = results.getString(3);
                String desc = results.getString(4);
                Dictionary dic = dictionaryMap.get(dictionary);
                if (dic == null) {
                    dic = new Dictionary();
                }
                dictionaryMap.put(dictionary, dic);
                dic.addDictionaryEntry(code, new DictionaryEntry(id, code, desc));
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return dictionaryMap;
    }

    public synchronized Map<String, Integer> getNameSexTables() {
        Map<String, Integer> nameSexMap = new LinkedHashMap<>();

        try (Connection connection = getDbConnection();
             Statement queryStatement = connection.createStatement()) {
            String strGetNameSexRecords = "SELECT * FROM APP.NAMESEX ";
            ResultSet results = queryStatement.executeQuery(strGetNameSexRecords);
            while (results.next()) {
                int id = results.getInt(1);
                String name = results.getString(2);
                Integer sex = results.getInt(3);
                nameSexMap.put(name, sex);
            }

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return nameSexMap;
    }

    public synchronized String getSystemPropery(String lookup) {
        String value = null;
        String query = "SELECT * FROM " + Globals.SCHEMA_NAME + ".SYSTEM WHERE LOOKUP = '" + lookup + "'";

        try (Connection connection = getDbConnection();
             Statement queryStatement = connection.createStatement()) {
            ResultSet results = queryStatement.executeQuery(query);
            while (results.next()) {
                value = results.getString(3);
                debugOut(query);
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        return value;
    }

    public synchronized void setSystemPropery(String lookup, String value) {
        try (Connection connection = getDbConnection();
             Statement queryStatement = connection.createStatement()) {
            String query = "DELETE FROM " + Globals.SCHEMA_NAME + ".SYSTEM WHERE LOOKUP = '" + lookup + "'";
            queryStatement.execute(query);
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        try (Connection connection = getDbConnection();
             Statement queryStatement = connection.createStatement()) {
            String query = "INSERT INTO " + Globals.SCHEMA_NAME + ".SYSTEM (LOOKUP, VALUE) VALUES ('" + lookup + "', '" + value + "')";
            queryStatement.execute(query);
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
    }

    public synchronized int saveUser(User user) {
        int id = user.getID();

        if (id > -1) {
            // edit user
            id = editUser(user);
        } else {
            // save new user
            id = saveNewUser(user);
        }
        return id;
    }

    private synchronized int editUser(User user) {
        int id = user.getID();
        ResultSet results;
        try (Connection connection = getDbConnection();
             PreparedStatement stmtEditUser = connection.prepareStatement(QueryGenerator.strEditUser())) {
            stmtEditUser.clearParameters();
            stmtEditUser.setString(1, user.getUserName());
            stmtEditUser.setString(2, new String(user.getPassword()));
            stmtEditUser.setInt(3, user.getUserRightLevelIndex());
            stmtEditUser.setString(4, user.getEmail());
            stmtEditUser.setString(5, user.getRealName());
            stmtEditUser.setInt(6, id);

            int rowCount = stmtEditUser.executeUpdate();

            results = stmtEditUser.getResultSet();
            if (results != null) {
                if (results.next()) {
                    id = results.getInt(1);
                }
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        return id;
    }

    private synchronized int saveNewUser(User user) {
        int id = -1;
        ResultSet results;
        try (Connection connection = getDbConnection();
             PreparedStatement stmtSaveNewUser = connection.prepareStatement(QueryGenerator.strSaveUser())) {
            stmtSaveNewUser.clearParameters();
            stmtSaveNewUser.setString(1, user.getUserName());
            stmtSaveNewUser.setString(2, new String(user.getPassword()));
            stmtSaveNewUser.setInt(3, user.getUserRightLevelIndex());
            stmtSaveNewUser.setString(4, user.getEmail());
            stmtSaveNewUser.setString(5, user.getRealName());
            int rowCount = stmtSaveNewUser.executeUpdate();
            results = stmtSaveNewUser.getResultSet();
            if (results != null && results.next()) {
                id = results.getInt(1);
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        return id;
    }

    public synchronized Map<String, User> getUsers() {
        Map<String, User> usersMap = new LinkedHashMap<>();
        try (Connection connection = getDbConnection();
             Statement queryStatement = connection.createStatement()) {
            ResultSet results = queryStatement.executeQuery("SELECT * FROM APP.USERS");
            while (results.next()) {
                User user = buildUserFromResultSet(results);
                usersMap.put(user.getUserName(), user);
            }

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return usersMap;
    }

    /**
     * Get a user by userName
     *
     * @param userName the user name
     * @return the User if found, else null
     */
    public synchronized User getUserByUsername(String userName) {
        User user = null;
        try (Connection connection = getDbConnection();
             PreparedStatement stmtGetUser = connection.prepareStatement(STR_GET_USER_BY_USER_NAME)
        ) {
            stmtGetUser.clearParameters();
            stmtGetUser.setString(1, userName);
            ResultSet results = stmtGetUser.executeQuery();
            // Read only the first result
            if (results.next()) {
                user = buildUserFromResultSet(results);
            }

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return user;
    }

    private User buildUserFromResultSet(ResultSet results) throws SQLException {
        int id = results.getInt(1);
        String username = results.getString(2);
        String password = results.getString(3);
        int userLevelIndex = results.getInt(4);
        String email = results.getString(5);
        String realName = results.getString(6);

        User user = new User();
        user.setID(id);
        user.setUserName(username);
        user.setPassword(password.toCharArray());
        user.setUserRightLevelIndex(userLevelIndex);
        user.setEmail(email);
        user.setRealName(realName);
        return user;
    }


    public synchronized Map<Integer, PopulationDataset> getPopulationDatasets() {
        Map<Integer, PopulationDataset> populationDatasetMap = new LinkedHashMap<>();

        try (Connection connection = getDbConnection();
             Statement queryStatement = connection.createStatement()) {
            String strGetPopulationDatasets = "SELECT * FROM APP.PDSETS ";
            ResultSet results = queryStatement.executeQuery(strGetPopulationDatasets);
            while (results.next()) {
                int id = results.getInt(1);
                PopulationDataset populationDataset = new PopulationDataset();

                Integer pdsId = results.getInt(2);
                populationDataset.setPopulationDatasetID(pdsId);

                String name = results.getString(3);
                populationDataset.setPopulationDatasetName(name);

                String filter = results.getString(4);
                populationDataset.setFilter(filter);

                String dateString = results.getString(5);
                populationDataset.setDate(dateString);

                String source = results.getString(6);
                populationDataset.setSource(source);

                String ageGroupStructure = results.getString(7);
                populationDataset.setAgeGroupStructure(new AgeGroupStructure(ageGroupStructure));

                String description = results.getString(8);
                populationDataset.setDescription(description);

                Integer worldPopulationPDSID = results.getInt(9);
                populationDataset.setReferencePopulationID(worldPopulationPDSID);

                boolean worldPopulationBool = results.getInt(10) == 1;
                populationDataset.setReferencePopulationBool(worldPopulationBool);

                populationDatasetMap.put(pdsId, populationDataset);
            }

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }

        for (PopulationDataset popset : populationDatasetMap.values()) {
            if (!popset.isReferencePopulationBool()) {
                popset.setReferencePopulation(
                        populationDatasetMap.get(
                                popset.getReferencePopulationID()));
            }
        }

        try (Connection connection = getDbConnection();
             Statement queryStatement = connection.createStatement()) {
            ResultSet results = queryStatement.executeQuery(STR_GET_POPULATION_DATASET_ENTRIES);
            while (results.next()) {
                int id = results.getInt(1);

                Integer pdsId = results.getInt(2);

                PopulationDataset populationDataset = populationDatasetMap.get(pdsId);

                Integer ageGroup = results.getInt(3);
                Integer sex = results.getInt(4);
                Integer count = results.getInt(5);

                PopulationDatasetsEntry populationDatasetEntry = new PopulationDatasetsEntry(ageGroup, sex, count);
                populationDatasetEntry.setPopulationDatasetID(pdsId);
                populationDataset.addAgeGroup(populationDatasetEntry);
            }

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }

        return populationDatasetMap;
    }

    public String generateResultSetID() {
        // generate resultSetID
        boolean foundPlace = false;
        int i = 0;
        String resultSetID = Integer.toString(i);
        // Find a spot in the map of datasources
        while (!foundPlace) {
            resultSetID = Integer.toString(i++);
            foundPlace = !distributedDataSources.containsKey(resultSetID);
        }
        return resultSetID;
    }

    /**
     * Initialise the query to fetch the patient, tumor and sources from the database.
     * This query is used to fill the table that contains all ths
     *
     * @param filter      filter fo the SQL query
     * @param tableName   the table name
     * @param resultSetID the ID of the resultSet
     * @return a DistributedTableDescription
     * @throws SQLException                         SQLException
     * @throws UnknownTableException                UnknownTableException
     * @throws DistributedTableDescriptionException DistributedTableDescriptionException
     */
    public DistributedTableDescription getDistributedTableDescriptionAndInitiateDatabaseQuery(
            DatabaseFilter filter, String tableName, String resultSetID)
            throws SQLException, UnknownTableException, DistributedTableDescriptionException {
        return getDistributedTableDescriptionAndInitiateDatabaseQuery(dbConnection, filter, tableName, resultSetID);
    }

    /**
     * Initialise the query to fetch the patient, tumor and sources from the database.
     * This query is used to fill the table that contains all ths
     *
     * @param connection  db connection, unique or created for the current call
     * @param filter      filter fo the SQL query
     * @param tableName   the table name
     * @param resultSetID the ID of the resultSet
     * @return a DistributedTableDescription
     * @throws SQLException                         SQLException
     * @throws UnknownTableException                UnknownTableException
     * @throws DistributedTableDescriptionException DistributedTableDescriptionException
     */
    public synchronized DistributedTableDescription getDistributedTableDescriptionAndInitiateDatabaseQuery(
            Connection connection, DatabaseFilter filter, String tableName, String resultSetID)
            throws SQLException, UnknownTableException, DistributedTableDescriptionException {
        // distributedDataSources.remove(theUser);
        // ResultSet result;
        Statement statement = connection.createStatement(
                ResultSet.TYPE_SCROLL_INSENSITIVE,
                ResultSet.CONCUR_READ_ONLY,
                ResultSet.HOLD_CURSORS_OVER_COMMIT);
        // int rowCount = 0;
        DistributedTableDataSource dataSource;

        activeStatements.put(resultSetID, statement);

        if (null == filter.getQueryType()) {
            dataSource = initiateTableQuery(filter, statement, tableName);
        } else // Is this a person search query?
        {
            switch (filter.getQueryType()) {
                // Or a Frequency by year query?
                case PERSON_SEARCH:
                    dataSource = initiatePersonSearchQuery(filter, statement);
                    break;
                // Or a "regular" query
                case FREQUENCIES_BY_YEAR:
                    dataSource = initiateFrequenciesByYearQuery(filter, statement, tableName);
                    break;
                default:
                    dataSource = initiateTableQuery(filter, statement, tableName);
                    break;
            }
        }
        distributedDataSources.put(resultSetID, dataSource);
        activeStatements.remove(resultSetID);
        dataSource.getTableDescription().setResultSetID(resultSetID);
        return dataSource.getTableDescription();

    }

    /**
     * Release the resultSet if not null and always close the connection linked to the resultSetID.
     * The resultSetID is also removed from the distributedDataSources
     *
     * @param resultSetID the id of the resultSet
     * @throws SQLException SQLException
     */
    public synchronized void releaseResultSet(String resultSetID) throws SQLException {
        DistributedTableDataSourceResultSetImpl dataSource = (DistributedTableDataSourceResultSetImpl) distributedDataSources.get(resultSetID);
        if (dataSource != null) {
            dataSource.releaseResultSet();
        }
        distributedDataSources.remove(resultSetID);
    }

    public synchronized DatabaseRecord getRecord(int recordID, String tableName, boolean lock) throws RecordLockedException {
        DatabaseRecord returnRecord;
        if (tableName.equalsIgnoreCase(Globals.PATIENT_TABLE_NAME)) {
            returnRecord = getPatient(recordID, lock);
        } else if (tableName.equalsIgnoreCase(Globals.TUMOUR_TABLE_NAME)) {
            returnRecord = getTumour(recordID, lock);
        } else if (tableName.equalsIgnoreCase(Globals.SOURCE_TABLE_NAME)) {
            returnRecord = getSource(recordID, lock);
        } else {
            returnRecord = null;
        }
        if (returnRecord != null && lock) {
            checkAndLockRecord(recordID, tableName);
        }
        return returnRecord;
    }

    /**
     * Perform backup of the database
     *
     * @return Path to backup
     */
    public synchronized String performBackup() {
        String path = null;
        try {
            path = canreg.server.database.derby.Backup.backUpDatabase(dbConnection, Globals.CANREG_BACKUP_FOLDER + Globals.FILE_SEPARATOR + getRegistryCode());
            canreg.server.xml.Tools.writeXmlFile(doc, path + Globals.FILE_SEPARATOR + getRegistryCode() + ".xml");
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        return path;
    }


    public Object[][] retrieveRows(String resultSetID, int from, int to) throws DistributedTableDescriptionException {
        DistributedTableDataSource ts = distributedDataSources.get(resultSetID);
        if (ts != null) {
            return ts.retrieveRows(from, to);
        } else {
            return null;
        }
    }
    // TODO: This only works for Embedded databases - will look into it!
    // When using Derby this is OK as we can access it via Embedded 
    // and Client drivers at the same time...

    private boolean dbExists() {
        boolean bExists = false;
        String dbLocation = getDatabaseLocation();
        File dbFileDir = new File(dbLocation);
        if (dbFileDir.exists()) {
            bExists = true;
        }
        return bExists;
    }

    private void setDBSystemDir() {
        // decide on the db system directory
        String systemDir = Globals.CANREG_SERVER_DATABASE_FOLDER;
        System.setProperty("derby.system.home", systemDir);

        // create the db system directory
        File fileSystemDir = new File(systemDir);
        fileSystemDir.mkdirs();
        if (isAdHocDB) {
            File adHocDir = new File(Globals.CANREG_SERVER_ADHOC_DATABASE_FOLDER);
            adHocDir.mkdirs();
        }
    }

    private Properties loadDBProperties() {
        InputStream dbPropInputStream;
        dbPropInputStream = CanRegDAO.class.getResourceAsStream(Globals.DATABASE_CONFIG);
        Properties props = new Properties();
        try {
            props.load(dbPropInputStream);
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        return props;
    }

    private synchronized boolean createTables(Connection dbConnection) {
        boolean bCreatedTables = false;
        Statement statement;
        try {
            statement = dbConnection.createStatement();

            // Dynamic creation of tables
            statement.execute(QueryGenerator.strCreateVariableTable(Globals.TUMOUR_TABLE_NAME, doc));
            statement.execute(QueryGenerator.strCreateVariableTable(Globals.PATIENT_TABLE_NAME, doc));
            statement.execute(QueryGenerator.strCreateVariableTable(Globals.SOURCE_TABLE_NAME, doc));
            // Dictionaries part
            statement.execute(QueryGenerator.strCreateDictionaryTable(doc));
            statement.execute(QueryGenerator.strCreateTablesOfDictionaries(doc));

            // Population dataset part
            statement.execute(QueryGenerator.strCreatePopulationDatasetTable());
            statement.execute(QueryGenerator.strCreatePopulationDatasetsTable());

            // name/sex part
            statement.execute(QueryGenerator.strCreateNameSexTable());

            // System part
            statement.execute(QueryGenerator.strCreateUsersTable());
            statement.execute(QueryGenerator.strCreateSystemPropertiesTable());
            statement.execute(QueryGenerator.strCreateAuditLogTable());

            // Set primary keys in patient table
            //for (String command : QueryGenerator.strCreatePatientTablePrimaryKey(
            //        globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientRecordID.toString()).getDatabaseVariableName())) {
            //    statement.execute(command);
            //}
            // Build keys
            dropAndRebuildKeys(statement);

            // Create indexes - do last: least important
            LinkedList<String> tumourIndexList = QueryGenerator.strCreateIndexTable("Tumour", doc);
            for (String query : tumourIndexList) {
                statement.execute(query);
            }
            LinkedList<String> patientIndexList = QueryGenerator.strCreateIndexTable("Patient", doc);
            for (String query : patientIndexList) {
                statement.execute(query);
            }
            LinkedList<String> sourceIndexList = QueryGenerator.strCreateIndexTable("Source", doc);
            for (String query : sourceIndexList) {
                statement.execute(query);
            }
            bCreatedTables = true;
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        return bCreatedTables;
    }

    private boolean createDatabase() {
        boolean bCreated = false;
        dbConnection = null;
        String dbUrl = getDatabaseUrl();
        dbProperties.put("create", "true");

        // testing the case insensitivity
        // REF: https://issues.apache.org/jira/secure/attachment/12439250/devguide.txt
        // http://db.apache.org/derby/docs/dev/devguide/tdevdvlpcollation.html#tdevdvlpcollation
        // We do it without the territory set so that the default JVM one is taken
        // Should this be moved to an option? I guess not...
        dbProperties.put("collation", "TERRITORY_BASED:PRIMARY");
        Locale defaultLocale = Locale.getDefault();
        if (!Arrays.asList(java.text.Collator.getAvailableLocales()).contains(defaultLocale)) {
            Locale langLocale = Locale.of(defaultLocale.getLanguage());
            if (Arrays.asList(java.text.Collator.getAvailableLocales()).contains(langLocale)) {
                dbProperties.put("territory", defaultLocale.getLanguage());
            } else {
                dbProperties.put("territory", "en_US");
            }
        }

        try {
            openUniqueConnection(dbUrl);
            bCreated = createTables(dbConnection);
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        dbProperties.remove("create");
        dbProperties.remove("collation");
        dbProperties.remove("territory");
        return bCreated;
    }

    /**
     * Restore database from backup.
     *
     * @param path to database backup.
     * @return true if successful, false if not
     */
    public synchronized String restoreFromBackup(String path) {
        boolean bRestored = false, shutdownSuccess = false;
        SQLException ex = null;
        String dbUrl = getDatabaseUrl();

        try {
            dbConnection.trulyClose(); // Close current connection.
            dbProperties.put(SHUT_DOWN, "true");
            openUniqueConnection(dbUrl);
        } catch (SQLException e) {
            if (e.getSQLState().equals("08006")) {
                shutdownSuccess = true; // single db.
            } else {
                return "shutdown failed";
            }
            ex = e;
        }
        if (!shutdownSuccess) {
            dbProperties.remove(SHUT_DOWN);
            LOGGER.log(Level.SEVERE, null, ex);
            return "shutdown failed";
        }
        try {
            dbProperties.remove(SHUT_DOWN);
            dbConnection.trulyClose(); // Close current connection.

            // check to see if there is a database already - rename it
            File databaseFolder = new File(Globals.CANREG_SERVER_DATABASE_FOLDER + Globals.FILE_SEPARATOR + getRegistryCode());
            if (databaseFolder.exists()) {
                int i = 0;
                File folder2 = databaseFolder;
                while (folder2.exists()) {
                    i++;
                    folder2 = new File(Globals.CANREG_SERVER_DATABASE_FOLDER + Globals.FILE_SEPARATOR + getRegistryCode() + i);
                }
                databaseFolder.renameTo(folder2);
                try {
                    canreg.common.Tools.fileCopy(Globals.CANREG_SERVER_SYSTEM_CONFIG_FOLDER + Globals.FILE_SEPARATOR + getRegistryCode() + ".xml",
                            Globals.CANREG_SERVER_SYSTEM_CONFIG_FOLDER + Globals.FILE_SEPARATOR + getRegistryCode() + i + ".xml");
                } catch (IOException ex1) {
                    LOGGER.log(Level.SEVERE, null, ex1);
                }
            }
            dbProperties.put("restoreFrom", path + "/" + getRegistryCode());
            openUniqueConnection(dbUrl);
            bRestored = true;
        } catch (SQLException ex2) {
            LOGGER.log(Level.SEVERE, null, ex2);

        }
        dbProperties.remove("restoreFrom");
        // connect(); // Do not reconnect as this would be a potential security problem...
        if (bRestored) {
            try {
                // install the xml
                canreg.common.Tools.fileCopy(path + Globals.FILE_SEPARATOR + getRegistryCode() + ".xml",
                        Globals.CANREG_SERVER_SYSTEM_CONFIG_FOLDER + Globals.FILE_SEPARATOR + getRegistryCode() + ".xml");
            } catch (IOException ex1) {
                LOGGER.log(Level.SEVERE, null, ex1);
            }
            return "success";
        } else {
            return "failed";
        }
    }

    public boolean connect() throws SQLException, RemoteException {
        String dbUrl = getDatabaseUrl();
        try {
            openUniqueConnection(dbUrl);
            debugOut("Connection successful");
            LOGGER.log(Level.INFO, "JavaDB Version: {0}", dbConnection.getMetaData().getDatabaseProductVersion());
        } catch (SQLException ex) {
            // Important: throw an SQLException here, in cas the DB is encrypted
            throw ex;
        }


        try {
            /* We don't use tumour record ID...
             stmtGetHighestTumourRecordID = dbConnection.prepareStatement(strGetHighestTumourRecordID);
             */

            isConnected = dbConnection != null;

            // Consider moving this function...
            if (isConnected && !tableOfDictionariesFilled) {
                fillDictionariesTable();
            }

            if (isConnected && !tableOfPopulationDataSets) {
                fillPopulationDatasetTables();
            }

            // test
            debugOut("database connection OK\nVersion: " + dbConnection.getMetaData().getDatabaseProductVersion());
            debugOut("Next patient ID = " + getNextPatientID());
        } catch (SQLException ex) {
            debugOut("SQLerror... ");
            LOGGER.log(Level.SEVERE, null, ex);
            isConnected = false;
            // CanRegDAO now throws database mismatch exceptions if the database structure doesn't match the prepared queries.
            throw new RemoteException("Database description mismatch... \n" + ex.getLocalizedMessage());
        }
        return isConnected;
    }

    /**
     * Begin the transaction
     * from here all records will be save if there is no issue
     *
     * @throws SQLException SQLException
     */
    public synchronized void openTransaction() throws SQLException {
        if (dbConnection == null) {
            dbConnection = wrapUniqueConnection(DriverManager.getConnection(getDatabaseUrl(), dbProperties));
        }
        if (dbConnection.getAutoCommit()) {
            dbConnection.setAutoCommit(false);
        }
    }

    /**
     * If there is an exception all record will be rollback
     *
     * @throws SQLException SQLException
     */
    public synchronized void rollbackTransaction() throws SQLException {
        lastAllocatedPatientID = null;
        if (dbConnection != null && !dbConnection.getAutoCommit()) {
            dbConnection.rollback();
            dbConnection.setAutoCommit(true);
        }
    }

    /**
     * If there no exception all record will be saved in the database
     *
     * @throws SQLException SQLException
     */
    public synchronized void commitTransaction() throws SQLException {
        if (dbConnection != null && !dbConnection.getAutoCommit()) {
            dbConnection.commit();
            dbConnection.setAutoCommit(true);
        }
    }

    public boolean connectWithBootPassword(char[] passwordArray) throws RemoteException, SQLException {
        String password = new String(passwordArray);
        dbProperties.setProperty(BOOT_PASSWORD, password);
        boolean success = connect();
        if (success) {
            this.bootPassword = password;
        }
        dbProperties.remove(BOOT_PASSWORD);
        return success;
    }

    public boolean encryptDatabase(char[] newPasswordArray, char[] oldPasswordArray,
                                   String encryptionAlgorithm, String encryptionKeyLength)
            throws RemoteException, SQLException {
        // To use the AES algorithm with a key length of 192 or 256, you must use unrestricted policy jar files for your JRE. You can obtain these files from your Java provider. They might have a name like "Java Cryptography Extension (JCE) Unlimited Strength Jurisdiction Policy Files." If you specify a non-default key length using the default policy jar files, a Java exception occurs.
        // https://db.apache.org/derby/docs/10.9/devguide/cdevcsecure67151.html

        String defaultFeedbackMode = "CBC";
        String defaultPadding = "NoPadding";
        boolean success;
        if (oldPasswordArray.length != 0 && newPasswordArray.length > 0) {
            // already encrypted? Change password
            // http://db.apache.org/derby/docs/10.4/devguide/cdevcsecure55054.html
            String oldPassword = new String(oldPasswordArray);
            String newPassword = new String(newPasswordArray);
            String command = "CALL SYSCS_UTIL.SYSCS_SET_DATABASE_PROPERTY("
                    + "\'bootPassword\', \'" + oldPassword + " , " + newPassword + "\')";
            try {
                Statement statement = dbConnection.createStatement();
                statement.execute(command);
                return true;
            } catch (SQLException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
                return false;
            }
        } else if (newPasswordArray.length == 0) {
            // remove password
            String oldPassword = new String(oldPasswordArray);
            dbProperties.setProperty(BOOT_PASSWORD, oldPassword);
            try {
                disconnect();
                // side effect of removing password is that we have to upgrade the database version
                openUniqueConnection(getDatabaseUrl()
                        + ";bootPassword= " + oldPassword + ";upgrade=true");
                disconnect();
            } catch (SQLException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
                return false;
            }
            dbProperties.setProperty("decryptDatabase", "true");
            Connection conn = DriverManager.getConnection(getDatabaseUrl(), dbProperties);
            conn.commit();
            bootPassword = null;

        } else {
            // Encrypt database
            // http://db.apache.org/derby/docs/10.4/devguide/cdevcsecure866716.html
            try {
                disconnect();
            } catch (SQLException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
            }
            dbProperties.setProperty("dataEncryption", "true");
            dbProperties.setProperty("encryptionKeyLength", encryptionKeyLength);
            dbProperties.setProperty("encryptionAlgorithm", encryptionAlgorithm + "/" + defaultFeedbackMode + "/" + defaultPadding);
            String password = new String(newPasswordArray);
            dbProperties.setProperty(BOOT_PASSWORD, password);
        }
        dbProperties.remove(BOOT_PASSWORD);
        dbProperties.remove("newBootPassword");

        if (newPasswordArray.length == 0) {
            success = connect();
        } else {
            success = connectWithBootPassword(newPasswordArray);
        }
        dbProperties.remove("dataEncryption");
        return success;
    }

    public boolean disconnect() throws SQLException {
        boolean shutdownSuccess = false;
        clearStatementCache();
        if (isConnected) {
            String dbUrl = getDatabaseUrl();
            try {
                dbConnection.trulyClose(); // Close current connection.
                dbProperties.put(SHUT_DOWN, "true");
                openUniqueConnection(dbUrl);
            } catch (SQLException e) {
                if (e.getSQLState().equals("08006")) {
                    shutdownSuccess = true; // single db.
                } else {
                    LOGGER.log(Level.SEVERE, null, e);
                    throw e;
                }
            }
            dbProperties.remove(SHUT_DOWN);
        }
        return shutdownSuccess;
    }

    /**
     * @return String location of the database
     */
    public String getDatabaseLocation() {
        if (isAdHocDB) {
            return Globals.CANREG_SERVER_ADHOC_DATABASE_FOLDER + "/" + getRegistryCode();
        }
        return System.getProperty("derby.system.home") + "/" + getRegistryCode();
    }

    /**
     * Return the database url with the bootPassword, null or not, stored in this object.
     *
     * @return database url
     */
    public String getDatabaseUrl() {
        return getDatabaseUrl(this.bootPassword);
    }

    public String getDatabaseUrl(String bootPassword) {
        String dbName = isAdHocDB
                ? (Globals.CANREG_SERVER_ADHOC_DATABASE_FOLDER + "/" + getRegistryCode()).replace('\\', '/')
                : getRegistryCode();
        String dbUrl = dbProperties.getProperty("derby.url") + dbName;
        if (bootPassword != null) {
            dbUrl = dbUrl + ";bootPassword=" + bootPassword;
        }
        return dbUrl;
    }

    private synchronized int saveRecord(String tableName, DatabaseRecord record, PreparedStatement stmtSaveNewRecord) throws SQLException {
        int id = -1;
        stmtSaveNewRecord.clearParameters();

        DatabaseVariablesListElement[] tableVars = tableVariablesMap.get(tableName.toUpperCase());
        if (tableVars == null) {
            List<DatabaseVariablesListElement> list = new ArrayList<DatabaseVariablesListElement>();
            for (DatabaseVariablesListElement v : variables) {
                if (v.getDatabaseTableName().equalsIgnoreCase(tableName)) {
                    list.add(v);
                }
            }
            tableVars = list.toArray(new DatabaseVariablesListElement[list.size()]);
        }

        int recordVariableNumber = 0;
        for (DatabaseVariablesListElement variable : tableVars) {
            recordVariableNumber++;
            int variableLength = variable.getVariableLength();
            String variableType = variable.getVariableType();

            Object obj = record.getVariable(variable.getDatabaseVariableName());

            if (variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_ALPHA_NAME) ||
                    variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_ASIAN_TEXT_NAME) ||
                    variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_DICTIONARY_NAME) ||
                    variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_DATE_NAME) ||
                    variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_TEXT_AREA_NAME) ||
                    variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_UUID)) {
                if (obj != null) {
                    try {
                        String strObj = obj.toString();
                        if (strObj.length() > 0) {
                            if (variableLength > 0 && strObj.length() > variableLength) {
                                strObj = strObj.substring(0, variableLength);
                            }
                            stmtSaveNewRecord.setString(recordVariableNumber, strObj);
                        } else {
                            stmtSaveNewRecord.setString(recordVariableNumber, "");
                        }
                    } catch (java.lang.ClassCastException cce) {
                        debugOut("Cast to String Error. Type:" + variableType + ", Value: " + obj + ", Variable Number: " + recordVariableNumber);
                        throw cce;
                    }
                } else {
                    stmtSaveNewRecord.setString(recordVariableNumber, "");
                }
            } else if (variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_NUMBER_NAME)) {
                if (obj != null) {
                    try {
                        Integer intObj = (Integer) obj;
                        stmtSaveNewRecord.setInt(recordVariableNumber, intObj);
                    } catch (java.lang.ClassCastException cce) {
                        debugOut("Number " + variableType + " " + obj);
                        throw cce;
                    }
                } else {
                    stmtSaveNewRecord.setInt(recordVariableNumber, -1);
                }
            }
        }

        int rowCount = stmtSaveNewRecord.executeUpdate();
        try (ResultSet results = stmtSaveNewRecord.getGeneratedKeys()) {
            if (results.next()) {
                id = results.getInt(1);
                if (tableName.equalsIgnoreCase(Globals.PATIENT_TABLE_NAME)) {
                    record.setVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME, id);
                } else if (tableName.equalsIgnoreCase(Globals.TUMOUR_TABLE_NAME)) {
                    record.setVariable(Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME, id);
                } else if (tableName.equalsIgnoreCase(Globals.SOURCE_TABLE_NAME)) {
                    record.setVariable(Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME, id);
                }
            }
        }

        return id;
    }

    public synchronized int savePatient(Patient patient)
            throws SQLException {

        DatabaseVariablesListElement patientIDVariable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientID.toString());
        DatabaseVariablesListElement patientRecordIDVariable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientRecordID.toString());
        String patientID = (String) patient.getVariable(patientIDVariable.getDatabaseVariableName());
        String patientRecordID = (String) patient.getVariable(patientRecordIDVariable.getDatabaseVariableName());
        if (patientID == null || patientID.trim().length() == 0) {
            patientID = getNextPatientID();
            patient.setVariable(patientIDVariable.getDatabaseVariableName(), patientID);
            if (patientRecordID == null || patientRecordID.trim().length() == 0) {
                patientRecordID = formatInitialPatientRecordID(patientID);
                patient.setVariable(patientRecordIDVariable.getDatabaseVariableName(), patientRecordID);
            }
        } else {
            lastAllocatedPatientID = null;
            if (patientRecordID == null || patientRecordID.trim().length() == 0) {
                patientRecordID = getNextPatientRecordID(patientID);
                patient.setVariable(patientRecordIDVariable.getDatabaseVariableName(), patientRecordID);
            }
        }
        DatabaseVariablesListElement patientRecordStatusVariable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientCheckStatus.toString());
        if (patient.getVariable(patientRecordStatusVariable.getDatabaseVariableName()) == null) {
            patient.setVariable(patientRecordStatusVariable.getDatabaseVariableName(), "0");
        }
        DatabaseVariablesListElement patientUnduplicationStatusVariable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PersonSearch.toString());
        if (patient.getVariable(patientUnduplicationStatusVariable.getDatabaseVariableName()) == null) {
            patient.setVariable(patientUnduplicationStatusVariable.getDatabaseVariableName(), "0");
        }

        Connection connection = getDbConnection();
        try {
            PreparedStatement stmtSaveNewPatient = getCachedPreparedStatement(connection, strSavePatient, true);
            return saveRecord(Globals.PATIENT_TABLE_NAME, patient, stmtSaveNewPatient);
        } catch (SQLException ex) {
            invalidatePreparedStatement(strSavePatient, true);
            throw ex;
        }
    }

    public synchronized int saveTumour(Tumour tumour)
            throws SQLException, RecordLockedException {
        String tumourIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourID.toString()).getDatabaseVariableName();
        Object tumourID = tumour.getVariable(tumourIDVariableName);
        String patientRecordIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientRecordIDTumourTable.toString()).getDatabaseVariableName();
        String patientRecordID = (String) tumour.getVariable(patientRecordIDVariableName);

        if (tumourID == null
                || tumourID.toString().trim().length() == 0
        ) {
            tumourID = getNextTumourID(patientRecordID);
            tumour.setVariable(tumourIDVariableName, tumourID);
        }
        DatabaseVariablesListElement tumourRecordStatusVariable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourRecordStatus.toString());
        if (tumour.getVariable(tumourRecordStatusVariable.getDatabaseVariableName()) == null
                || tumour.getVariable(tumourRecordStatusVariable.getDatabaseVariableName()).toString().trim().isEmpty()) {
            tumour.setVariable(tumourRecordStatusVariable.getDatabaseVariableName(), "1");
        }
        DatabaseVariablesListElement tumourUnduplicationStatusVariable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourUnduplicationStatus.toString());
        if (tumour.getVariable(tumourUnduplicationStatusVariable.getDatabaseVariableName()) == null) {
            tumour.setVariable(tumourUnduplicationStatusVariable.getDatabaseVariableName(), "0");
        }
        DatabaseVariablesListElement tumourCheckStatusVariable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.CheckStatus.toString());
        if (tumour.getVariable(tumourCheckStatusVariable.getDatabaseVariableName()) == null) {
            tumour.setVariable(tumourCheckStatusVariable.getDatabaseVariableName(), "0");
        }

        Connection connection = getDbConnection();
        try {
            PreparedStatement stmtSaveNewTumour = getCachedPreparedStatement(connection, strSaveTumour, true);
            int id = saveRecord(Globals.TUMOUR_TABLE_NAME, tumour, stmtSaveNewTumour);

            Set<Source> sources = tumour.getSources();
            saveSources(tumourID, sources);

            return id;
        } catch (SQLException ex) {
            invalidatePreparedStatement(strSaveTumour, true);
            throw ex;
        }
    }

    public synchronized int saveSource(Source source) throws SQLException, RecordLockedException {
        String sourceIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(
                Globals.StandardVariableNames.SourceRecordID.toString()).getDatabaseVariableName();
        Object sourceRecordID = source.getVariable(canreg.common.Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME);
        int id = -1;

        String sourceID = source.getVariableAsString(sourceIDVariableName);
        if (sourceID != null && sourceID.contains("@H")) {
            sourceID = "";
        }
        Connection connection = getDbConnection();
        try {
            PreparedStatement stmtSaveNewSource = getCachedPreparedStatement(connection, strSaveSource, true);
            PreparedStatement stmtEditSource = getCachedPreparedStatement(connection, strEditSource, true);
            if (sourceID == null || sourceID.trim().length() == 0) {
                String tumourIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.TumourIDSourceTable.toString()).getDatabaseVariableName();
                String tumourID = (String) source.getVariable(tumourIDVariableName);
                sourceID = getNextSourceID(tumourID);
                source.setVariable(sourceIDVariableName, sourceID);
                id = saveRecord(Globals.SOURCE_TABLE_NAME, source, stmtSaveNewSource);
            } else if (sourceRecordID == null || sourceRecordID.toString().trim().length() == 0) {
                id = saveRecord(Globals.SOURCE_TABLE_NAME, source, stmtSaveNewSource);
            } else {
                boolean success = editRecord(Globals.SOURCE_TABLE_NAME, source, stmtEditSource,
                        canreg.common.Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME);
                if (success) {
                    sourceRecordID = source.getVariable(canreg.common.Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME);
                    id = (int) sourceRecordID;
                }
            }
        } catch (SQLException ex) {
            invalidatePreparedStatement(strSaveSource, true);
            invalidatePreparedStatement(strEditSource, true);
            throw ex;
        }
        return id;
    }

    public synchronized int saveDictionary(Dictionary dictionary) {
        int id = -1;
        try (Connection connection = getDbConnection();
             PreparedStatement stmtSaveNewDictionary = connection.prepareStatement(strSaveDictionary,
                     Statement.RETURN_GENERATED_KEYS)) {

            stmtSaveNewDictionary.clearParameters();

            stmtSaveNewDictionary.setInt(1, dictionary.getDictionaryID());
            stmtSaveNewDictionary.setString(2, dictionary.getName());
            stmtSaveNewDictionary.setString(3, dictionary.getFont());
            stmtSaveNewDictionary.setString(4, dictionary.getType());
            stmtSaveNewDictionary.setInt(5, dictionary.getCodeLength());
            stmtSaveNewDictionary.setInt(6, dictionary.getCategoryDescriptionLength());
            stmtSaveNewDictionary.setInt(7, dictionary.getFullDictionaryCodeLength());
            stmtSaveNewDictionary.setInt(8, dictionary.getFullDictionaryDescriptionLength());

            int rowCount = stmtSaveNewDictionary.executeUpdate();
            ResultSet results = stmtSaveNewDictionary.getResultSet();
            if (results == null) {
                results = stmtSaveNewDictionary.getGeneratedKeys();
            }
            if (results.next()) {
                id = results.getInt(1);
            }

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return id;
    }

    public synchronized int saveDictionaryEntry(DictionaryEntry dictionaryEntry) {
        int id = -1;
        try (Connection connection = getDbConnection();
             PreparedStatement stmtSaveNewDictionaryEntry = connection.prepareStatement(strSaveDictionaryEntry,
                     Statement.RETURN_GENERATED_KEYS)) {
            stmtSaveNewDictionaryEntry.clearParameters();

            stmtSaveNewDictionaryEntry.setInt(1, dictionaryEntry.getDictionaryID());

            Dictionary dict = dictionaryMap.get(dictionaryEntry.getDictionaryID());

            //TODO implement a check for valid dictionary code?
            stmtSaveNewDictionaryEntry.setString(2, dictionaryEntry.getCode());

            //Make sure that we have valid length
            String description = dictionaryEntry.getDescription();
            if (dict != null) {
                if (Globals.DICTIONARY_DESCRIPTION_LENGTH < description.length()) {
                    description = description.substring(0, Globals.DICTIONARY_DESCRIPTION_LENGTH);
                }
            } else {
                return id;
            }

            stmtSaveNewDictionaryEntry.setString(3, description);

            int rowCount = stmtSaveNewDictionaryEntry.executeUpdate();
            ResultSet results = stmtSaveNewDictionaryEntry.getResultSet();
            if (results == null) {
                results = stmtSaveNewDictionaryEntry.getGeneratedKeys();
            }
            if (results.next()) {
                id = results.getInt(1);
            }

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return id;
    }

    public synchronized int saveNewPopulationDataset(PopulationDataset populationDataSet) {
        Map<Integer, PopulationDataset> populationDataSets;
        populationDataSets = getPopulationDatasets();

        int dataSetID = 0;
        while (populationDataSets.get(dataSetID) != null) {
            dataSetID++;
        }
        populationDataSet.setPopulationDatasetID(dataSetID);
        savePopulationDataset(populationDataSet);
        return dataSetID;
    }

    /**
     * Update an existing population dataset.
     *
     * @param populationDataSet populationDataSet with populationDatasetID already set
     * @return -1 if does not exist else return the id in input
     */
    public synchronized int updatePopulationDataset(PopulationDataset populationDataSet) throws SQLException {
        Map<Integer, PopulationDataset> populationDataSets;
        populationDataSets = getPopulationDatasets();

        if (populationDataSets.get(populationDataSet.getPopulationDatasetID()) == null) {
            return -1;
        }
        deletePopulationDataSet(populationDataSet.getPopulationDatasetID());
        savePopulationDataset(populationDataSet);

        return populationDataSet.getPopulationDatasetID();
    }

    private synchronized int savePopulationDataset(PopulationDataset populationDataSet) {
        try (Connection connection = getDbConnection(); PreparedStatement stmtSaveNewPopoulationDataset = connection.prepareStatement(strSavePopoulationDataset, Statement.RETURN_GENERATED_KEYS)) {
            stmtSaveNewPopoulationDataset.clearParameters();

            stmtSaveNewPopoulationDataset.setInt(1, populationDataSet.getPopulationDatasetID());
            stmtSaveNewPopoulationDataset.setString(2, populationDataSet.getPopulationDatasetName().substring(0, Math.min(Globals.PDS_DATABASE_NAME_LENGTH, populationDataSet.getPopulationDatasetName().length())));
            stmtSaveNewPopoulationDataset.setString(3, populationDataSet.getFilter());
            stmtSaveNewPopoulationDataset.setString(4, populationDataSet.getDate());
            stmtSaveNewPopoulationDataset.setString(5, populationDataSet.getSource());
            stmtSaveNewPopoulationDataset.setString(6, populationDataSet.getAgeGroupStructure().getConstructor());
            stmtSaveNewPopoulationDataset.setString(7, populationDataSet.getDescription());
            stmtSaveNewPopoulationDataset.setInt(8, populationDataSet.getReferencePopulationID());
            if (populationDataSet.isReferencePopulationBool()) {
                stmtSaveNewPopoulationDataset.setInt(9, 1);
            } else {
                stmtSaveNewPopoulationDataset.setInt(9, 0);
            }
            int rowCount = stmtSaveNewPopoulationDataset.executeUpdate();
            ResultSet results = stmtSaveNewPopoulationDataset.getGeneratedKeys();
            if (results.next()) {
                int id = results.getInt(1);
            }

            // Save entries
            PopulationDatasetsEntry[] entries = populationDataSet.getAgeGroups();
            for (PopulationDatasetsEntry entry : entries) {
                entry.setPopulationDatasetID(populationDataSet.getPopulationDatasetID());
                savePopoulationDatasetsEntry(entry);
            }

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return populationDataSet.getPopulationDatasetID();

    }

    public synchronized int savePopoulationDatasetsEntry(PopulationDatasetsEntry populationDatasetsEntry) {
        int id = -1;
        try (Connection connection = getDbConnection();
             PreparedStatement stmtSaveNewPopoulationDatasetsEntry =
                     connection.prepareStatement(strSavePopoulationDatasetsEntry, Statement.RETURN_GENERATED_KEYS)) {
            stmtSaveNewPopoulationDatasetsEntry.clearParameters();

            stmtSaveNewPopoulationDatasetsEntry.setInt(1, populationDatasetsEntry.getPopulationDatasetID());
            stmtSaveNewPopoulationDatasetsEntry.setInt(2, populationDatasetsEntry.getAgeGroup());
            stmtSaveNewPopoulationDatasetsEntry.setInt(3, populationDatasetsEntry.getSex());
            stmtSaveNewPopoulationDatasetsEntry.setInt(4, populationDatasetsEntry.getCount());

            int rowCount = stmtSaveNewPopoulationDatasetsEntry.executeUpdate();
            ResultSet results = stmtSaveNewPopoulationDatasetsEntry.getResultSet();
            if (results == null) {
                results = stmtSaveNewPopoulationDatasetsEntry.getGeneratedKeys();
            }
            if (results.next()) {
                id = results.getInt(1);
            }

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return id;
    }

    public synchronized int saveNameSexRecord(NameSexRecord nameSexRecord, boolean replace) {
        int id = -1;
        if (replace) {
            try (Connection connection = getDbConnection();
                 PreparedStatement stmtDeleteNameSexRecord = connection.prepareStatement(strDeleteNameSexRecord)) {
                stmtDeleteNameSexRecord.clearParameters();
                stmtDeleteNameSexRecord.setString(1, nameSexRecord.getName());
                stmtDeleteNameSexRecord.executeUpdate();
            } catch (SQLException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
            }
        }

        try (
                Connection connection = getDbConnection();
                PreparedStatement stmtSaveNewNameSexRecord = connection.prepareStatement(strSaveNameSexRecord,
                        Statement.RETURN_GENERATED_KEYS)) {
            stmtSaveNewNameSexRecord.clearParameters();

            stmtSaveNewNameSexRecord.setString(1, nameSexRecord.getName());
            stmtSaveNewNameSexRecord.setInt(2, nameSexRecord.getSex());

            int rowCount = stmtSaveNewNameSexRecord.executeUpdate();
            ResultSet results = stmtSaveNewNameSexRecord.getGeneratedKeys();
            if (results.next()) {
                id = results.getInt(1);
            }

        } catch (java.sql.SQLIntegrityConstraintViolationException sqle) {
            LOGGER.log(Level.SEVERE, String.format(" Error : an integrity constraint has been violated for nameSexRecord : %s", nameSexRecord.getName()), sqle);
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, String.format("SQL error : for nameSexRecord : %s", nameSexRecord.getName()), sqle);
        }
        return id;
    }

    public synchronized boolean clearNameSexTable() {
        boolean success = false;
        try (Connection connection = getDbConnection();
             PreparedStatement stmtClearNameSexTable = connection.prepareStatement(STR_CLEAR_NAME_SEX_TABLE)) {
            stmtClearNameSexTable.clearParameters();

            stmtClearNameSexTable.executeUpdate();
            success = true;

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return success;
    }

    public synchronized boolean deleteDictionaryEntries(int dictionaryID) {
        boolean success = false;
        try (Connection connection = getDbConnection();
             PreparedStatement stmtDeleteDictionaryEntries = connection.prepareStatement(STR_DELETE_DICTIONARY_ENTRIES)) {
            stmtDeleteDictionaryEntries.clearParameters();
            stmtDeleteDictionaryEntries.setInt(1, dictionaryID);

            stmtDeleteDictionaryEntries.executeUpdate();
            success = true;

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return success;
    }

    public synchronized boolean deletePatientRecord(int patientRecordID) throws RecordLockedException, SQLException {
        boolean success = false;
        if (isRecordLocked(patientRecordID, Globals.PATIENT_TABLE_NAME)) {
            throw new RecordLockedException();
        }
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtDeletePatientRecord = getCachedPreparedStatement(connection, STR_DELETE_PATIENT_RECORD, false);
            stmtDeletePatientRecord.clearParameters();
            stmtDeletePatientRecord.setInt(1, patientRecordID);
            int rows = stmtDeletePatientRecord.executeUpdate();
            success = (rows > 0);
            lastAllocatedPatientID = null;
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            invalidatePreparedStatement(STR_DELETE_PATIENT_RECORD, false);
        }
        return success;
    }

    public synchronized boolean deleteTumourRecord(int tumourRecordID) throws RecordLockedException {
        boolean success = false;
        if (isRecordLocked(tumourRecordID, Globals.TUMOUR_TABLE_NAME)) {
            throw new RecordLockedException();
        }
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtDeleteTumourRecord = getCachedPreparedStatement(connection, STR_DELETE_TUMOUR_RECORD, false);
            stmtDeleteTumourRecord.clearParameters();
            stmtDeleteTumourRecord.setInt(1, tumourRecordID);
            int rows = stmtDeleteTumourRecord.executeUpdate();
            success = (rows > 0);
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            invalidatePreparedStatement(STR_DELETE_TUMOUR_RECORD, false);
        }
        return success;
    }

    public synchronized boolean deleteSourceRecord(int sourceRecordID) throws RecordLockedException {
        boolean success = false;
        if (isRecordLocked(sourceRecordID, Globals.SOURCE_TABLE_NAME)) {
            throw new RecordLockedException();
        }
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtDeleteSourceRecord = getCachedPreparedStatement(connection, STR_DELETE_SOURCE_RECORD, false);
            stmtDeleteSourceRecord.clearParameters();
            stmtDeleteSourceRecord.setInt(1, sourceRecordID);
            int rows = stmtDeleteSourceRecord.executeUpdate();
            success = (rows > 0);
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            invalidatePreparedStatement(STR_DELETE_SOURCE_RECORD, false);
        }
        return success;
    }

    public synchronized boolean deleteRecord(int recordID, String tableName) throws RecordLockedException, SQLException {
        boolean success = false;
        if (isRecordLocked(recordID, tableName)) {
            throw new RecordLockedException();
        } else if (tableName.equalsIgnoreCase(Globals.PATIENT_TABLE_NAME)) {
            success = deletePatientRecord(recordID);
        } else if (tableName.equalsIgnoreCase(Globals.TUMOUR_TABLE_NAME)) {
            success = deleteTumourRecord(recordID);
        } else if (tableName.equalsIgnoreCase(Globals.SOURCE_TABLE_NAME)) {
            success = deleteSourceRecord(recordID);
        } else {
            String idString = "ID";
            try (Connection connection = getDbConnection();
                 Statement statement = connection.createStatement()) {
                statement.execute("DELETE FROM " + Globals.SCHEMA_NAME + "." + tableName + " WHERE " + idString + " = " + recordID);
                success = true;
            }
        }
        return success;
    }

    public synchronized boolean deletePopulationDataSet(int id) {
        boolean success = false;
        // if (isRecordLocked(id, Globals.POPULATION_DATASET_TABLE_NAME)) {
        //     throw new RecordLockedException();
        // }
        try (Connection connection = getDbConnection();
             PreparedStatement stmtDeletePopoulationDataset = connection.prepareStatement(STR_DELETE_POPULATION_DATASET);
             PreparedStatement stmtDeletePopoulationDatasetEntries =
                     connection.prepareStatement(STR_DELETE_POPULATION_DATASET_ENTRIES)) {
            // First delete entries
            stmtDeletePopoulationDatasetEntries.clearParameters();
            stmtDeletePopoulationDatasetEntries.setInt(1, id);
            stmtDeletePopoulationDatasetEntries.executeUpdate();

            // Then delete description
            stmtDeletePopoulationDataset.clearParameters();
            stmtDeletePopoulationDataset.setInt(1, id);
            stmtDeletePopoulationDataset.executeUpdate();
            success = true;
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
        }
        return success;
    }

    /**
     * @param patient
     * @param fromHoldingToProduction
     * @return
     * @throws RecordLockedException
     * @throws java.sql.SQLException
     */
    public synchronized boolean editPatient(Patient patient, boolean fromHoldingToProduction)
            throws RecordLockedException, SQLException {
        Connection connection = getDbConnection();
        try {
            PreparedStatement stmtEditPatient = getCachedPreparedStatement(connection, strEditPatient, true);
            if (fromHoldingToProduction)
                return editRecord(Globals.PATIENT_TABLE_NAME, patient, stmtEditPatient,
                        Globals.StandardVariableNames.PatientRecordID.toString());
            else
                return editRecord(Globals.PATIENT_TABLE_NAME, patient, stmtEditPatient,
                        Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME);
        } catch (SQLException ex) {
            invalidatePreparedStatement(strEditPatient, true);
            throw ex;
        }
    }

    /**
     * @param tumour
     * @param fromHoldingToProduction
     * @return
     * @throws RecordLockedException
     * @throws java.sql.SQLException
     */
    public synchronized boolean editTumour(Tumour tumour, boolean fromHoldingToProduction)
            throws RecordLockedException, SQLException {
        Connection connection = getDbConnection();
        try {
            PreparedStatement stmtEditTumour = getCachedPreparedStatement(connection, strEditTumour, true);
            if (fromHoldingToProduction)
                return editRecord(Globals.TUMOUR_TABLE_NAME, tumour, stmtEditTumour,
                        Globals.StandardVariableNames.TumourID.toString());
            else
                return editRecord(Globals.TUMOUR_TABLE_NAME, tumour, stmtEditTumour,
                        Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME);
        } catch (SQLException ex) {
            invalidatePreparedStatement(strEditTumour, true);
            throw ex;
        }
    }

    /**
     * @param source
     * @param fromHoldingToProduction
     * @return
     * @throws RecordLockedException
     */
    public synchronized boolean editSource(Source source, boolean fromHoldingToProduction)
            throws RecordLockedException, SQLException {
        Connection connection = getDbConnection();
        try {
            PreparedStatement stmtEditSource = getCachedPreparedStatement(connection, strEditSource, true);
            if (fromHoldingToProduction)
                return editRecord(Globals.SOURCE_TABLE_NAME, source, stmtEditSource,
                        Globals.StandardVariableNames.SourceRecordID.toString());
            else
                return editRecord(Globals.SOURCE_TABLE_NAME, source, stmtEditSource,
                        Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME);
        } catch (SQLException ex) {
            invalidatePreparedStatement(strEditSource, true);
            throw ex;
        }
    }

    /**
     * @param tableName
     * @param record
     * @param stmtEditRecord
     * @return
     * @throws RecordLockedException
     */
    private synchronized boolean editRecord(String tableName, DatabaseRecord record,
                                            PreparedStatement stmtEditRecord, String idRecordVariable)
            throws RecordLockedException, SQLException, SecurityException {
        boolean bEdited = false;

        try {
            stmtEditRecord.clearParameters();

            DatabaseVariablesListElement[] tableVars = tableVariablesMap.get(tableName.toUpperCase());
            if (tableVars == null) {
                List<DatabaseVariablesListElement> list = new ArrayList<DatabaseVariablesListElement>();
                for (DatabaseVariablesListElement v : variables) {
                    if (v.getDatabaseTableName().equalsIgnoreCase(tableName)) {
                        list.add(v);
                    }
                }
                tableVars = list.toArray(new DatabaseVariablesListElement[list.size()]);
            }

            int variableNumber = 0;

            for (DatabaseVariablesListElement variable : tableVars) {
                variableNumber++;
                String variableType = variable.getVariableType();
                int variableLength = variable.getVariableLength();
                Object obj = record.getVariable(variable.getDatabaseVariableName());
                if (variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_ALPHA_NAME) ||
                        variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_ASIAN_TEXT_NAME) ||
                        variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_DICTIONARY_NAME) ||
                        variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_DATE_NAME) ||
                        variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_TEXT_AREA_NAME) ||
                        variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_UUID)) {
                    if (obj != null) {
                        try {
                            String strObj = obj.toString();
                            if (strObj.length() > 0) {
                                if (variableLength > 0 && strObj.length() > variableLength) {
                                    strObj = strObj.substring(0, variableLength);
                                }
                                stmtEditRecord.setString(variableNumber, strObj);
                            } else {
                                stmtEditRecord.setString(variableNumber, "");
                            }
                        } catch (java.lang.ClassCastException cce) {
                            debugOut("Cast to String Error. Type:" + variableType + ", Value: " + obj + ", Variable Number: " + variableNumber);
                            throw cce;
                        }
                    } else {
                        stmtEditRecord.setString(variableNumber, "");
                    }
                } else if (variableType.equalsIgnoreCase(Globals.VARIABLE_TYPE_NUMBER_NAME)) {
                    if (obj != null) {
                        try {
                            Integer intObj = (Integer) obj;
                            stmtEditRecord.setInt(variableNumber, intObj);
                        } catch (java.lang.ClassCastException cce) {
                            debugOut("Number " + variableType + " " + obj);
                            throw cce;
                        }
                    } else {
                        stmtEditRecord.setInt(variableNumber, -1);
                    }
                }
            }

            String idString = null;
            if (record instanceof Patient) {
                idString = Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME;
            } else if (record instanceof Tumour) {
                idString = Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME;
            } else if (record instanceof Source) {
                idString = Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME;
            }

            Integer idInt = null;
            if (!idString.equalsIgnoreCase(idRecordVariable)) {
                if (record instanceof Patient) {
                    String patientIDVariableName = globalToolBox
                            .translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientRecordID.toString())
                            .getDatabaseVariableName();
                    String patientRecordID = record.getVariableAsString(patientIDVariableName);
                    if (patientRecordID != null && !patientRecordID.isEmpty()) {
                        Patient patient = getPatientByPatientRecordID(patientRecordID);
                        if (patient != null) {
                            idInt = (Integer) patient.getVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME);
                        }
                    }
                } else if (record instanceof Tumour) {
                    String tumourIDVariableName = globalToolBox
                            .translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourID.toString())
                            .getDatabaseVariableName();
                    String tumourID = record.getVariableAsString(tumourIDVariableName);
                    if (tumourID != null && !tumourID.isEmpty()) {
                        Tumour tumour = getTumourByTumourID(tumourID);
                        if (tumour != null) {
                            idInt = (Integer) tumour.getVariable(Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME);
                        }
                    }
                } else if (record instanceof Source) {
                    String sourceIDVariableName = globalToolBox
                            .translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.SourceRecordID.toString())
                            .getDatabaseVariableName();
                    String sourceID = record.getVariableAsString(sourceIDVariableName);
                    if (sourceID != null && !sourceID.isEmpty()) {
                        Source source = getSourceBySourceID(sourceID);
                        if (source != null) {
                            idInt = (Integer) source.getVariable(Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME);
                        }
                    }
                }
            } else {
                idInt = (Integer) record.getVariable(idString);
            }

            if (idInt == null) {
                // If internal record ID could not be resolved from record instance, try lookup by business ID
                if (record instanceof Patient) {
                    String patientIDVariableName = globalToolBox
                            .translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientRecordID.toString())
                            .getDatabaseVariableName();
                    String patientRecordID = record.getVariableAsString(patientIDVariableName);
                    if (patientRecordID != null && !patientRecordID.isEmpty()) {
                        Patient patient = getPatientByPatientRecordID(patientRecordID);
                        if (patient != null) {
                            idInt = (Integer) patient.getVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME);
                            if (idInt != null) {
                                record.setVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME, idInt);
                            }
                        }
                    }
                    if (idInt == null) {
                        String patientIDColName = globalToolBox
                                .translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientID.toString())
                                .getDatabaseVariableName();
                        String patientID = record.getVariableAsString(patientIDColName);
                        if (patientID != null && !patientID.isEmpty()) {
                            Patient patient = getPatientByPatientID(patientID);
                            if (patient != null) {
                                idInt = (Integer) patient.getVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME);
                                if (idInt != null) {
                                    record.setVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME, idInt);
                                }
                            }
                        }
                    }
                } else if (record instanceof Tumour) {
                    String tumourIDVariableName = globalToolBox
                            .translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourID.toString())
                            .getDatabaseVariableName();
                    String tumourID = record.getVariableAsString(tumourIDVariableName);
                    if (tumourID != null && !tumourID.isEmpty()) {
                        Tumour tumour = getTumourByTumourID(tumourID);
                        if (tumour != null) {
                            idInt = (Integer) tumour.getVariable(Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME);
                            if (idInt != null) {
                                record.setVariable(Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME, idInt);
                            }
                        }
                    }
                } else if (record instanceof Source) {
                    String sourceIDVariableName = globalToolBox
                            .translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.SourceRecordID.toString())
                            .getDatabaseVariableName();
                    String sourceID = record.getVariableAsString(sourceIDVariableName);
                    if (sourceID != null && !sourceID.isEmpty()) {
                        Source source = getSourceBySourceID(sourceID);
                        if (source != null) {
                            idInt = (Integer) source.getVariable(Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME);
                            if (idInt != null) {
                                record.setVariable(Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME, idInt);
                            }
                        }
                    }
                }
            }

            if (idInt == null) {
                throw new SQLException("Cannot edit record in table " + tableName + ": record ID could not be determined.");
            }

            if (isRecordLocked(idInt, tableName))
                throw new RecordLockedException();

            stmtEditRecord.setInt(variableNumber + 1, idInt);

            int rowCount = stmtEditRecord.executeUpdate();

            // If this is a tumour we save the sources...
            if (record instanceof Tumour) {
                Tumour tumour = (Tumour) record;
                String tumourIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourID.toString()).getDatabaseVariableName();
                Object tumourID = tumour.getVariable(tumourIDVariableName);
                Set<Source> sources = tumour.getSources();
                // delete old sources
                try {
                    deleteSources(tumourID);
                } catch (DistributedTableDescriptionException ex) {
                    LOGGER.log(Level.SEVERE, null, ex);
                } catch (UnknownTableException ex) {
                    LOGGER.log(Level.SEVERE, null, ex);
                }
                // save each of the source records
                saveSources(tumourID, sources);
            }

            bEdited = true;

        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            throw sqle;
        } catch (Exception ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            throw new RuntimeException(ex);
        }

        return bEdited;
    }

    private synchronized boolean fillPopulationDatasetTables() {
        PopulationDataset pds = new PopulationDataset();
        pds.setReferencePopulationBool(true);
        pds.setPopulationDatasetName("World Standard Population");
        pds.setSource("SEGI 1960 / World Health Organization");
        pds.setDescription(PAPER_31_PDF);
        pds.setAgeGroupStructure(new AgeGroupStructure(5, 85));

        int i = 0;
        for (int ageGroupWeight : Globals.standardWorldPopulationWeights) {
            pds.addAgeGroup(new PopulationDatasetsEntry(i, 1, ageGroupWeight));
            pds.addAgeGroup(new PopulationDatasetsEntry(i, 2, ageGroupWeight));
            i++;
        }
        saveNewPopulationDataset(pds);

        pds = new PopulationDataset();
        pds.setReferencePopulationBool(true);
        pds.setPopulationDatasetName("European Standard Population");
        pds.setSource("World Health Organization");
        pds.setDescription(PAPER_31_PDF);
        pds.setAgeGroupStructure(new AgeGroupStructure(5, 85));

        i = 0;
        for (int ageGroupWeight : Globals.standardEuropeanPopulationWeights) {
            pds.addAgeGroup(new PopulationDatasetsEntry(i, 1, ageGroupWeight));
            pds.addAgeGroup(new PopulationDatasetsEntry(i, 2, ageGroupWeight));
            i++;
        }
        saveNewPopulationDataset(pds);

        pds = new PopulationDataset();
        pds.setReferencePopulationBool(true);
        pds.setPopulationDatasetName("WHO Standard Population");
        pds.setSource("World Health Organization");
        pds.setDescription(PAPER_31_PDF);
        pds.setAgeGroupStructure(new AgeGroupStructure(5, 85));

        i = 0;
        for (int ageGroupWeight : Globals.standardWHOPopulationWeights) {
            pds.addAgeGroup(new PopulationDatasetsEntry(i, 1, ageGroupWeight));
            pds.addAgeGroup(new PopulationDatasetsEntry(i, 2, ageGroupWeight));
            i++;
        }
        saveNewPopulationDataset(pds);

        return true;
    }

    private synchronized boolean fillDictionariesTable() {
        boolean bFilled = false;

        // Go through all the variable definitions
        for (Dictionary dic : dictionaryMap.values()) {
            saveDictionary(dic);
        }
        // fill individual dictionaries with default codes
        // Record status
        try {
            fillDictionary(Globals.StandardVariableNames.TumourRecordStatus, Globals.DEFAULT_DICTIONARIES_FOLDER + "/recordstatus.tsv");
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        // Check status
        try {
            fillDictionary(Globals.StandardVariableNames.CheckStatus, Globals.DEFAULT_DICTIONARIES_FOLDER + "/checkstatus.tsv");
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        // Person search
        try {
            fillDictionary(Globals.StandardVariableNames.PersonSearch, Globals.DEFAULT_DICTIONARIES_FOLDER + "/mpstatus.tsv");
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        // Topography
        try {
            fillDictionary(Globals.StandardVariableNames.Topography, Globals.DEFAULT_DICTIONARIES_FOLDER + "/topography.tsv");
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        // Morphology
        try {
            fillDictionary(Globals.StandardVariableNames.Morphology, Globals.DEFAULT_DICTIONARIES_FOLDER + "/morphology4.tsv");
            // TODO -- autofill five character morphologies as well...
            // fillDictionary(Globals.StandardVariableNames.Morphology, Globals.DEFAULT_DICTIONARIES_FOLDER + "/morphology5.tsv");
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        // Behaviour
        try {
            fillDictionary(Globals.StandardVariableNames.Behaviour, Globals.DEFAULT_DICTIONARIES_FOLDER + "/behaviour.tsv");
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        // Behaviour
        try {
            fillDictionary(Globals.StandardVariableNames.Grade, Globals.DEFAULT_DICTIONARIES_FOLDER + "/grade.tsv");
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        // Basis
        try {
            fillDictionary(Globals.StandardVariableNames.BasisDiagnosis, Globals.DEFAULT_DICTIONARIES_FOLDER + "/basis.tsv");
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        // Sex
        try {
            fillDictionary(Globals.StandardVariableNames.Sex, Globals.DEFAULT_DICTIONARIES_FOLDER + "/sex.tsv");
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }

        bFilled = true;

        return bFilled;
    }

    public synchronized static Map<Integer, Dictionary> buildDictionaryMap(Document doc) {

        Map<Integer, Dictionary> dictionariesMap = new LinkedHashMap<>();

        // NodeList dictionaries = variablesElement.getElementsByTagName(Globals.NAMESPACE + "dictionary");
        DatabaseDictionaryListElement[] dictionaries = canreg.common.Tools.getDictionaryListElements(doc, Globals.NAMESPACE);

        // Go through all the variable definitions
        for (DatabaseDictionaryListElement ddle : dictionaries) {
            Dictionary dic = new Dictionary();

            // Create dictionary
            dic.setDictionaryID(ddle.getDictionaryID());
            dic.setName(ddle.getName());
            dic.setFont(ddle.getFont());
            dic.setType(ddle.getType());
            dic.setCodeLength(ddle.getCodeLength());
            dic.setCategoryDescriptionLength(ddle.getCategoryDescriptionLength());
            dic.setFullDictionaryCodeLength(ddle.getFullDictionaryCodeLength());
            dic.setFullDictionaryDescriptionLength(ddle.getFullDictionaryDescriptionLength()); // Not implemented
            // dic.setLocked(ddle.isLocked());
            dic.setAllowCodesOfDifferentLength(ddle.isAllowCodesOfDifferentLength());

            dictionariesMap.put(ddle.getDictionaryID(), dic);
        }
        return dictionariesMap;
    }


    private synchronized Patient getPatient(int recordID, boolean lock) throws RecordLockedException {
        Patient record = null;
        ResultSetMetaData metadata;
        // we are allowed to read a record that is locked...
        if (lock && checkAndLockRecord(recordID, Globals.PATIENT_TABLE_NAME)) {
            throw new RecordLockedException();
        }
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtGetPatient = getCachedPreparedStatement(connection, STR_GET_PATIENT, false);
            stmtGetPatient.clearParameters();
            stmtGetPatient.setInt(1, recordID);
            try (ResultSet result = stmtGetPatient.executeQuery()) {
                metadata = result.getMetaData();
                int numberOfColumns = metadata.getColumnCount();
                if (result.next()) {
                    record = new Patient();
                    for (int i = 1; i <= numberOfColumns; i++) {
                        if (metadata.getColumnType(i) == java.sql.Types.VARCHAR) {
                            record.setVariable(metadata.getColumnName(i), result.getString(metadata.getColumnName(i)));
                        } else if (metadata.getColumnType(i) == java.sql.Types.INTEGER) {
                            record.setVariable(metadata.getColumnName(i), result.getInt(metadata.getColumnName(i)));
                        }
                    }
                }
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            invalidatePreparedStatement(STR_GET_PATIENT, false);
        }

        return record;
    }

    /**
     * Count the number of Patient records for the patientID of the Patient object
     * (usually Registry Number = "regno" column).
     *
     * @param patient the patient with the PatientID to be checked
     * @return the number of patients, 0 if not found of if patientID null or blank in Patient
     * @throws SQLException exception while runnning the query
     */
    public int countPatientByPatientID(Patient patient) throws SQLException {
        DatabaseVariablesListElement patientIDVariable =
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.PatientID.toString());
        String patientID = (String) patient.getVariable(
                Tools.toLowerCaseStandardized(patientIDVariable.getDatabaseVariableName()));
        if (patientID != null && !patientID.trim().isEmpty()) {
            return countPatientByPatientID(patientID);
        }
        return 0;
    }

    /**
     * Count the number of Patient records for a patientID (usually Registry Number = "regno" column)
     *
     * @param patientID the patient ID
     * @return the number of patients
     * @throws SQLException exception while runnning the query
     */
    public int countPatientByPatientID(String patientID) throws SQLException {
        int result = 0;
        try (Connection connection = getDbConnection();
             PreparedStatement statement = connection.prepareStatement(strCountPatientByRegistryNumber)) {
            statement.clearParameters();
            statement.setString(1, patientID);
            ResultSet resultSet = statement.executeQuery();
            if (resultSet.next()) {
                result = resultSet.getInt(1);
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            throw sqle;
        }
        return result;
    }

    /**
     * Count the number of Patient records for the patientRecordID of the Patient object
     *
     * @param patient the patient with the patientRecordID to be checked
     * @return the number of patients, 0 if not found of if patientRecordID null or blank in Patient
     * @throws SQLException exception while runnning the query
     */
    public int countPatientByPatientRecordID(Patient patient) throws SQLException {
        DatabaseVariablesListElement patientRecordIDVariable =
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.PatientRecordID.toString());
        String patientRecordID = (String) patient.getVariable(
                Tools.toLowerCaseStandardized(patientRecordIDVariable.getDatabaseVariableName()));
        if (patientRecordID != null && !patientRecordID.trim().isEmpty()) {
            return countPatientByPatientRecordID(patientRecordID);
        }
        return 0;
    }

    /**
     * Count the number of Patient records for a patientRecordID
     *
     * @param patientRecordID the patient RecordID
     * @return the number of patients
     * @throws SQLException exception while runnning the query
     */
    public int countPatientByPatientRecordID(String patientRecordID) throws SQLException {
        int result = 0;
        try (Connection connection = getDbConnection();
             PreparedStatement statement = connection.prepareStatement(strCountPatientByRecordID)) {
            statement.clearParameters();
            statement.setString(1, patientRecordID);
            ResultSet resultSet = statement.executeQuery();
            if (resultSet.next()) {
                result = resultSet.getInt(1);
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            throw sqle;
        }
        return result;
    }

    /**
     * Count the number of Tumour records for the tumourID of the tumour object
     *
     * @param tumour the tumour with the tumourID to be checked
     * @return the number of tumours, 0 if not found of if tumourID null or blank in Tumour
     * @throws SQLException exception while runnning the query
     */
    public int countTumourByTumourID(Tumour tumour) throws SQLException {
        DatabaseVariablesListElement tumourIDVariable =
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.TumourID.toString());
        String tumourID = (String) tumour.getVariable(
                Tools.toLowerCaseStandardized(tumourIDVariable.getDatabaseVariableName()));
        if (tumourID != null && !tumourID.trim().isEmpty()) {
            return countTumourByTumourID(tumourID);
        }
        return 0;
    }

    /**
     * Count the number of Tumour records for a tumourID
     *
     * @param tumourID the tumour  ID
     * @return the number of tumours
     * @throws SQLException exception while runnning the query
     */
    public int countTumourByTumourID(String tumourID) throws SQLException {
        int result = 0;
        try (Connection connection = getDbConnection();
             PreparedStatement statement = connection.prepareStatement(strCountTumourByTumourID)) {
            statement.clearParameters();
            statement.setString(1, tumourID);
            ResultSet resultSet = statement.executeQuery();
            if (resultSet.next()) {
                result = resultSet.getInt(1);
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            throw sqle;
        }
        return result;
    }

    /**
     * Count the number of Source records for the sourceRecordID of the Source object
     *
     * @param source the source with the sourceRecordID to be checked
     * @return the number of sources, 0 if not found of if sourceRecordID null or blank in Source
     * @throws SQLException exception while runnning the query
     */
    public int countSourceBySourceRecordID(Source source) throws SQLException {
        DatabaseVariablesListElement sourceRecordIDVariable =
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.SourceRecordID.toString());
        String sourceRecordID = (String) source.getVariable(
                Tools.toLowerCaseStandardized(sourceRecordIDVariable.getDatabaseVariableName()));
        if (sourceRecordID != null && !sourceRecordID.trim().isEmpty()) {
            return countSourceBySourceRecordID(sourceRecordID);
        }
        return 0;
    }

    /**
     * Count the number of Source records for a sourceRecordID
     *
     * @param sourceRecordID the patient RecordID
     * @return the number of sources
     * @throws SQLException exception while runnning the query
     */
    public int countSourceBySourceRecordID(String sourceRecordID) throws SQLException {
        int result = 0;
        try (Connection connection = getDbConnection();
             PreparedStatement statement = connection.prepareStatement(strCountSourceByRecordID)) {
            statement.clearParameters();
            statement.setString(1, sourceRecordID);
            ResultSet resultSet = statement.executeQuery();
            if (resultSet.next()) {
                result = resultSet.getInt(1);
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            throw sqle;
        }
        return result;
    }


    public synchronized Patient getPatientByPatientRecordID(String patientRecordID) {
        Patient record = null;
        ResultSetMetaData metadata;
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtGetPatientByPatientRecordID = getCachedPreparedStatement(connection, STR_GET_PATIENT_BY_PATIENT_RECORD_ID, false);
            stmtGetPatientByPatientRecordID.clearParameters();
            stmtGetPatientByPatientRecordID.setString(1, patientRecordID);
            try (ResultSet result = stmtGetPatientByPatientRecordID.executeQuery()) {
                metadata = result.getMetaData();
                int numberOfColumns = metadata.getColumnCount();
                if (result.next()) {
                    record = new Patient();
                    for (int i = 1; i <= numberOfColumns; i++) {
                        if (metadata.getColumnType(i) == java.sql.Types.VARCHAR) {
                            record.setVariable(metadata.getColumnName(i), result.getString(metadata.getColumnName(i)));
                        } else if (metadata.getColumnType(i) == java.sql.Types.INTEGER) {
                            record.setVariable(metadata.getColumnName(i), result.getInt(metadata.getColumnName(i)));
                        }
                    }
                }
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            invalidatePreparedStatement(STR_GET_PATIENT_BY_PATIENT_RECORD_ID, false);
        }

        return record;
    }

    public synchronized Patient getPatientByPatientID(String patientID) {
        if (patientID == null || patientID.isEmpty() || patientIDVariableName == null) {
            return null;
        }
        Patient record = null;
        String query = "SELECT * FROM APP.PATIENT WHERE " + patientIDVariableName + " = ?";
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmt = getCachedPreparedStatement(connection, query, false);
            stmt.clearParameters();
            stmt.setString(1, patientID);
            try (ResultSet result = stmt.executeQuery()) {
                ResultSetMetaData metadata = result.getMetaData();
                int numberOfColumns = metadata.getColumnCount();
                if (result.next()) {
                    record = new Patient();
                    for (int i = 1; i <= numberOfColumns; i++) {
                        if (metadata.getColumnType(i) == java.sql.Types.VARCHAR) {
                            record.setVariable(metadata.getColumnName(i), result.getString(metadata.getColumnName(i)));
                        } else if (metadata.getColumnType(i) == java.sql.Types.INTEGER) {
                            record.setVariable(metadata.getColumnName(i), result.getInt(metadata.getColumnName(i)));
                        }
                    }
                }
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            invalidatePreparedStatement(query, false);
        }
        return record;
    }

    private synchronized Tumour getTumour(int recordID, boolean lock) throws RecordLockedException {
        Tumour record = null;
        ResultSetMetaData metadata;
        if (lock && checkAndLockRecord(recordID, Globals.TUMOUR_TABLE_NAME)) {
            throw new RecordLockedException();
        }
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtGetTumour = getCachedPreparedStatement(connection, STR_GET_TUMOUR, false);
            stmtGetTumour.clearParameters();
            stmtGetTumour.setInt(1, recordID);
            Object tumourID = null;
            try (ResultSet result = stmtGetTumour.executeQuery()) {
                metadata = result.getMetaData();
                int numberOfColumns = metadata.getColumnCount();
                if (result.next()) {
                    record = new Tumour();
                    for (int i = 1; i <= numberOfColumns; i++) {
                        if (metadata.getColumnType(i) == java.sql.Types.VARCHAR) {
                            record.setVariable(metadata.getColumnName(i), result.getString(metadata.getColumnName(i)));
                        } else if (metadata.getColumnType(i) == java.sql.Types.INTEGER) {
                            record.setVariable(metadata.getColumnName(i), result.getInt(metadata.getColumnName(i)));
                        }
                    }
                }
                if (record != null) {
                    String recordIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourID.toString()).getDatabaseVariableName();
                    tumourID = record.getVariable(recordIDVariableName);
                }
            }
            if (record != null) {
                Set<Source> sources = null;
                try {
                    // We don't lock the sources...
                    sources = getSourcesByTumourID(tumourID, false);
                } catch (DistributedTableDescriptionException ex) {
                    LOGGER.log(Level.SEVERE, null, ex);
                } catch (UnknownTableException ex) {
                    LOGGER.log(Level.SEVERE, null, ex);
                }
                record.setSources(sources);
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            invalidatePreparedStatement(STR_GET_TUMOUR, false);
        }
        return record;
    }

    public synchronized Tumour getTumourByTumourID(String tumourID) throws RecordLockedException {
        Tumour record = null;
        ResultSetMetaData metadata;

        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtGetTumourByTumourID = getCachedPreparedStatement(connection, STR_GET_TUMOUR_BY_TUMOUR_ID, false);
            stmtGetTumourByTumourID.clearParameters();
            stmtGetTumourByTumourID.setString(1, tumourID);
            try (ResultSet result = stmtGetTumourByTumourID.executeQuery()) {
                metadata = result.getMetaData();
                int numberOfColumns = metadata.getColumnCount();
                if (result.next()) {
                    record = new Tumour();
                    for (int i = 1; i <= numberOfColumns; i++) {
                        if (metadata.getColumnType(i) == java.sql.Types.VARCHAR) {
                            record.setVariable(metadata.getColumnName(i), result.getString(metadata.getColumnName(i)));
                        } else if (metadata.getColumnType(i) == java.sql.Types.INTEGER) {
                            record.setVariable(metadata.getColumnName(i), result.getInt(metadata.getColumnName(i)));
                        }
                    }
                }
            }

            if (record != null) {
                Set<Source> sources = null;
                try {
                    // We don't lock the sources...
                    sources = getSourcesByTumourID(tumourID, false);
                } catch (DistributedTableDescriptionException ex) {
                    LOGGER.log(Level.SEVERE, null, ex);
                } catch (UnknownTableException ex) {
                    LOGGER.log(Level.SEVERE, null, ex);
                }
                record.setSources(sources);
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            invalidatePreparedStatement(STR_GET_TUMOUR_BY_TUMOUR_ID, false);
        }
        return record;
    }

    private synchronized Source getSource(int recordID, boolean lock) throws RecordLockedException {
        Source record = null;
        ResultSetMetaData metadata;
        if (lock && checkAndLockRecord(recordID, Globals.SOURCE_TABLE_NAME)) {
            throw new RecordLockedException();
        }
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtGetSource = getCachedPreparedStatement(connection, STR_GET_SOURCE, false);
            stmtGetSource.clearParameters();
            stmtGetSource.setInt(1, recordID);
            try (ResultSet result = stmtGetSource.executeQuery()) {
                metadata = result.getMetaData();
                int numberOfColumns = metadata.getColumnCount();
                if (result.next()) {
                    record = new Source();
                    for (int i = 1; i <= numberOfColumns; i++) {
                        if (metadata.getColumnType(i) == java.sql.Types.VARCHAR) {
                            record.setVariable(metadata.getColumnName(i), result.getString(metadata.getColumnName(i)));
                        } else if (metadata.getColumnType(i) == java.sql.Types.INTEGER) {
                            record.setVariable(metadata.getColumnName(i), result.getInt(metadata.getColumnName(i)));
                        }
                    }
                }
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            invalidatePreparedStatement(STR_GET_SOURCE, false);
        }
        return record;
    }

    public synchronized Source getSourceBySourceID(String sourceID) throws RecordLockedException {
        Source record = null;
        ResultSetMetaData metadata;

        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtGetSourceBySourceID = getCachedPreparedStatement(connection, STR_GET_SOURCE_BY_SOURCE_ID, false);
            stmtGetSourceBySourceID.clearParameters();
            stmtGetSourceBySourceID.setString(1, sourceID);
            try (ResultSet result = stmtGetSourceBySourceID.executeQuery()) {
                metadata = result.getMetaData();
                int numberOfColumns = metadata.getColumnCount();
                if (result.next()) {
                    record = new Source();
                    for (int i = 1; i <= numberOfColumns; i++) {
                        if (metadata.getColumnType(i) == java.sql.Types.VARCHAR) {
                            record.setVariable(metadata.getColumnName(i), result.getString(metadata.getColumnName(i)));
                        } else if (metadata.getColumnType(i) == java.sql.Types.INTEGER) {
                            record.setVariable(metadata.getColumnName(i), result.getInt(metadata.getColumnName(i)));
                        }
                    }
                }
            }
        } catch (SQLException sqle) {
            LOGGER.log(Level.SEVERE, null, sqle);
            invalidatePreparedStatement(STR_GET_SOURCE_BY_SOURCE_ID, false);
        }
        return record;
    }

    public synchronized String getNextPatientID() {
        if (lastAllocatedPatientID != null) {
            lastAllocatedPatientID = canreg.common.Tools.increment(lastAllocatedPatientID);
            return lastAllocatedPatientID;
        }

        String patientID = null;
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtGetHighestPatientID = getCachedPreparedStatement(connection, strGetHighestPatientID, false);
            stmtGetHighestPatientID.clearParameters();
            try (ResultSet result = stmtGetHighestPatientID.executeQuery()) {
                if (result.next()) {
                    String highestPatientID = result.getString(1);
                    if (highestPatientID != null) {
                        patientID = canreg.common.Tools.increment(highestPatientID);
                    }
                }
            }
            if (patientID == null) {
                int year = Calendar.getInstance().get(Calendar.YEAR);
                patientID = year + "";
                int patientIDlength = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientID.toString()).getVariableLength();
                while (patientID.length() < patientIDlength - 1) {
                    patientID += "0";
                }
                if (patientID.length() == patientIDlength - 1) {
                    patientID += "1";
                }
            }
            lastAllocatedPatientID = patientID;
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            invalidatePreparedStatement(strGetHighestPatientID, false);
        }
        return patientID;
    }

    public synchronized String getNextTumourID(String patientRecordID) {
        String tumourID = null;
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtGetHighestTumourID = getCachedPreparedStatement(connection, strGetHighestTumourID, false);
            stmtGetHighestTumourID.clearParameters();
            String safePatientRecordID = patientRecordID != null ? patientRecordID.trim() : "";
            DatabaseVariablesListElement pridTumourVar = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientRecordIDTumourTable.toString());
            int maxPridLength = pridTumourVar != null ? pridTumourVar.getVariableLength() : 0;
            if (maxPridLength > 0 && safePatientRecordID.length() > maxPridLength) {
                safePatientRecordID = safePatientRecordID.substring(0, maxPridLength);
            }
            stmtGetHighestTumourID.setString(1, safePatientRecordID);
            try (ResultSet result = stmtGetHighestTumourID.executeQuery()) {
                if (result.next()) {
                    String highestTumourID = result.getString(1);
                    if (highestTumourID != null && highestTumourID.trim().length() > 0) {
                        tumourID = canreg.common.Tools.increment(highestTumourID);
                    }
                }
            }
            int tumourIDlength = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourID.toString()).getVariableLength();
            if (tumourID == null) {
                tumourID = safePatientRecordID;
                while (tumourID.length() < tumourIDlength - 1) {
                    tumourID += "0";
                }
                if (tumourID.length() == tumourIDlength - 1) {
                    tumourID += "1";
                }
            }
            if (tumourIDlength > 0 && tumourID.length() > tumourIDlength) {
                tumourID = tumourID.substring(0, tumourIDlength);
            }
            if (tumourID != null) {
                while (countTumourByTumourID(tumourID) > 0) {
                    tumourID = canreg.common.Tools.increment(tumourID);
                    if (tumourIDlength > 0 && tumourID.length() > tumourIDlength) {
                        tumourID = tumourID.substring(tumourID.length() - tumourIDlength);
                    }
                }
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            invalidatePreparedStatement(strGetHighestTumourID, false);
        }
        return tumourID;
    }

    public synchronized String getNextPatientRecordID(String patientID) {
        String patientRecordID = null;
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtGetHighestPatientRecordID = getCachedPreparedStatement(connection, strGetHighestPatientRecordID, false);
            stmtGetHighestPatientRecordID.clearParameters();
            stmtGetHighestPatientRecordID.setString(1, patientID);
            try (ResultSet result = stmtGetHighestPatientRecordID.executeQuery()) {
                if (result.next()) {
                    String highestPatientRecordID = result.getString(1);
                    if (highestPatientRecordID != null) {
                        patientRecordID = canreg.common.Tools.increment(highestPatientRecordID);
                    }
                }
            }
            if (patientRecordID == null) {
                patientRecordID = formatInitialPatientRecordID(patientID);
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            invalidatePreparedStatement(strGetHighestPatientRecordID, false);
        }
        return patientRecordID;
    }

    public synchronized String getNextSourceID(String tumourRecordID) {
        String sourceID = null;
        try {
            Connection connection = getDbConnection();
            PreparedStatement stmtGetHighestSourceRecordID = getCachedPreparedStatement(connection, strGetHighestSourceRecordID, false);
            stmtGetHighestSourceRecordID.clearParameters();
            stmtGetHighestSourceRecordID.setString(1, tumourRecordID);
            try (ResultSet result = stmtGetHighestSourceRecordID.executeQuery()) {
                if (result.next()) {
                    String highestSourceID = result.getString(1);
                    if (highestSourceID != null) {
                        sourceID = canreg.common.Tools.increment(highestSourceID);
                    }
                }
            }
            if (sourceID == null) {
                sourceID = tumourRecordID;
                int sourceIDlength = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.SourceRecordID.toString()).getVariableLength();
                while (sourceID.length() < sourceIDlength - 1) {
                    sourceID += "0";
                }
                if (sourceID.length() == sourceIDlength - 1) {
                    sourceID += "1";
                }
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            invalidatePreparedStatement(strGetHighestSourceRecordID, false);
        }
        return sourceID;
    }

    //not used
    public synchronized String getNextTumourRecordID() {
        String tumourRecordID = null;
        try {
            ResultSet result = stmtGetHighestTumourRecordID.executeQuery();
            result.next();
            String highestTumourRecordID = result.getString(1);
            if (highestTumourRecordID != null) {
                tumourRecordID = canreg.common.Tools.increment(highestTumourRecordID);
            } else {
                tumourRecordID = "1";
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        return tumourRecordID;
    }

    protected synchronized void dropAndRebuildUsersTable() {
        try {
            Statement statement;
            statement = dbConnection.createStatement();
            statement.execute("DROP TABLE " + Globals.SCHEMA_NAME + ".USERS");
            statement.execute(QueryGenerator.strCreateUsersTable());
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
    }

    private Set<Source> getSourcesByTumourID(Object tumourID, boolean lock) throws SQLException, DistributedTableDescriptionException, UnknownTableException, RecordLockedException {
        Set<Source> sources = Collections.synchronizedSet(new LinkedHashSet<Source>());
        if (tumourID == null) {
            return sources;
        }
        String recordIDVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(
                Globals.StandardVariableNames.TumourIDSourceTable.toString()).getDatabaseVariableName();
        String sql = "SELECT * FROM " + Globals.SCHEMA_NAME + "." + Globals.SOURCE_TABLE_NAME
                + " WHERE " + recordIDVariableName + " = ?";

        Connection connection = getDbConnection();
        try {
            PreparedStatement stmt = getCachedPreparedStatement(connection, sql, false);
            stmt.clearParameters();
            stmt.setString(1, tumourID.toString());
            try (ResultSet result = stmt.executeQuery()) {
                ResultSetMetaData metadata = result.getMetaData();
                int numberOfColumns = metadata.getColumnCount();
                while (result.next()) {
                    Source source = new Source();
                    for (int i = 1; i <= numberOfColumns; i++) {
                        String colName = metadata.getColumnName(i);
                        if (metadata.getColumnType(i) == java.sql.Types.VARCHAR) {
                            source.setVariable(colName, result.getString(i));
                        } else if (metadata.getColumnType(i) == java.sql.Types.INTEGER) {
                            int val = result.getInt(i);
                            if (!result.wasNull()) {
                                source.setVariable(colName, val);
                            }
                        }
                    }
                    if (lock) {
                        Object sridObj = source.getVariable(Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME);
                        if (sridObj instanceof Integer) {
                            if (checkAndLockRecord((Integer) sridObj, Globals.SOURCE_TABLE_NAME)) {
                                throw new RecordLockedException();
                            }
                        }
                    }
                    sources.add(source);
                }
            }
        } catch (SQLException sqle) {
            invalidatePreparedStatement(sql, false);
            throw sqle;
        }
        return sources;
    }

    /**
     * Simple console trace to system.out for debug purposes only.
     *
     * @param msg the message to be printed to the console
     */
    private static void debugOut(String msg) {
        if (DEBUG) {
            LOGGER.log(Level.INFO, msg);
        }
    }

    private DbConnectionWrapper dbConnection;
    private Properties dbProperties;
    private String bootPassword = null;
    private boolean isConnected;
    private final String registryCode;
    private final Document doc;
    private Map<Integer, Dictionary> dictionaryMap;
    private final Map<String, Set<Integer>> locksMap;
    private final Map<String, DistributedTableDataSource> distributedDataSources;
    private final Map<String, Statement> activeStatements;
    private boolean tableOfDictionariesFilled = true;
    private boolean tableOfPopulationDataSets = true;
    private PreparedStatement stmtGetHighestTumourRecordID; // not used
    private final String ns = Globals.NAMESPACE;
    private final String patientIDVariableName;
    private final String patientRecordIDVariableName;
    private final String tumourIDVariableName;
    private final String sourceRecordIDVariableName;
    private static final String STR_GET_PATIENT
            = "SELECT * FROM APP.PATIENT "
            + "WHERE " + Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME + " = ?";
    private static final String STR_GET_PATIENT_BY_PATIENT_RECORD_ID = "SELECT * FROM APP.PATIENT WHERE PATIENTRECORDID = ?";
    private static final String STR_GET_PATIENTS
            = "SELECT * FROM APP.PATIENT";
    private static final String STR_COUNT_PATIENTS
            = "SELECT COUNT(*) FROM APP.PATIENT";
    private static final String STR_COUNT_SOURCES
            = "SELECT COUNT(*) FROM APP.SOURCE";
    private static final String STR_GET_SOURCES
            = "SELECT * FROM APP.SOURCE";
    private final String strGetPatientsAndTumours;
    private final String strCountPatientsAndTumours;
    private final String strGetSourcesAndTumours;
    private final String strCountSourcesAndTumours;
    private final String strGetSourcesAndTumoursAndPatients;
    private final String strCountSourcesAndTumoursAndPatients;
    private static final String STR_GET_TUMOUR
            = "SELECT * FROM APP.TUMOUR "
            + "WHERE " + Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME + " = ?";
    private static final String STR_GET_TUMOUR_BY_TUMOUR_ID
            = "SELECT * FROM APP.TUMOUR "
            + "WHERE " + Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME_FOR_HOLDING + " = ?";
    private static final String STR_GET_SOURCE
            = "SELECT * FROM APP.Source "
            + "WHERE " + Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME + " = ?";
    private static final String STR_GET_SOURCE_BY_SOURCE_ID
            = "SELECT * FROM APP.Source "
            + "WHERE " + Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME_FOR_HOLDING + " = ?";
    private static final String STR_GET_TUMOURS
            = "SELECT * FROM APP.TUMOUR";
    private static final String STR_COUNT_TUMOURS
            = "SELECT COUNT(*) FROM APP.TUMOUR";
    private static final String STR_GET_DICTIONARY
            = "SELECT * FROM APP.DICTIONARIES WHERE ID = ?";
    private static final String STR_GET_DICTIONARIES
            = "SELECT * FROM APP.DICTIONARIES ";
    private static final String STR_GET_DICTIONARY_ENTRY
            = "SELECT * FROM APP.DICTIONARY "
            + "WHERE ID = ?";

    private static final String STR_GET_POPULATION_DATASET_ENTRIES
            = "SELECT * FROM APP.PDSET ";

    private static final String STR_DELETE_PATIENT_RECORD
            = "DELETE FROM APP.PATIENT "
            + "WHERE " + Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME + " = ?";
    private static final String STR_DELETE_SOURCE_RECORD
            = "DELETE FROM APP.SOURCE "
            + "WHERE " + Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME + " = ?";
    private static final String STR_DELETE_TUMOUR_RECORD
            = "DELETE FROM APP.TUMOUR "
            + "WHERE " + Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME + " = ?";
    private static final String STR_DELETE_DICTIONARY_ENTRIES
            = "DELETE FROM APP.DICTIONARY "
            + "WHERE DICTIONARY = ?";
    private static final String STR_CLEAR_NAME_SEX_TABLE
            = "DELETE FROM APP.NAMESEX";
    private static final String STR_DELETE_POPULATION_DATASET
            = "DELETE FROM APP.PDSETS "
            + "WHERE PDS_ID = ?";
    private static final String STR_DELETE_POPULATION_DATASET_ENTRIES
            = "DELETE FROM APP.PDSET "
            + "WHERE PDS_ID = ?";
    private static final String STR_GET_USER_BY_USER_NAME
            = "SELECT * FROM APP.USERS WHERE username = ?";
    // The Dynamic ones
    private final String strMaxNumberOfSourcesPerTumourRecord;
    private final String strSavePatient;
    private final String strSaveTumour;
    private final String strSaveSource;
    private final String strEditPatient;
    private final String strEditTumour;
    private final String strEditSource;
    private final String strSaveDictionary;
    private final String strSaveDictionaryEntry;
    private final String strSavePopoulationDataset;
    private final String strSavePopoulationDatasetsEntry;
    private final String strSaveNameSexRecord;
    private final String strDeleteNameSexRecord;
    private final String strGetHighestPatientID;
    private final String strGetHighestTumourID;
    private final String strGetHighestPatientRecordID;
    private final String strGetHighestSourceRecordID;
    private final String strCountPatientByRegistryNumber;
    private final String strCountPatientByRecordID;
    private final String strCountTumourByTumourID;
    private final String strCountSourceByRecordID;
    /* We don't use tumour record ID...
     private String strGetHighestTumourRecordID;
     */
    private final GlobalToolBox globalToolBox;

    private synchronized void saveSources(Object tumourID, Set<Source> sources) throws SQLException {
        if (sources != null) {
            String tumourIDSourceTableVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourIDSourceTable.toString()).getDatabaseVariableName();
            for (Source source : sources) {
                source.setVariable(tumourIDSourceTableVariableName, tumourID);
                // FIXME: connection is not used
                try (Connection connection = getDbConnection()) {
                    saveSource(source);
                } catch (RecordLockedException ex) {
                    LOGGER.log(Level.SEVERE, null, ex);
                }
            }
        }
    }

    private synchronized void deleteSources(Object tumourID)
            throws SQLException, DistributedTableDescriptionException, UnknownTableException, RecordLockedException {
        Set<Source> sources = getSourcesByTumourID(tumourID, false);
        if (sources != null) {
            for (Source source : sources) {
                if (source != null) {
                    int recordID = (Integer) source.getVariable(Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME);
                    deleteSourceRecord(recordID);
                }
            }
        }
    }

    public synchronized void releaseRecord(int recordID, String tableName) {
        // release a locked record
        Set lockSet = locksMap.get(tableName);
        if (lockSet != null) {
            lockSet.remove(recordID);
        }
    }

    /**
     * Method that check if a record in a table is already lock
     * and lock it if it's not the case
     *
     * @param recordID  the id of the record
     * @param tableName name of  the table in the database
     * @return true if the record was already locked, else false
     */
    private synchronized boolean checkAndLockRecord(int recordID, String tableName) {
        boolean wasLocked = false;
        Set<Integer> lockSet = locksMap.get(tableName);
        // if the wasLocked set is null create a new wasLocked set
        if (lockSet == null) {
            lockSet = new TreeSet<>();
            locksMap.put(tableName, lockSet);
        } else {
            wasLocked = lockSet.contains(recordID);
        }
        if (!wasLocked) {
            lockSet.add(recordID);
        }
        return wasLocked;
    }

    private synchronized boolean isRecordLocked(int recordID, String tableName) {
        boolean lock = false;
        Set lockSet = locksMap.get(tableName);
        if (lockSet != null) {
            lock = lockSet.contains(recordID);
        }
        return lock;
    }

    public DatabaseStats getDatabaseStats() {
        DatabaseStats dbs = new DatabaseStats();
        try (Connection connection = getDbConnection();
             PreparedStatement stmtMaxNumberOfSourcesPerTumourRecord = connection.prepareStatement(
                     strMaxNumberOfSourcesPerTumourRecord);
             ResultSet result = stmtMaxNumberOfSourcesPerTumourRecord.executeQuery()) {
            if (result.next()) {
                int maxNumberOfSourcesPerTumourRecord = result.getInt(1);
                dbs.setMaxNumberOfSourcesPerTumourRecord(maxNumberOfSourcesPerTumourRecord);
            }
        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
        }
        return dbs;
    }

    public boolean interruptQuery(String resultSetID) throws SQLException {
        Statement statement = activeStatements.get(resultSetID);
        if (statement != null) {
            statement.cancel();
            return true;
        } else {
            return false;
        }
    }

    private DistributedTableDataSource initiatePersonSearchQuery(DatabaseFilter filter, Statement statement) throws SQLException, DistributedTableDescriptionException {
        ResultSet result;
        String query; // the sql query
        String rangePart; // the sql query part where the ID range is set
        String blockAttributesPart = ""; // the sql query part where the blocked attributes are listed
        int rowCount = -1;
        DistributedTableDataSource dataSource;
        StringBuilder whereQuery; // the "WHERE" sql query part
        ArrayList<String> useWhereQueryParts = new ArrayList<>(); // arrayList which contains the different parts of the "WHERE" section

        // This part is used during the global duplicate person search
        if ((filter.getRangeStart() != null && filter.getRangeStart().length() > 0) || (filter.getRangeEnd() != null && filter.getRangeEnd().length() > 0)) {
            rangePart = QueryGenerator.buildRangePart(filter);
            if (rangePart.length() > 0) {
                useWhereQueryParts.add(rangePart);
            }
        }
        // this part is used during a single person duplicate search
        if ( filter.getFilterString() != null && filter.getFilterString().length() > 0 ) {
            useWhereQueryParts.add(filter.getFilterString()); //
        }

        whereQuery = new StringBuilder((useWhereQueryParts.size() > 0) ? " WHERE " + useWhereQueryParts.get(0) : "");
        // normally, useWhereQueryParts size should always be 1
        for (int i = 1; i < useWhereQueryParts.size(); i++) {
            whereQuery.append(" AND ").append(useWhereQueryParts.get(i));
        }

        query = "SELECT " + Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME + " FROM APP.PATIENT" + whereQuery;
        try {
            result = statement.executeQuery(query);
        } catch (java.sql.SQLSyntaxErrorException ex) {
            throw ex;
        }
        // counting rows
        if (result.last()) {
            rowCount = result.getRow();
            result.first();
        }

        if (rowCount > 0) {
            dataSource = new DistributedTableDataSourceResultSetImpl(rowCount, result);
        } else {
            dataSource = new DistributedTableDataSourceResultSetImpl(result);
        }

        return dataSource;
    }

    private DistributedTableDataSource initiateFrequenciesByYearQuery(DatabaseFilter filter, Statement statement, String tableName) throws SQLException, DistributedTableDescriptionException {
        ResultSet result;
        String query = "";
        String rangePart = "";
        int rowCount = -1;
        DistributedTableDataSource dataSource;

        Set<DatabaseVariablesListElement> filterVariables;
        String filterString = filter.getFilterString();

        if (!filterString.isEmpty()) {
            if ((tableName.equalsIgnoreCase(Globals.TUMOUR_TABLE_NAME))) {
                filterString = " WHERE ( " + filterString + " )";
            } else {
                filterString = " AND ( " + filterString + " )";
            }
        }

        // Add the range part
        if ((filter.getRangeStart() != null && filter.getRangeStart().length() > 0) || (filter.getRangeEnd() != null && filter.getRangeEnd().length() > 0)) {
            if (!filterString.isEmpty()) {
                filterString += " AND ";
            } else {
                filterString += " WHERE ";
            }
            String rangeFilterString = QueryGenerator.buildRangePart(filter);
            filterString += rangeFilterString;
        }
        filterVariables = filter.getDatabaseVariables();
        String variablesList = "";
        if (filterVariables.size() > 0) {
            for (DatabaseVariablesListElement variable : filterVariables) {
                if (variable != null) {
                    variablesList += ", APP." + variable.getDatabaseTableName() + "." + variable.getDatabaseVariableName();
                }
            }
        }
        String patientIDVariableNamePatientTable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientRecordID.toString()).getDatabaseVariableName();
        String patientIDVariableNameTumourTable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.PatientRecordIDTumourTable.toString()).getDatabaseVariableName();
        String incidenceDateVariableName = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.IncidenceDate.toString()).getDatabaseVariableName();
        String tumourIDVariableNameSourceTable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourIDSourceTable.toString()).getDatabaseVariableName();
        String tumourIDVariableNameTumourTable = globalToolBox.translateStandardVariableNameToDatabaseListElement(Globals.StandardVariableNames.TumourID.toString()).getDatabaseVariableName();

        if (tableName.equalsIgnoreCase(Globals.TUMOUR_AND_PATIENT_JOIN_TABLE_NAME)
                || tableName.equalsIgnoreCase(Globals.PATIENT_TABLE_NAME)) {
            query = "SELECT SUBSTR(" + incidenceDateVariableName + ",1,4) as \"YEAR\" " + variablesList + ", COUNT(*) as Cases "
                    + "FROM APP.TUMOUR, APP.PATIENT "
                    + "WHERE APP.PATIENT." + patientIDVariableNamePatientTable + " = APP.TUMOUR." + patientIDVariableNameTumourTable + " "
                    + filterString + " "
                    + "GROUP BY SUBSTR(" + incidenceDateVariableName + ",1,4) " + variablesList + " "
                    + "ORDER BY SUBSTR(" + incidenceDateVariableName + ",1,4) " + variablesList;
        } else if (tableName.equalsIgnoreCase(Globals.SOURCE_TABLE_NAME)
                || tableName.equalsIgnoreCase(Globals.SOURCE_AND_TUMOUR_JOIN_TABLE_NAME)) {
            query = "SELECT SUBSTR(" + incidenceDateVariableName + ",1,4) as \"YEAR\" " + variablesList + ", COUNT(*) as Cases "
                    + "FROM APP.SOURCE, APP.TUMOUR "
                    + "WHERE APP.SOURCE." + tumourIDVariableNameSourceTable + " = APP.TUMOUR." + tumourIDVariableNameTumourTable + " "
                    + filterString + " "
                    + "GROUP BY SUBSTR(" + incidenceDateVariableName + ",1,4) " + variablesList + " "
                    + "ORDER BY SUBSTR(" + incidenceDateVariableName + ",1,4) " + variablesList;
        } else if (tableName.equalsIgnoreCase(Globals.TUMOUR_TABLE_NAME)) {
            query = "SELECT SUBSTR(" + incidenceDateVariableName + ",1,4) as \"YEAR\" " + variablesList + ", COUNT(*) as Cases "
                    + "FROM APP.TUMOUR "
                    + (filterString.trim().length() > 0 ? filterString + " " : "")
                    + "GROUP BY SUBSTR(" + incidenceDateVariableName + ",1,4) " + variablesList + " "
                    + "ORDER BY SUBSTR(" + incidenceDateVariableName + ",1,4) " + variablesList;
        } else if (tableName.equalsIgnoreCase(Globals.SOURCE_AND_TUMOUR_AND_PATIENT_JOIN_TABLE_NAME)) {
            query = "SELECT SUBSTR(" + incidenceDateVariableName + ",1,4) as \"YEAR\" " + variablesList + ", COUNT(*) as Cases "
                    + "FROM APP.SOURCE, APP.TUMOUR, APP.PATIENT "
                    + "WHERE APP.SOURCE." + tumourIDVariableNameSourceTable + " = APP.TUMOUR." + tumourIDVariableNameTumourTable + " "
                    + "AND APP.PATIENT." + patientIDVariableNamePatientTable + " = APP.TUMOUR." + patientIDVariableNameTumourTable + " "
                    + filterString + " "
                    + "GROUP BY SUBSTR(" + incidenceDateVariableName + ",1,4) " + variablesList + " "
                    + "ORDER BY SUBSTR(" + incidenceDateVariableName + ",1,4) " + variablesList;
        }
        LOGGER.info(query);
        try {
            result = statement.executeQuery(query);
        } catch (java.sql.SQLSyntaxErrorException ex) {
            throw ex;
        }

        if (rowCount > 0) {
            dataSource = new DistributedTableDataSourceResultSetImpl(rowCount, result);
        } else {
            dataSource = new DistributedTableDataSourceResultSetImpl(result);
        }

        return dataSource;
    }

    private DistributedTableDataSource initiateTableQuery(DatabaseFilter filter, Statement statement, String tableName) throws UnknownTableException, SQLException, DistributedTableDescriptionException {
        ResultSet result;
        int rowCount = -1;
        DistributedTableDataSource dataSource;

        counterStringBuilder.delete(0, counterStringBuilder.length());
        getterStringBuilder.delete(0, getterStringBuilder.length());
        filterStringBuilder.delete(0, filterStringBuilder.length());

        boolean joinedTables = false;

        if (tableName.equalsIgnoreCase(Globals.TUMOUR_TABLE_NAME)) {
            counterStringBuilder.append(STR_COUNT_TUMOURS);
            getterStringBuilder.append(STR_GET_TUMOURS);
        } else if (tableName.equalsIgnoreCase(Globals.PATIENT_TABLE_NAME)) {
            counterStringBuilder.append(STR_COUNT_PATIENTS);
            getterStringBuilder.append(STR_GET_PATIENTS);
        } else if (tableName.equalsIgnoreCase(Globals.SOURCE_TABLE_NAME)) {
            counterStringBuilder.append(STR_COUNT_SOURCES);
            getterStringBuilder.append(STR_GET_SOURCES);
        } else if (tableName.equalsIgnoreCase(Globals.TUMOUR_AND_PATIENT_JOIN_TABLE_NAME)) {
            counterStringBuilder.append(strCountPatientsAndTumours);
            getterStringBuilder.append(strGetPatientsAndTumours);
            joinedTables = true;
        } else if (tableName.equalsIgnoreCase(Globals.SOURCE_AND_TUMOUR_JOIN_TABLE_NAME)) {
            counterStringBuilder.append(strCountSourcesAndTumours);
            getterStringBuilder.append(strGetSourcesAndTumours);
            joinedTables = true;
        } else if (tableName.equalsIgnoreCase(Globals.SOURCE_AND_TUMOUR_AND_PATIENT_JOIN_TABLE_NAME)) {
            counterStringBuilder.append(strCountSourcesAndTumoursAndPatients);
            getterStringBuilder.append(strGetSourcesAndTumoursAndPatients);
            joinedTables = true;
        } else {
            throw new UnknownTableException("Unknown table name.");
        }
        String filterString = filter.getFilterString();
        int parentesOverskudd = 0;
        if (!filterString.isEmpty()) {
            if (joinedTables) {
                filterStringBuilder.append(" AND ").append("(").append(filterString);
                parentesOverskudd++;
            } else {
                filterStringBuilder.append(" WHERE ").append("(").append(filterString).append(")");
            }
        }
        //else {
        //    filterStringBuilder = filterStringBuilder.append("(").append(filter.getFilterString()).append(")");
        // }

        // Add the range part
        if ((filter.getRangeStart() != null
                && filter.getRangeStart().length() > 0)
                || (filter.getRangeEnd()
                != null && filter.getRangeEnd().length() > 0)) {
            if (filterStringBuilder.length() == 0 && !joinedTables) {
                filterStringBuilder = new StringBuilder(" WHERE ").append(filterString);
            } else {
                filterStringBuilder.append(" AND ");
            }
            filterStringBuilder.append(QueryGenerator.buildRangePart(filter));
        }

        for (int i = 0; i < parentesOverskudd; i++) {
            filterStringBuilder.append(")");
        }

        if (DEBUG) {
            LOGGER.log(Level.INFO, "filterString: {}", filterStringBuilder);
            LOGGER.log(Level.INFO, "getterString: {}", getterStringBuilder);
            LOGGER.log(Level.INFO, "counterString: {}", counterStringBuilder);
        }

        try (ResultSet countRowSet = statement.executeQuery(counterStringBuilder.toString() + " " + filterStringBuilder.toString())) {
            // Count the rows...
            if (countRowSet.next()) {
                rowCount = countRowSet.getInt(1);
            }
        } catch (java.sql.SQLSyntaxErrorException ex) {
            throw ex;
        }
        if (filter.getSortByVariable() != null) {
            filterStringBuilder.append(" ORDER BY \"").append(canreg.common.Tools.toUpperCaseStandardized(filter.getSortByVariable())).append("\"");
        }
        try {
            // already a declared statement
            result = statement.executeQuery(getterStringBuilder.toString() + " " + filterStringBuilder.toString());
        } catch (java.sql.SQLSyntaxErrorException ex) {
            throw ex;
        }

        if (rowCount > 0) {
            dataSource = new DistributedTableDataSourceResultSetImpl(rowCount, result);
        } else {
            dataSource = new DistributedTableDataSourceResultSetImpl(result);
        }
        return dataSource;
    }

    private void fillDictionary(Globals.StandardVariableNames standardVariableName, String fileName) throws IOException {
        DatabaseVariablesListElement element
                = globalToolBox.translateStandardVariableNameToDatabaseListElement(
                standardVariableName.toString());
        if (element != null) {
            DatabaseDictionaryListElement dictionary = element.getDictionary();
            InputStream in = getClass().getResourceAsStream(fileName);
            InputStreamReader isr = new InputStreamReader(in);
            BufferedReader br = new BufferedReader(isr);
            String[] elements;
            try {
                String line = br.readLine();
                while (line != null) {
                    elements = line.split("\t");
                    DictionaryEntry entry = new DictionaryEntry(dictionary.getDictionaryID(), elements[0], elements[1]);
                    saveDictionaryEntry(entry);
                    line = br.readLine();
                }
            } catch (IOException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
            } finally {
                br.close();
            }


        }
    }

    public boolean dropAndRebuildKeys() throws SQLException {
        Statement statement = dbConnection.createStatement();
        return dropAndRebuildKeys(statement);
    }

    private boolean dropAndRebuildKeys(Statement statement) throws SQLException {
        boolean success = true;
        // Set primary keys in patient table
        for (String command : QueryGenerator.strCreatePatientTablePrimaryKey(
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.PatientRecordID.toString()).getDatabaseVariableName())) {
            try {
                LOGGER.log(Level.INFO, command);
                statement.execute(command);
            } catch (SQLException sqle) {
                LOGGER.log(Level.SEVERE, String.format("Exception in : %s", command), sqle);
                success = false;
            }
        }
        // Set primary keys in tumour table
        for (String command : QueryGenerator.strCreateTumourTablePrimaryKey(
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.TumourID.toString()).getDatabaseVariableName())) {
            try {
                LOGGER.log(Level.INFO, command);
                statement.execute(command);
            } catch (SQLException sqle) {
                LOGGER.log(Level.SEVERE, String.format("Exception in : %s", command), sqle);
                success = false;
            }
        }

        // Set primary keys in source table
        for (String command : QueryGenerator.strCreateSourceTablePrimaryKey(
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.SourceRecordID.toString()).getDatabaseVariableName())) {
            try {
                System.out.println(command);
                statement.execute(command);
            } catch (SQLException sqle) {
                LOGGER.log(Level.SEVERE, "Exception in : " + command, sqle);
                success = false;
            }
        }

        // Set foreign keys in tumour table
        for (String command : QueryGenerator.strCreateTumourTableForeignKey(
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.PatientRecordIDTumourTable.toString()).getDatabaseVariableName(),
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.PatientRecordID.toString()).getDatabaseVariableName())) {
            try {
                System.out.println(command);
                statement.execute(command);
            } catch (SQLException sqle) {
                LOGGER.log(Level.SEVERE, "Exception in : " + command, sqle);
                success = false;
            }
        }
        // Set foreign keys in source table
        for (String command : QueryGenerator.strCreateSourceTableForeignKey(
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.TumourIDSourceTable.toString()).getDatabaseVariableName(),
                globalToolBox.translateStandardVariableNameToDatabaseListElement(
                        Globals.StandardVariableNames.TumourID.toString()).getDatabaseVariableName())) {
            try {
                System.out.println(command);
                statement.execute(command);
            } catch (SQLException sqle) {
                LOGGER.log(Level.SEVERE, String.format("Exception in : %s", command), sqle);
                success = false;
            }
        }
        return success;
    }

    /**
     * removes empty lines from the database
     *
     * @return an array of int [number of patients deleted, number of tumours deleted]. Returns [] if a problem occurred
     * @throws "Exception Locked record" if at least one record was locked
     */
    public synchronized int[] deleteEmptyRecords() throws RecordLockedException, RuntimeException {
        StringBuilder filterStrBuilder = new StringBuilder();
        filterStrBuilder.append(strGetPatientsAndTumours);

        for (DatabaseVariablesListElement e : variables) {

            if (e.getStandardVariableName() == null && !e.getTable().equals("Source")) {
                filterStrBuilder.append(" AND ").append(e.getShortName()).append(" = ''");
            } else if (e.getTable().equals("Source") || e.getStandardVariableName().contains("ID")
                    || e.getStandardVariableName().contains("Patient")
                    || e.getStandardVariableName().contains("Tumour") || e.getFullName().contains("Source")
                    || e.getStandardVariableName().contains("MultPrim") || e.getStandardVariableName().contains("Search")) {
                continue;
            } else if (e.getVariableType().equalsIgnoreCase("Number")) {
                filterStrBuilder.append(" AND ").append(e.getShortName()).append(" = ").append(-1);
            } else if (e.getVariableType().equalsIgnoreCase("Dict") && e.getVariableLength() == 1 && e.getFillInStatus().equalsIgnoreCase("Automatic")) {
                filterStrBuilder.append(" AND ").append(e.getShortName()).append(" = '0'");
            } else {
                filterStrBuilder.append(" AND ").append(e.getShortName()).append(" = ''");
            }
        }

        try (Statement statement = dbConnection.createStatement();
             ResultSet result = statement.executeQuery(filterStrBuilder.toString());
        ) {
            boolean tumourDeleted;
            int tumourId;
            int patientId;
            String tumourIdSourceTable;
            Set<Integer> patientIdsToDelete = new HashSet<>();
            int deleteTumourCount = 0;

            while (result.next()) {
                patientId = result.getInt(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME);
                tumourId = result.getInt(Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME);
                tumourIdSourceTable = result.getString(Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME_FOR_HOLDING);

                deleteSources(tumourIdSourceTable);
                tumourDeleted = deleteTumourRecord(tumourId);
                if (tumourDeleted) {
                    patientIdsToDelete.add(patientId);
                    deleteTumourCount++;
                }
            }
            for (int id : patientIdsToDelete) {
                deletePatientRecord(id);
            }
            return new int[]{patientIdsToDelete.size(), deleteTumourCount};
        } catch (SQLException e) {
            LOGGER.log(Level.SEVERE, String.format("Exception in : %s", filterStrBuilder.toString()), e);
        } catch (RecordLockedException e) {
            throw e;
        } catch (UnknownTableException | DistributedTableDescriptionException e) {
            throw new RuntimeException(e);
        }
        return new int[0];
    }

    public boolean addColumnToTable(String columnName, String columnType, String table) throws SQLException {
        boolean success = false;

        Statement statement = dbConnection.createStatement();
        statement.execute(QueryGenerator.strAddColumnToTable(columnName, columnType, table));
        success = true;

        return success;
    }

    /**
     * Gets all patients from the database and store them in an arrayList of "Patient" objects.
     * As the Patient object is just a plain Map<String, Object>, its attributes are the Patient
     * database columns, so the Patient object is filled using these columns as keys for the map.
     *
     * @return all patients from the database in an arrayList of "Patient"
     * @throws SQLException Syntax error as the query couldn't be executed
     * @throws UnknownTableException the column numbers doesn't match with the number of attributes received
     * @throws DistributedTableDescriptionException error during the conversion of ResultSet to DistributedTableDataSource
     */
    public ArrayList<Patient> getAllPatients() throws SQLException, UnknownTableException, DistributedTableDescriptionException {
        ArrayList<Patient> patients = new ArrayList<>();
        PreparedStatement statement = dbConnection.prepareStatement(STR_GET_PATIENTS, ResultSet.TYPE_SCROLL_SENSITIVE, ResultSet.CONCUR_READ_ONLY);
        ResultSet result;
        try {
            // get all patients from the database
            result = statement.executeQuery();
        } catch (java.sql.SQLSyntaxErrorException ex) {
            throw ex;
        }
        int rowCount;
        if (result.last()) {
            rowCount = result.getRow(); // get the row number of the last element as rowCount
            result.beforeFirst(); // reset the cursor to first element
            DistributedTableDataSource dataSource = new DistributedTableDataSourceResultSetImpl(rowCount, result);
            String[] columnNames = dataSource.getTableDescription().getColumnNames();
            Object[][] rows = dataSource.retrieveRows(0, rowCount); // attribute values of every patient
            Patient patient;

            for (Object[] patientAttributes : rows) {
                patient = new Patient();
                if (patientAttributes.length != columnNames.length) {
                    LOGGER.log(Level.SEVERE, "database doesn't have the right number of columns");
                    throw new UnknownTableException("database doesn't have the right number of columns");
                }
                for (int i = 0; i < columnNames.length; i++) {
                    patientAttributes[i] = (patientAttributes[i] == null) ? "" : patientAttributes[i];
                    patient.setVariable(columnNames[i].toLowerCase(), patientAttributes[i].toString());
                }
                patients.add(patient);
                if (patient.getVariable("FamN").equals("famn_uuid")) {
                    System.out.println("stop here");
                }
            }
        }
        return patients;
    }

    public boolean setColumnDataType(String columnName, String columnType, String table) throws SQLException {
        boolean success;

        Statement statement = dbConnection.createStatement();
        statement.execute(QueryGenerator.strSetColumnDataType(columnName, columnType, table));
        success = true;

        return success;
    }

    public boolean dropColumnFromTable(String columnName, String table) throws SQLException {
        boolean success;

        Statement statement = dbConnection.createStatement();
        statement.execute(QueryGenerator.strDropColumnFromTable(columnName, table));
            success = true;

        return success;
    }

    public String getRegistryCode() {
        return registryCode;
    }

    void upgrade() throws SQLException, RemoteException {
        openUniqueConnection(getDatabaseUrl() + ";upgrade=true");
        LOGGER.log(Level.INFO, "JavaDB Version: {0}", dbConnection.getMetaData().getDatabaseProductVersion());
    }

    /**
     * Getter variables.
     *
     * @return variables variables.
     */
    public DatabaseVariablesListElement[] getDatabaseVariablesList() {
        return variables;
    }

    /**
     * Getter patientIDVariableName.
     *
     * @return patientIDVariableName patientIDVariableName.
     */
    public String getPatientIDVariableName() {
        return patientIDVariableName;
    }

    /**
     * Getter patientRecordIDVariableName
     * @return patientRecordIDVariableName patientRecordIDVariableName
     */
    public String getPatientRecordIDVariableName() {
        return patientRecordIDVariableName;
    }

    /**
     * Getter tumourIDVariableName
     * @return tumourIDVariableName tumourIDVariableName
     */
    public String getTumourIDVariableName() {
        return tumourIDVariableName;
    }
    /**
     * Getter sourceRecordIDVariableName
     * @return sourceRecordIDVariableName sourceRecordIDVariableName
     */
    public String getSourceRecordIDVariableName() {
        return sourceRecordIDVariableName;
    }

    /**
     * Ensures the append-only {@code APP.AUDIT_LOG} table exists, allowing
     * pre-existing databases to upgrade transparently on first audit access.
     */
    public synchronized void ensureAuditLogTableExists() throws SQLException {
        Connection connection = getDbConnection();
        try {
            DatabaseMetaData meta = connection.getMetaData();
            try (ResultSet rs = meta.getTables(null, Globals.SCHEMA_NAME, Globals.AUDIT_LOG_TABLE_NAME, null)) {
                if (!rs.next()) {
                    try (Statement statement = connection.createStatement()) {
                        statement.execute(QueryGenerator.strCreateAuditLogTable());
                    }
                }
            }
        } finally {
            if (dbDatasource != null && connection != null) {
                connection.close();
            }
        }
    }

    /**
     * Appends an immutable entry to {@code APP.AUDIT_LOG} and returns its generated {@code LOG_ID}.
     */
    public synchronized long appendAuditLog(AuditLogEntry entry) throws SQLException {
        ensureAuditLogTableExists();
        Connection connection = getDbConnection();
        try (PreparedStatement ps = connection.prepareStatement(
                QueryGenerator.strInsertAuditLog(), Statement.RETURN_GENERATED_KEYS)) {
            java.time.Instant ts = entry.eventTime() != null ? entry.eventTime() : java.time.Instant.now();
            ps.setTimestamp(1, Timestamp.from(ts));
            ps.setString(2, truncate(entry.username() != null ? entry.username() : "unknown", 64));
            ps.setString(3, truncate(entry.userRightLevel(), 32));
            ps.setString(4, truncate(entry.eventType() != null ? entry.eventType() : "UNKNOWN", 64));
            ps.setString(5, truncate(entry.targetTable(), 64));
            ps.setInt(6, entry.recordCount());
            ps.setString(7, truncate(entry.exportFormat(), 64));
            ps.setShort(8, (short) (entry.pseudonymized() ? 1 : 0));
            ps.setString(9, truncate(entry.dataPermitRef(), 128));
            ps.setString(10, truncate(entry.details(), 1024));
            ps.setString(11, truncate(entry.checksumSha256(), 64));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
            return -1L;
        } finally {
            if (dbDatasource != null && connection != null) {
                connection.close();
            }
        }
    }

    /**
     * Retrieves entries from {@code APP.AUDIT_LOG} ordered newest-first.
     *
     * @param limit maximum number of rows to return (non-positive returns all rows)
     */
    public synchronized List<AuditLogEntry> getAuditLogs(int limit) throws SQLException {
        ensureAuditLogTableExists();
        List<AuditLogEntry> entries = new ArrayList<>();
        Connection connection = getDbConnection();
        try (Statement stmt = connection.createStatement()) {
            if (limit > 0) {
                stmt.setMaxRows(limit);
            }
            try (ResultSet rs = stmt.executeQuery(QueryGenerator.strSelectAuditLogs())) {
                while (rs.next()) {
                    Timestamp ts = rs.getTimestamp(2);
                    entries.add(new AuditLogEntry(
                            rs.getLong(1),
                            ts != null ? ts.toInstant() : null,
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getString(6),
                            rs.getInt(7),
                            rs.getString(8),
                            rs.getShort(9) != 0,
                            rs.getString(10),
                            rs.getString(11),
                            rs.getString(12)
                    ));
                }
            }
        } finally {
            if (dbDatasource != null && connection != null) {
                connection.close();
            }
        }
        return entries;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
