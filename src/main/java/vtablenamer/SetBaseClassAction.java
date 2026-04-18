package vtablenamer;

import docking.ActionContext;
import docking.action.DockingAction;
import docking.action.MenuData;
import ghidra.framework.options.Options;
import ghidra.program.model.listing.Program;
import ghidra.program.model.symbol.Namespace;
import ghidra.program.model.symbol.Symbol;
import ghidra.program.model.symbol.SymbolType;
import ghidra.util.Msg;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * An action to set the logical base class of a namespace from the context menu.
 */
public class SetBaseClassAction extends DockingAction {

    private final CppToolsPlugin plugin;

    public SetBaseClassAction(CppToolsPlugin plugin) {
        super("Set Logical Base Class", plugin.getName());
        this.plugin = plugin;
        setPopupMenuData(new MenuData(new String[]{"Set Logical Base Class..."}, "CppTools"));
    }

    @Override
    public boolean isEnabledForContext(ActionContext context) {
        Namespace ns = CppToolsPlugin.getNamespaceFromContext(context);
        return ns != null && !ns.isGlobal();
    }

    @Override
    public void actionPerformed(ActionContext context) {
        Namespace ns = CppToolsPlugin.getNamespaceFromContext(context);
        if (ns == null) return;

        Program p = ns.getSymbol().getProgram();
        
        // 1. Collect all classes except self
        List<String> classNames = new ArrayList<>();
        Namespace global = p.getGlobalNamespace();
        collectAllClassesRecursive(global, classNames, ns);
        Collections.sort(classNames);

        if (classNames.isEmpty()) {
            Msg.showWarn(this, null, "No Classes", "継承先として選択可能な他のクラスが見つかりません。");
            return;
        }

        // 2. Show searchable selection dialog
        ClassChooserDialog chooser = new ClassChooserDialog("Set Logical Base Class", classNames);
        plugin.getTool().showDialog(chooser);
        
        String targetBase = chooser.getSelectedValue();
        if (targetBase == null) return;

        // 3. Save to ProgramOptions
        int transactionID = p.startTransaction("Set Logical Heritage");
        try {
            Options options = p.getOptions("ClassHeritage");
            options.setString(ns.getName(true), targetBase);
            
            // 4. Cache for Quick Action
            plugin.setLastBaseClass(targetBase);
            
            // 5. Notify hierarchy browser
            plugin.refreshHierarchy();
            
            plugin.getTool().setStatusInfo("Logical Base Class for '" + ns.getName(true) + "' set to '" + targetBase + "'.");
        } catch (Exception e) {
            Msg.showError(this, null, "Error", "継承情報の保存に失敗しました。", e);
        } finally {
            p.endTransaction(transactionID, true);
        }
    }

    private void collectAllClassesRecursive(Namespace parent, List<String> classNames, Namespace exclude) {
        Program p = parent.getSymbol().getProgram();
        for (Symbol childSymbol : p.getSymbolTable().getChildren(parent.getSymbol())) {
            SymbolType type = childSymbol.getSymbolType();
            if (type == SymbolType.CLASS || type == SymbolType.NAMESPACE) {
                if (childSymbol.getName(true).equals(exclude.getName(true))) continue;
                
                classNames.add(childSymbol.getName(true));
                Namespace childNs = (Namespace) childSymbol.getObject();
                if (childNs != null) {
                    collectAllClassesRecursive(childNs, classNames, exclude);
                }
            }
        }
    }
}
