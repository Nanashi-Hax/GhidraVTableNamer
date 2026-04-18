package vtablenamer;

import docking.ActionContext;
import docking.action.DockingAction;
import docking.action.MenuData;
import ghidra.program.model.symbol.*;
import ghidra.app.util.NamespaceUtils;
import ghidra.program.model.listing.Program;
import ghidra.util.Msg;

/**
 * An action that allows converting a Namespace to a GhidraClass 
 * from the context menu of the Listing or Decompiler.
 */
public class NamespaceToClassAction extends DockingAction {

    private final CppToolsPlugin plugin;

    public NamespaceToClassAction(CppToolsPlugin plugin) {
        super("Convert Namespace to Class", plugin.getName());
        this.plugin = plugin;
        
        // Add to context menu
        setPopupMenuData(new MenuData(new String[]{"Convert Namespace to Class"}, "CppTools"));
    }

    @Override
    public boolean isEnabledForContext(ActionContext context) {
        Namespace ns = CppToolsPlugin.getNamespaceFromContext(context);
        if (ns == null || ns.isGlobal() || ns.getSymbol().getSymbolType() == SymbolType.CLASS) {
            return false;
        }
        
        // Update menu text dynamically to show which namespace we are converting
        getPopupMenuData().setMenuItemName("Convert Namespace '" + ns.getName() + "' to Class");
        return true;
    }

    @Override
    public void actionPerformed(ActionContext context) {
        Namespace ns = CppToolsPlugin.getNamespaceFromContext(context);
        if (ns == null) return;

        Program p = ns.getSymbol().getProgram();
        int transactionID = p.startTransaction("Convert " + ns.getName() + " to Class");
        try {
            NamespaceUtils.convertNamespaceToClass(ns);
            plugin.getTool().setStatusInfo("Namespace '" + ns.getName(true) + "' converted to Class successfully.");
        } catch (Exception e) {
            Msg.showError(this, null, "Error", "Failed to convert namespace to class: " + ns.getName(true), e);
        } finally {
            p.endTransaction(transactionID, true);
        }
    }
}
