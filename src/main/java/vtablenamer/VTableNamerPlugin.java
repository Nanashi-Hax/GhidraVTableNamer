package vtablenamer;

import docking.ActionContext;
import docking.action.DockingAction;
import docking.action.MenuData;
import docking.widgets.dialogs.InputDialog;
import ghidra.app.cmd.function.CreateFunctionCmd;
import ghidra.app.context.ListingActionContext;
import ghidra.app.plugin.PluginCategoryNames;
import ghidra.app.plugin.ProgramPlugin;
import ghidra.app.services.DataTypeManagerService;
import ghidra.app.util.NamespaceUtils;
import ghidra.framework.plugintool.PluginInfo;
import ghidra.framework.plugintool.PluginTool;
import ghidra.framework.plugintool.util.PluginStatus;
import ghidra.program.model.address.Address;
import ghidra.program.model.listing.Data;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.FunctionManager;
import ghidra.program.model.listing.Program;
import ghidra.program.model.symbol.Namespace;
import ghidra.program.model.symbol.SourceType;
import ghidra.util.Msg;
import ghidra.util.exception.InvalidInputException;

@PluginInfo(
    status = PluginStatus.UNSTABLE,
    packageName = "VTableNamer",
    category = PluginCategoryNames.ANALYSIS,
    shortDescription = "Transfer VTable field names to functions",
    description = "Right-click on a vtable pointer to rename the target function using the struct field name."
)
public class VTableNamerPlugin extends ProgramPlugin {

    private DockingAction renameAction;
    private DockingAction renameQuickAction;
    private DockingAction showHierarchyAction;
    private String lastNamespace = null; // キャッシュ用変数
    private ClassHierarchyProvider hierarchyProvider;

    public VTableNamerPlugin(PluginTool tool) {
        super(tool);
        hierarchyProvider = new ClassHierarchyProvider(this, "ClassHierarchyBrowser");
        
        // Pass the DTM service to the provider's tree model
        DataTypeManagerService dtmService = tool.getService(DataTypeManagerService.class);
        hierarchyProvider.setDataTypeManagerService(dtmService);
        
        setupActions();
    }

    public Program getProgram() {
        return currentProgram;
    }

    private void setupActions() {
        // --- 1. 通常のアクション（毎回ダイアログで名前空間を尋ねる） ---
        renameAction = new DockingAction("Rename From Struct Field", getName()) {
            @Override
            public boolean isEnabledForContext(ActionContext context) {
                return isContextValid(context);
            }

            @Override
            public void actionPerformed(ActionContext context) {
                // 前回使った名前空間が存在すれば、それを初期値としてセットする
                String initialValue = (lastNamespace != null) ? lastNamespace : "";
                InputDialog dialog = new InputDialog("Input Namespace", "名前空間 (Class等) を入力してください:", initialValue);
                tool.showDialog(dialog);
                
                if (dialog.isCanceled()) {
                    return;
                }
                
                String namespaceString = dialog.getValue();
                if (namespaceString == null || namespaceString.trim().isEmpty()) {
                    Msg.showWarn(getClass(), context.getComponentProvider().getComponent(), 
                        "VTableNamer", "名前空間が空です。処理をキャンセルしました。");
                    return;
                }

                // 成功したらキャッシュを更新
                lastNamespace = namespaceString;
                
                applyRename(context, namespaceString);
            }
        };
        renameAction.setPopupMenuData(new MenuData(new String[] { "Rename", "From Struct Field" }, null, "Rename"));
        tool.addAction(renameAction);

        // --- 2. クイックアクション（キャッシュにある名前空間をダイアログなしで即座に適用する） ---
        renameQuickAction = new DockingAction("Rename From Struct Field (Quick)", getName()) {
            @Override
            public boolean isEnabledForContext(ActionContext context) {
                // キャッシュ(lastNamespace) が存在し、コンテキストが有効な場合のみクイックアクションを表示
                return lastNamespace != null && !lastNamespace.isEmpty() && isContextValid(context);
            }

            @Override
            public void actionPerformed(ActionContext context) {
                if (lastNamespace == null) {
                    return;
                }
                // ダイアログを出さずに前回と同じ名前空間でリネームを実行
                applyRename(context, lastNamespace);
            }
        };
        renameQuickAction.setPopupMenuData(new MenuData(new String[] { "Rename", "From Struct Field (Quick)" }, null, "Rename"));
        tool.addAction(renameQuickAction);

        // --- 3. クラス継承階層ブラウザの表示アクション ---
        showHierarchyAction = new DockingAction("Show Class Hierarchy Browser", getName()) {
            @Override
            public void actionPerformed(ActionContext context) {
                hierarchyProvider.setVisible(true);
            }
        };
        showHierarchyAction.setMenuBarData(new MenuData(new String[] { "Window", "Class Hierarchy Browser" }, "VTableNamer"));
        tool.addAction(showHierarchyAction);
    }

