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
package canreg.client.gui.management;

import canreg.common.qualitycontrol.linkage.FellegiSunterModel;
import canreg.common.qualitycontrol.linkage.FellegiSunterParametersViewModel;
import canreg.common.qualitycontrol.linkage.FellegiSunterParametersViewModel.BlockingRuleRow;
import canreg.common.qualitycontrol.linkage.FellegiSunterParametersViewModel.VariableRow;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumnModel;

/**
 * Displays active Fellegi–Sunter model diagnostics, prior match rate,
 * thresholds, per-variable {@code m}/{@code u} probabilities, log-likelihood
 * bit weights, and multi-pass blocking rules.
 */
public class FellegiSunterParametersPanel extends javax.swing.JPanel {

    private static final String BUNDLE_NAME =
            "canreg/client/gui/management/resources/FellegiSunterParametersPanel";
    private static final int[] VARIABLE_COL_WIDTHS = {
        110, 95, 36, 68, 68, 68, 68, 68, 68, 76, 76, 86, 94
    };
    private static final int[] BLOCKING_COL_WIDTHS = {
        150, 290, 90
    };

    private final DefaultTableModel variablesTableModel;
    private final DefaultTableModel blockingRulesTableModel;

    /** Creates new form FellegiSunterParametersPanel */
    public FellegiSunterParametersPanel() {
        ResourceBundle bundle = loadBundle();
        variablesTableModel = createReadOnlyModel(new String[]{
            getString(bundle, "col.variable", "Variable"),
            getString(bundle, "col.algorithm", "Algorithm"),
            getString(bundle, "col.tf", "TF"),
            getString(bundle, "col.mExact", "m(Exact)"),
            getString(bundle, "col.uExact", "u(Exact)"),
            getString(bundle, "col.mHigh", "m(High)"),
            getString(bundle, "col.uHigh", "u(High)"),
            getString(bundle, "col.mLow", "m(Low)"),
            getString(bundle, "col.uLow", "u(Low)"),
            getString(bundle, "col.mDisagree", "m(Disagree)"),
            getString(bundle, "col.uDisagree", "u(Disagree)"),
            getString(bundle, "col.weightExact", "Exact Wt (bits)"),
            getString(bundle, "col.weightDisagree", "Disagree Wt (bits)")
        });
        blockingRulesTableModel = createReadOnlyModel(new String[]{
            getString(bundle, "col.ruleName", "Pass / Rule"),
            getString(bundle, "col.keys", "Blocking Keys"),
            getString(bundle, "col.maxBucket", "Max Bucket")
        });

        initComponents();
        applyColumnWidths(variablesTable, VARIABLE_COL_WIDTHS);
        applyColumnWidths(blockingRulesTable, BLOCKING_COL_WIDTHS);
        setModel(null);
    }

    /**
     * Populates the summary labels and parameter tables from {@code model}.
     */
    public void setModel(FellegiSunterModel model) {
        FellegiSunterParametersViewModel vm = FellegiSunterParametersViewModel.fromModel(model);
        statusValueLabel.setText(vm.getStatusText());
        priorLambdaValueLabel.setText(vm.getPriorLambdaText());
        thresholdsValueLabel.setText(vm.getThresholdsText());
        termFrequencyValueLabel.setText(vm.getTermFrequencyText());

        variablesTableModel.setRowCount(0);
        for (VariableRow row : vm.getVariableRows()) {
            variablesTableModel.addRow(row.toTableRow());
        }

        blockingRulesTableModel.setRowCount(0);
        for (BlockingRuleRow row : vm.getBlockingRuleRows()) {
            blockingRulesTableModel.addRow(row.toTableRow());
        }
    }

    private static DefaultTableModel createReadOnlyModel(String[] columnNames) {
        return new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
    }

    private static void applyColumnWidths(JTable table, int[] widths) {
        TableColumnModel colModel = table.getColumnModel();
        for (int i = 0; i < widths.length && i < colModel.getColumnCount(); i++) {
            colModel.getColumn(i).setPreferredWidth(widths[i]);
        }
    }

    private static ResourceBundle loadBundle() {
        try {
            return ResourceBundle.getBundle(BUNDLE_NAME);
        } catch (MissingResourceException ex) {
            return null;
        }
    }

