package vtablenamer;

import docking.ActionContext;
import docking.action.DockingAction;
import docking.action.MenuData;
import ghidra.program.model.symbol.Namespace;

/**
 * An action to edit or create a corresponding Structure DataType for a class/namespace.
 * This is triggered from the Listing or Decompiler context menu.
 */
public class EditDataTypeAction extends DockingAction {

    private final CppToolsPlugin plugin;

    public EditDataTypeAction(CppToolsPlugin plugin) {
        super("Edit Data Type", plugin.getName());
        this.plugin = plugin;
        
        // Group with other CppTools actions
        setPopupMenuData(new MenuData(new String[]{"Edit Data Type (Create if missing)"}, "CppTools"));
    }

    @Override
    public boolean isEnabledForContext(ActionContext context) {
        Namespace ns = CppToolsPlugin.getNamespaceFromContext(context);
        return ns != null && !ns.isGlobal();
    }

    @Override
    public void actionPerformed(ActionContext context) {
        Namespace ns = CppToolsPlugin.getNamespaceFromContext(context);
        if (ns != null) {
            plugin.handleEditDataType(ns);
        }
    }
}
