package vtablenamer;

import docking.DialogComponentProvider;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.util.List;
import java.util.ArrayList;

/**
 * A searchable dialog for selecting a class from a list.
 */
public class ClassChooserDialog extends DialogComponentProvider {

    private JTextField filterField;
    private JList<String> list;
    private DefaultListModel<String> listModel;
    private List<String> allItems;
    private String selectedValue;

    public ClassChooserDialog(String title, List<String> items) {
        super(title, true);
        this.allItems = items;
        this.listModel = new DefaultListModel<>();
        
        buildPanel();
        updateFilter();
        
        addOKButton();
        addCancelButton();
        setDefaultButton(okButton);
    }

    private void buildPanel() {
        JPanel panel = new JPanel(new BorderLayout(5, 5));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        panel.setPreferredSize(new Dimension(450, 550));
        
        // Filter Area
        JPanel filterPanel = new JPanel(new BorderLayout(5, 5));
        filterField = new JTextField();
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { updateFilter(); }
            @Override public void removeUpdate(DocumentEvent e) { updateFilter(); }
            @Override public void changedUpdate(DocumentEvent e) { updateFilter(); }
        });
        
        filterPanel.add(new JLabel("Search Class:"), BorderLayout.WEST);
        filterPanel.add(filterField, BorderLayout.CENTER);
        
        // List Area
        list = new JList<>(listModel);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) {
                    okCallback();
                }
            }
        });
        
        JScrollPane scrollPane = new JScrollPane(list);
        scrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);

        panel.add(filterPanel, BorderLayout.NORTH);
        panel.add(scrollPane, BorderLayout.CENTER);
        
        addWorkPanel(panel);
    }

    private void updateFilter() {
        String grep = filterField.getText().toLowerCase();
        listModel.clear();
        for (String item : allItems) {
            if (item.toLowerCase().contains(grep)) {
                listModel.addElement(item);
            }
        }
    }

    @Override
    protected void okCallback() {
        selectedValue = list.getSelectedValue();
        if (selectedValue != null) {
            close();
        }
    }

    @Override
    protected void cancelCallback() {
        selectedValue = null;
        close();
    }

    /**
     * Returns the selected class name, or null if canceled.
     */
    public String getSelectedValue() {
        return selectedValue;
    }
}
