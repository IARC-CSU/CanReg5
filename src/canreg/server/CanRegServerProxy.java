/**
 * CanReg5 - a tool to input, store, check and analyse cancer registry data.
 * Copyright (C) 2008-2017  International Agency for Research on Cancer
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
package canreg.server;

import canreg.common.DatabaseFilter;
import canreg.common.Globals.UserRightLevels;
import canreg.common.PersonSearchVariable;
import canreg.common.cachingtableapi.DistributedTableDescription;
import canreg.common.cachingtableapi.DistributedTableDescriptionException;
import canreg.common.database.DatabaseRecord;
import canreg.common.database.Dictionary;
import canreg.common.database.DictionaryEntry;
import canreg.common.database.NameSexRecord;
import canreg.common.database.Patient;
import canreg.common.database.PopulationDataset;
import canreg.common.database.Tumour;
import canreg.common.database.User;
import canreg.common.qualitycontrol.PersonSearcher;
import canreg.common.qualitycontrol.linkage.BlockingRule;
import canreg.common.qualitycontrol.linkage.FellegiSunterModel;
import canreg.common.qualitycontrol.linkage.MatchExplanation;
import canreg.server.database.CanRegDAO;
import canreg.server.database.RecordLockedException;
import canreg.server.database.UnknownTableException;
import canreg.server.management.SystemDescription;
import canreg.server.security.ValidateMethodCall;
import java.io.IOException;
import java.net.InetAddress;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.sql.SQLException;
import java.util.Date;
import java.util.List;
import java.util.Map;
import javax.security.auth.Subject;
import org.w3c.dom.Document;

/**
 *
 * @author ervikm
 */
class CanRegServerProxy extends UnicastRemoteObject implements CanRegServerInterface {

    private final CanRegServerInterface theServer;
    private final Subject theUser;
    
    
    CanRegServerProxy(Subject user, CanRegServerInterface server) 
            throws RemoteException {
        // Prevent JAVA to use a random port.
        super(1099);
        
        /** The user associated with this proxy
         */
        this.theUser = user;
        /** A reference to the real server object 
         */
        this.theServer = server;
    }

