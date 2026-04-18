package vtablenamer;

import docking.ActionContext;
import docking.action.DockingAction;
import docking.action.MenuData;
import ghidra.app.context.ListingActionContext;
import ghidra.app.plugin.core.decompile.DecompilerActionContext;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.Program;
import ghidra.util.Msg;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * An action to set the calling convention of a function from the context menu.
 */
public class SetCallingConventionAction extends DockingAction {

    private final CppToolsPlugin plugin;

    public SetCallingConventionAction(CppToolsPlugin plugin) {
        super("Set Calling Convention", plugin.getName());
        this.plugin = plugin;
        setPopupMenuData(new MenuData(new String[]{"Set Calling Convention..."}, "CppTools"));
    }

    @Override
    public boolean isEnabledForContext(ActionContext context) {
        return getTargetFunction(context) != null;
    }

    @Override
    public void actionPerformed(ActionContext context) {
        Function f = getTargetFunction(context);
        if (f == null) return;

        Program p = f.getProgram();
        
        // 1. Get available calling conventions
        Collection<String> availableNames = p.getFunctionManager().getCallingConventionNames();
        List<String> sortedNames = new ArrayList<>(availableNames);
        Collections.sort(sortedNames);

        if (sortedNames.isEmpty()) {
            Msg.showWarn(this, null, "No Conventions", "このバイナリで利用可能な呼び出し形式が見つかりません。");
            return;
        }

        // 2. Show selection dialog
        ClassChooserDialog chooser = new ClassChooserDialog("Set Calling Convention", sortedNames);
        plugin.getTool().showDialog(chooser);
        
        String selectedCC = chooser.getSelectedValue();
        if (selectedCC == null) return;

        // 3. Set the calling convention
        int transactionID = p.startTransaction("Set Calling Convention");
        try {
            f.setCallingConvention(selectedCC);
            
            // 4. Cache for Quick Action
            plugin.setLastCallingConvention(selectedCC);
            
            plugin.getTool().setStatusInfo("Calling Convention for '" + f.getName() + "' set to '" + selectedCC + "'.");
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
