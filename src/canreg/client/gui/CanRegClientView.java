/**
 * CanReg5 - a tool to input, store, check and analyse cancer registry data.
 * Copyright (C) 2008-2017 International Agency for Research on Cancer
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
package canreg.client.gui;

import canreg.client.*;
import canreg.client.gui.adhoc.AdHocDatabaseFrame;
import canreg.client.gui.adhoc.AdhocWizardInternalFrame;
import canreg.client.gui.analysis.ExportReportInternalFrame;
import canreg.client.gui.analysis.FrequenciesByYearInternalFrame;
import canreg.client.gui.analysis.TableBuilderInternalFrame;
import canreg.client.gui.dataentry.BrowseInternalFrame;
import canreg.client.gui.dataentry.EditDictionaryInternalFrame;
import canreg.client.gui.importers.ImportFilesView;
import canreg.client.gui.importers.ImportView;
import canreg.client.gui.dataentry.PDSChooserInternalFrame;
import canreg.client.gui.dataentry.RecordEditor;
import canreg.client.gui.management.BackUpInternalFrame;
import canreg.client.gui.management.CanReg4PDSImporterInternalFrame;
import canreg.client.gui.management.CanReg4SystemConverterInternalFrame;
import canreg.client.gui.management.FirstNameSexInternalFrame;
import canreg.client.gui.management.InstallNewSystemInternalFrame;
import canreg.client.gui.management.OptionsFrame;
import canreg.client.gui.management.PersonSearchFrame;
import canreg.client.gui.management.RestoreInternalFrame;
import canreg.client.gui.management.UserManagerInternalFrame;
import canreg.client.gui.management.systemeditor.ModifyDatabaseStructureInternalFrame;
import canreg.client.gui.management.CanReg4MigrationInternalFrame;
import canreg.client.gui.tools.StandardDialog;
import canreg.client.gui.tools.WaitFrame;
import canreg.client.gui.tools.globalpopup.TechnicalError;
import canreg.client.management.DatabaseGarbler;
import canreg.common.Globals;
import canreg.common.database.DatabaseRecord;
import canreg.common.database.Patient;
import canreg.common.database.PopulationDataset;
import canreg.common.database.Tumour;
import canreg.server.CanRegRegistryProxy;
import canreg.server.CanRegServerInterface;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.beans.PropertyVetoException;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FilenameFilter;
import java.io.IOException;
import java.io.InputStream;
import java.rmi.RemoteException;
import java.sql.SQLException;
import java.util.*;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.*;
import javax.swing.Timer;

import canreg.server.database.RecordLockedException;
import org.jdesktop.application.Action;
import org.jdesktop.application.FrameView;
import org.jdesktop.application.ResourceMap;
import org.jdesktop.application.SingleFrameApplication;
import org.jdesktop.application.Task;
import org.jdesktop.application.TaskMonitor;

/**
 * The application's main frame.
 */
public final class CanRegClientView extends FrameView {
    private static final Logger LOGGER = Logger.getLogger(CanRegClientView.class.getName());
    private static WaitFrame waitFrame;
    private static final ResourceBundle TRANSLATION_BUNDLE = java.util.ResourceBundle.getBundle("canreg/client/gui/resources/CanRegClientView");

    public CanRegClientView(SingleFrameApplication app) {
        super(app);

        initComponents();

        ResourceMap resourceMap = getResourceMap();

        // Set the main programs icon
        java.awt.Image frameIcon = null;
        java.net.URL imageURL = CanRegClientView.class.getResource(resourceMap.getString("icon", String.class));
        if (imageURL != null) {
            frameIcon = new ImageIcon(imageURL).getImage();
            java.awt.Window.getWindows()[0].setIconImage(frameIcon);
        }
        configurePlatformDesktopIntegration(frameIcon);

        setUserRightsLevel(userRightsLevel);

        applyPreferences();

        // status bar initialization - message timeout, idle icon and busy animation, etc  
        int messageTimeout = resourceMap.getInteger("StatusBar.messageTimeout");
        messageTimer = new Timer(messageTimeout, new ActionListener() {

            @Override
            public void actionPerformed(ActionEvent e) {
                statusMessageLabel.setText("");
            }
        });
        messageTimer.setRepeats(false);
        int busyAnimationRate = resourceMap.getInteger("StatusBar.busyAnimationRate");
        for (int i = 0; i < busyIcons.length; i++) {
            busyIcons[i] = resourceMap.getIcon("StatusBar.busyIcons[" + i + "]");
        }
        busyIconTimer = new Timer(busyAnimationRate, new ActionListener() {

            @Override
            public void actionPerformed(ActionEvent e) {
                busyIconIndex = (busyIconIndex + 1) % busyIcons.length;
                statusAnimationLabel.setIcon(busyIcons[busyIconIndex]);
            }
        });
        idleIcon = resourceMap.getIcon("StatusBar.idleIcon");
        statusAnimationLabel.setIcon(idleIcon);
        progressBar.setVisible(false);

        // connecting action tasks to status bar via TaskMonitor
        TaskMonitor taskMonitor = new TaskMonitor(getApplication().getContext());
        taskMonitor.addPropertyChangeListener(new java.beans.PropertyChangeListener() {

            @Override
            public void propertyChange(java.beans.PropertyChangeEvent evt) {
                String propertyName = evt.getPropertyName();
                if ("started".equals(propertyName)) {
                    if (!busyIconTimer.isRunning()) {
                        statusAnimationLabel.setIcon(busyIcons[0]);
                        busyIconIndex = 0;
                        busyIconTimer.start();
                    }
                    progressBar.setVisible(true);
                    progressBar.setIndeterminate(true);
                } else if ("done".equals(propertyName)) {
                    busyIconTimer.stop();
                    statusAnimationLabel.setIcon(idleIcon);
                    progressBar.setVisible(false);
                    progressBar.setValue(0);
                } else if ("message".equals(propertyName)) {
                    String text = (String) (evt.getNewValue());
                    statusMessageLabel.setText((text == null) ? "" : text);
                    messageTimer.restart();
                } else if ("progress".equals(propertyName)) {
                    int value = (Integer) (evt.getNewValue());
                    progressBar.setVisible(true);
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(value);
                }
            }
        });
        this.getFrame().pack();
        // Show the welcome frame...
        if (!CanRegClientApp.getApplication().isLoggedIn()) {
            showWelcomeFrame();
        }
        
        this.holdingPopup = new JPopupMenu();
        this.holdingDBsButton.addMouseListener(new PopupListener());

        // initializing the waitFrame
        waitFrame = new WaitFrame();
        waitFrame.setLabel(TRANSLATION_BUNDLE.getString("DELETING_RECORDS"));
        waitFrame.setIndeterminate(true);
        desktopPane.add(waitFrame);
        waitFrame.getContentPane().setVisible(true);
        waitFrame.setLocation((desktopPane.getWidth() - waitFrame.getWidth()) / 2,
                (desktopPane.getHeight() - waitFrame.getHeight()) / 2);

    }


    private void configurePlatformDesktopIntegration(java.awt.Image fallbackIcon) {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return;
        }
        try {
            if (java.awt.Taskbar.isTaskbarSupported()) {
                java.awt.Taskbar taskbar = java.awt.Taskbar.getTaskbar();
                if (taskbar.isSupported(java.awt.Taskbar.Feature.ICON_IMAGE)) {
                    java.net.URL hiResUrl = CanRegClientView.class.getResource("/canreg/client/gui/resources/LogoBetaNewer.png");
                    java.awt.Image dockIcon = hiResUrl != null ? new ImageIcon(hiResUrl).getImage() : fallbackIcon;
                    if (dockIcon != null) {
                        taskbar.setIconImage(dockIcon);
                    }
                }
            }
        } catch (UnsupportedOperationException | SecurityException ex) {
            LOGGER.log(Level.FINE, "Taskbar icon not supported on this platform", ex);
        }