    private static String getString(ResourceBundle bundle, String key, String fallback) {
        if (bundle != null && bundle.containsKey(key)) {
            return bundle.getString(key);
        }
        return fallback;
    }

    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        summaryPanel = new javax.swing.JPanel();
        statusLabel = new javax.swing.JLabel();
        statusValueLabel = new javax.swing.JLabel();
        priorLambdaLabel = new javax.swing.JLabel();
        priorLambdaValueLabel = new javax.swing.JLabel();
        thresholdsLabel = new javax.swing.JLabel();
        thresholdsValueLabel = new javax.swing.JLabel();
        termFrequencyLabel = new javax.swing.JLabel();
        termFrequencyValueLabel = new javax.swing.JLabel();
        tablesSplitPane = new javax.swing.JSplitPane();
        variablesPanel = new javax.swing.JPanel();
        variablesScrollPane = new javax.swing.JScrollPane();
        variablesTable = new javax.swing.JTable();
        blockingRulesPanel = new javax.swing.JPanel();
        blockingRulesScrollPane = new javax.swing.JScrollPane();
        blockingRulesTable = new javax.swing.JTable();

        setName("Form"); // NOI18N

        org.jdesktop.application.ResourceMap resourceMap = org.jdesktop.application.Application.getInstance(canreg.client.CanRegClientApp.class).getContext().getResourceMap(FellegiSunterParametersPanel.class);
        summaryPanel.setBorder(javax.swing.BorderFactory.createTitledBorder(resourceMap.getString("summaryPanel.border.title"))); // NOI18N
        summaryPanel.setName("summaryPanel"); // NOI18N

        statusLabel.setText(resourceMap.getString("statusLabel.text")); // NOI18N
        statusLabel.setName("statusLabel"); // NOI18N

        statusValueLabel.setText(resourceMap.getString("statusValueLabel.text")); // NOI18N
        statusValueLabel.setName("statusValueLabel"); // NOI18N

        priorLambdaLabel.setText(resourceMap.getString("priorLambdaLabel.text")); // NOI18N
        priorLambdaLabel.setName("priorLambdaLabel"); // NOI18N

        priorLambdaValueLabel.setText(resourceMap.getString("priorLambdaValueLabel.text")); // NOI18N
        priorLambdaValueLabel.setName("priorLambdaValueLabel"); // NOI18N

        thresholdsLabel.setText(resourceMap.getString("thresholdsLabel.text")); // NOI18N
        thresholdsLabel.setName("thresholdsLabel"); // NOI18N

        thresholdsValueLabel.setText(resourceMap.getString("thresholdsValueLabel.text")); // NOI18N
        thresholdsValueLabel.setName("thresholdsValueLabel"); // NOI18N

        termFrequencyLabel.setText(resourceMap.getString("termFrequencyLabel.text")); // NOI18N
        termFrequencyLabel.setName("termFrequencyLabel"); // NOI18N

        termFrequencyValueLabel.setText(resourceMap.getString("termFrequencyValueLabel.text")); // NOI18N
        termFrequencyValueLabel.setName("termFrequencyValueLabel"); // NOI18N

