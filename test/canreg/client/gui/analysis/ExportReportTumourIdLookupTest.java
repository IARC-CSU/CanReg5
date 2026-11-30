package canreg.client.gui.analysis;

import canreg.client.gui.tools.XTableColumnModel;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Verifies {@link ExportReportInternalFrame#findModelColumnIndex} works reliably
 * even when {@code TumourID} is hidden in the export {@link XTableColumnModel}.
 */
public class ExportReportTumourIdLookupTest {

    @Test
    public void testHiddenTumourIdColumnResolvedFromTableModelInsteadOfVisibleColumnZero() {
        DefaultTableModel model = new DefaultTableModel(
                new Object[][]{
                    {"20909", "20061231", "200600010101"},
                    {"20910", "20070115", "200700020101"}
                },
                new String[]{"REGNO", "INCID", "TUMOURID"}
        );

        JTable table = new JTable(model);
        XTableColumnModel columnModel = new XTableColumnModel();
        table.setColumnModel(columnModel);
        table.createDefaultColumnsFromModel();

        // Hide TUMOURID just as ExportReportInternalFrame does when user does not check it for CSV display
        TableColumn tumourIdCol = columnModel.getColumnByModelIndex(2);
        columnModel.setColumnVisible(tumourIdCol, false);

        // Visible column 0 is REGNO ("20909"), NOT TUMOURID
        assertEquals("20909", table.getValueAt(0, 0));

        int idx = ExportReportInternalFrame.findModelColumnIndex(table.getModel(), "TumourID");
        assertEquals(2, idx);
        int modelRow = table.convertRowIndexToModel(0);
        assertEquals("200600010101", table.getModel().getValueAt(modelRow, idx));

        assertEquals(-1, ExportReportInternalFrame.findModelColumnIndex(table.getModel(), "NON_EXISTENT"));
    }
}