        boolean isMac = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ENGLISH).contains("mac");
        if (!isMac) {
            return;
        }
        try {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop desktop = java.awt.Desktop.getDesktop();
                if (desktop.isSupported(java.awt.Desktop.Action.APP_ABOUT)) {
                    desktop.setAboutHandler(e -> javax.swing.SwingUtilities.invokeLater(this::showAboutBox));
                }
                if (desktop.isSupported(java.awt.Desktop.Action.APP_PREFERENCES)) {
                    desktop.setPreferencesHandler(e -> javax.swing.SwingUtilities.invokeLater(this::showOptionFrame));
                }
                if (desktop.isSupported(java.awt.Desktop.Action.APP_QUIT_HANDLER)) {
                    desktop.setQuitHandler((e, response) -> {
                        response.cancelQuit();
                        javax.swing.SwingUtilities.invokeLater(() -> CanRegClientApp.getApplication().exit(null));
                    });
                }
            }
        } catch (UnsupportedOperationException | SecurityException ex) {
            LOGGER.log(Level.FINE, "macOS Desktop handlers could not be registered", ex);
        }
    }

    @Action
    public void showAboutBox() {
        if (aboutBox == null) {
            JFrame mainFrame = CanRegClientApp.getApplication().getMainFrame();
            aboutBox = new CanRegClientAboutBox(mainFrame);
            aboutBox.setLocationRelativeTo(mainFrame);
        }
        CanRegClientApp.getApplication().show(aboutBox);
    }

    public void applyPreferences() {
        localSettings = CanRegClientApp.getApplication().getLocalSettings();
        // Apply the outline drag mode
        if (localSettings.isOutlineDragMode()) {
            desktopPane.setDragMode(javax.swing.JDesktopPane.OUTLINE_DRAG_MODE);
        } else {
            desktopPane.setDragMode(javax.swing.JDesktopPane.LIVE_DRAG_MODE);
        }
        // Apply the settings to main program
        CanRegClientApp.getApplication().applyPreferences();
    }

    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        mainPanel = new javax.swing.JPanel();
        jScrollPane1 = new javax.swing.JScrollPane();
        desktopPane = new javax.swing.JDesktopPane();
        toolBar = new javax.swing.JToolBar();
        browseEditButton = new javax.swing.JButton();
        createNewRecordButton = new javax.swing.JButton();
        jSeparator14 = new javax.swing.JToolBar.Separator();
        holdingDBsButton = new javax.swing.JButton();
        jSeparator16 = new javax.swing.JToolBar.Separator();
        tableBuilderButton = new javax.swing.JButton();
        jSeparator13 = new javax.swing.JToolBar.Separator();
        optionsButton = new javax.swing.JButton();
        jSeparator15 = new javax.swing.JToolBar.Separator();
        adhocButton = new javax.swing.JButton();
        jSeparator17 = new javax.swing.JToolBar.Separator();
        handbookButton = new javax.swing.JButton();
        menuBar = new javax.swing.JMenuBar();
        javax.swing.JMenu fileMenu = new javax.swing.JMenu();
        logInMenuItem = new javax.swing.JMenuItem();
        logOutMenuItem = new javax.swing.JMenuItem();
        jSeparator11 = new javax.swing.JSeparator();
        viewWorkFilesMenuItem = new javax.swing.JMenuItem();
        jSeparator3 = new javax.swing.JSeparator();
        javax.swing.JMenuItem exitMenuItem = new javax.swing.JMenuItem();
        dataEntryMenu = new javax.swing.JMenu();
        browseEditMenuItem = new javax.swing.JMenuItem();
        createNewRecordMenuItem = new javax.swing.JMenuItem();
        editDictionaryMenuItem = new javax.swing.JMenuItem();
        editPDSMenuItem = new javax.swing.JMenuItem();
        importDataMenuItem = new javax.swing.JMenuItem();
        analysisMenu = new javax.swing.JMenu();
        frequenciesMenuItem = new javax.swing.JMenuItem();
        incidenceTablesMenuItem = new javax.swing.JMenuItem();
        jSeparator8 = new javax.swing.JSeparator();
        exportDataReportsMenuItem = new javax.swing.JMenuItem();
        managementMenu = new javax.swing.JMenu();
        backupMenuItem = new javax.swing.JMenuItem();
        restoreMenuItem = new javax.swing.JMenuItem();
        jSeparator7 = new javax.swing.JSeparator();
        qualityControlMenu = new javax.swing.JMenu();
        nameSexMenuItem = new javax.swing.JMenuItem();
        duplicateSearchMenuItem = new javax.swing.JMenuItem();
        jSeparator6 = new javax.swing.JSeparator();
        usersMenuItem = new javax.swing.JMenuItem();
        jSeparator10 = new javax.swing.JSeparator();
        advancedMenu = new javax.swing.JMenu();
        jMenuItem19 = new javax.swing.JMenuItem();
        jMenuItem18 = new javax.swing.JMenuItem();
        jMenuItem16 = new javax.swing.JMenuItem();
        jMenuItem17 = new javax.swing.JMenuItem();
        jSeparatorRestApi = new javax.swing.JPopupMenu.Separator();
        startRestApiMenuItem = new javax.swing.JMenuItem();
        stopRestApiMenuItem = new javax.swing.JMenuItem();
        openRestApiDocsMenuItem = new javax.swing.JMenuItem();
        jSeparator5 = new javax.swing.JSeparator();
        optionsMenuItem = new javax.swing.JMenuItem();
        toolsMenu = new javax.swing.JMenu();
        migrateMenu = new javax.swing.JMenu();
        convertCR4SystDefMenuItem = new javax.swing.JMenuItem();
        importFromCR4MenuItem = new javax.swing.JMenuItem();
        migratePopulationSetMenuItem = new javax.swing.JMenuItem();
        jSeparator2 = new javax.swing.JPopupMenu.Separator();
        canreg4migrationMenuItem = new javax.swing.JMenuItem();
        jSeparator4 = new javax.swing.JPopupMenu.Separator();
        databaseStructureMenu = new javax.swing.JMenu();
        setUpDatabaseMenuItem = new javax.swing.JMenuItem();
        populationsMenu = new javax.swing.JMenu();
        writePopulationsMenuItem = new javax.swing.JMenuItem();
        loadPopulationsMenuItem = new javax.swing.JMenuItem();
        installRPackagesMenuItem = new javax.swing.JMenuItem();
        garbleDatabaseMenuItem = new javax.swing.JMenuItem();
        completenessAnalyzerMenuItem = new javax.swing.JMenuItem();
        javax.swing.JMenu helpMenu = new javax.swing.JMenu();
        jMenuItem3 = new javax.swing.JMenuItem();
        jMenuItem4 = new javax.swing.JMenuItem();
        jMenuItem7 = new javax.swing.JMenuItem();
        jSeparator1 = new javax.swing.JSeparator();
        linksMenu = new javax.swing.JMenu();
        iacrWebsiteMenuItem = new javax.swing.JMenuItem();
        encrWebsiteMenuItem = new javax.swing.JMenuItem();
        jSeparator12 = new javax.swing.JPopupMenu.Separator();
        jMenuItem5 = new javax.swing.JMenuItem();
        icdo3DocumentationWebsiteMenuItem = new javax.swing.JMenuItem();
        latestNewsMenuItem = new javax.swing.JMenuItem();
        changelogMenuItem = new javax.swing.JMenuItem();
        javax.swing.JMenuItem aboutMenuItem = new javax.swing.JMenuItem();
        statusPanel = new javax.swing.JPanel();
        javax.swing.JSeparator statusPanelSeparator = new javax.swing.JSeparator();
        statusMessageLabel = new javax.swing.JLabel();
        statusAnimationLabel = new javax.swing.JLabel();
        progressBar = new javax.swing.JProgressBar();
        userLevelLabel = new javax.swing.JLabel();

        mainPanel.setName("mainPanel"); // NOI18N

        jScrollPane1.setName("jScrollPane1"); // NOI18N

        desktopPane.setAutoscrolls(true);
        desktopPane.setDoubleBuffered(true);
        desktopPane.setMinimumSize(new java.awt.Dimension(400, 300));
        desktopPane.setName("desktopPane"); // NOI18N

        toolBar.setRollover(true);
        toolBar.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        toolBar.setName("Tools"); // NOI18N

        javax.swing.ActionMap actionMap = org.jdesktop.application.Application.getInstance(canreg.client.CanRegClientApp.class).getContext().getActionMap(CanRegClientView.class, this);
        browseEditButton.setAction(actionMap.get("browseEditAction")); // NOI18N
        org.jdesktop.application.ResourceMap resourceMap = org.jdesktop.application.Application.getInstance(canreg.client.CanRegClientApp.class).getContext().getResourceMap(CanRegClientView.class);
        browseEditButton.setText(resourceMap.getString("browseEditButton.text")); // NOI18N
        browseEditButton.setToolTipText(resourceMap.getString("browseEditButton.toolTipText")); // NOI18N
        browseEditButton.setFocusable(false);
        browseEditButton.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        browseEditButton.setName("browseEditButton"); // NOI18N
        browseEditButton.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        toolBar.add(browseEditButton);

        createNewRecordButton.setAction(actionMap.get("createNewRecordSetAction")); // NOI18N
        createNewRecordButton.setToolTipText(resourceMap.getString("createNewRecordButton.toolTipText")); // NOI18N
        createNewRecordButton.setFocusable(false);
        createNewRecordButton.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        createNewRecordButton.setName("createNewRecordButton"); // NOI18N
        createNewRecordButton.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        toolBar.add(createNewRecordButton);

        jSeparator14.setName("jSeparator14"); // NOI18N
        toolBar.add(jSeparator14);

        holdingDBsButton.setAction(actionMap.get("holdingDatabaseAction")); // NOI18N
        holdingDBsButton.setIcon(resourceMap.getIcon("holdingDBsButton.icon")); // NOI18N
        holdingDBsButton.setText(resourceMap.getString("holdingDBsButton.text")); // NOI18N
        holdingDBsButton.setToolTipText(resourceMap.getString("holdingDBsButton.toolTipText")); // NOI18N
        holdingDBsButton.setFocusable(false);
        holdingDBsButton.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        holdingDBsButton.setName("holdingDBsButton"); // NOI18N
        holdingDBsButton.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        toolBar.add(holdingDBsButton);

        jSeparator16.setName("jSeparator16"); // NOI18N
        toolBar.add(jSeparator16);

        tableBuilderButton.setAction(actionMap.get("showTableBuilder")); // NOI18N
        tableBuilderButton.setToolTipText(resourceMap.getString("tableBuilderButton.toolTipText")); // NOI18N
        tableBuilderButton.setFocusable(false);
        tableBuilderButton.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        tableBuilderButton.setName("tableBuilderButton"); // NOI18N
        tableBuilderButton.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        toolBar.add(tableBuilderButton);

        jSeparator13.setName("jSeparator13"); // NOI18N
        toolBar.add(jSeparator13);

        optionsButton.setAction(actionMap.get("showOptionFrame")); // NOI18N
        optionsButton.setToolTipText(resourceMap.getString("optionsButton.toolTipText")); // NOI18N
        optionsButton.setFocusable(false);
        optionsButton.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        optionsButton.setName("optionsButton"); // NOI18N
        optionsButton.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        toolBar.add(optionsButton);

        jSeparator15.setName("jSeparator15"); // NOI18N
        toolBar.add(jSeparator15);

        adhocButton.setAction(actionMap.get("adhocButtonAction")); // NOI18N
        adhocButton.setText(resourceMap.getString("adhocButton.text")); // NOI18N
        adhocButton.setToolTipText(resourceMap.getString("adhocButton.toolTipText")); // NOI18N
        adhocButton.setFocusable(false);
        adhocButton.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        adhocButton.setName("adhocButton"); // NOI18N
        adhocButton.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        toolBar.add(adhocButton);

        jSeparator17.setName("jSeparator17"); // NOI18N
        toolBar.add(jSeparator17);

        handbookButton.setAction(actionMap.get("openCanReg5Instructions")); // NOI18N
        handbookButton.setFocusable(false);
        handbookButton.setHorizontalTextPosition(javax.swing.SwingConstants.CENTER);
        handbookButton.setName("handbookButton"); // NOI18N
        handbookButton.setVerticalTextPosition(javax.swing.SwingConstants.BOTTOM);
        toolBar.add(handbookButton);

        desktopPane.add(toolBar);
        toolBar.setBounds(0, 0, 800, 52);

        jScrollPane1.setViewportView(desktopPane);

        javax.swing.GroupLayout mainPanelLayout = new javax.swing.GroupLayout(mainPanel);
        mainPanel.setLayout(mainPanelLayout);
        mainPanelLayout.setHorizontalGroup(
            mainPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 798, Short.MAX_VALUE)
        );
        mainPanelLayout.setVerticalGroup(
            mainPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jScrollPane1, javax.swing.GroupLayout.Alignment.TRAILING, javax.swing.GroupLayout.DEFAULT_SIZE, 599, Short.MAX_VALUE)
        );

        menuBar.setName("menuBar"); // NOI18N

        fileMenu.setText(resourceMap.getString("fileMenu.text")); // NOI18N
        fileMenu.setName("fileMenu"); // NOI18N

        logInMenuItem.setAction(actionMap.get("showLoginFrame")); // NOI18N
        logInMenuItem.setToolTipText(resourceMap.getString("logInMenuItem.toolTipText")); // NOI18N
        logInMenuItem.setName("logInMenuItem"); // NOI18N
        fileMenu.add(logInMenuItem);

        logOutMenuItem.setAction(actionMap.get("logOutaction")); // NOI18N
        logOutMenuItem.setToolTipText(resourceMap.getString("logOutMenuItem.toolTipText")); // NOI18N
        logOutMenuItem.setName("logOutMenuItem"); // NOI18N
        fileMenu.add(logOutMenuItem);

        jSeparator11.setName("jSeparator11"); // NOI18N
        fileMenu.add(jSeparator11);

        viewWorkFilesMenuItem.setAction(actionMap.get("viewWorkFiles")); // NOI18N
        viewWorkFilesMenuItem.setText(resourceMap.getString("viewWorkFilesMenuItem.text")); // NOI18N
        viewWorkFilesMenuItem.setToolTipText(resourceMap.getString("viewWorkFilesMenuItem.toolTipText")); // NOI18N
        viewWorkFilesMenuItem.setName("viewWorkFilesMenuItem"); // NOI18N
        fileMenu.add(viewWorkFilesMenuItem);

        jSeparator3.setName("jSeparator3"); // NOI18N
        fileMenu.add(jSeparator3);

        exitMenuItem.setAction(actionMap.get("quit")); // NOI18N
        exitMenuItem.setIcon(resourceMap.getIcon("exitMenuItem.icon")); // NOI18N
        exitMenuItem.setText(resourceMap.getString("exitMenuItem.text")); // NOI18N
        exitMenuItem.setName("exitMenuItem"); // NOI18N
        fileMenu.add(exitMenuItem);

        menuBar.add(fileMenu);

        dataEntryMenu.setText(resourceMap.getString("dataEntryMenu.text")); // NOI18N
        dataEntryMenu.setName("dataEntryMenu"); // NOI18N

        browseEditMenuItem.setAction(actionMap.get("browseEditAction")); // NOI18N
        browseEditMenuItem.setText(resourceMap.getString("browseMenuItem.text")); // NOI18N
        browseEditMenuItem.setToolTipText(resourceMap.getString("browseMenuItem.toolTipText")); // NOI18N
        browseEditMenuItem.setName("browseMenuItem"); // NOI18N
        dataEntryMenu.add(browseEditMenuItem);

        createNewRecordMenuItem.setAction(actionMap.get("createNewRecordSetAction")); // NOI18N
        createNewRecordMenuItem.setName("createNewRecordMenuItem"); // NOI18N
        dataEntryMenu.add(createNewRecordMenuItem);

        editDictionaryMenuItem.setAction(actionMap.get("editDictionaryAction")); // NOI18N
        editDictionaryMenuItem.setText(resourceMap.getString("dictionaryMenuItem.text")); // NOI18N
        editDictionaryMenuItem.setToolTipText(resourceMap.getString("dictionaryMenuItem.toolTipText")); // NOI18N
        editDictionaryMenuItem.setName("dictionaryMenuItem"); // NOI18N
        dataEntryMenu.add(editDictionaryMenuItem);

        editPDSMenuItem.setAction(actionMap.get("editPopulationDataSets")); // NOI18N
        editPDSMenuItem.setToolTipText(resourceMap.getString("editPDSMenuItem.toolTipText")); // NOI18N
        editPDSMenuItem.setName("editPDSMenuItem"); // NOI18N
        dataEntryMenu.add(editPDSMenuItem);

        importDataMenuItem.setAction(actionMap.get("importData")); // NOI18N
        importDataMenuItem.setToolTipText(resourceMap.getString("importMenuItem.toolTipText")); // NOI18N
        importDataMenuItem.setName("importMenuItem"); // NOI18N
        dataEntryMenu.add(importDataMenuItem);

        menuBar.add(dataEntryMenu);

        analysisMenu.setText(resourceMap.getString("analysisMenu.text")); // NOI18N
        analysisMenu.setName("analysisMenu"); // NOI18N

        frequenciesMenuItem.setAction(actionMap.get("showFrequenciesFrame")); // NOI18N
        frequenciesMenuItem.setName("frequencyDistributionsMenuItem"); // NOI18N
        analysisMenu.add(frequenciesMenuItem);

        incidenceTablesMenuItem.setAction(actionMap.get("showTableBuilder")); // NOI18N
        incidenceTablesMenuItem.setText(resourceMap.getString("incidenceTablesMenuItem.text")); // NOI18N
        incidenceTablesMenuItem.setToolTipText(resourceMap.getString("incidenceTablesMenuItem.toolTipText")); // NOI18N
        incidenceTablesMenuItem.setName("incidenceTablesMenuItem"); // NOI18N
        analysisMenu.add(incidenceTablesMenuItem);

        jSeparator8.setName("jSeparator8"); // NOI18N
        analysisMenu.add(jSeparator8);

        exportDataReportsMenuItem.setAction(actionMap.get("showExportFrame")); // NOI18N
        exportDataReportsMenuItem.setText(resourceMap.getString("exportReportsMenuItem.text")); // NOI18N
        exportDataReportsMenuItem.setName("exportReportsMenuItem"); // NOI18N
        analysisMenu.add(exportDataReportsMenuItem);

        menuBar.add(analysisMenu);

        managementMenu.setAction(actionMap.get("restoreAction")); // NOI18N
        managementMenu.setText(resourceMap.getString("managementMenu.text")); // NOI18N
        managementMenu.setName("managementMenu"); // NOI18N

        backupMenuItem.setAction(actionMap.get("backupAction")); // NOI18N
        backupMenuItem.setText(resourceMap.getString("backupMenuItem.text")); // NOI18N
        backupMenuItem.setName("backupMenuItem"); // NOI18N
        managementMenu.add(backupMenuItem);

        restoreMenuItem.setAction(actionMap.get("restoreAction")); // NOI18N
        restoreMenuItem.setText(resourceMap.getString("restoreMenuItem.text")); // NOI18N
        restoreMenuItem.setName("restoreMenuItem"); // NOI18N
        managementMenu.add(restoreMenuItem);

        jSeparator7.setName("jSeparator7"); // NOI18N
        managementMenu.add(jSeparator7);

        qualityControlMenu.setText(resourceMap.getString("qualityControlMenu.text")); // NOI18N
        qualityControlMenu.setName("qualityControlMenu"); // NOI18N

        nameSexMenuItem.setAction(actionMap.get("showNameSexAction")); // NOI18N
        nameSexMenuItem.setText(resourceMap.getString("nameSexMenuItem.text")); // NOI18N
        nameSexMenuItem.setName("nameSexMenuItem"); // NOI18N
        qualityControlMenu.add(nameSexMenuItem);

        duplicateSearchMenuItem.setAction(actionMap.get("duplicateSearchAction")); // NOI18N
        duplicateSearchMenuItem.setText(resourceMap.getString("duplicateSearchMenuItem.text")); // NOI18N
        duplicateSearchMenuItem.setName("duplicateSearchMenuItem"); // NOI18N
        qualityControlMenu.add(duplicateSearchMenuItem);

        managementMenu.add(qualityControlMenu);

        jSeparator6.setName("jSeparator6"); // NOI18N
        managementMenu.add(jSeparator6);

        usersMenuItem.setAction(actionMap.get("showUserManagement")); // NOI18N
        usersMenuItem.setText(resourceMap.getString("usersMenuItem.text")); // NOI18N
        usersMenuItem.setName("usersMenuItem"); // NOI18N
        managementMenu.add(usersMenuItem);

        jSeparator10.setName("jSeparator10"); // NOI18N
        managementMenu.add(jSeparator10);

        advancedMenu.setText(resourceMap.getString("advancedMenu.text")); // NOI18N
        advancedMenu.setName("advancedMenu"); // NOI18N

        jMenuItem18.setAction(actionMap.get("showUsersLoggedIn")); // NOI18N
        jMenuItem18.setName("showUsersLoggedInMenuItem"); // NOI18N
        advancedMenu.add(jMenuItem18);

        jMenuItem16.setAction(actionMap.get("startDatabaseServer")); // NOI18N
        jMenuItem16.setText(resourceMap.getString("startDBMenuItem.text")); // NOI18N
        jMenuItem16.setName("startDBMenuItem"); // NOI18N
        advancedMenu.add(jMenuItem16);

        jMenuItem17.setAction(actionMap.get("stopDatabaseServer")); // NOI18N
        jMenuItem17.setText(resourceMap.getString("stopDBMenuItem.text")); // NOI18N
        jMenuItem17.setName("stopDBMenuItem"); // NOI18N
        advancedMenu.add(jMenuItem17);

        jSeparatorRestApi.setName("jSeparatorRestApi"); // NOI18N
        advancedMenu.add(jSeparatorRestApi);

        startRestApiMenuItem.setAction(actionMap.get("startRestApi")); // NOI18N
        startRestApiMenuItem.setText(resourceMap.getString("startRestApiMenuItem.text")); // NOI18N
        startRestApiMenuItem.setName("startRestApiMenuItem"); // NOI18N
        advancedMenu.add(startRestApiMenuItem);

        stopRestApiMenuItem.setAction(actionMap.get("stopRestApi")); // NOI18N
        stopRestApiMenuItem.setText(resourceMap.getString("stopRestApiMenuItem.text")); // NOI18N
        stopRestApiMenuItem.setName("stopRestApiMenuItem"); // NOI18N
        advancedMenu.add(stopRestApiMenuItem);

        openRestApiDocsMenuItem.setAction(actionMap.get("openRestApiDocs")); // NOI18N
        openRestApiDocsMenuItem.setText(resourceMap.getString("openRestApiDocsMenuItem.text")); // NOI18N
        openRestApiDocsMenuItem.setName("openRestApiDocsMenuItem"); // NOI18N
        advancedMenu.add(openRestApiDocsMenuItem);

        jMenuItem19.setAction(actionMap.get("deleteEmptyRecords")); // NOI18N
        jMenuItem19.setName("deleteEmptyRecordsMenuItem"); // NOI18N
        advancedMenu.add(jMenuItem19);

        managementMenu.add(advancedMenu);

        jSeparator5.setName("jSeparator5"); // NOI18N
        managementMenu.add(jSeparator5);

        optionsMenuItem.setAction(actionMap.get("showOptionFrame")); // NOI18N
        optionsMenuItem.setToolTipText(resourceMap.getString("optionsMenuItem.toolTipText")); // NOI18N
        optionsMenuItem.setName("optionsMenuItem"); // NOI18N
        managementMenu.add(optionsMenuItem);

        menuBar.add(managementMenu);

        toolsMenu.setText(resourceMap.getString("toolsMenu.text")); // NOI18N
        toolsMenu.setName("toolsMenu"); // NOI18N

        migrateMenu.setText(resourceMap.getString("migrateMenu.text")); // NOI18N
        migrateMenu.setName("migrateMenu"); // NOI18N

        convertCR4SystDefMenuItem.setAction(actionMap.get("convertCanReg4SystemAction")); // NOI18N
        convertCR4SystDefMenuItem.setName("convertCR4SystDefMenuItem"); // NOI18N
        migrateMenu.add(convertCR4SystDefMenuItem);

        importFromCR4MenuItem.setAction(actionMap.get("importDataFromCR4")); // NOI18N
        importFromCR4MenuItem.setText(resourceMap.getString("importFromCR4MenuItem.text")); // NOI18N
        importFromCR4MenuItem.setName("importFromCR4MenuItem"); // NOI18N
        migrateMenu.add(importFromCR4MenuItem);

        migratePopulationSetMenuItem.setAction(actionMap.get("loadCanReg4PDS")); // NOI18N
        migratePopulationSetMenuItem.setText(resourceMap.getString("migratePopulationSetMenuItem.text")); // NOI18N
        migratePopulationSetMenuItem.setName("migratePopulationSetMenuItem"); // NOI18N
        migrateMenu.add(migratePopulationSetMenuItem);

        jSeparator2.setName("jSeparator2"); // NOI18N
        migrateMenu.add(jSeparator2);

        canreg4migrationMenuItem.setAction(actionMap.get("canreg4Migration")); // NOI18N
        canreg4migrationMenuItem.setText(resourceMap.getString("canreg4migrationMenuItem.text")); // NOI18N
        canreg4migrationMenuItem.setName("canreg4migrationMenuItem"); // NOI18N
        migrateMenu.add(canreg4migrationMenuItem);

        toolsMenu.add(migrateMenu);

        jSeparator4.setName("jSeparator4"); // NOI18N
        toolsMenu.add(jSeparator4);

        databaseStructureMenu.setText(resourceMap.getString("databaseStructureMenu.text")); // NOI18N
        databaseStructureMenu.setName("databaseStructureMenu"); // NOI18N

        setUpDatabaseMenuItem.setAction(actionMap.get("setUpNewDatabaseStructureAction")); // NOI18N
        setUpDatabaseMenuItem.setText(resourceMap.getString("setUpDatabaseMenuItem.text")); // NOI18N
        setUpDatabaseMenuItem.setName("setUpDatabaseMenuItem"); // NOI18N
        databaseStructureMenu.add(setUpDatabaseMenuItem);

        toolsMenu.add(databaseStructureMenu);

        populationsMenu.setText(resourceMap.getString("populationsMenu.text")); // NOI18N
        populationsMenu.setActionCommand(resourceMap.getString("populationsMenu.actionCommand")); // NOI18N
        populationsMenu.setName("populationsMenu"); // NOI18N

        writePopulationsMenuItem.setAction(actionMap.get("writeAllPDSAction")); // NOI18N
        writePopulationsMenuItem.setText(resourceMap.getString("writeAllPopulationsMenuItem.text")); // NOI18N
        writePopulationsMenuItem.setName("writeAllPopulationsMenuItem"); // NOI18N
        populationsMenu.add(writePopulationsMenuItem);

        loadPopulationsMenuItem.setAction(actionMap.get("loadAllPDSAction")); // NOI18N
        loadPopulationsMenuItem.setText(resourceMap.getString("loadAllPopulationsMenuItem.text")); // NOI18N
        loadPopulationsMenuItem.setName("loadAllPopulationsMenuItem"); // NOI18N
        populationsMenu.add(loadPopulationsMenuItem);

        toolsMenu.add(populationsMenu);
        populationsMenu.getAccessibleContext().setAccessibleName(resourceMap.getString("populationsMenu.AccessibleContext.accessibleName")); // NOI18N

        installRPackagesMenuItem.setAction(actionMap.get("installRpackagesAction")); // NOI18N
        installRPackagesMenuItem.setName("installRPackagesMenuItem"); // NOI18N
        toolsMenu.add(installRPackagesMenuItem);

        garbleDatabaseMenuItem.setAction(actionMap.get("garbleDatabaseAction")); // NOI18N
        garbleDatabaseMenuItem.setName("garbleDatabaseMenuItem"); // NOI18N
        toolsMenu.add(garbleDatabaseMenuItem);

        completenessAnalyzerMenuItem.setAction(actionMap.get("openCompletenessAnalyzer")); // NOI18N
        completenessAnalyzerMenuItem.setText(resourceMap.getString("completenessAnalyzerMenuItem.text")); // NOI18N
        completenessAnalyzerMenuItem.setName("completenessAnalyzerMenuItem"); // NOI18N
        toolsMenu.add(completenessAnalyzerMenuItem);

        menuBar.add(toolsMenu);

        helpMenu.setText(resourceMap.getString("helpMenu.text")); // NOI18N
        helpMenu.setName("helpMenu"); // NOI18N

        jMenuItem3.setAction(actionMap.get("openCanReg5Instructions")); // NOI18N
        jMenuItem3.setText(resourceMap.getString("jMenuItem3.text")); // NOI18N
        jMenuItem3.setName("jMenuItem3"); // NOI18N
        helpMenu.add(jMenuItem3);

        jMenuItem4.setAction(actionMap.get("downloadLatestInstructions")); // NOI18N
        jMenuItem4.setText(resourceMap.getString("jMenuItem4.text")); // NOI18N
        jMenuItem4.setName("jMenuItem4"); // NOI18N
        helpMenu.add(jMenuItem4);

        jMenuItem7.setAction(actionMap.get("openReportBug")); // NOI18N
        jMenuItem7.setName("jMenuItem7"); // NOI18N
        helpMenu.add(jMenuItem7);

        jSeparator1.setName("jSeparator1"); // NOI18N
        helpMenu.add(jSeparator1);

        linksMenu.setText(resourceMap.getString("linksMenu.text")); // NOI18N
        linksMenu.setName("linksMenu"); // NOI18N

        iacrWebsiteMenuItem.setAction(actionMap.get("openIacrWebsite")); // NOI18N
        iacrWebsiteMenuItem.setText(resourceMap.getString("iacrWebsiteMenuItem.text")); // NOI18N
        iacrWebsiteMenuItem.setName("iacrWebsiteMenuItem"); // NOI18N
        linksMenu.add(iacrWebsiteMenuItem);

        encrWebsiteMenuItem.setAction(actionMap.get("openENCRweb")); // NOI18N
        encrWebsiteMenuItem.setName("encrWebsiteMenuItem"); // NOI18N
        linksMenu.add(encrWebsiteMenuItem);

        jSeparator12.setName("jSeparator12"); // NOI18N
        linksMenu.add(jSeparator12);

        jMenuItem5.setAction(actionMap.get("openPubCanWebsite")); // NOI18N
        jMenuItem5.setText(resourceMap.getString("jMenuItem5.text")); // NOI18N
        jMenuItem5.setName("jMenuItem5"); // NOI18N
        linksMenu.add(jMenuItem5);

        icdo3DocumentationWebsiteMenuItem.setAction(actionMap.get("openICDO3web")); // NOI18N
        icdo3DocumentationWebsiteMenuItem.setName("icdo3MenuItem"); // NOI18N
        linksMenu.add(icdo3DocumentationWebsiteMenuItem);

        helpMenu.add(linksMenu);

        latestNewsMenuItem.setAction(actionMap.get("openLatestNews")); // NOI18N
        latestNewsMenuItem.setText(resourceMap.getString("latestNewsMenuItem.text")); // NOI18N
        latestNewsMenuItem.setName("latestNewsMenuItem"); // NOI18N
        helpMenu.add(latestNewsMenuItem);

        changelogMenuItem.setAction(actionMap.get("showChangeLogAction")); // NOI18N
        changelogMenuItem.setText(resourceMap.getString("changelogMenuItem.text")); // NOI18N
        changelogMenuItem.setName("changelogMenuItem"); // NOI18N
        helpMenu.add(changelogMenuItem);

        aboutMenuItem.setAction(actionMap.get("showAboutBox")); // NOI18N
        aboutMenuItem.setName("aboutMenuItem"); // NOI18N
        helpMenu.add(aboutMenuItem);

        menuBar.add(helpMenu);

        statusPanel.setName("statusPanel"); // NOI18N

        statusPanelSeparator.setName("statusPanelSeparator"); // NOI18N

        statusMessageLabel.setText(resourceMap.getString("statusMessageLabel.text")); // NOI18N
        statusMessageLabel.setName("statusMessageLabel"); // NOI18N

        statusAnimationLabel.setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
        statusAnimationLabel.setName("statusAnimationLabel"); // NOI18N

        progressBar.setName("progressBar"); // NOI18N

        userLevelLabel.setText(resourceMap.getString("userLevelLabel.text")); // NOI18N
        userLevelLabel.setName("userLevelLabel"); // NOI18N

        javax.swing.GroupLayout statusPanelLayout = new javax.swing.GroupLayout(statusPanel);
        statusPanel.setLayout(statusPanelLayout);
        statusPanelLayout.setHorizontalGroup(
            statusPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(statusPanelLayout.createSequentialGroup()
                .addContainerGap()
                .addComponent(userLevelLabel)
                .addGap(91, 91, 91)
                .addGroup(statusPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(statusPanelSeparator, javax.swing.GroupLayout.DEFAULT_SIZE, 625, Short.MAX_VALUE)
                    .addGroup(statusPanelLayout.createSequentialGroup()
                        .addComponent(statusMessageLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED, 467, Short.MAX_VALUE)
                        .addComponent(progressBar, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(statusAnimationLabel)
                        .addContainerGap())))
        );
        statusPanelLayout.setVerticalGroup(
            statusPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(statusPanelLayout.createSequentialGroup()
                .addComponent(statusPanelSeparator, javax.swing.GroupLayout.PREFERRED_SIZE, 2, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED, 12, Short.MAX_VALUE)
                .addGroup(statusPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(statusMessageLabel)
                    .addComponent(statusAnimationLabel)
                    .addComponent(progressBar, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE))
                .addGap(11, 11, 11))
            .addGroup(statusPanelLayout.createSequentialGroup()
                .addContainerGap()
                .addComponent(userLevelLabel)
                .addContainerGap(14, Short.MAX_VALUE))
        );

        setComponent(mainPanel);
        setMenuBar(menuBar);
        setStatusBar(statusPanel);
        setToolBar(toolBar);
    }// </editor-fold>//GEN-END:initComponents

    private void showWelcomeFrame() {
        WelcomeInternalFrame welcomeInternalFrame = new WelcomeInternalFrame(this);
        /*
         desktopPane.add(welcomeInternalFrame, javax.swing.JLayeredPane.DEFAULT_LAYER);
         Dimension scr = Toolkit.getDefaultToolkit().getScreenSize();
         scr = this.getFrame().getSize();
         welcomeInternalFrame.setVisible(true);
         welcomeInternalFrame.setLocation(scr.width / 2 - welcomeInternalFrame.getWidth() / 2, (scr.height - 180) / 2 - welcomeInternalFrame.getHeight() / 2);
         */
        showAndPositionInternalFrame(desktopPane, welcomeInternalFrame);
        centerInternalFrame(desktopPane, welcomeInternalFrame);
        welcomeInternalFrame.setDesktopPane(desktopPane);
        try {
            welcomeInternalFrame.setMaximum(true);
        } catch (PropertyVetoException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
    }

    public static void maximizeHeight(JDesktopPane desktopPane, JInternalFrame internalFrame) {
        int x = internalFrame.getX(), y = internalFrame.getY();
        internalFrame.setBounds(x, y, internalFrame.getWidth(), desktopPane.getHeight() - y);
    }

    public static void maximizeWidth(JDesktopPane desktopPane, JInternalFrame internalFrame) {
        int x = internalFrame.getX(), y = internalFrame.getY();
        internalFrame.setBounds(x, y, internalFrame.getWidth(), desktopPane.getHeight() - y);
    }

    public static void centerInternalFrame(JDesktopPane desktopPane, JInternalFrame internalFrame) {
        int width = internalFrame.getWidth(), height = internalFrame.getHeight();
        int leftX = desktopPane.getWidth() / 2 - width / 2, topY = (desktopPane.getHeight() - TOOLBARHEIGTH) / 2 - height / 2;
        internalFrame.setBounds(leftX, topY, width, height);
    }

    public JDesktopPane getDesktopPane() {
        return desktopPane;
    }

    public void showChangeLog() {
        Task task = showChangeLogAction();
        task.run();
    }

    public void setHoldingDBsList(List<String> holdingDBsList) {
        if(this.browseInternalFrame != null) {
           this.browseInternalFrame.dispose();
           this.browseInternalFrame = null;
        }
            
        this.holdingDBsSystemCodes = holdingDBsList;
        this.reloadHoldingDBsList();
    }    
    
    private void reloadHoldingDBsList() {
        holdingPopup.removeAll();
        if(this.holdingDBsSystemCodes.isEmpty()) {
            JMenuItem menuItem = 
                    new JMenuItem(TRANSLATION_BUNDLE.getString("NO HOLDING DB"));
            holdingPopup.add(menuItem);
        } else {
            for(String dbCode : this.holdingDBsSystemCodes) {
                JMenuItem menuItem = new JMenuItem(dbCode);
                menuItem.addActionListener(new HoldingDBMenuItem(dbCode));
                holdingPopup.add(menuItem);
            }     
        }
    }

    
    private class HoldingDBMenuItem implements ActionListener {
        
        private String dbCode;
        
        HoldingDBMenuItem(String dbCode) {
            this.dbCode = dbCode;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            if(dbCode.equalsIgnoreCase(java.util.ResourceBundle.getBundle("canreg/client/resources/CanRegClientApp").getString("ERROR HOLDING DB")))
                return;
            else {
                CanRegServerInterface server = CanRegClientApp.getApplication().getServer();
                try {
                    CanRegServerInterface holdingProxy = ((CanRegRegistryProxy) server).getInstanceForHoldingDB(dbCode);
                    browseEditAction(holdingProxy);
                } catch(RemoteException ex) {
                    JOptionPane.showMessageDialog(null, ex.getMessage(), "ERROR", JOptionPane.ERROR_MESSAGE);
                }
            }
        }
    }
    
    
    
    private class PopupListener extends MouseAdapter {
     
        @Override
        public void mousePressed(MouseEvent e) {
            maybeShowPopup(e);
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            maybeShowPopup(e);
        }

        private void maybeShowPopup(MouseEvent e) {
            holdingPopup.show(e.getComponent(),
                       e.getX(), e.getY());
        }
    }



    private class OpenICDO3ManualTask extends org.jdesktop.application.Task<Object, Void> {

        OpenICDO3ManualTask(org.jdesktop.application.Application app) {
            // Runs on the EDT.  Copy GUI state that
            // doInBackground() depends on from parameters
            // to OpenICDO3ManualTask fields, here.
            super(app);
        }

        @Override
        protected Object doInBackground() throws IOException {
            canreg.common.Tools.openFile("no file");
            return null;
        }

        @Override
        protected void succeeded(Object result) {
            // Runs on the EDT.  Update the GUI based on
            // the result computed by doInBackground().
        }
    }


    @Action
    public void showLoginFrame() {
        if (CanRegClientApp.getApplication().isLoggedIn()) {
            int i = JOptionPane.showInternalConfirmDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("DO WANT TO LOG OUT OF THE CURRENT CANREG SYSTEM?"), TRANSLATION_BUNDLE.getString("ALREADY LOGGED IN."), JOptionPane.YES_NO_OPTION);
            if (i == 0) {
                logOut();
            }
        }
        // If still logged in
        if (CanRegClientApp.getApplication().isLoggedIn()) {
            JOptionPane.showInternalMessageDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("ALREADY LOGGED IN."), TRANSLATION_BUNDLE.getString("MESSAGE"), JOptionPane.INFORMATION_MESSAGE);
        } else {
            LoginInternalFrame loginInternalFrame = new LoginInternalFrame(this, desktopPane);
            showAndPositionInternalFrame(desktopPane, loginInternalFrame);
        }
    }


    @Action
    public void logOutaction() {
        int i = JOptionPane.showInternalConfirmDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("DO YOU REALLY WANT TO LOG OUT?"), TRANSLATION_BUNDLE.getString("LOG OUT?"), JOptionPane.YES_NO_OPTION);
        if (i == 0) {
            logOut();
        }
    }


    @Action
    public Task viewWorkFiles() {
        return new ViewWorkFilesTask(getApplication());
    }

    // Works only on windows so far...
    private class ViewWorkFilesTask extends org.jdesktop.application.Task<Object, Void> {

        ViewWorkFilesTask(org.jdesktop.application.Application app) {
            // Runs on the EDT.  Copy GUI state that
            // doInBackground() depends on from parameters
            // to ViewWorkFilesTask fields, here.
            super(app);
        }

        @Override
        protected Object doInBackground() throws IOException {
            // Your Task's code here.  This method runs
            // on a background thread, so don't reference
            // the Swing GUI from here.
            String fileName = localSettings.getProperty(LocalSettings.WORKING_DIR_PATH_KEY);
            if (fileName == null) {
                fileName = ".";
            }
            canreg.common.Tools.openFile(fileName);
            return null;  // return your result
        }

        @Override
        protected void succeeded(Object result) {
            // Runs on the EDT.  Update the GUI based on
            // the result computed by doInBackground().
        }
    }

    private static void debugOut(String msg) {
        if (Globals.DEBUG) {
            LOGGER.log(Level.INFO, msg);
        }
    }


    @Action
    public void showUsersLoggedIn() {
        try {
            // Get list of users...
            String[] list = CanRegClientApp.getApplication().listUsersLoggedIn();

            // format the list
            String users = "";
            for (String list1 : list) {
                users += list1 + "\n";
            }
            // send some debug out
            debugOut(users);

            // show the dialog box
            StandardDialog sd = new StandardDialog(getFrame(), true, TRANSLATION_BUNDLE.getString("USERS LOGGED IN"), users);
            sd.setLocationRelativeTo(null);
            sd.setVisible(true);

        } catch (RemoteException | SecurityException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
    }


    @Action
    public Task startDatabaseServer() {
        return new StartDatabaseServerTask(getApplication());
    }
    

    private class StartDatabaseServerTask extends org.jdesktop.application.Task<Object, Void> {

        StartDatabaseServerTask(org.jdesktop.application.Application app) {
            // Runs on the EDT.  Copy GUI state that
            // doInBackground() depends on from parameters
            // to StartDatabaseServerTask fields, here.
            super(app);

        }

        @Override
        protected Object doInBackground() {
            boolean success = false;
            boolean isDBEncrypted = false;
            try {
                isDBEncrypted = CanRegClientApp.getApplication().checkDatabaseEncryption();
                if(isDBEncrypted){
                    CanRegClientApp.getApplication().startDatabaseServer();
                    success = true;
                }else {
                    JOptionPane.showConfirmDialog(
                        null,
                        TRANSLATION_BUNDLE.getString("PLEASE SET AN ENCRYPTION PASSWORD"),
                        "Message", JOptionPane.DEFAULT_OPTION);

                    
                }
            } catch (RemoteException | SecurityException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
                success = false;
            }
            return success;  // return your result
        }

        @Override
        protected void succeeded(Object result) {
            // Runs on the EDT.  Update the GUI based on
            // the result computed by doInBackground().
            boolean success = (Boolean) result;
            if (success) {
                JOptionPane.showInternalMessageDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("Database_server_started."), TRANSLATION_BUNDLE.getString("MESSAGE"), JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showInternalMessageDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("Database_server_not_started."), TRANSLATION_BUNDLE.getString("MESSAGE"), JOptionPane.INFORMATION_MESSAGE);
            }
        }
    }


    @Action
    public void stopDatabaseServer() {
        try {
            CanRegClientApp.getApplication().stopDatabaseServer();
            JOptionPane.showInternalMessageDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("Database_server_stopped."), TRANSLATION_BUNDLE.getString("MESSAGE"), JOptionPane.INFORMATION_MESSAGE);
        } catch (RemoteException | SecurityException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
    }

    private void updateRestApiMenuState() {
        boolean canManageLocalRestApi = (userRightsLevel == Globals.UserRightLevels.SUPERVISOR)
                && CanRegClientApp.getApplication().isCanRegServerRunningOnThisMachine();
        boolean running = CanRegClientApp.getApplication().isRestApiRunning();
        startRestApiMenuItem.setEnabled(canManageLocalRestApi && !running);
        stopRestApiMenuItem.setEnabled(canManageLocalRestApi && running);
        openRestApiDocsMenuItem.setEnabled(canManageLocalRestApi && running);
    }

    @Action
    public Task startRestApi() {
        if (CanRegClientApp.getApplication().findRestApiJar().isEmpty()) {
            StringBuilder msg = new StringBuilder();
            msg.append("Could not find the optional CanReg5 REST API JAR.\n\n");
            msg.append("Download CanReg5-RestAPI-<version>.jar from GitHub Releases\n");
            msg.append("(or build it with Maven) and place it in one of these folders:\n");
            for (java.nio.file.Path dir : canreg.client.management.RestApiProcessManager.defaultSearchDirectories()) {
                msg.append("  - ").append(dir).append('\n');
            }
            JOptionPane.showMessageDialog(
                    CanRegClientApp.getApplication().getMainFrame(),
                    msg.toString(),
                    "REST API Not Installed",
                    JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        return new StartRestApiTask(getApplication());
    }

    private class StartRestApiTask extends org.jdesktop.application.Task<String, Void> {

        private Exception failure;

        StartRestApiTask(org.jdesktop.application.Application app) {
            super(app);
        }

        @Override
        protected String doInBackground() {
            try {
                CanRegClientApp.getApplication().startRestApi();
                return CanRegClientApp.getApplication().getRestApiBaseUrl();
            } catch (Exception ex) {
                LOGGER.log(Level.SEVERE, "Failed to start REST API", ex);
                failure = ex;
                return null;
            }
        }

        @Override
        protected void succeeded(String baseUrl) {
            updateRestApiMenuState();
            if (baseUrl != null) {
                String message = "CanReg5 REST API is running locally at " + baseUrl + "\n\n"
                        + "Security notice: bound to 127.0.0.1 (localhost only — not exposed to the network).\n"
                        + "Authenticate with a CanReg5 user whose right level is set to API.";
                Object[] options = {"Open Swagger UI", "OK"};
                int choice = JOptionPane.showOptionDialog(
                        CanRegClientApp.getApplication().getMainFrame(),
                        message,
                        "REST API Started",
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.INFORMATION_MESSAGE,
                        null,
                        options,
                        options[1]);
                if (choice == JOptionPane.YES_OPTION) {
                    openRestApiDocs();
                }
            } else {
                String details = failure != null && failure.getMessage() != null
                        ? failure.getMessage()
                        : "Unknown error while starting the REST API.";
                if (details.length() > 1200) {
                    details = details.substring(details.length() - 1200);
                }
                JOptionPane.showMessageDialog(
                        CanRegClientApp.getApplication().getMainFrame(),
                        "Could not start CanReg5 REST API:\n\n" + details,
                        "REST API Error",
                        JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    @Action
    public void stopRestApi() {
        CanRegClientApp.getApplication().stopRestApi();
        updateRestApiMenuState();
        JOptionPane.showInternalMessageDialog(
                CanRegClientApp.getApplication().getMainFrame().getContentPane(),
                "CanReg5 REST API stopped.",
                TRANSLATION_BUNDLE.getString("MESSAGE"),
                JOptionPane.INFORMATION_MESSAGE);
    }

    @Action
    public void openRestApiDocs() {
        String swaggerUrl = CanRegClientApp.getApplication().getRestApiSwaggerUrl();
        try {
            canreg.common.Tools.browse(swaggerUrl);
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "Failed to open Swagger UI: " + swaggerUrl, ex);
            JOptionPane.showMessageDialog(
                    CanRegClientApp.getApplication().getMainFrame(),
                    "Could not open your browser automatically.\nOpen this URL manually:\n" + swaggerUrl,
                    "Open REST API Docs",
                    JOptionPane.WARNING_MESSAGE);
        }
    }

    @Action
    public void deleteEmptyRecords(){
        SwingWorker<Object, ActionEvent> worker = new SwingWorker<Object, ActionEvent>() {
            int[] res;

            @Override
            protected Object doInBackground() throws Exception {
                waitFrame.setSelected(true);
                waitFrame.setVisible(true);
                try {
                    res = CanRegClientApp.getApplication().deleteEmptyRecords(null);
                } catch (RecordLockedException e) {
                    new TechnicalError().errorDialog(TRANSLATION_BUNDLE.getString("DELETE_EMPTY_RECORDS_LOCKED_RECORD"));
                } catch (RuntimeException e) {
                    new TechnicalError().errorDialog();
                }
                return true;
            }

            @Override
            protected void done() {
                waitFrame.setVisible(false);
                if (res.length == 2) {
                    JOptionPane.showInternalMessageDialog(
                            CanRegClientApp.getApplication().getMainFrame().getContentPane(),
                            TRANSLATION_BUNDLE.getString("DELETE_EMPTY_RECORDS_DONE_PATIENT_DELETED") + res[0]+ TRANSLATION_BUNDLE.getString("DELETE_EMPTY_RECORDS_DONE_TUMOUR_DELETED") + res[1],
                            TRANSLATION_BUNDLE.getString("DELETE_EMPTY_RECORDS_DONE_TITLE"),
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } else {
                    new TechnicalError().errorDialog();
                }
            }
        };
        worker.execute();
    }


    /**
     * Resolved permission flags for toolbar and menu controls for a given user rights level.
     */
    public record UserRightsMenuState(
            boolean analysis,
            boolean management,
            boolean dataEntry,
            boolean loggedIn,
            boolean adhoc,
            boolean toolsEnabled,
            boolean restoreEnabled,
            boolean topLevelAlwaysEnabled) {

        public static UserRightsMenuState forLevel(
                Globals.UserRightLevels userRightsLevel,
                boolean canRegServerRunningOnThisMachine,
                boolean isMacOS) {
            boolean analysis = false;
            boolean management = false;
            boolean dataEntry = false;
            boolean loggedIn = false;
            boolean adhoc = false;

            if (userRightsLevel == Globals.UserRightLevels.NOT_LOGGED_IN
                    || userRightsLevel == Globals.UserRightLevels.API
                    || userRightsLevel == null) {
                adhoc = true;
            } else {
                loggedIn = true;
                if (userRightsLevel == Globals.UserRightLevels.SUPERVISOR) {
                    management = true;
                    dataEntry = true;
                    analysis = true;
                } else if (userRightsLevel == Globals.UserRightLevels.REGISTRAR) {
                    dataEntry = true;
                    analysis = true;
                } else if (userRightsLevel == Globals.UserRightLevels.ANALYST) {
                    analysis = true;
                }
            }

            boolean toolsEnabled = canRegServerRunningOnThisMachine || !loggedIn;
            boolean restoreEnabled = canRegServerRunningOnThisMachine;
            return new UserRightsMenuState(
                    analysis, management, dataEntry, loggedIn, adhoc,
                    toolsEnabled, restoreEnabled, isMacOS);
        }
    }

    /**
     * Menu and toolbar controls updated when user rights change.
     */
    public record MenuBarControls(
            JButton browseEditButton,
            JButton createNewRecordButton,
            JButton tableBuilderButton,
            JButton holdingDBsButton,
            JButton adhocButton,
            JMenuItem logOutMenuItem,
            JMenu dataEntryMenu,
            JMenuItem browseEditMenuItem,
            JMenuItem createNewRecordMenuItem,
            JMenuItem editDictionaryMenuItem,
            JMenuItem editPDSMenuItem,
            JMenuItem importDataMenuItem,
            JMenu analysisMenu,
            JMenuItem frequenciesMenuItem,
            JMenuItem incidenceTablesMenuItem,
            JMenuItem exportDataReportsMenuItem,
            JMenu managementMenu,
            JMenuItem backupMenuItem,
            JMenuItem restoreMenuItem,
            JMenu qualityControlMenu,
            JMenuItem usersMenuItem,
            JMenu advancedMenu,
            JMenu toolsMenu,
            JMenu migrateMenu,
            JMenuItem importFromCR4MenuItem,
            JMenuItem migratePopulationSetMenuItem,
            JMenu databaseStructureMenu,
            JMenu populationsMenu,
            JMenuItem installRPackagesMenuItem,
            JMenuItem completenessAnalyzerMenuItem) {
    }

    public static void applyUserRightsToControls(UserRightsMenuState state, MenuBarControls controls) {
        controls.browseEditButton().setEnabled(state.dataEntry());
        controls.createNewRecordButton().setEnabled(state.dataEntry());
        controls.tableBuilderButton().setEnabled(state.analysis());
        controls.holdingDBsButton().setEnabled(state.dataEntry());
        controls.adhocButton().setEnabled(state.adhoc());

        controls.logOutMenuItem().setEnabled(state.loggedIn());

        // On macOS with screen menu bar enabled, keep top-level JMenu headers enabled per Apple HIG
        // and to avoid the JDK CMenuBar issue where re-enabling a disabled top-level menu leaves children greyed out.
        controls.dataEntryMenu().setEnabled(state.topLevelAlwaysEnabled() || state.dataEntry());
        controls.browseEditMenuItem().setEnabled(state.dataEntry());
        controls.createNewRecordMenuItem().setEnabled(state.dataEntry());
        controls.editDictionaryMenuItem().setEnabled(state.management());
        controls.editPDSMenuItem().setEnabled(state.dataEntry());
        controls.importDataMenuItem().setEnabled(state.management());

        controls.analysisMenu().setEnabled(state.topLevelAlwaysEnabled() || state.analysis());
        controls.frequenciesMenuItem().setEnabled(state.analysis());
        controls.incidenceTablesMenuItem().setEnabled(state.analysis());
        controls.exportDataReportsMenuItem().setEnabled(state.analysis());

        controls.managementMenu().setEnabled(true);
        controls.backupMenuItem().setEnabled(state.loggedIn());
        controls.restoreMenuItem().setEnabled(state.restoreEnabled());
        controls.qualityControlMenu().setEnabled(state.management());
        controls.usersMenuItem().setEnabled(state.loggedIn());
        controls.advancedMenu().setEnabled(state.management());

        controls.toolsMenu().setEnabled(state.topLevelAlwaysEnabled() || state.toolsEnabled());
        controls.migrateMenu().setEnabled(state.toolsEnabled());
        controls.importFromCR4MenuItem().setEnabled(state.management());
        controls.migratePopulationSetMenuItem().setEnabled(state.analysis());
        controls.databaseStructureMenu().setEnabled(state.toolsEnabled());
        controls.populationsMenu().setEnabled(state.toolsEnabled() && state.management());
        controls.installRPackagesMenuItem().setEnabled(state.toolsEnabled());
        controls.completenessAnalyzerMenuItem().setEnabled(state.toolsEnabled());
    }

    public void setUserRightsLevel(Globals.UserRightLevels userRightsLevel) {
        this.userRightsLevel = userRightsLevel;
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
            javax.swing.SwingUtilities.invokeLater(() -> setUserRightsLevel(userRightsLevel));
            return;
        }
        userLevelLabel.setText(userRightsLevel.toString());

        boolean isMacOS = System.getProperty("os.name", "").toLowerCase(Locale.ENGLISH).contains("mac");
        boolean serverRunningOnThisMachine = CanRegClientApp.getApplication().isCanRegServerRunningOnThisMachine();
        UserRightsMenuState state = UserRightsMenuState.forLevel(
                userRightsLevel, serverRunningOnThisMachine, isMacOS);

        applyUserRightsToControls(state, new MenuBarControls(
                browseEditButton,
                createNewRecordButton,
                tableBuilderButton,
                holdingDBsButton,
                adhocButton,
                logOutMenuItem,
                dataEntryMenu,
                browseEditMenuItem,
                createNewRecordMenuItem,
                editDictionaryMenuItem,
                editPDSMenuItem,
                importDataMenuItem,
                analysisMenu,
                frequenciesMenuItem,
                incidenceTablesMenuItem,
                exportDataReportsMenuItem,
                managementMenu,
                backupMenuItem,
                restoreMenuItem,
                qualityControlMenu,
                usersMenuItem,
                advancedMenu,
                toolsMenu,
                migrateMenu,
                importFromCR4MenuItem,
                migratePopulationSetMenuItem,
                databaseStructureMenu,
                populationsMenu,
                installRPackagesMenuItem,
                completenessAnalyzerMenuItem));

        garbleDatabaseMenuItem.setVisible(state.management() && Globals.SHOW_GARBLER);
        canreg4migrationMenuItem.setVisible(Globals.DEBUG);

        latestNewsMenuItem.setVisible(false);

        installRPackagesMenuItem.setVisible(new File(Globals.R_INSTALL_PACKAGES_SCRIPT).exists());
        updateRestApiMenuState();
    }


    @Action
    public void showPatient() {
        // PatientFrame1.setVisible(!PatientFrame1.isVisible());
    }


    @Action
    public Task openICDO3Manual() {
        return new OpenICDO3ManualTask(getApplication());
    }

    private void logOut() {
        try {
            CanRegClientApp.getApplication().logOut();
        } catch (RemoteException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
        setLoggedOut();
    }

    public void setLoggedOut() {
        setUserRightsLevel(Globals.UserRightLevels.NOT_LOGGED_IN);
        if (browseInternalFrame != null) {
            browseInternalFrame.dispose();
            browseInternalFrame = null;
        }
        desktopPane.removeAll();
        desktopPane.repaint();
        getFrame().setTitle(TRANSLATION_BUNDLE.getString("CANREG5 - NOT LOGGED IN."));
        userLevelLabel.setText(TRANSLATION_BUNDLE.getString("NOT LOGGED IN."));
    }


    @Action
    public void openIacrWebsite() {
        try {
            canreg.common.Tools.browse((TRANSLATION_BUNDLE.getString("http://www.iacr.com.fr/")));
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
    }


    @Action
    public void openICDO3web() {
        try {
            canreg.common.Tools.browse((TRANSLATION_BUNDLE.getString("http://training.seer.cancer.gov/icdo3")));
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
    }

    @Action
    public void openCompletenessAnalyzer() {
        File[] candidates = new File[] {
            new File("helpers", "completeness_analyzer" + Globals.FILE_SEPARATOR + "registrations_by_source_by_month.html"),
            new File("scripts", "completeness_analyzer" + Globals.FILE_SEPARATOR + "registrations_by_source_by_month.html"),
            new File("completeness_analyzer", "registrations_by_source_by_month.html")
        };
        File targetFile = null;
        for (File candidate : candidates) {
            if (candidate.exists()) {
                targetFile = candidate;
                break;
            }
        }
        if (targetFile != null) {
            try {
                canreg.common.Tools.browse(targetFile.toURI().toString());
            } catch (IOException ex) {
                LOGGER.log(Level.WARNING, "Error opening Completeness Analyzer with browse(): " + targetFile, ex);
                try {
                    canreg.common.Tools.openFile(targetFile.getAbsolutePath());
                } catch (IOException ex2) {
                    LOGGER.log(Level.SEVERE, "Failed to open Completeness Analyzer file: " + targetFile, ex2);
                    new TechnicalError().errorDialog();
                }
            }
        } else {
            javax.swing.JOptionPane.showMessageDialog(
                desktopPane,
                "Could not find the Completeness Analyzer file:\nhelpers/completeness_analyzer/registrations_by_source_by_month.html",
                "File Not Found",
                javax.swing.JOptionPane.ERROR_MESSAGE
            );
        }
    }


    @Action
    public void showCanRegHelpFile() {
        openCanReg5Instructions();
    }


    @Action
    public void openENCRweb() {
        try {
            canreg.common.Tools.browse(TRANSLATION_BUNDLE.getString("http://www.encr.com.fr/"));
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
    }


    @Action
    public void importData() {
        JInternalFrame importInternalFrame;
        // int i = JOptionPane.showInternalConfirmDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), java.util.ResourceBundle.getBundle("canreg/client/gui/resources/CanRegClientView").getString("DO YOU HAVA ALL YOUR DATA IN ONE FILE?"), java.util.ResourceBundle.getBundle("canreg/client/gui/resources/CanRegClientView").getString("ONE FILE?"), JOptionPane.YES_NO_OPTION);
        // if (i == JOptionPane.YES_OPTION) {
        //    importInternalFrame = new ImportView();
        //} else {
        importInternalFrame = new ImportFilesView();
        //}

        showAndPositionInternalFrame(desktopPane, importInternalFrame);
//        maximizeHeight(desktopPane, importInternalFrame);
    }


    @Action
    public void importDataFromCR4() {
        JInternalFrame importInternalFrame = new ImportView();
        showAndPositionInternalFrame(desktopPane, importInternalFrame);
        maximizeHeight(desktopPane, importInternalFrame);
    }


    @Action
    public void showExportFrame() {
        ExportReportInternalFrame exportFrame = new ExportReportInternalFrame(desktopPane);
        showAndPositionInternalFrame(desktopPane, exportFrame);
        maximizeHeight(desktopPane, exportFrame);
    }


    @Action
    public void browseEditAction() {
        browseEditAction(null);
    }
    
    private void browseEditAction(CanRegServerInterface server) {
        if (browseInternalFrame == null) {
            browseInternalFrame = new BrowseInternalFrame(desktopPane, server);
            showAndPositionInternalFrame(desktopPane, browseInternalFrame);
            maximizeHeight(desktopPane, browseInternalFrame);
        } else {
            boolean newBrowser = false;
            if (browseInternalFrame.isVisible()) {
                int i = JOptionPane.showInternalConfirmDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("ONLY ONE BROWSER CAN BE OPEN AT A TIME. OPEN NEW ONE?"), TRANSLATION_BUNDLE.getString("NEW BROWSER?"), JOptionPane.YES_NO_OPTION);
                if (i == JOptionPane.YES_OPTION) {
                    newBrowser = true;
                }
            } else {
                newBrowser = true;
            }
            if (newBrowser) {
                browseInternalFrame.close();
                desktopPane.remove(browseInternalFrame);
                desktopPane.validate();
                browseInternalFrame = new BrowseInternalFrame(desktopPane, server);
                showAndPositionInternalFrame(desktopPane, browseInternalFrame);
                maximizeHeight(desktopPane, browseInternalFrame);
            } else {
                browseInternalFrame.setVisible(true);
            }
        }
    }


    @Action
    public void backupAction() {
        JInternalFrame internalFrame = new BackUpInternalFrame();
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }


    @Action
    public void editDictionaryAction() {
        JInternalFrame internalFrame = new EditDictionaryInternalFrame(desktopPane);
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }


    @Action
    public void showOptionFrame() {
        JInternalFrame internalFrame = new OptionsFrame(this);
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }


    @Action
    public void showNameSexAction() {
        JInternalFrame internalFrame = new FirstNameSexInternalFrame();
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }


    public static void showAndPositionInternalFrame(JDesktopPane desktopPane, JInternalFrame internalFrame) {
        int numberOfOpenFrames = desktopPane.getAllFrames().length;
        try {
            desktopPane.add(internalFrame, javax.swing.JLayeredPane.DEFAULT_LAYER);
        } catch (java.lang.IllegalArgumentException iae) {
            // frame already displayed
        }
        internalFrame.setVisible(true);
        int posX = 0;
        // Math.max(desktopPane.getWidth() / 2 - internalFrame.getWidth() / 2, 0);
        posX = Math.min(posX + numberOfOpenFrames * X_OFFSET, desktopPane.getWidth() - X_OFFSET);
        int posY = 0;
        // Math.max(desktopPane.getHeight() / 2 - internalFrame.getHeight() / 2, 0);
        posY = Math.min(posY + numberOfOpenFrames * Y_OFFSET, desktopPane.getHeight() - Y_OFFSET);
        internalFrame.setLocation(posX, posY);
        //CanRegClientApp.getApplication().getMainFrame();
        internalFrame.setVisible(true);
        internalFrame.toFront();
    }


    @Action
    public void installSystemAction() {
        // Choose a system.xml
        // copy it to system folder
        // Give log in window with settings from XML
        JInternalFrame internalFrame = new InstallNewSystemInternalFrame();
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }


    @Action
    public void convertCanReg4SystemAction() {
        CanReg4SystemConverterInternalFrame internalFrame = new CanReg4SystemConverterInternalFrame();
        internalFrame.setDesktopPane(desktopPane);
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }


    @Action
    public void restoreAction() {
        JInternalFrame internalFrame = new RestoreInternalFrame();
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }


    @Action
    public void showLastRecord() {
        canreg.client.gui.dataentry2.RecordEditor internalFrame = null;
        String dataEntryVersion = localSettings.getProperty(LocalSettings.DATA_ENTRY_VERSION_KEY);
        if (dataEntryVersion.equalsIgnoreCase(LocalSettings.DATA_ENTRY_VERSION_NEW)) {
            internalFrame = new canreg.client.gui.dataentry2.RecordEditorMainFrame(desktopPane, null, null);
        } else {
            internalFrame = new RecordEditor(desktopPane, null, null);
        }

        internalFrame.setGlobalToolBox(CanRegClientApp.getApplication().getGlobalToolBox());
        internalFrame.setDictionary(CanRegClientApp.getApplication().getDictionary());
        DatabaseRecord patientRecord = null;
        DatabaseRecord[] tumourRecords;
        try {
            int patientID = 1;
            patientRecord = CanRegClientApp.getApplication().getRecord(patientID, "patient", true, null);

            internalFrame.addRecord(patientRecord);
            tumourRecords = CanRegClientApp.getApplication().getTumourRecordsBasedOnPatientID(patientID + "", true, null);
            for (DatabaseRecord rec : tumourRecords) {
                internalFrame.addRecord(rec);
            }
        } catch (Exception ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        } 

        showAndPositionInternalFrame(desktopPane, (JInternalFrame) internalFrame);
        maximizeHeight(desktopPane, (JInternalFrame) internalFrame);
    }


    @Action
    public void showFrequenciesFrame() {
        JInternalFrame internalFrame = new FrequenciesByYearInternalFrame(desktopPane);
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }


    @Action
    public void createNewRecordSetAction() {
        canreg.client.gui.dataentry2.RecordEditor internalFrame = null;
        String dataEntryVersion = localSettings.getProperty(LocalSettings.DATA_ENTRY_VERSION_KEY);
        if (dataEntryVersion.equalsIgnoreCase(LocalSettings.DATA_ENTRY_VERSION_NEW)) {
            internalFrame = new canreg.client.gui.dataentry2.RecordEditorMainFrame(desktopPane, null, null);
        } else {
            internalFrame = new RecordEditor(desktopPane, null, null);
        }

        internalFrame.setGlobalToolBox(CanRegClientApp.getApplication().getGlobalToolBox());
        internalFrame.setDictionary(CanRegClientApp.getApplication().getDictionary());
        internalFrame.addRecord(new Patient());
        internalFrame.addRecord(new Tumour());
        showAndPositionInternalFrame(desktopPane, (JInternalFrame) internalFrame);
        maximizeHeight(desktopPane, (JInternalFrame) internalFrame);
    }


    @Action
    public void editPopulationDataSets() {
        JInternalFrame internalFrame;
        try {
            internalFrame = new PDSChooserInternalFrame(desktopPane);
            showAndPositionInternalFrame(desktopPane, internalFrame);
        } catch (SecurityException | RemoteException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
    }


    @Action
    public void duplicateSearchAction() {
        JInternalFrame internalFrame = new PersonSearchFrame(desktopPane);
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }

    @Action
    public Task showTableBuilder() {
        return new ShowTableBuilderTask(getApplication());
    }

    private class ShowTableBuilderTask extends org.jdesktop.application.Task<Object, Void> {

        ShowTableBuilderTask(org.jdesktop.application.Application app) {
            // Runs on the EDT.  Copy GUI state that
            // doInBackground() depends on from parameters
            // to ShowTableBuilderTask fields, here.
            super(app);

        }

        @Override
        protected Object doInBackground() {
            // Your Task's code here.  This method runs
            // on a background thread, so don't reference
            // the Swing GUI from here.
            JInternalFrame internalFrame = new TableBuilderInternalFrame();
            showAndPositionInternalFrame(desktopPane, internalFrame);
            return null;  // return your result
        }

        @Override
        protected void succeeded(Object result) {
            // Runs on the EDT.  Update the GUI based on
            // the result computed by doInBackground().
        }
    }

    @Action
    public void showUserManagement() {
        JInternalFrame internalFrame = new UserManagerInternalFrame();
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }

    @Action
    public void loadCanReg4PDS() {
        CanReg4PDSImporterInternalFrame internalFrame;
        try {
            internalFrame = new CanReg4PDSImporterInternalFrame(desktopPane, CanRegClientApp.getApplication().getPopulationDatasets(null));
            internalFrame.setDesktopPane(desktopPane);
            showAndPositionInternalFrame(desktopPane, internalFrame);
        } catch (SecurityException | RemoteException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
    }

    @Action
    public void setUpNewDatabaseStructureAction() {
        ModifyDatabaseStructureInternalFrame internalFrame = new ModifyDatabaseStructureInternalFrame(desktopPane);
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }

    @Action
    public void modifyDatabaseStructureAction() {
        ModifyDatabaseStructureInternalFrame internalFrame = new ModifyDatabaseStructureInternalFrame(desktopPane);
        internalFrame.setFileName(Globals.DEFAULT_SYSTEM_XML);
        internalFrame.openXML();
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }

    @Action
    public Task garbleDatabaseAction() {
        int r = JOptionPane.showConfirmDialog(null, "Do you really want to garble the database?\nAll your data will be garbled!");
        if (r == JOptionPane.YES_OPTION) {
            int r2 = JOptionPane.showConfirmDialog(null, "Do you REALLY really want to garble the database?\nAll your data will be scrambled!!!");
            if (r2 == JOptionPane.YES_OPTION) 
                return new GarbleDatabaseActionTask(getApplication());
        }
        return null;
    }

    private class GarbleDatabaseActionTask extends org.jdesktop.application.Task<Object, Void> {

        GarbleDatabaseActionTask(org.jdesktop.application.Application app) {
            // Runs on the EDT.  Copy GUI state that
            // doInBackground() depends on from parameters
            // to GarbleDatabaseActionTask fields, here.
            super(app);
        }

        @Override
        protected Object doInBackground() throws RemoteException {
            // Your Task's code here.  This method runs
            // on a background thread, so don't reference
            // the Swing GUI from here.
            DatabaseGarbler garbler = new DatabaseGarbler();
            garbler.garble(this);
            return null;  // return your result
        }

        @Override
        protected void succeeded(Object result) {
            // Runs on the EDT.  Update the GUI based on
            // the result computed by doInBackground().
        }
    }

    @Action
    public void openCanReg5Instructions() {
        File[] candidates = new File[] {
            new File(Globals.CANREG_UPDATED_INSTRUCTIONS_LOCAL_FILE),
            new File("doc", "CanReg5-Instructions.pdf"),
            new File("doc", "CanReg5-instructions.pdf"),
            new File("doc/CanReg5-Instructions", "CanReg5-Instructions.pdf"),
            new File("doc/CanReg5-Instructions", "CanReg5-instructions.pdf")
        };
        File instructionsFile = null;
        for (File candidate : candidates) {
            if (candidate.exists() && candidate.isFile()) {
                if (instructionsFile == null || candidate.lastModified() > instructionsFile.lastModified()) {
                    instructionsFile = candidate;
                }
            }
        }

        if (instructionsFile == null) {
            int choice = javax.swing.JOptionPane.showConfirmDialog(
                desktopPane,
                "The CanReg5 instructions handbook was not found locally.\nWould you like to download it now?",
                "CanReg5 Handbook",
                javax.swing.JOptionPane.YES_NO_OPTION,
                javax.swing.JOptionPane.QUESTION_MESSAGE
            );
            if (choice == javax.swing.JOptionPane.YES_OPTION) {
                downloadLatestInstructions();
            }
            return;
        }

        try {
            canreg.common.Tools.openFile(instructionsFile.getAbsolutePath());
        } catch (IllegalArgumentException | IOException ex) {
            LOGGER.log(Level.WARNING, "Unable to open instructions file: " + instructionsFile, ex);
            new TechnicalError().errorDialog();
        }
    }

    @Action
    public Task downloadLatestInstructions() {
        return new DownloadLatestInstructionsTask(getApplication());
    }

    private class DownloadLatestInstructionsTask extends org.jdesktop.application.Task<Object, Void> {

        WaitFrame waitFrame;

        DownloadLatestInstructionsTask(org.jdesktop.application.Application app) {
            super(app);
            waitFrame = new WaitFrame();
            waitFrame.setLabel(TRANSLATION_BUNDLE.getString("DOWNLOADING HANDBOOK..."));
            waitFrame.setIndeterminate(true);
            desktopPane.add(waitFrame, javax.swing.JLayeredPane.POPUP_LAYER);
            waitFrame.setVisible(true);
            waitFrame.setLocation((desktopPane.getWidth() - waitFrame.getWidth()) / 2, (desktopPane.getHeight() - waitFrame.getHeight()) / 2);
        }

        @Override
        protected Object doInBackground() {
            try {
                File clientFolder = new File(Globals.CANREG_CLIENT_FOLDER);
                if (!clientFolder.exists()) {
                    clientFolder.mkdirs();
                }
                canreg.common.Tools.downloadFile(Globals.CANREG_UPDATED_INSTRUCTIONS_URL, Globals.CANREG_UPDATED_INSTRUCTIONS_LOCAL_FILE);
            } catch (IOException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
                new TechnicalError().errorDialog();
            }
            return null;
        }

        @Override
        protected void succeeded(Object result) {
            waitFrame.setVisible(false);
            desktopPane.remove(waitFrame);
            File downloaded = new File(Globals.CANREG_UPDATED_INSTRUCTIONS_LOCAL_FILE);
            if (downloaded.exists()) {
                try {
                    canreg.common.Tools.openFile(downloaded.getAbsolutePath());
                } catch (Exception ex) {
                    LOGGER.log(Level.WARNING, "Unable to open downloaded instructions", ex);
                }
            }
        }
    }

    @Action
    public void openPubCanWebsite() {
        try {
            canreg.common.Tools.browse(TRANSLATION_BUNDLE.getString("http://www.pubcan.org"));
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
    }

    @Action
    public void openReportBug() {
        try {
            canreg.common.Tools.browse(TRANSLATION_BUNDLE.getString("BugReportWebsite"));
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, null, ex);
            new TechnicalError().errorDialog();
        }
    }

    @Action
    public Task openLatestNews() {
        return new OpenLatestNewsTask(getApplication());
    }

    private class OpenLatestNewsTask extends org.jdesktop.application.Task<Object, Void> {

        OpenLatestNewsTask(org.jdesktop.application.Application app) {
            // Runs on the EDT.  Copy GUI state that
            // doInBackground() depends on from parameters
            // to OpenLatestNewsTask fields, here.
            super(app);
            LatestNewsInternalFrame internalFrame = new LatestNewsInternalFrame();
            showAndPositionInternalFrame(desktopPane, internalFrame);
        }

        @Override
        protected Object doInBackground() {
            // Your Task's code here.  This method runs
            // on a background thread, so don't reference
            // the Swing GUI from here.
            return null;  // return your result
        }

        @Override
        protected void succeeded(Object result) {
            // Runs on the EDT.  Update the GUI based on
            // the result computed by doInBackground().
        }
    }

    @Action
    public Task showChangeLogAction() {
        return new ShowChangeLogActionTask(getApplication());
    }

    private class ShowChangeLogActionTask extends org.jdesktop.application.Task<Object, Void> {

        ShowChangeLogActionTask(org.jdesktop.application.Application app) {
            // Runs on the EDT.  Copy GUI state that
            // doInBackground() depends on from parameters
            // to ShowChangeLogActionTask fields, here.
            super(app);
            ChangeLogInternalFrame internalFrame = new ChangeLogInternalFrame();
            showAndPositionInternalFrame(desktopPane, internalFrame);
        }

        @Override
        protected Object doInBackground() {
            // Your Task's code here.  This method runs
            // on a background thread, so don't reference
            // the Swing GUI from here.

            return null;  // return your result
        }

        @Override
        protected void succeeded(Object result) {
            // Runs on the EDT.  Update the GUI based on
            // the result computed by doInBackground().
        }
    }

    @Action
    public Task installRpackagesAction() {
        return new InstallRpackagesActionTask(getApplication());
    }

    private class InstallRpackagesActionTask extends org.jdesktop.application.Task<Object, Void> {

        private BufferedInputStream is;
//        private final WaitFrame waitFrame;

        InstallRpackagesActionTask(org.jdesktop.application.Application app) {
            // Runs on the EDT.  Copy GUI state that
            // doInBackground() depends on from parameters
            // to InstallRpackagesActionTask fields, here.
            super(app);
            // feedbackLabel.setText(java.util.ResourceBundle.getBundle("canreg/client/gui/resources/LoginInternalFrame").getString("LAUNCHING_SERVER..."));
//            waitFrame = new WaitFrame();
//            waitFrame.setLabel(java.util.ResourceBundle.getBundle("canreg/client/gui/resources/CanRegClientView").getString("INSTALLING_PACKAGES..."));
//            waitFrame.setIndeterminate(true);
//            desktopPane.add(waitFrame, javax.swing.JLayeredPane.POPUP_LAYER);
//            waitFrame.setVisible(true);
//            waitFrame.setLocation((desktopPane.getWidth() - waitFrame.getWidth()) / 2, (desktopPane.getHeight() - waitFrame.getHeight()) / 2);
        }

        @Override
        protected Object doInBackground() {
            // Your Task's code here.  This method runs
            // on a background thread, so don't reference
            // the Swing GUI from here.

            String rpath = localSettings.getProperty(LocalSettings.R_PATH);

            // does R exist?
            if (rpath == null || rpath.isEmpty() || !new File(rpath).exists()) {
                // throw new FileNotFoundException("R installation invalid/not configured");
                return "Error! R is not installed";
            } else {
                File scriptFile = new File(Globals.R_INSTALL_PACKAGES_SCRIPT);
                if (scriptFile.exists()) {

                    ArrayList<String> commandList = new ArrayList();
                    commandList.add(rpath);
                    commandList.add("--vanilla");
                    commandList.add("--slave");
                    commandList.add("--file=" + scriptFile.getAbsolutePath());

                    System.out.println("Command: " + commandList);
                    System.out.flush();

                    Runtime rt = Runtime.getRuntime();
                    Process pr;
                    try {
                        pr = rt.exec(commandList.toArray(new String[]{}));
                    } catch (IOException ex) {
                        LOGGER.log(Level.SEVERE, null, ex);
                        return "Error - R script not found.";
                    }
                    try {
                        // collect the output from the R program in a stream
                        is = new BufferedInputStream(pr.getInputStream());
                        pr.waitFor();
                        // convert the output to a string
                        String theString = convertStreamToString(is);
                        LOGGER.log(Level.INFO, "Messages from R: \n{0}", theString);
                        // System.out.println(theString.split("\\r?\\n").length);
                        // LOGGER.log(Level.INFO, null, pr.exitValue());
                    } catch (InterruptedException ex) {
                        LOGGER.log(Level.SEVERE, null, ex);
                        new TechnicalError().errorDialog();
                    } catch (java.util.NoSuchElementException ex) {
                        LOGGER.log(Level.SEVERE, null, ex);
                        BufferedInputStream errorStream = new BufferedInputStream(pr.getErrorStream());
                        String errorMessage = convertStreamToString(errorStream);
                        System.out.println(errorMessage);
                        return "Error - R says:\n" + errorMessage;
                    } finally {
                        System.out.println(pr.exitValue());
                        LOGGER.log(Level.INFO, null, pr.exitValue());
                    }
                } else {
                    return "Error - no R script.";
                }
            }

            return null;
        }

        @Override
        protected void succeeded(Object result) {
//            waitFrame.dispose();
            if (result == null) 
                JOptionPane.showInternalMessageDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("R_packages_installed."), TRANSLATION_BUNDLE.getString("MESSAGE"), JOptionPane.INFORMATION_MESSAGE);
            else
                JOptionPane.showInternalMessageDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("R_packages_not_installed."), TRANSLATION_BUNDLE.getString("MESSAGE"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private String convertStreamToString(InputStream is) {
        return new Scanner(is).useDelimiter("\\A").next();
    }

    @Action
    public void canreg4Migration() {
        JInternalFrame internalFrame = new CanReg4MigrationInternalFrame(desktopPane);
        showAndPositionInternalFrame(desktopPane, internalFrame);
    }

    @Action
    public void writeAllPDSAction() {
        JFileChooser chooser = new JFileChooser(".");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);

        int returnVal = chooser.showOpenDialog(desktopPane);

        if (returnVal == JFileChooser.APPROVE_OPTION) {
            try {
                //set the file name
                String path = chooser.getSelectedFile().getCanonicalPath();
                // changeFile();
                try {
                    Map<Integer, PopulationDataset> populationDatasetsMap = CanRegClientApp.getApplication().getPopulationDatasets(null);
                    for (PopulationDataset pds : populationDatasetsMap.values()) {
                        canreg.common.database.Tools.writePopulationDatasetToJSON(pds, path + "/" + pds.getPopulationDatasetID() + "-" + pds.getPopulationDatasetName() + ".json");
                    }
                    JOptionPane.showInternalMessageDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("Population_datasets_written_to_file") + ": " + populationDatasetsMap.values().size() + "." , TRANSLATION_BUNDLE.getString("MESSAGE"), JOptionPane.INFORMATION_MESSAGE);
                } catch (SecurityException | RemoteException ex) {
                    LOGGER.log(Level.SEVERE, null, ex);
                    new TechnicalError().errorDialog();
                }
            } catch (IOException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
                new TechnicalError().errorDialog();
            }
        }
    }

    @Action
    public void loadAllPDSAction() {
        JFileChooser chooser = new JFileChooser(".");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        
        int returnVal = chooser.showOpenDialog(desktopPane);
        
        if (returnVal == JFileChooser.APPROVE_OPTION) {
            try {
                File folder = new File(chooser.getSelectedFile().getCanonicalPath());
                File[] listOfFiles = folder.listFiles(new FilenameFilter() {
                    @Override
                    public boolean accept(File folder, String name) {
                        return name.toLowerCase().endsWith(".json");
                    }
                });
                int saved = 0;
                for (File file : listOfFiles) {
                    PopulationDataset pds = canreg.common.database.Tools.loadPopulationDatasetFromJSON(file.getCanonicalPath());
                    try {
                        CanRegClientApp.getApplication().deletePopulationDataset(pds.getPopulationDatasetID(), null);
                        CanRegClientApp.getApplication().saveNewPopulationDataset(pds, null);
                        saved++;
                    } catch (SQLException | SecurityException | RemoteException ex) {
                        LOGGER.log(Level.SEVERE, null, ex);
                        new TechnicalError().errorDialog();
                    }
                }
                JOptionPane.showInternalMessageDialog(CanRegClientApp.getApplication().getMainFrame().getContentPane(), TRANSLATION_BUNDLE.getString("Population_datasets_loaded_from_file") + ": " + saved + ".", TRANSLATION_BUNDLE.getString("MESSAGE"), JOptionPane.INFORMATION_MESSAGE);
            } catch (IOException ex) {
                LOGGER.log(Level.SEVERE, null, ex);
                new TechnicalError().errorDialog();
            }
        }
    }

    @Action
    public void holdingDatabaseAction() {
        //Nothing here. Action is taken care by each of the menuitem's ActionPerformed
    }

    @Action
    public void adhocButtonAction() {
        AdHocDatabaseFrame internalFrame = new AdHocDatabaseFrame(desktopPane);
        showAndPositionInternalFrame(desktopPane, (JInternalFrame) internalFrame);
//        maximizeHeight(desktopPane, (JInternalFrame) internalFrame);
        internalFrame.setLocation(desktopPane.getWidth() / 2 - internalFrame.getWidth() / 2, desktopPane.getHeight() / 2 - internalFrame.getHeight() / 2);
        internalFrame.setVisible(true);
    }

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JButton adhocButton;
    private javax.swing.JMenu advancedMenu;
    private javax.swing.JMenu analysisMenu;
    private javax.swing.JMenuItem backupMenuItem;
    private javax.swing.JButton browseEditButton;
    private javax.swing.JMenuItem browseEditMenuItem;
    private javax.swing.JMenuItem canreg4migrationMenuItem;
    private javax.swing.JMenuItem changelogMenuItem;
    private javax.swing.JMenuItem convertCR4SystDefMenuItem;
    private javax.swing.JButton createNewRecordButton;
    private javax.swing.JMenuItem createNewRecordMenuItem;
    private javax.swing.JMenu dataEntryMenu;
    private javax.swing.JMenu databaseStructureMenu;
    private javax.swing.JDesktopPane desktopPane;
    private javax.swing.JMenuItem duplicateSearchMenuItem;
    private javax.swing.JMenuItem editDictionaryMenuItem;
    private javax.swing.JMenuItem editPDSMenuItem;
    private javax.swing.JMenuItem encrWebsiteMenuItem;
    private javax.swing.JMenuItem exportDataReportsMenuItem;
    private javax.swing.JMenuItem frequenciesMenuItem;
    private javax.swing.JMenuItem completenessAnalyzerMenuItem;
    private javax.swing.JMenuItem garbleDatabaseMenuItem;
    private javax.swing.JButton handbookButton;
    private javax.swing.JButton holdingDBsButton;
    private javax.swing.JMenuItem iacrWebsiteMenuItem;
    private javax.swing.JMenuItem icdo3DocumentationWebsiteMenuItem;
    private javax.swing.JMenuItem importDataMenuItem;
    private javax.swing.JMenuItem importFromCR4MenuItem;
    private javax.swing.JMenuItem incidenceTablesMenuItem;
    private javax.swing.JMenuItem installRPackagesMenuItem;
    private javax.swing.JMenuItem jMenuItem16;
    private javax.swing.JMenuItem jMenuItem17;
    private javax.swing.JMenuItem jMenuItem18;
    private javax.swing.JMenuItem jMenuItem19;
    private javax.swing.JPopupMenu.Separator jSeparatorRestApi;
    private javax.swing.JMenuItem openRestApiDocsMenuItem;
    private javax.swing.JMenuItem startRestApiMenuItem;
    private javax.swing.JMenuItem stopRestApiMenuItem;
    private javax.swing.JMenuItem jMenuItem3;
    private javax.swing.JMenuItem jMenuItem4;
    private javax.swing.JMenuItem jMenuItem5;
    private javax.swing.JMenuItem jMenuItem7;
    private javax.swing.JScrollPane jScrollPane1;
    private javax.swing.JSeparator jSeparator1;
    private javax.swing.JSeparator jSeparator10;
    private javax.swing.JSeparator jSeparator11;
    private javax.swing.JPopupMenu.Separator jSeparator12;
    private javax.swing.JToolBar.Separator jSeparator13;
    private javax.swing.JToolBar.Separator jSeparator14;
    private javax.swing.JToolBar.Separator jSeparator15;
    private javax.swing.JToolBar.Separator jSeparator16;
    private javax.swing.JToolBar.Separator jSeparator17;
    private javax.swing.JPopupMenu.Separator jSeparator2;
    private javax.swing.JSeparator jSeparator3;
    private javax.swing.JPopupMenu.Separator jSeparator4;
    private javax.swing.JSeparator jSeparator5;
    private javax.swing.JSeparator jSeparator6;
    private javax.swing.JSeparator jSeparator7;
    private javax.swing.JSeparator jSeparator8;
    private javax.swing.JMenuItem latestNewsMenuItem;
    private javax.swing.JMenu linksMenu;
    private javax.swing.JMenuItem loadPopulationsMenuItem;
    private javax.swing.JMenuItem logInMenuItem;
    private javax.swing.JMenuItem logOutMenuItem;
    private javax.swing.JPanel mainPanel;
    private javax.swing.JMenu managementMenu;
    private javax.swing.JMenuBar menuBar;
    private javax.swing.JMenu migrateMenu;
    private javax.swing.JMenuItem migratePopulationSetMenuItem;
    private javax.swing.JMenuItem nameSexMenuItem;
    private javax.swing.JButton optionsButton;
    private javax.swing.JMenuItem optionsMenuItem;
    private javax.swing.JMenu populationsMenu;
    private javax.swing.JProgressBar progressBar;
    private javax.swing.JMenu qualityControlMenu;
    private javax.swing.JMenuItem restoreMenuItem;
    private javax.swing.JMenuItem setUpDatabaseMenuItem;
    private javax.swing.JLabel statusAnimationLabel;
    private javax.swing.JLabel statusMessageLabel;
    private javax.swing.JPanel statusPanel;
    private javax.swing.JButton tableBuilderButton;
    private javax.swing.JToolBar toolBar;
    private javax.swing.JMenu toolsMenu;
    private javax.swing.JLabel userLevelLabel;
    private javax.swing.JMenuItem usersMenuItem;
    private javax.swing.JMenuItem viewWorkFilesMenuItem;
    private javax.swing.JMenuItem writePopulationsMenuItem;
    // End of variables declaration//GEN-END:variables
    // private javax.swing.JInternalFrame internalFrame;
    // private javax.swing.JInternalFrame welcomeInternalFrame;
    private final Timer messageTimer;
    private final Timer busyIconTimer;
    private final Icon idleIcon;
    private final Icon[] busyIcons = new Icon[15];
    private int busyIconIndex = 0;
    private JDialog aboutBox;
    private Globals.UserRightLevels userRightsLevel = Globals.UserRightLevels.NOT_LOGGED_IN;
    LocalSettings localSettings;
    private static final int X_OFFSET = 30, Y_OFFSET = 30;
    private static final int TOOLBARHEIGTH = 80;
    private BrowseInternalFrame browseInternalFrame;
    private List<String> holdingDBsSystemCodes;
    private JPopupMenu holdingPopup;
}
