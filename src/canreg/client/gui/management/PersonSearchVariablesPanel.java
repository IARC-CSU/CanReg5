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
 *
 * @author Morten Johannes Ervik, CSU/IARC, ervikm@iarc.fr
 */
package canreg.client.gui.management;

import canreg.client.CanRegClientApp;
import canreg.common.DatabaseVariablesListElement;
import canreg.common.Globals;
import canreg.common.PersonSearchVariable;
import canreg.common.Tools;
import canreg.common.qualitycontrol.DefaultPersonSearch;
import canreg.common.qualitycontrol.PersonSearcher;
import canreg.common.qualitycontrol.linkage.BlockingRule;
import canreg.common.qualitycontrol.linkage.ComparisonLevel;
import canreg.common.qualitycontrol.linkage.FellegiSunterModel;
import canreg.common.qualitycontrol.linkage.FellegiSunterModel.TrainingDiagnostics;
import canreg.common.qualitycontrol.linkage.FellegiSunterPersonSearch;
import canreg.common.qualitycontrol.linkage.FellegiSunterVariableConfig;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JOptionPane;
import javax.swing.SwingWorker;
import org.jdesktop.application.Action;
import org.w3c.dom.Document;

/**
 * Panel for configuring Person Search variables, linkage method
 * (Legacy Weighted Similarity vs. Fellegi–Sunter), thresholds, and EM estimation.
 *
 * @author ervikm
 */
public class PersonSearchVariablesPanel extends javax.swing.JPanel implements ActionListener {

    public static final String PROP_LINKAGE_CONFIG_CHANGED = "linkageConfigChanged";
    private static final Logger LOGGER = Logger.getLogger(PersonSearchVariablesPanel.class.getName());
    private static final String MODE_LEGACY = "Weighted Similarity (Legacy)";
    private static final String MODE_FELLEGI_SUNTER = "Fellegi-Sunter (Probabilistic)";

    private Document doc;
    private DatabaseVariablesListElement[] variablesInDB;
    private LinkedList<PersonSearchVariablePanel> personSearchVariablePanelList;
    private PersonSearcher searcher;
    private FellegiSunterModel currentFsModel;
    private boolean updatingUi = false;
    private boolean trainingAllowed = true;

    /** Creates new form PersonSearchVariablesPanel */
    public PersonSearchVariablesPanel() {
        initComponents();
        linkageMethodComboBox.setModel(new DefaultComboBoxModel<>(
                new String[]{MODE_LEGACY, MODE_FELLEGI_SUNTER}));
        linkageMethodComboBox.addActionListener(e -> {
            if (!updatingUi) {
                updateModeControlsVisibility();
                notifyLinkageConfigChanged();
            }
        });
        javax.swing.event.DocumentListener thresholdListener = new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                onThresholdEdited();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                onThresholdEdited();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                onThresholdEdited();
            }

