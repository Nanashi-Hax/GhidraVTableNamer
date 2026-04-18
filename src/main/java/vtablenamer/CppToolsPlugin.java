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
import ghidra.program.model.data.CategoryPath;
import ghidra.program.model.data.DataType;
import ghidra.program.model.data.DataTypeManager;
import ghidra.program.model.data.Structure;
import ghidra.program.model.data.StructureDataType;
import ghidra.program.model.listing.Data;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.FunctionManager;
import ghidra.program.model.listing.Program;
import ghidra.program.model.symbol.Namespace;
import ghidra.program.model.symbol.SourceType;
import ghidra.program.model.symbol.Symbol;
import ghidra.program.model.symbol.SymbolTable;
import ghidra.app.context.ListingActionContext;
import ghidra.app.plugin.core.decompile.DecompilerActionContext;
import ghidra.util.Msg;
import ghidra.util.exception.InvalidInputException;

@PluginInfo(
    status = PluginStatus.UNSTABLE,
    packageName = "CppTools",
    category = PluginCategoryNames.ANALYSIS,
    shortDescription = "Useful feature plugins for C++",
    description = "It provides a tree for managing class inheritance relationships and features that allow you to easily modify information about classes and functions."
)
public class CppToolsPlugin extends ProgramPlugin {

    private DockingAction renameAction;
    private DockingAction renameQuickAction;
    private DockingAction showHierarchyAction;
    private String lastNamespace = null; // キャッシュ用変数
    private String lastBaseClass = null; // 論理継承用のキャッシュ
    private String lastCallingConvention = null; // 呼び出し規約用のキャッシュ
    private ClassHierarchyProvider hierarchyProvider;

    public CppToolsPlugin(PluginTool tool) {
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
                            "CppTools", "名前空間が空です。処理をキャンセルしました。");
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
        renameQuickAction
                .setPopupMenuData(new MenuData(new String[] { "Rename", "From Struct Field (Quick)" }, null, "Rename"));
        tool.addAction(renameQuickAction);

        // --- 3. クラス継承階層ブラウザの表示アクション ---
        showHierarchyAction = new DockingAction("Show Class Hierarchy Browser", getName()) {
            @Override
            public void actionPerformed(ActionContext context) {
                hierarchyProvider.setVisible(true);
            }
        };
        showHierarchyAction.setPopupMenuData(new MenuData(new String[] { "Class Hierarchy Browser" }, "CppTools"));
        tool.addAction(showHierarchyAction);

        // --- 4. Namespace to Class conversion (Context Menu) ---
        NamespaceToClassAction nsToClassAction = new NamespaceToClassAction(this);
        tool.addAction(nsToClassAction);

        // --- 5. Logical Heritage (Context Menu) ---
        SetBaseClassAction setBaseClassAction = new SetBaseClassAction(this);
        tool.addAction(setBaseClassAction);

        QuickSetBaseClassAction quickSetBaseClassAction = new QuickSetBaseClassAction(this);
        tool.addAction(quickSetBaseClassAction);

        // --- 6. Data Type Editing (Context Menu) ---
        EditDataTypeAction editDataTypeAction = new EditDataTypeAction(this);
        tool.addAction(editDataTypeAction);

        // --- 7. Calling Convention (Context Menu) ---
        SetCallingConventionAction setCCAction = new SetCallingConventionAction(this);
        tool.addAction(setCCAction);

        QuickSetCallingConventionAction quickSetCCAction = new QuickSetCallingConventionAction(this);
        tool.addAction(quickSetCCAction);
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
                    "CppTools", "選択されたフィールドはポインタではありません。");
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
                            "CppTools", "アドレス " + targetAddress + " に関数を作成できませんでした。");
                    return;
                }
            }

            Namespace ns = NamespaceUtils.createNamespaceHierarchy(
                    namespaceString, null, program, SourceType.USER_DEFINED);

            func.setParentNamespace(ns);
            func.setName(fieldName, SourceType.USER_DEFINED);

        } catch (InvalidInputException e) {
            Msg.showError(this, context.getComponentProvider().getComponent(),
                    "CppTools Error", "無効な名前空間または名前です。", e);
        } catch (Exception e) {
            Msg.showError(this, context.getComponentProvider().getComponent(),
                    "CppTools Error", "名前の変更中にエラーが発生しました。", e);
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

    public void setLastBaseClass(String name) {
        this.lastBaseClass = name;
    }

    public String getLastBaseClass() {
        return lastBaseClass;
    }

    public void setLastCallingConvention(String name) {
        this.lastCallingConvention = name;
    }

    public String getLastCallingConvention() {
        return lastCallingConvention;
    }

    public void refreshHierarchy() {
        if (hierarchyProvider != null) {
            hierarchyProvider.refreshWithState();
        }
    }

    /**
     * Finds or creates a Structure DataType for the given Namespace and opens the
     * editor.
     */
    public void handleEditDataType(Namespace ns) {
        if (ns == null || currentProgram == null)
            return;

        DataTypeManager dtm = currentProgram.getDataTypeManager();
        DataTypeManagerService dtmService = tool.getService(DataTypeManagerService.class);
        if (dtmService == null)
            return;

        // 1. Convert Namespace hierarchy to CategoryPath
        // A::B::C -> CategoryPath "/A/B", Name "C"
        String fullPath = ns.getName(true);
        String[] parts = fullPath.split("::");

        StringBuilder categoryBuilder = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            categoryBuilder.append("/").append(parts[i]);
        }

        String categoryStr = categoryBuilder.toString();
        if (categoryStr.isEmpty())
            categoryStr = "/";

        CategoryPath categoryPath = new CategoryPath(categoryStr);
        String typeName = parts[parts.length - 1];

        // 2. Find or Create Structure
        DataType existing = dtm.getDataType(categoryPath, typeName);
        if (existing != null && !(existing instanceof Structure)) {
            Msg.showError(this, null, "Type Conflict",
                    "カテゴリ '" + categoryStr + "' に同名の型が存在しますが、構造体（Structure）ではありません。");
            return;
        }

        Structure struct = (Structure) existing;
        if (struct == null) {
            int transactionID = dtm.startTransaction("Create Class Structure");
            try {
                struct = new StructureDataType(categoryPath, typeName, 0);
                struct = (Structure) dtm.addDataType(struct, null);
            } finally {
                dtm.endTransaction(transactionID, true);
            }
        }

        // 3. Open Editor
        dtmService.edit(struct);
    }

    /**
     * Helper to get a target Namespace from either Listing or Decompiler context.
     */
    public static Namespace getNamespaceFromContext(ActionContext context) {
        if (context instanceof ListingActionContext) {
            ListingActionContext lac = (ListingActionContext) context;
            Program program = lac.getProgram();
            Function f = program.getFunctionManager().getFunctionAt(lac.getAddress());
            if (f != null) {
                return f.getParentNamespace();
            }
            Symbol s = program.getSymbolTable().getPrimarySymbol(lac.getAddress());
            if (s != null) {
                return s.getParentNamespace();
            }
        } else if (context instanceof DecompilerActionContext) {
            DecompilerActionContext dac = (DecompilerActionContext) context;
            Function f = dac.getFunction();
            if (f != null) {
                return f.getParentNamespace();
            }
        }
        return null;
    }
}
