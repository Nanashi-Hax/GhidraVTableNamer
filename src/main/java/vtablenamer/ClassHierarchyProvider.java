package vtablenamer;

import docking.ActionContext;
import docking.ComponentProvider;
import docking.action.DockingAction;
import docking.action.MenuData;
import docking.action.ToolBarData;
import ghidra.app.services.DataTypeManagerService;
import ghidra.app.services.GoToService;
import ghidra.program.model.data.Category;
import ghidra.program.model.data.CategoryPath;
import ghidra.program.model.data.DataTypeManager;
import ghidra.program.model.data.FileDataTypeManager;
import ghidra.program.model.data.StructureDataType;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.Program;
import ghidra.program.model.symbol.Namespace;
import ghidra.program.model.symbol.Symbol;
import ghidra.program.model.symbol.SymbolTable;
import ghidra.program.model.symbol.SymbolType;
import ghidra.framework.options.Options;
import ghidra.util.Msg;
import ghidra.util.filechooser.ExtensionFileFilter;
import resources.ResourceManager;
import docking.widgets.filechooser.GhidraFileChooser;

import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;

/**
 * UI provider for the Class Hierarchy Browser with Archive support.
 */
public class ClassHierarchyProvider extends ComponentProvider {

    private JPanel mainPanel;
    private JTextField filterField;
    private JTree tree;
    private ClassHierarchyTreeModel treeModel;
    private final CppToolsPlugin plugin;
    private DataTypeManagerService dtmService;

    public ClassHierarchyProvider(CppToolsPlugin plugin, String name) {
        super(plugin.getTool(), name, plugin.getName());
        this.plugin = plugin;
        this.treeModel = new ClassHierarchyTreeModel();

        getTool().addComponentProvider(this, false); // Register provider FIRST

        buildPanel();
        createActions();

        setTitle("Class Hierarchy Browser");
        setWindowMenuGroup("CppTools");
        setWindowGroup("CppTools");
    }

    public void setDataTypeManagerService(DataTypeManagerService dtmService) {
        this.dtmService = dtmService;
        treeModel.setDataTypeManagerService(dtmService);
    }

