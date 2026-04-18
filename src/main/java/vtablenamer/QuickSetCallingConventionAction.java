package vtablenamer;

import docking.ActionContext;
import docking.action.DockingAction;
import docking.action.MenuData;
import ghidra.app.context.ListingActionContext;
import ghidra.app.plugin.core.decompile.DecompilerActionContext;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.Program;
import ghidra.util.Msg;

/**
 * An action to quickly set the calling convention of a function using the cached value.
 */
public class QuickSetCallingConventionAction extends DockingAction {

    private final CppToolsPlugin plugin;

    public QuickSetCallingConventionAction(CppToolsPlugin plugin) {
        super("Quick Set Calling Convention", plugin.getName());
        this.plugin = plugin;
        setPopupMenuData(new MenuData(new String[]{"Set Calling Convention (Quick: ...)"}, "CppTools"));
    }

    @Override
    public boolean isEnabledForContext(ActionContext context) {
        String lastCC = plugin.getLastCallingConvention();
        if (lastCC == null || lastCC.isEmpty()) {
            return false;
        }
        
        boolean enabled = getTargetFunction(context) != null;
        if (enabled) {
            getPopupMenuData().setMenuItemName("Set Calling Convention (Quick: '" + lastCC + "')");
        }
        return enabled;
    }

    @Override
    public void actionPerformed(ActionContext context) {
        Function f = getTargetFunction(context);
        String lastCC = plugin.getLastCallingConvention();
        if (f == null || lastCC == null) return;

        Program p = f.getProgram();
        int transactionID = p.startTransaction("Quick Set Calling Convention");
        try {
            f.setCallingConvention(lastCC);
            plugin.getTool().setStatusInfo("Quick Set: Calling Convention for '" + f.getName() + "' set to '" + lastCC + "'.");
        } catch (Exception e) {
            Msg.showError(this, null, "Error", "呼び出し形式の変更に失敗しました。", e);
        } finally {
            p.endTransaction(transactionID, true);
        }
    }

    private Function getTargetFunction(ActionContext context) {
        if (context instanceof ListingActionContext) {
            ListingActionContext lac = (ListingActionContext) context;
            return lac.getProgram().getFunctionManager().getFunctionAt(lac.getAddress());
        } else if (context instanceof DecompilerActionContext) {
            DecompilerActionContext dac = (DecompilerActionContext) context;
            return dac.getFunction();
        }
        return null;
    }
}