    private void checkPermission(String methodName) throws SecurityException {
        // Assume the identity of the user, and validate if he can
        // call this method

        try {
            Subject.callAs(theUser, new ValidateMethodCall(methodName));
        } catch (java.util.concurrent.CompletionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof SecurityException securityException) {
                throw securityException;
            }
            throw new SecurityException(cause);
        }

    }

    @Override
    public void addUser(User user) throws RemoteException, SecurityException {
        checkPermission("addUser");
        theServer.addUser(user);
    }

    @Override
    public void removeUser(User user) throws RemoteException, SecurityException {
        checkPermission("removeUser");
        theServer.removeUser(user);
    }

    @Override
    public void setUserPassword(String username, String password) throws RemoteException, SecurityException {
        checkPermission("setUserPassword");
        RMILoginPrincipal principal = (RMILoginPrincipal) theUser.getPrincipals().toArray()[0];
        username = principal.getName();
        theServer.setUserPassword(username, password);
    }

    @Override
    public String getCanRegRegistryName() throws RemoteException, SecurityException {
        checkPermission("getCanRegSystemName");
        return theServer.getCanRegRegistryName();
    }

    @Override
    public void startNetworkDBServer() throws RemoteException, SecurityException {
        checkPermission("startNetworkDBServer");
        theServer.startNetworkDBServer();
    }

    @Override
    public void stopNetworkDBServer() throws RemoteException, SecurityException {
        checkPermission("stopNetworkDBServer");
        theServer.stopNetworkDBServer();
    }

    @Override
    public Document getDatabseDescription() throws RemoteException, SecurityException {
        checkPermission("getDatabseDescription");
        return theServer.getDatabseDescription();
    }

    @Override
    public String[] listCurrentUsers() throws RemoteException, SecurityException {
        checkPermission("listCurrentUsers");
        return theServer.listCurrentUsers();
    }

    @Override
    public void userLoggedIn(Integer remoteHashCode, String username) throws RemoteException, SecurityException {
        checkPermission("userLoggedIn");
        theServer.userLoggedIn(remoteHashCode, username);
    }

    @Override
    public void userLoggedOut(Integer remoteHashCode, String username) 
            throws RemoteException, SecurityException {
        checkPermission("userLoggedOut");
        theServer.userLoggedOut(remoteHashCode, username);
    }

    @Override
    public CanRegDAO getDatabseConnection() throws RemoteException, SecurityException {
        // Cannot be sent over RMI. Good.
        checkPermission("getDatabseConnection");
        return theServer.getDatabseConnection();
    }

    @Override
    public int savePatient(Patient patient) throws RemoteException, SecurityException, SQLException, RecordLockedException {
        checkPermission("savePatient");
        return theServer.savePatient(patient);
    }

    @Override
    public int saveTumour(Tumour tumour) throws RemoteException, SecurityException, SQLException, RecordLockedException {
        checkPermission("saveTumour");
        return theServer.saveTumour(tumour);
    }

    @Override
    public int saveDictionaryEntry(DictionaryEntry dictionaryEntry) throws RemoteException, SecurityException {
        checkPermission("saveDictionaryEntry");
        return theServer.saveDictionaryEntry(dictionaryEntry);
    }

    @Override
    public String performBackup() throws RemoteException, SecurityException {
        checkPermission("performBackup");
        return theServer.performBackup();
    }

    @Override
    public String restoreFromBackup(String path) throws RemoteException, SecurityException {
        checkPermission("restoreFromBackup");
        return theServer.restoreFromBackup(path);
    }

    @Override
    public String getCanRegVersion() throws RemoteException, SecurityException {
        checkPermission("getCanRegVersion");
        return theServer.getCanRegVersion();
    }

    @Override
    public boolean deleteDictionaryEntries(int dictionaryID) throws RemoteException, SecurityException {
        checkPermission("deleteDictionaryEntries");
        return theServer.deleteDictionaryEntries(dictionaryID);
    }

    @Override
    public Map<Integer, Dictionary> getDictionary() throws RemoteException, SecurityException {
        checkPermission("getDictionary");
        Map<Integer, Dictionary> map = theServer.getDictionary();
        return map;
    }

    @Override
    public InetAddress getIPAddress() throws RemoteException, SecurityException {
        checkPermission("getIPAddress");
        return theServer.getIPAddress();
    }

    @Override
    public DistributedTableDescription getDistributedTableDescription(DatabaseFilter filter, String tableName) throws RemoteException, SecurityException, SQLException, UnknownTableException, DistributedTableDescriptionException {
        checkPermission("getDistributedTableDescription");
        return theServer.getDistributedTableDescription(filter, tableName);
    }

    public Object[][] retrieveRows(Subject theUser, int from, int to) throws RemoteException, SecurityException, Exception {
        throw new UnsupportedOperationException("Not supported."); // This should not be implemented!
    }

    @Override
    public DatabaseRecord getRecord(int recordID, String tableName, boolean lock, Integer remoteHashCode) 
            throws RemoteException, SecurityException, RecordLockedException {
        checkPermission("get:" + tableName);
        return theServer.getRecord(recordID, tableName, lock, this.hashCode());
    }

    @Override
    public void editPatient(Patient patient) 
            throws SQLException, RemoteException, SecurityException, RecordLockedException {
        checkPermission("editPatient");
        theServer.editPatient(patient);
    }
    
    @Override
    public void editPatientFromHoldingToProduction(Patient patient)
            throws RemoteException, SecurityException, RecordLockedException, SQLException {
        checkPermission("editPatient");
        theServer.editPatientFromHoldingToProduction(patient);
    }

    @Override
    public void editTumour(Tumour tumour) 
            throws SQLException, RemoteException, SecurityException, RecordLockedException {
        checkPermission("editTumour");
        theServer.editTumour(tumour);
    }
    
    @Override
    public void editTumourFromHoldingToProduction(Tumour tumour)
            throws SQLException, RemoteException, SecurityException, RecordLockedException {
        checkPermission("editTumour");
        theServer.editTumourFromHoldingToProduction(tumour);
    }

    @Override
    public Object[][] retrieveRows(String resultSetID, int from, int to)
            throws RemoteException, SecurityException {
        checkPermission("retrieveRows:" + resultSetID);
        return theServer.retrieveRows(resultSetID, from, to);
    }

    @Override
    public void releaseResultSet(String resultSetID) 
            throws RemoteException, SecurityException, SQLException {
        checkPermission("retrieveRows:" + resultSetID);
        theServer.releaseResultSet(resultSetID);
    }

    @Override
    public Map<Integer, PopulationDataset> getPopulationDatasets() throws RemoteException, SecurityException {
        checkPermission("getPopulationDatasets");
        return theServer.getPopulationDatasets();
    }

    @Override
    public int saveNewPopulationDataset(PopulationDataset pds) throws RemoteException, SecurityException {
        checkPermission("saveNewPopulationDataset");
        return theServer.saveNewPopulationDataset(pds);
    }

    @Override
    public Date getDateOfLastBackUp() throws RemoteException, SecurityException {
        checkPermission("getDateOfLastBackUp");
        return theServer.getDateOfLastBackUp();
    }

    @Override
    public Map<String, Integer> getNameSexTables() throws RemoteException, SecurityException {
        checkPermission("getNameSexTables");
        return theServer.getNameSexTables();
    }

    @Override
    public int saveNameSexRecord(NameSexRecord nameSexRecord, boolean replace) throws RemoteException, SecurityException {
        checkPermission("saveNameSexRecord");
        return theServer.saveNameSexRecord(nameSexRecord, replace);
    }

    @Override
    public boolean clearNameSexTable() throws RemoteException, SecurityException {
        checkPermission("clearNameSexTable");
        return theServer.clearNameSexTable();
    }

    @Override
    public UserRightLevels getUserRightLevel() throws RemoteException, SecurityException {
        checkPermission("getUserRightLevel");
        RMILoginPrincipal principal = (RMILoginPrincipal) theUser.getPrincipals().toArray()[0];

        /*
        Globals.UserRightLevels level = theServer.getUserRightLevel();
        // Ad hoc to test the user levels in the GUI
        String userName = principal.getName();
        if (userName.equalsIgnoreCase("morten")){
        level = Globals.UserRightLevels.SUPERVISOR;
        }*/

        return principal.getUserRightLevel();
    }

    @Override
    public Map<String, Float> performPersonSearch(Patient patient, PersonSearcher searcher) throws RemoteException, SecurityException {
        checkPermission("performPersonSearch");
        return theServer.performPersonSearch(patient, searcher);
    }

    @Override
    public String initiateGlobalPersonSearch(PersonSearcher searcher, String rangeStart, String rangeEnd) throws RemoteException, SecurityException {
        checkPermission("performGlobalPersonSearch");
        return theServer.initiateGlobalPersonSearch(searcher, rangeStart, rangeEnd);
    }

    @Override
    public boolean deleteRecord(int id, String tableName) throws RemoteException, SecurityException, RecordLockedException, SQLException {
        checkPermission("deleteRecord: " + tableName);
        return theServer.deleteRecord(id, tableName);
    }

    @Override
    public boolean deletePopulationDataset(int populationDatasetID) throws RemoteException, SecurityException {
        checkPermission("deletePopulationDataset");
        return theServer.deletePopulationDataset(populationDatasetID);
    }

    @Override
    public List<User> listUsers() throws RemoteException, SecurityException {
        checkPermission("listUsers");
        return theServer.listUsers();
    }

    @Override
    public int saveUser(User user,boolean addPasswordReminder) throws RemoteException, SecurityException {
        checkPermission("saveUser");
        return theServer.saveUser(user,addPasswordReminder);
    }

    @Override
    public Map<String, Map<String, Float>> nextStepGlobalPersonSearch(String idString) throws SecurityException, RemoteException, Exception {
        checkPermission("nextStepGlobalPersonSearch" + idString);
        return theServer.nextStepGlobalPersonSearch(idString);
    }

    @Override
    public void interuptGlobalPersonSearch(String idString) throws RemoteException, SecurityException {
        checkPermission("interuptGlobalPersonSearch:" + idString);
        theServer.interuptGlobalPersonSearch(idString);
    }

    static void ensureSupervisorPrivilege(Subject user) throws SecurityException {
        if (user == null || user.getPrincipals().isEmpty()) {
            throw new SecurityException("Authenticated user required.");
        }
        Object firstPrincipal = user.getPrincipals().iterator().next();
        if (!(firstPrincipal instanceof RMILoginPrincipal)) {
            throw new SecurityException("Supervisor privileges required to train person search model.");
        }
        UserRightLevels level = ((RMILoginPrincipal) firstPrincipal).getUserRightLevel();
        if (level != UserRightLevels.SUPERVISOR) {
            throw new SecurityException("Supervisor privileges required to train person search model.");
        }
    }

    @Override
    public FellegiSunterModel trainPersonSearchModel(
            PersonSearchVariable[] searchVariables,
            List<BlockingRule> blockingRules,
            boolean computeTermFrequencies,
            boolean persistModel) throws RemoteException, SecurityException {
        ensureSupervisorPrivilege(theUser);
        checkPermission("trainPersonSearchModel");
        return theServer.trainPersonSearchModel(
                searchVariables, blockingRules, computeTermFrequencies, persistModel);
    }

    @Override
    public FellegiSunterModel getPersonSearchModel() throws RemoteException, SecurityException {
        checkPermission("performPersonSearch");
        return theServer.getPersonSearchModel();
    }

    @Override
    public MatchExplanation explainPersonSearchMatch(
            Patient patient1,
            Patient patient2,
            PersonSearcher searcher) throws RemoteException, SecurityException {
        checkPermission("performPersonSearch");
        return theServer.explainPersonSearchMatch(patient1, patient2, searcher);
    }

    @Override
    public void releaseRecord(int recordID, String tableName, Integer remoteHashCode) 
            throws RemoteException, SecurityException {
        checkPermission("releaseRecord: " + tableName + "-" + recordID);
        theServer.releaseRecord(recordID, tableName, this.hashCode());
    }

    @Override
    public DatabaseStats getDatabaseStats() throws RemoteException, SecurityException {
        checkPermission("getDatabaseStats");
        return theServer.getDatabaseStats();
    }

    @Override
    public void shutDownServer() throws RemoteException, SecurityException {
        checkPermission("shutDownServer");
        theServer.shutDownServer();
    }

    @Override
    public boolean setDBPassword(char[] newPasswordArray, char[] oldPasswordArray, String encryptionAlgorithm, String encryptionKeyLength) throws RemoteException, SecurityException {
        checkPermission("setDBPassword");
        return theServer.setDBPassword(newPasswordArray, oldPasswordArray, encryptionAlgorithm, encryptionKeyLength);
    }

    @Override
    public boolean checkDatabaseEncryption(String registryCode) throws RemoteException, SecurityException {
        return theServer.checkDatabaseEncryption(registryCode);
    }

    @Override
    public String getCanRegRegistryCode() throws RemoteException, SecurityException {
        checkPermission("getSystemCode");
        return theServer.getCanRegRegistryCode();
    }
    
    @Override
    public String getCanRegSystemRegion() throws RemoteException, SecurityException {
        checkPermission("getSystemRegion");
        return theServer.getCanRegSystemRegion();
    }    
    
    @Override
    public SystemDescription createNewHoldingDB(String registryCode, SystemDescription sysDesc)
            throws RemoteException, IOException, SecurityException {
        checkPermission("createNewHoldingDB");
        return theServer.createNewHoldingDB(registryCode, sysDesc);
    }
    
    @Override
    public void deleteHoldingDB(String holdingRegistryCode)
            throws SQLException, RemoteException, IOException, SecurityException {
        checkPermission("deleteHoldingDB");
        theServer.deleteHoldingDB(holdingRegistryCode);
    }
    
    @Override
    public void changeRegistryDB(String registryCode) 
            throws RemoteException, SecurityException {
        checkPermission("changeRegistryDB");
        theServer.changeRegistryDB(registryCode);
    }
    
    @Override
    public void resetRegistryDB() throws RemoteException, SecurityException {
        checkPermission("changeRegistryDB");
        theServer.resetRegistryDB();
    }

    @Override
    public SystemDescription initSystemDescription(String originalRegistryCode, String holdingRegistryCode, boolean holding, boolean isAdHocDB) 
            throws RemoteException, SecurityException {
        checkPermission("initSystemDefinition");
        return theServer.initSystemDescription(originalRegistryCode, holdingRegistryCode, holding, isAdHocDB);
    }

    @Override
    public void initDataBase(SystemDescription systemDescription, boolean holding) 
            throws RemoteException, SecurityException {
        checkPermission("initDataBase");
        theServer.initDataBase(systemDescription, holding);
    }

    @Override
    public List<String> getHoldingDBsList() throws IOException, RemoteException, SecurityException {
        checkPermission("initDataBase");
        return theServer.getHoldingDBsList();
    }

    @Override
    public void pingRemote(Integer remoteClientHashCode) 
            throws RemoteException, Exception {
        theServer.pingRemote(remoteClientHashCode);
    }

    @Override
    public boolean checkFileReminder(String username) throws RemoteException {
        checkPermission("checkFileReminder");
        return theServer.checkFileReminder(username);
    }
    
    @Override
    public void deleteFileReminder(String username) throws RemoteException {
        checkPermission("deleteFileReminder");
        theServer.deleteFileReminder(username);
    }

    @Override
    public void openTransaction() throws RemoteException {
        theServer.openTransaction();
        
    }

    @Override
    public void rollbackTransaction() throws RemoteException {
        theServer.rollbackTransaction();
    }

    @Override
    public void commitTransaction() throws RemoteException {
        theServer.commitTransaction();

    }

    @Override
    public int[] deleteEmptyRecords() throws RecordLockedException, RuntimeException{
        try {
            return theServer.deleteEmptyRecords();
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public boolean checkPassword(String username, String encryptedPassword) throws RemoteException {
        checkPermission("checkPassword");
        return theServer.checkPassword(username, encryptedPassword);
    }
    
    @Override
    public int hashCode() {
        return super.hashCode();
    }
}