        javax.swing.GroupLayout summaryPanelLayout = new javax.swing.GroupLayout(summaryPanel);
        summaryPanel.setLayout(summaryPanelLayout);
        summaryPanelLayout.setHorizontalGroup(
            summaryPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(summaryPanelLayout.createSequentialGroup()
                .addContainerGap()
                .addGroup(summaryPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(thresholdsLabel)
                    .addComponent(statusLabel)
                    .addComponent(priorLambdaLabel)
                    .addComponent(termFrequencyLabel))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addGroup(summaryPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(statusValueLabel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(priorLambdaValueLabel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(thresholdsValueLabel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(termFrequencyValueLabel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
                .addContainerGap())
        );
        summaryPanelLayout.setVerticalGroup(
            summaryPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(summaryPanelLayout.createSequentialGroup()
                .addGroup(summaryPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(statusLabel)
                    .addComponent(statusValueLabel))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(summaryPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(priorLambdaLabel)
                    .addComponent(priorLambdaValueLabel))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(summaryPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(thresholdsLabel)
                    .addComponent(thresholdsValueLabel))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(summaryPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(termFrequencyLabel)
                    .addComponent(termFrequencyValueLabel))
                .addContainerGap(javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
        );

        tablesSplitPane.setOrientation(javax.swing.JSplitPane.VERTICAL_SPLIT);
        tablesSplitPane.setResizeWeight(0.7);
        tablesSplitPane.setName("tablesSplitPane"); // NOI18N

        variablesPanel.setBorder(javax.swing.BorderFactory.createTitledBorder(resourceMap.getString("variablesPanel.border.title"))); // NOI18N
        variablesPanel.setName("variablesPanel"); // NOI18N

        variablesScrollPane.setName("variablesScrollPane"); // NOI18N

        variablesTable.setAutoCreateRowSorter(true);
        variablesTable.setModel(variablesTableModel);
        variablesTable.setAutoResizeMode(javax.swing.JTable.AUTO_RESIZE_OFF);
        variablesTable.setName("variablesTable"); // NOI18N
        variablesScrollPane.setViewportView(variablesTable);

        javax.swing.GroupLayout variablesPanelLayout = new javax.swing.GroupLayout(variablesPanel);
        variablesPanel.setLayout(variablesPanelLayout);
        variablesPanelLayout.setHorizontalGroup(
            variablesPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(variablesScrollPane, javax.swing.GroupLayout.DEFAULT_SIZE, 560, Short.MAX_VALUE)
        );
        variablesPanelLayout.setVerticalGroup(
            variablesPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(variablesScrollPane, javax.swing.GroupLayout.DEFAULT_SIZE, 160, Short.MAX_VALUE)
        );

        tablesSplitPane.setTopComponent(variablesPanel);

        blockingRulesPanel.setBorder(javax.swing.BorderFactory.createTitledBorder(resourceMap.getString("blockingRulesPanel.border.title"))); // NOI18N
        blockingRulesPanel.setName("blockingRulesPanel"); // NOI18N

        blockingRulesScrollPane.setName("blockingRulesScrollPane"); // NOI18N

        blockingRulesTable.setAutoCreateRowSorter(true);
        blockingRulesTable.setModel(blockingRulesTableModel);
        blockingRulesTable.setName("blockingRulesTable"); // NOI18N
        blockingRulesScrollPane.setViewportView(blockingRulesTable);

        javax.swing.GroupLayout blockingRulesPanelLayout = new javax.swing.GroupLayout(blockingRulesPanel);
        blockingRulesPanel.setLayout(blockingRulesPanelLayout);
        blockingRulesPanelLayout.setHorizontalGroup(
            blockingRulesPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(blockingRulesScrollPane, javax.swing.GroupLayout.DEFAULT_SIZE, 560, Short.MAX_VALUE)
        );
        blockingRulesPanelLayout.setVerticalGroup(
            blockingRulesPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addComponent(blockingRulesScrollPane, javax.swing.GroupLayout.DEFAULT_SIZE, 100, Short.MAX_VALUE)
        );

        tablesSplitPane.setBottomComponent(blockingRulesPanel);

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(summaryPanel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(tablesSplitPane))
                .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addComponent(summaryPanel, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(tablesSplitPane, javax.swing.GroupLayout.DEFAULT_SIZE, 290, Short.MAX_VALUE)
                .addContainerGap())
        );
    }// </editor-fold>//GEN-END:initComponents

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JPanel blockingRulesPanel;
    private javax.swing.JScrollPane blockingRulesScrollPane;
    private javax.swing.JTable blockingRulesTable;
    private javax.swing.JLabel priorLambdaLabel;
    private javax.swing.JLabel priorLambdaValueLabel;
    private javax.swing.JLabel statusLabel;
    private javax.swing.JLabel statusValueLabel;
    private javax.swing.JPanel summaryPanel;
    private javax.swing.JSplitPane tablesSplitPane;
    private javax.swing.JLabel termFrequencyLabel;
    private javax.swing.JLabel termFrequencyValueLabel;
    private javax.swing.JLabel thresholdsLabel;
    private javax.swing.JLabel thresholdsValueLabel;
    private javax.swing.JPanel variablesPanel;
    private javax.swing.JScrollPane variablesScrollPane;
    private javax.swing.JTable variablesTable;
    // End of variables declaration//GEN-END:variables
}
