package vtablenamer;

import docking.ActionContext;
import docking.action.DockingAction;
import docking.action.MenuData;
import ghidra.framework.options.Options;
import ghidra.program.model.listing.Program;
import ghidra.program.model.symbol.Namespace;
import ghidra.util.Msg;

/**
 * An action to quickly set the logical base class based on the last used class.
 */
public class QuickSetBaseClassAction extends DockingAction {

    private final CppToolsPlugin plugin;

    public QuickSetBaseClassAction(CppToolsPlugin plugin) {
        super("Quick Set Logical Base Class", plugin.getName());
        this.plugin = plugin;
        setPopupMenuData(new MenuData(new String[]{"Set Logical Base Class (Quick: ...)"}, "CppTools"));
    }

    @Override
    public boolean isEnabledForContext(ActionContext context) {
        String lastBase = plugin.getLastBaseClass();
        if (lastBase == null || lastBase.isEmpty()) {
            return false;
        }

        Namespace ns = CppToolsPlugin.getNamespaceFromContext(context);
        if (ns == null || ns.isGlobal()) {
            return false;
        }

        // Update menu text with the actual cached class name
        getPopupMenuData().setMenuItemName("Set Logical Base Class (Quick: '" + lastBase + "')");
        return true;
    }

    @Override
    public void actionPerformed(ActionContext context) {
        Namespace ns = CppToolsPlugin.getNamespaceFromContext(context);
        String lastBase = plugin.getLastBaseClass();
        if (ns == null || lastBase == null) return;

        Program p = ns.getSymbol().getProgram();
        int transactionID = p.startTransaction("Quick Set Logical Heritage");
        try {
            Options options = p.getOptions("ClassHeritage");
            options.setString(ns.getName(true), lastBase);
            
            // Notify hierarchy browser
            plugin.refreshHierarchy();
            
            plugin.getTool().setStatusInfo("Quick Set: Logical Base Class for '" + ns.getName(true) + "' set to '" + lastBase + "'.");
        } catch (Exception e) {
            Msg.showError(this, null, "Error", "継承情報の保存に失敗しました。", e);
        } finally {
            p.endTransaction(transactionID, true);
        }
    }
}
