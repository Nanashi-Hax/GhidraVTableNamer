package vtablenamer;

import ghidra.app.services.DataTypeManagerService;
import ghidra.program.model.data.Category;
import ghidra.program.model.data.DataTypeManager;
import ghidra.program.model.data.Structure;
import ghidra.program.model.data.DataType;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.FunctionIterator;
import ghidra.program.model.listing.Program;
import ghidra.program.model.symbol.Namespace;
import ghidra.program.model.symbol.Symbol;
import ghidra.program.model.symbol.SymbolTable;
import ghidra.program.model.symbol.SymbolType;
import ghidra.framework.options.Options;

import javax.swing.event.TreeModelListener;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;
import java.util.*;

/**
 * TreeModel that builds and manages the class hierarchy from multiple sources.
 */
public class ClassHierarchyTreeModel implements TreeModel {

    private final List<TreeModelListener> listeners = new ArrayList<>();
    private ClassNode root;
    private Program program;
    private DataTypeManagerService dtmService;
    private String filterText = "";

    public void setProgram(Program program) {
        this.program = program;
        refresh();
    }

    public void setDataTypeManagerService(DataTypeManagerService service) {
        this.dtmService = service;
        refresh();
    }

    public void refresh() {
        buildTree(this.filterText);
    }

    public void buildTree(String filterText) {
        this.filterText = (filterText == null) ? "" : filterText;
        
        ClassNode newRoot = new ClassNode("Global Hierarchy", ClassNode.Type.ROOT);

        // 1. Program Source
        if (program != null) {
            ClassNode programSource = new ClassNode("Program: " + program.getName(), ClassNode.Type.SOURCE);
            programSource.setDataTypeManager(program.getDataTypeManager());
            populateFromProgram(programSource);
            newRoot.addChild(programSource);
        }

        // 2. Archive Sources
        if (dtmService != null) {
            for (DataTypeManager dtm : dtmService.getDataTypeManagers()) {
                // Skip the program manager as we handled it separately
                if (program != null && dtm == program.getDataTypeManager()) continue;
                
                ClassNode archiveSource = new ClassNode("Archive: " + dtm.getName(), ClassNode.Type.SOURCE);
                archiveSource.setDataTypeManager(dtm);
                populateFromArchive(archiveSource, dtm);
                if (!archiveSource.getChildren().isEmpty()) {
                    newRoot.addChild(archiveSource);
                }
            }
        }

        if (!this.filterText.trim().isEmpty()) {
            root = filterTree(newRoot, this.filterText.toLowerCase());
        } else {
            root = newRoot;
        }

        if (root != null) {
            root.sortChildren();
        }
        notifyListeners();
    }

    private void populateFromProgram(ClassNode sourceNode) {
        if (program == null) return;
        Namespace global = program.getGlobalNamespace();
        SymbolTable symbolTable = program.getSymbolTable();
        
        // 1. Collect all nodes flatly
        Map<String, ClassNode> allNodes = new HashMap<>();
        List<ClassNode> classes = new ArrayList<>();
        
        ghidra.program.model.symbol.SymbolIterator it = symbolTable.getSymbols(global);
        while (it.hasNext()) {
            collectNodesRecursive(allNodes, classes, it.next());
        }

        // 2. Build the hierarchy
        Options options = program.getOptions("ClassHeritage");

        for (ClassNode node : allNodes.values()) {
            Symbol s = (node.getNamespace() != null) ? node.getNamespace().getSymbol() : null;
            if (s == null) continue;

            // Check manual heritage first (Name-based)
            String manualBase = options.getString(s.getName(true), null);

            if (manualBase != null && allNodes.containsKey(manualBase)) {
                allNodes.get(manualBase).addChild(node);
            } else {
                // All non-inherited classes appear at top-level
                sourceNode.addChild(node);
            }
        }
    }