            private void onThresholdEdited() {
                if (!updatingUi) {
                    notifyLinkageConfigChanged();
                }
            }
        };
        thresholdTextField.getDocument().addDocumentListener(thresholdListener);
        upperThresholdTextField.getDocument().addDocumentListener(thresholdListener);
        setEditable(false);
        updateModeControlsVisibility();
    }

    /**
     * Populates panel state from the registry system XML {@link Document}.
     */
    public void setDoc(Document doc) {
        this.doc = doc;
        variablesInDB = Tools.getVariableListElements(doc, Globals.NAMESPACE, Globals.PATIENT_TABLE_NAME);
        searcher = Tools.createPersonSearcher(doc, Globals.NAMESPACE);
        if (searcher instanceof FellegiSunterPersonSearch) {
            currentFsModel = ((FellegiSunterPersonSearch) searcher).getModel();
        } else {
            currentFsModel = Tools.getFellegiSunterModel(doc, Globals.NAMESPACE);
        }
        setSearcher(searcher);
        notifyLinkageConfigChanged();
    }

    private void setSearcher(PersonSearcher searcher) {
        updatingUi = true;
        try {
            PersonSearchVariable[] searchVariables = searcher.getSearchVariables();
            personSearchVariablePanelList = new LinkedList<>();
            variablesListPanel.removeAll();
            if (searchVariables != null) {
                for (PersonSearchVariable searchVariable : searchVariables) {
                    PersonSearchVariablePanel psvp = new PersonSearchVariablePanel();
                    addPersonSearchVariablePanel(psvp);
                    psvp.setPersonSearchVariable(searchVariable);
                }
            }
            thresholdTextField.setText(searcher.getThreshold() + "");
            if (searcher instanceof FellegiSunterPersonSearch) {
                FellegiSunterPersonSearch fs = (FellegiSunterPersonSearch) searcher;
                linkageMethodComboBox.setSelectedIndex(1);
                upperThresholdTextField.setText(fs.getUpperThreshold() + "");
            } else {
                linkageMethodComboBox.setSelectedIndex(0);
                if (currentFsModel != null) {
                    upperThresholdTextField.setText(currentFsModel.getUpperThreshold() + "");
                }
            }
            setVariableListEnabled(false);
        } finally {
            updatingUi = false;
            updateModeControlsVisibility();
        }
    }

    /**
     * Builds the active {@link PersonSearcher} corresponding to the UI configuration,
     * or returns {@code null} when "Lock settings" / server defaults are active.
     */
    public PersonSearcher getSearcher() {
        return buildSearcher();
    }

    /**
     * Returns whether Fellegi–Sunter probabilistic linkage is currently selected.
     */
    public boolean isFellegiSunterSelected() {
        return linkageMethodComboBox != null && linkageMethodComboBox.getSelectedIndex() == 1;
    }

    /**
     * Controls whether the EM parameter estimation action is exposed (e.g. disabled in offline System XML Editor).
     */
    public void setTrainingAllowed(boolean trainingAllowed) {
        this.trainingAllowed = trainingAllowed;
        updateModeControlsVisibility();
    }

    /**
     * Updates the cached list of patient-table database variables (e.g. before saving from the System XML Editor).
     */
    public void updateDatabaseVariables(DatabaseVariablesListElement[] allVariables) {
        if (allVariables == null) {
            return;
        }
        List<DatabaseVariablesListElement> patientVars = new ArrayList<>();
        for (DatabaseVariablesListElement el : allVariables) {
            if (el != null && Globals.PATIENT_TABLE_NAME.equalsIgnoreCase(el.getTable())) {
                patientVars.add(el);
            }
        }
        this.variablesInDB = patientVars.toArray(new DatabaseVariablesListElement[0]);
    }

    /**
     * Builds or returns the {@link FellegiSunterModel} reflecting the current UI variables and thresholds.
     */
    public FellegiSunterModel getCurrentFellegiSunterModel() {
        PersonSearchVariable[] variables = collectUiVariables();
        float lowerThreshold = parseFloatField(thresholdTextField.getText(), 50.0f);
        float upperThreshold = parseFloatField(upperThresholdTextField.getText(), 85.0f);
        FellegiSunterModel model = buildOrMergeFsModel(variables, lowerThreshold, upperThreshold);
        currentFsModel = model;
        return model;
    }

    /**
     * Merges live server-side EM diagnostics and term-frequency tables into the current model state.
     */
    public void mergeServerModelMetadata(FellegiSunterModel serverModel) {
        if (serverModel == null) {
            return;
        }
        if (currentFsModel == null) {
            currentFsModel = serverModel;
        } else {
            if (serverModel.getDiagnostics() != null) {
                currentFsModel.setDiagnostics(serverModel.getDiagnostics());
            }
            if (serverModel.getTermFrequencyTable() != null) {
                currentFsModel.setTermFrequencyTable(serverModel.getTermFrequencyTable());
            }
            if (serverModel.getDiagnostics() != null && currentFsModel.getVariables().isEmpty()) {
                currentFsModel.setVariables(serverModel.getVariables());
                currentFsModel.setPriorLambda(serverModel.getPriorLambda());
            }
            if (currentFsModel.getBlockingRules() == null || currentFsModel.getBlockingRules().isEmpty()) {
                currentFsModel.setBlockingRules(serverModel.getBlockingRules());
            }
        }
        notifyLinkageConfigChanged();
    }

    private void notifyLinkageConfigChanged() {
        firePropertyChange(PROP_LINKAGE_CONFIG_CHANGED, null, Boolean.valueOf(isFellegiSunterSelected()));
    }

    private PersonSearchVariable[] collectUiVariables() {
        Component[] components = variablesListPanel.getComponents();
        PersonSearchVariable[] variables = new PersonSearchVariable[components.length];
        for (int i = 0; i < components.length; i++) {
            variables[i] = ((PersonSearchVariablePanel) components[i]).getPersonSearchVariable();
        }
        return variables;
    }

    private PersonSearcher buildSearcher() {
        if (defaultSettingsToggleButton.isSelected() && defaultSettingsToggleButton.isVisible()) {
            return null;
        }
        PersonSearchVariable[] variables = collectUiVariables();
        float lowerThreshold = parseFloatField(thresholdTextField.getText(), 50.0f);

        if (isFellegiSunterSelected()) {
            float upperThreshold = parseFloatField(upperThresholdTextField.getText(), 85.0f);
            FellegiSunterModel model = buildOrMergeFsModel(variables, lowerThreshold, upperThreshold);
            currentFsModel = model;
            return new FellegiSunterPersonSearch(variablesInDB, model);
        }

        DefaultPersonSearch legacy = new DefaultPersonSearch(variablesInDB);
        legacy.setSearchVariables(variables);
        legacy.setThreshold(lowerThreshold);
        return legacy;
    }

    private FellegiSunterModel buildOrMergeFsModel(
            PersonSearchVariable[] uiVars,
            float lowerThreshold,
            float upperThreshold) {
        FellegiSunterModel model = new FellegiSunterModel();
        Map<String, FellegiSunterVariableConfig> existingByName = new LinkedHashMap<>();
        if (currentFsModel != null) {
            model.setPriorLambda(currentFsModel.getPriorLambda());
            model.setTermFrequencyTable(currentFsModel.getTermFrequencyTable());
            model.setFirstNameVariableName(currentFsModel.getFirstNameVariableName());
            model.setSurnameVariableName(currentFsModel.getSurnameVariableName());
            model.setDiagnostics(currentFsModel.getDiagnostics());
            if (currentFsModel.getBlockingRules() != null && !currentFsModel.getBlockingRules().isEmpty()) {
                model.setBlockingRules(currentFsModel.getBlockingRules());
            }
            for (FellegiSunterVariableConfig cfg : currentFsModel.getVariables()) {
                if (cfg.getVariableName() != null) {
                    existingByName.put(cfg.getVariableName().toUpperCase(Locale.ROOT), cfg);
                }
            }
        }
        model.setLowerThreshold(lowerThreshold);
        model.setUpperThreshold(Math.max(lowerThreshold, upperThreshold));

        List<FellegiSunterVariableConfig> mergedConfigs = new ArrayList<>(uiVars.length);
        for (PersonSearchVariable psv : uiVars) {
            if (psv == null || psv.getName() == null) {
                continue;
            }
            String key = psv.getName().toUpperCase(Locale.ROOT);
            FellegiSunterVariableConfig prev = existingByName.get(key);
            if (prev != null && prev.getAlgorithm() == psv.getCompareAlgorithm()) {
                prev.setYearRange(psv.getYearRange());
                mergedConfigs.add(prev);
            } else {
                mergedConfigs.add(FellegiSunterVariableConfig.defaultPriorsFor(psv));
            }
        }
        model.setVariables(mergedConfigs);

        if (model.getBlockingRules() == null || model.getBlockingRules().isEmpty()) {
            model.setBlockingRules(BlockingRule.defaultMultiPassRules(variablesInDB, uiVars));
        }
        return model;
    }

    private float parseFloatField(String text, float fallback) {
        try {
            return Float.parseFloat(text.trim());
        } catch (NumberFormatException nfe) {
            LOGGER.log(Level.WARNING, null, nfe);
            return fallback;
        }
    }

    private void updateModeControlsVisibility() {
        boolean fsMode = isFellegiSunterSelected();
        upperThresholdLabel.setVisible(fsMode);
        upperThresholdTextField.setVisible(fsMode);
        upperPercentLabel.setVisible(fsMode);
        trainModelButton.setVisible(fsMode && trainingAllowed);
        boolean editable = thresholdTextField.isEnabled();
        upperThresholdTextField.setEnabled(editable && fsMode);
        trainModelButton.setEnabled(editable && fsMode && trainingAllowed);
        if (personSearchVariablePanelList != null) {
            for (PersonSearchVariablePanel panel : personSearchVariablePanelList) {
                panel.setFellegiSunterMode(fsMode);
            }
        }
        revalidate();
        repaint();
    }

    /**
     * Triggers unsupervised EM parameter estimation on the CanReg5 server for the
     * currently configured search variables.
     */
    @Action
    public void trainModelAction() {
        final PersonSearchVariable[] uiVars = collectUiVariables();
        if (uiVars.length == 0) {
            JOptionPane.showMessageDialog(
                    this,
                    "Please configure at least one patient comparison variable before estimating parameters.",
                    "EM Parameter Estimation",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        final List<BlockingRule> rules = (currentFsModel != null
                && currentFsModel.getBlockingRules() != null
                && !currentFsModel.getBlockingRules().isEmpty())
                ? currentFsModel.getBlockingRules()
                : BlockingRule.defaultMultiPassRules(variablesInDB, uiVars);

        trainModelButton.setEnabled(false);
        final Cursor originalCursor = getCursor();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

        new SwingWorker<FellegiSunterModel, Void>() {
            @Override
            protected FellegiSunterModel doInBackground() throws Exception {
                return CanRegClientApp.getApplication().trainPersonSearchModel(
                        uiVars, rules, true, true, null);
            }

            @Override
            protected void done() {
                setCursor(originalCursor);
                updateModeControlsVisibility();
                try {
                    FellegiSunterModel trained = get();
                    if (trained != null) {
                        currentFsModel = trained;
                        updatingUi = true;
                        try {
                            thresholdTextField.setText(trained.getLowerThreshold() + "");
                            upperThresholdTextField.setText(trained.getUpperThreshold() + "");
                        } finally {
                            updatingUi = false;
                        }
                        notifyLinkageConfigChanged();
                        JOptionPane.showMessageDialog(
                                PersonSearchVariablesPanel.this,
                                formatTrainingSummary(trained),
                                "Fellegi-Sunter EM Estimation Complete",
                                JOptionPane.INFORMATION_MESSAGE);
                    }
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    LOGGER.log(Level.WARNING, "Failed to train Fellegi-Sunter model", cause);
                    JOptionPane.showMessageDialog(
                            PersonSearchVariablesPanel.this,
                            cause.getMessage(),
                            "EM Parameter Estimation Failed",
                            (cause instanceof SecurityException) ? JOptionPane.WARNING_MESSAGE : JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private String formatTrainingSummary(FellegiSunterModel model) {
        StringBuilder sb = new StringBuilder();
        TrainingDiagnostics d = model.getDiagnostics();
        if (d != null) {
            sb.append(String.format(Locale.ROOT,
                    "Records: %d | Candidate pairs: %d | Iterations: %d | Converged: %s%n",
                    d.getRecordCount(), d.getEmCandidatePairs(), d.getEmIterations(), d.isConverged()));
            if (d.isUsedColdStartPriors()) {
                sb.append("Note: Dataset too small for reliable EM; curated registry priors were applied.\n");
            }
        }
        sb.append(String.format(Locale.ROOT, "Estimated prior match rate (lambda): %.6f%n%n", model.getPriorLambda()));
        for (FellegiSunterVariableConfig cfg : model.getVariables()) {
            sb.append(String.format(Locale.ROOT, "%s (%s): m(exact)=%.4f, u(exact)=%.4f%n",
                    cfg.getVariableName(),
                    cfg.getAlgorithm(),
                    cfg.getMProbability(ComparisonLevel.EXACT),
                    cfg.getUProbability(ComparisonLevel.EXACT)));
        }
        return sb.toString();
    }

    /** This method is called from within the constructor to
     * initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is
     * always regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        linkageMethodLabel = new javax.swing.JLabel();
        linkageMethodComboBox = new javax.swing.JComboBox<>();
        trainModelButton = new javax.swing.JButton();
        addVariableButton = new javax.swing.JButton();
        jPanel1 = new javax.swing.JPanel();
        jScrollPane1 = new javax.swing.JScrollPane();
        variablesListPanel = new javax.swing.JPanel();
        thresholdTextField = new javax.swing.JTextField();
        minumumMatchLabel = new javax.swing.JLabel();
        percentLabel = new javax.swing.JLabel();
        upperThresholdLabel = new javax.swing.JLabel();
        upperThresholdTextField = new javax.swing.JTextField();
        upperPercentLabel = new javax.swing.JLabel();
        defaultSettingsToggleButton = new javax.swing.JToggleButton();

        setName("Form"); // NOI18N

        org.jdesktop.application.ResourceMap resourceMap = org.jdesktop.application.Application.getInstance(canreg.client.CanRegClientApp.class).getContext().getResourceMap(PersonSearchVariablesPanel.class);
        linkageMethodLabel.setText(resourceMap.getString("linkageMethodLabel.text")); // NOI18N
        linkageMethodLabel.setName("linkageMethodLabel"); // NOI18N

        linkageMethodComboBox.setName("linkageMethodComboBox"); // NOI18N

        javax.swing.ActionMap actionMap = org.jdesktop.application.Application.getInstance(canreg.client.CanRegClientApp.class).getContext().getActionMap(PersonSearchVariablesPanel.class, this);
        trainModelButton.setAction(actionMap.get("trainModelAction")); // NOI18N
        trainModelButton.setEnabled(false);
        trainModelButton.setName("trainModelButton"); // NOI18N

        addVariableButton.setAction(actionMap.get("addVariableAction")); // NOI18N
        addVariableButton.setEnabled(false);
        addVariableButton.setName("addVariableButton"); // NOI18N

        jPanel1.setName("jPanel1"); // NOI18N

        jScrollPane1.setBorder(null);
        jScrollPane1.setName("jScrollPane1"); // NOI18N

        variablesListPanel.setName("variablesListPanel"); // NOI18N
        variablesListPanel.setLayout(new java.awt.GridLayout(0, 1, 2, 0));
        jScrollPane1.setViewportView(variablesListPanel);

        javax.swing.GroupLayout jPanel1Layout = new javax.swing.GroupLayout(jPanel1);
        jPanel1.setLayout(jPanel1Layout);
        jPanel1Layout.setHorizontalGroup(
            jPanel1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jScrollPane1, javax.swing.GroupLayout.Alignment.TRAILING, javax.swing.GroupLayout.DEFAULT_SIZE, 400, Short.MAX_VALUE)
        );
        jPanel1Layout.setVerticalGroup(
            jPanel1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 180, Short.MAX_VALUE)
        );

        thresholdTextField.setText(resourceMap.getString("thresholdTextField.text")); // NOI18N
        thresholdTextField.setEnabled(false);
        thresholdTextField.setName("thresholdTextField"); // NOI18N

        minumumMatchLabel.setText(resourceMap.getString("minumumMatchLabel.text")); // NOI18N
        minumumMatchLabel.setName("minumumMatchLabel"); // NOI18N

        percentLabel.setText(resourceMap.getString("percentLabel.text")); // NOI18N
        percentLabel.setName("percentLabel"); // NOI18N

        upperThresholdLabel.setText(resourceMap.getString("upperThresholdLabel.text")); // NOI18N
        upperThresholdLabel.setName("upperThresholdLabel"); // NOI18N

        upperThresholdTextField.setText(resourceMap.getString("upperThresholdTextField.text")); // NOI18N
        upperThresholdTextField.setEnabled(false);
        upperThresholdTextField.setName("upperThresholdTextField"); // NOI18N

        upperPercentLabel.setText(resourceMap.getString("upperPercentLabel.text")); // NOI18N
        upperPercentLabel.setName("upperPercentLabel"); // NOI18N

        defaultSettingsToggleButton.setAction(actionMap.get("toggleDefaultSettingsAction")); // NOI18N
        defaultSettingsToggleButton.setSelected(true);
        defaultSettingsToggleButton.setName("defaultSettingsToggleButton"); // NOI18N

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(jPanel1, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addGroup(layout.createSequentialGroup()
                        .addComponent(linkageMethodLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(linkageMethodComboBox, 0, 180, Short.MAX_VALUE)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(trainModelButton))
                    .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, layout.createSequentialGroup()
                        .addGap(0, 0, Short.MAX_VALUE)
                        .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.TRAILING)
                            .addComponent(upperThresholdLabel)
                            .addComponent(minumumMatchLabel))
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                            .addGroup(layout.createSequentialGroup()
                                .addComponent(defaultSettingsToggleButton)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(addVariableButton))
                            .addGroup(layout.createSequentialGroup()
                                .addComponent(thresholdTextField, javax.swing.GroupLayout.PREFERRED_SIZE, 181, javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(percentLabel))
                            .addGroup(layout.createSequentialGroup()
                                .addComponent(upperThresholdTextField, javax.swing.GroupLayout.PREFERRED_SIZE, 181, javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(upperPercentLabel)))))
                .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, layout.createSequentialGroup()
                .addContainerGap()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(linkageMethodLabel)
                    .addComponent(linkageMethodComboBox, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(trainModelButton))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(jPanel1, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(minumumMatchLabel)
                    .addComponent(percentLabel)
                    .addComponent(thresholdTextField, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(upperThresholdLabel)
                    .addComponent(upperPercentLabel)
                    .addComponent(upperThresholdTextField, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(addVariableButton)
                    .addComponent(defaultSettingsToggleButton))
                .addContainerGap())
        );
    }// </editor-fold>//GEN-END:initComponents

    /**
     * Adds a blank variable row to the search variable list.
     */
    @Action
    public void addVariableAction() {
        PersonSearchVariablePanel psvp = new PersonSearchVariablePanel();
        addPersonSearchVariablePanel(psvp);
        notifyLinkageConfigChanged();
    }

    private void addPersonSearchVariablePanel(PersonSearchVariablePanel psvp) {
        psvp.setActionListener(this);
        psvp.setDatabaseVariables(variablesInDB);
        psvp.setFellegiSunterMode(isFellegiSunterSelected());
        variablesListPanel.add(psvp);
        personSearchVariablePanelList.add(psvp);
        psvp.setVisible(true);
        variablesListPanel.revalidate();
        variablesListPanel.repaint();
    }

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JButton addVariableButton;
    private javax.swing.JToggleButton defaultSettingsToggleButton;
    private javax.swing.JPanel jPanel1;
    private javax.swing.JScrollPane jScrollPane1;
    private javax.swing.JComboBox<String> linkageMethodComboBox;
    private javax.swing.JLabel linkageMethodLabel;
    private javax.swing.JLabel minumumMatchLabel;
    private javax.swing.JLabel percentLabel;
    private javax.swing.JTextField thresholdTextField;
    private javax.swing.JButton trainModelButton;
    private javax.swing.JLabel upperPercentLabel;
    private javax.swing.JLabel upperThresholdLabel;
    private javax.swing.JTextField upperThresholdTextField;
    private javax.swing.JPanel variablesListPanel;
    // End of variables declaration//GEN-END:variables

    @Override
    public void actionPerformed(ActionEvent e) {
        String command = e.getActionCommand();
        if ("remove".equalsIgnoreCase(command)) {
            variablesListPanel.remove((Component) e.getSource());
            personSearchVariablePanelList.remove((PersonSearchVariablePanel) e.getSource());
            variablesListPanel.revalidate();
            variablesListPanel.repaint();
            notifyLinkageConfigChanged();
        } else if ("changed".equalsIgnoreCase(command) && !updatingUi) {
            notifyLinkageConfigChanged();
        }
    }

    @Action
    public void toggleDefaultSettingsAction() {
        setEditable(!defaultSettingsToggleButton.isSelected());
    }

    private void setVariableListEnabled(boolean b) {
        if (personSearchVariablePanelList != null) {
            for (PersonSearchVariablePanel panel : personSearchVariablePanelList) {
                panel.setActive(b);
            }
        }
    }

    public void setDefaultButtonVisibility(boolean visible) {
        defaultSettingsToggleButton.setVisible(visible);
        setEditable(!visible);
    }

    private void setEditable(boolean editable) {
        jPanel1.setEnabled(editable);
        linkageMethodComboBox.setEnabled(editable);
        thresholdTextField.setEnabled(editable);
        upperThresholdTextField.setEnabled(editable && isFellegiSunterSelected());
        trainModelButton.setEnabled(editable && isFellegiSunterSelected() && trainingAllowed);
        setVariableListEnabled(editable);
        addVariableButton.setEnabled(editable);
    }
}