    /**
     * ネストした構造体を再帰的に辿り、指定アドレスにある末端の Data コンポーネントを返す。
     * 派生クラスや基底クラスがネストして埋め込まれていても正しいフィールドを取得できる。
     */
    private Data getLeafComponent(Data data, Address address) {
        int offset = (int) address.subtract(data.getAddress());
        Data component = data.getComponentContaining(offset);
        if (component == null) {
            return data;
        }
        // コンポーネント自体がさらに子を持つ場合（＝入れ子の struct）は再帰する
        if (component.getNumComponents() > 0) {
            return getLeafComponent(component, address);
        }
        return component;
    }

    /**
     * コンテキストが有効か（クリックした場所がVTableのポインタか）を判定する共通処理
     */
    private boolean isContextValid(ActionContext context) {
        if (!(context instanceof ListingActionContext)) {
            return false;
        }
        ListingActionContext listContext = (ListingActionContext) context;
        Program program = listContext.getProgram();
        Address address = listContext.getLocation().getAddress();
        
        Data data = program.getListing().getDataContaining(address);
        if (data == null) {
            return false;
        }
        
        Data component = getLeafComponent(data, address);
        return component.getFieldName() != null && (component.getValue() instanceof Address);
    }

    /**
     * 実際のリネーム・トランザクション処理を行う共通メソッド
     */
    private void applyRename(ActionContext context, String namespaceString) {
        ListingActionContext listContext = (ListingActionContext) context;
        Program program = listContext.getProgram();
        Address address = listContext.getLocation().getAddress();
        
        Data data = program.getListing().getDataContaining(address);
        if (data == null) {
            return;
        }
        Data component = getLeafComponent(data, address);
        
        String fieldName = component.getFieldName();
        Object value = component.getValue();
        
        if (!(value instanceof Address)) {
            Msg.showWarn(getClass(), context.getComponentProvider().getComponent(), 
                "VTableNamer", "選択されたフィールドはポインタではありません。");
            return;
        }
        
        Address targetAddress = (Address) value;
        FunctionManager funcManager = program.getFunctionManager();
        Function func = funcManager.getFunctionAt(targetAddress);

        int transactionID = program.startTransaction("Rename Function From VTable Field");
        try {
            // 関数が未定義（ラベルのみ）の場合、自動的に関数を作成する
            if (func == null) {
                CreateFunctionCmd cmd = new CreateFunctionCmd(targetAddress);
                if (cmd.applyTo(program)) {
                    func = funcManager.getFunctionAt(targetAddress);
                }
                if (func == null) {
                    Msg.showWarn(getClass(), context.getComponentProvider().getComponent(),
                        "VTableNamer", "アドレス " + targetAddress + " に関数を作成できませんでした。");
                    return;
                }
            }

            Namespace ns = NamespaceUtils.createNamespaceHierarchy(
                namespaceString, null, program, SourceType.USER_DEFINED);
            
            func.setParentNamespace(ns);
            func.setName(fieldName, SourceType.USER_DEFINED);
            
        } catch (InvalidInputException e) {
            Msg.showError(this, context.getComponentProvider().getComponent(), 
                "VTableNamer Error", "無効な名前空間または名前です。", e);
        } catch (Exception e) {
            Msg.showError(this, context.getComponentProvider().getComponent(), 
                "VTableNamer Error", "名前の変更中にエラーが発生しました。", e);
        } finally {
            program.endTransaction(transactionID, true);
        }
    }

    @Override
    protected void programActivated(Program program) {
        super.programActivated(program);
        if (hierarchyProvider != null) {
            hierarchyProvider.programActivated(program);
        }
    }

    @Override
    protected void programDeactivated(Program program) {
        super.programDeactivated(program);
        if (hierarchyProvider != null) {
            hierarchyProvider.programDeactivated();
        }
    }

    @Override
    protected void dispose() {
        if (hierarchyProvider != null) {
            hierarchyProvider.dispose();
        }
        if (renameAction != null) {
            tool.removeAction(renameAction);
        }
        if (renameQuickAction != null) {
            tool.removeAction(renameQuickAction);
        }
        super.dispose();
    }
}