    private void buildPanel() {
        mainPanel = new JPanel(new BorderLayout());

        // Filter panel
        JPanel filterPanel = new JPanel(new BorderLayout());
        filterField = new JTextField();
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updateFilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateFilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updateFilter();
            }
        });

        filterPanel.add(new JLabel(" Filter: "), BorderLayout.WEST);
        filterPanel.add(filterField, BorderLayout.CENTER);

        JButton clearButton = new JButton(ResourceManager.loadImage("images/close16.png"));
        clearButton.setToolTipText("Clear Filter");
        clearButton.addActionListener(e -> filterField.setText(""));
        filterPanel.add(clearButton, BorderLayout.EAST);

        // Tree
        tree = new JTree(treeModel);
        tree.setCellRenderer(new ClassTreeCellRenderer());
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    handleJump();
                }
                if (e.getButton() == MouseEvent.BUTTON3) {
                    showContextMenu(e);
                }
            }
        });

        tree.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    handleJump();
                }
            }
        });

        mainPanel.add(filterPanel, BorderLayout.NORTH);
        mainPanel.add(new JScrollPane(tree), BorderLayout.CENTER);
    }

    private void createActions() {
        // --- Toolbar Actions ---

        DockingAction newArchiveAtion = new DockingAction("New Archive", plugin.getName()) {
            @Override
            public void actionPerformed(ActionContext context) {
                handleNewArchive();
            }
        };
        newArchiveAtion.setToolBarData(new ToolBarData(ResourceManager.loadImage("images/New.png"), "Archive"));
        getTool().addLocalAction(this, newArchiveAtion);

        DockingAction openArchiveAtion = new DockingAction("Open Archive", plugin.getName()) {
            @Override
            public void actionPerformed(ActionContext context) {
                handleOpenArchive();
            }
        };
        openArchiveAtion
                .setToolBarData(new ToolBarData(ResourceManager.loadImage("images/open_archive.png"), "Archive"));
        getTool().addLocalAction(this, openArchiveAtion);

        DockingAction refreshAtion = new DockingAction("Refresh", plugin.getName()) {
            @Override
            public void actionPerformed(ActionContext context) {
                treeModel.refresh();
            }
        };
        refreshAtion.setToolBarData(new ToolBarData(ResourceManager.loadImage("images/reload3.png"), "Archive"));
        getTool().addLocalAction(this, refreshAtion);
    }

    private void handleNewArchive() {
        GhidraFileChooser chooser = new GhidraFileChooser(getComponent());
        chooser.addFileFilter(new ExtensionFileFilter("gdt", "Ghidra Data Type Archive"));
        File file = chooser.getSelectedFile();
        if (file != null) {
            try {
                if (!file.getName().endsWith(".gdt")) {
                    file = new File(file.getAbsolutePath() + ".gdt");
                }
                FileDataTypeManager dtm = FileDataTypeManager.createFileArchive(file);
                dtm.close(); // DTM Service will pick it up when opened
                if (dtmService != null) {
                    dtmService.openArchive(file, true);
                }
                treeModel.refresh();
            } catch (IOException e) {
                Msg.showError(this, getComponent(), "Error", "Could not create archive", e);
            } catch (Exception e) {
                Msg.showError(this, getComponent(), "Error", "An unexpected error occurred", e);
            }
        }
    }

    private void handleOpenArchive() {
        GhidraFileChooser chooser = new GhidraFileChooser(getComponent());
        chooser.addFileFilter(new ExtensionFileFilter("gdt", "Ghidra Data Type Archive"));
        File file = chooser.getSelectedFile();
        if (file != null && dtmService != null) {
            try {
                dtmService.openArchive(file, true);
                treeModel.refresh();
            } catch (IOException e) {
                Msg.showError(this, getComponent(), "Error", "Could not open archive", e);
            } catch (Exception e) {
                Msg.showError(this, getComponent(), "Error", "An unexpected error occurred", e);
            }
        }
    }

    private void showContextMenu(MouseEvent e) {
        int x = e.getX();
        int y = e.getY();
        TreePath path = tree.getPathForLocation(x, y);
        if (path == null)
            return;

        tree.setSelectionPath(path);
        final ClassNode selectedNode = (ClassNode) path.getLastPathComponent();

        JPopupMenu menu = new JPopupMenu();

        if (selectedNode.getType() == ClassNode.Type.CLASS) {
            JMenuItem setBaseItem = new JMenuItem("Set Logical Base Class...");
            setBaseItem.addActionListener(ae -> handleSetBaseClass(selectedNode));
            menu.add(setBaseItem);

            JMenuItem clearBaseItem = new JMenuItem("Clear Base Class");
            clearBaseItem.addActionListener(ae -> handleClearBaseClass(selectedNode));
            menu.add(clearBaseItem);

            menu.addSeparator();

            JMenuItem exportItem = new JMenuItem("Copy to Archive...");
            exportItem.addActionListener(ae -> handleExport(selectedNode));
            menu.add(exportItem);

            menu.addSeparator();

            JMenuItem editTypeItem = new JMenuItem("Edit Data Type (Create if missing)");
            editTypeItem.addActionListener(ae -> plugin.handleEditDataType(selectedNode.getNamespace()));
            menu.add(editTypeItem);
        }

        menu.show(tree, x, y);
    }

    private void handleSetBaseClass(ClassNode node) {
        if (plugin.getProgram() == null || node.getNamespace() == null)
            return;

        // 1. Get all classes and namespaces for the selection dialog using recursive
        // walk
        java.util.List<String> classNames = new ArrayList<>();
        Program p = plugin.getProgram();
        Namespace global = p.getGlobalNamespace();
        collectAllClassesRecursive(global, classNames, node.getNamespace());
        Collections.sort(classNames);

        if (classNames.isEmpty()) {
            Msg.showWarn(this, getComponent(), "No Classes", "継承先として選択可能な他のクラスが見つかりません。");
            return;
        }

        // 2. Show searchable selection dialog
        ClassChooserDialog chooser = new ClassChooserDialog("Set Logical Base Class", classNames);
        getTool().showDialog(chooser);

        String targetBase = chooser.getSelectedValue();
        if (targetBase == null)
            return;

        // 3. Save to ProgramOptions (Name-based persistence)
        int transactionID = p.startTransaction("Set Logical Heritage");
        try {
            Options options = p.getOptions("ClassHeritage");
            options.setString(node.getNamespace().getName(true), targetBase);
        } catch (Exception e) {
            Msg.showError(this, getComponent(), "Error", "継承情報の保存に失敗しました。", e);
        } finally {
            p.endTransaction(transactionID, true);
        }

        updateFilter();
    }

    private void collectAllClassesRecursive(Namespace parent, List<String> classNames, Namespace exclude) {
        SymbolTable st = plugin.getProgram().getSymbolTable();
        ghidra.program.model.symbol.SymbolIterator it = st.getSymbols(parent);
        while (it.hasNext()) {
            Symbol s = it.next();
            SymbolType type = s.getSymbolType();
            if (type == SymbolType.CLASS || type == SymbolType.NAMESPACE) {
                if (!s.getName(true).equals(exclude.getName(true))) {
                    classNames.add(s.getName(true));
                }
                Namespace childNs = (Namespace) s.getObject();
                if (childNs != null) {
                    collectAllClassesRecursive(childNs, classNames, exclude);
                }
            }
        }
    }

    private void handleClearBaseClass(ClassNode node) {
        if (plugin.getProgram() == null || node.getNamespace() == null)
            return;

        Program p = plugin.getProgram();
        int transactionID = p.startTransaction("Clear Logical Heritage");
        try {
            Options options = p.getOptions("ClassHeritage");
            options.removeOption(node.getNamespace().getName(true));
        } finally {
            p.endTransaction(transactionID, true);
        }

        updateFilter();
    }

    public void refreshWithState() {
        // Save current selection's name
        String selectedName = null;
        TreePath oldPath = tree.getSelectionPath();
        if (oldPath != null) {
            ClassNode selectedNode = (ClassNode) oldPath.getLastPathComponent();
            selectedName = selectedNode.getName();
        }

        // Save expansion state (row-based for simplicity)
        List<Integer> expandedRows = new ArrayList<>();
        for (int i = 0; i < tree.getRowCount(); i++) {
            if (tree.isExpanded(i)) {
                expandedRows.add(i);
            }
        }

        // Sync with current filter text
        treeModel.buildTree(filterField.getText());

        // Restore expansion state
        if (expandedRows.isEmpty()) {
            // Default expansion if none saved
            tree.expandRow(0);
            if (tree.getRowCount() > 1)
                tree.expandRow(1);
        } else {
            for (int row : expandedRows) {
                if (row < tree.getRowCount()) {
                    tree.expandRow(row);
                }
            }
        }

        // Restore selection
        if (selectedName != null) {
            restoreSelection(selectedName);
        }
    }

    private void handleExport(ClassNode node) {
        if (dtmService == null)
            return;

        List<DataTypeManager> archives = new ArrayList<>();
        for (DataTypeManager dtm : dtmService.getDataTypeManagers()) {
            if (dtm.isUpdatable() && (plugin.getProgram() == null || dtm != plugin.getProgram().getDataTypeManager())) {
                archives.add(dtm);
            }
        }

        if (archives.isEmpty()) {
            Msg.showWarn(this, getComponent(), "Export Error",
                    "可変（Updatable）なアーカイブが開かれていません。新規作成するか既存のものを編集可能で開いてください。");
            return;
        }

        DataTypeManager target = (DataTypeManager) JOptionPane.showInputDialog(getComponent(),
                "出力先アーカイブを選択してください:", "Export Class", JOptionPane.QUESTION_MESSAGE, null,
                archives.toArray(), archives.get(0));

        if (target == null)
            return;

        int transactionID = target.startTransaction("Export Class Serialization");
        try {
            // Build category path by walking up the tree
            StringBuilder pathBuilder = new StringBuilder();
            TreePath treePath = tree.getSelectionPath();
            if (treePath != null) {
                // Ignore the ROOT and SOURCE nodes, start from the first CLASS/NAMESPACE
                for (int i = 2; i < treePath.getPathCount(); i++) {
                    ClassNode pathNode = (ClassNode) treePath.getPathComponent(i);
                    pathBuilder.append("/").append(pathNode.getName());
                }
            }

            String finalPath = "/ClassHierarchy" + pathBuilder.toString();
            CategoryPath categoryPath = new CategoryPath(finalPath);
            target.createCategory(categoryPath);

            StructureDataType struct = new StructureDataType(node.getName(), 0);
            for (ClassNode child : node.getChildren()) {
                if (child.getType() == ClassNode.Type.FUNCTION) {
                    struct.add(ghidra.program.model.data.PointerDataType.dataType, 8, child.getName(),
                            "Exported virtual function pointer");
                }
            }

            target.resolve(struct, null);
            Msg.showInfo(this, getComponent(), "Export Success",
                    "クラス " + node.getName() + " をアーカイブ " + target.getName() + " へ出力しました。");
            treeModel.refresh();

        } finally {
            target.endTransaction(transactionID, true);
        }
    }

    private void updateFilter() {
        refreshWithState();
    }

    private void restoreSelection(String targetName) {
        Object rootNode = treeModel.getRoot();
        if (rootNode == null)
            return;

        // Simple search for node by name
        TreePath path = findNodePath(new TreePath(rootNode), targetName);
        if (path != null) {
            tree.setSelectionPath(path);
            tree.scrollPathToVisible(path);
        }
    }

    private TreePath findNodePath(TreePath parentPath, String targetName) {
        ClassNode parentNode = (ClassNode) parentPath.getLastPathComponent();
        if (parentNode.getName().equals(targetName)) {
            return parentPath;
        }

        for (ClassNode child : parentNode.getChildren()) {
            TreePath childPath = findNodePath(parentPath.pathByAddingChild(child), targetName);
            if (childPath != null) {
                return childPath;
            }
        }
        return null;
    }

    private void handleJump() {
        TreePath path = tree.getSelectionPath();
        if (path == null)
            return;

        ClassNode node = (ClassNode) path.getLastPathComponent();
        GoToService goToService = getTool().getService(GoToService.class);
        if (goToService == null)
            return;

        if (node.getFunction() != null) {
            goToService.goTo(node.getFunction().getEntryPoint());
        } else if (node.getSymbol() != null) {
            goToService.goTo(node.getSymbol().getAddress());
        } else if (node.getNamespace() != null) {
            Symbol s = node.getNamespace().getSymbol();
            if (s != null) {
                goToService.goTo(s.getAddress());
            }
        }
    }

    public void programActivated(Program program) {
        treeModel.setProgram(program);
        if (isVisible()) {
            treeModel.refresh();
        }
    }

    public void programDeactivated() {
        treeModel.setProgram(null);
    }

    @Override
    public JComponent getComponent() {
        return mainPanel;
    }

    public void dispose() {
        // Cleanup
    }

    private static class ClassTreeCellRenderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel, boolean expanded,
                boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);

            if (value instanceof ClassNode) {
                ClassNode node = (ClassNode) value;
                switch (node.getType()) {
                    case SOURCE:
                        if (node.getName().startsWith("Program:")) {
                            setIcon(ResourceManager.loadImage("images/computer.png"));
                        } else {
                            setIcon(ResourceManager.loadImage("images/book.png"));
                        }
                        break;
                    case NAMESPACE:
                        setIcon(ResourceManager.loadImage("images/category.png"));
                        break;
                    case CLASS:
                        setIcon(ResourceManager.loadImage("images/class.png"));
                        break;
                    case FUNCTION:
                        setIcon(ResourceManager.loadImage("images/FunctionScope.gif"));
                        break;
                    case LABEL:
                        setIcon(ResourceManager.loadImage("images/label.png"));
                        break;
                    case VTABLE_ENTRY:
                        setIcon(ResourceManager.loadImage("images/field.png"));
                        break;
                    default:
                        break;
                }
            }
            return this;
        }
    }
}