    private void collectNodesRecursive(Map<String, ClassNode> allNodes, List<ClassNode> classes, Symbol symbol) {
        if (symbol == null) return;
        SymbolType type = symbol.getSymbolType();
        
        if (type != SymbolType.CLASS && type != SymbolType.NAMESPACE) return;

        Namespace ns = (Namespace) symbol.getObject();
        if (ns == null) return;

        if (type == SymbolType.CLASS) {
            // Display name uses FULL path to avoid confusion (Namespace::Class)
            ClassNode node = new ClassNode(ns.getName(true), ClassNode.Type.CLASS, ns, ns.getSymbol(), null);
            allNodes.put(ns.getName(true), node);

            // Add functions
            ghidra.program.model.symbol.SymbolIterator childIt = program.getSymbolTable().getSymbols(ns);
            while (childIt.hasNext()) {
                Symbol childSymbol = childIt.next();
                SymbolType childType = childSymbol.getSymbolType();
                if (childType == SymbolType.FUNCTION) {
                    Function f = program.getFunctionManager().getFunctionAt(childSymbol.getAddress());
                    if (f != null) {
                        node.addChild(new ClassNode(f.getName(), ClassNode.Type.FUNCTION, null, childSymbol, f));
                    }
                } else if (childType == SymbolType.LABEL) {
                    node.addChild(new ClassNode(childSymbol.getName(), ClassNode.Type.LABEL, null, childSymbol, null));
                } else {
                    // Dive into nested classes or namespaces for more discovery
                    collectNodesRecursive(allNodes, classes, childSymbol);
                }
            }
        } else if (type == SymbolType.NAMESPACE) {
            // Don't create a node for namespace, just recurse to find nested classes
            ghidra.program.model.symbol.SymbolIterator childIt = program.getSymbolTable().getSymbols(ns);
            while (childIt.hasNext()) {
                collectNodesRecursive(allNodes, classes, childIt.next());
            }
        }
    }

    private void populateFromArchive(ClassNode sourceNode, DataTypeManager dtm) {
        // Look for a specific category e.g. "/ClassHierarchy"
        Category rootCategory = dtm.getCategory(new ghidra.program.model.data.CategoryPath("/ClassHierarchy"));
        if (rootCategory == null) return;

        Map<Category, ClassNode> categoryToNode = new HashMap<>();
        
        // Recursive walkthrough categories
        buildArchiveNodes(sourceNode, rootCategory, categoryToNode);
    }

    private void buildArchiveNodes(ClassNode parentNode, Category category, Map<Category, ClassNode> map) {
        for (Category subCat : category.getCategories()) {
            ClassNode classNode = new ClassNode(subCat.getName(), ClassNode.Type.CLASS);
            
            // Look for a structure in this category that defines members
            for (DataType dt : subCat.getDataTypes()) {
                if (dt instanceof Structure) {
                    Structure struct = (Structure) dt;
                    // Add dummy children for members if desired
                    for (ghidra.program.model.data.DataTypeComponent comp : struct.getComponents()) {
                        classNode.addChild(new ClassNode(comp.getFieldName(), ClassNode.Type.VTABLE_ENTRY));
                    }
                }
            }
            
            parentNode.addChild(classNode);
            buildArchiveNodes(classNode, subCat, map);
        }
    }

    private ClassNode filterTree(ClassNode node, String filter) {
        boolean matches = node.getName().toLowerCase().contains(filter);
        
        List<ClassNode> filteredChildren = new ArrayList<>();
        for (ClassNode child : node.getChildren()) {
            ClassNode filteredChild = filterTree(child, filter);
            if (filteredChild != null) {
                filteredChildren.add(filteredChild);
            }
        }

        if (matches || !filteredChildren.isEmpty()) {
            ClassNode newNode = new ClassNode(node.getName(), node.getType(), node.getNamespace(), node.getSymbol(), node.getFunction());
            newNode.setDataTypeManager(node.getDataTypeManager());
            for (ClassNode fc : filteredChildren) {
                newNode.addChild(fc);
            }
            return newNode;
        }
        return null;
    }

    private void notifyListeners() {
        for (TreeModelListener l : listeners) {
            l.treeStructureChanged(new javax.swing.event.TreeModelEvent(this, new Object[]{root}));
        }
    }

    @Override public Object getRoot() { return root; }
    @Override public Object getChild(Object parent, int index) { return ((ClassNode) parent).getChildren().get(index); }
    @Override public int getChildCount(Object parent) { return (parent == null) ? 0 : ((ClassNode) parent).getChildren().size(); }
    @Override public boolean isLeaf(Object node) { return ((ClassNode) node).getChildren().isEmpty(); }
    @Override public void valueForPathChanged(TreePath path, Object newValue) {}
    @Override public int getIndexOfChild(Object parent, Object child) { return ((ClassNode) parent).getChildren().indexOf(child); }
    @Override public void addTreeModelListener(TreeModelListener l) { listeners.add(l); }
    @Override public void removeTreeModelListener(TreeModelListener l) { listeners.remove(l); }
}
