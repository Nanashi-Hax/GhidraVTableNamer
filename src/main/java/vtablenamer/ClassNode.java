package vtablenamer;

import ghidra.program.model.listing.Function;
import ghidra.program.model.symbol.Namespace;
import ghidra.program.model.symbol.Symbol;
import java.util.ArrayList;
import java.util.List;

/**
 * A node in the class hierarchy tree.
 */
public class ClassNode {
    public enum Type {
        CLASS,
        FUNCTION,
        LABEL,
        NAMESPACE,
        VTABLE_ENTRY,
        SOURCE,
        ROOT
    }

    private final String name;
    private final Type type;
    private final Namespace namespace;
    private final Symbol symbol;
    private final Function function;
    private ghidra.program.model.data.DataTypeManager dataTypeManager;
    private final List<ClassNode> children = new ArrayList<>();

    public ClassNode(String name, Type type) {
        this(name, type, null, null, null);
    }

    public ClassNode(String name, Type type, Namespace namespace, Symbol symbol, Function function) {
        this.name = name;
        this.type = type;
        this.namespace = namespace;
        this.symbol = symbol;
        this.function = function;
    }

    public String getName() {
        return name;
    }

    public Type getType() {
        return type;
    }

    public Namespace getNamespace() {
        return namespace;
    }

    public Symbol getSymbol() {
        return symbol;
    }

    public Function getFunction() {
        return function;
    }

    public List<ClassNode> getChildren() {
        return children;
    }

    public ghidra.program.model.data.DataTypeManager getDataTypeManager() {
        return dataTypeManager;
    }

    public void setDataTypeManager(ghidra.program.model.data.DataTypeManager dtm) {
        this.dataTypeManager = dtm;
    }

    public void addChild(ClassNode child) {
        children.add(child);
    }

    public void sortChildren() {
        children.sort((a, b) -> {
            // Sort by type priority: CLASS > NAMESPACE > Others (FUNCTION, etc.)
            int priorityA = getPriority(a.type);
            int priorityB = getPriority(b.type);
            if (priorityA != priorityB) {
                return Integer.compare(priorityA, priorityB);
            }
            // Same type, sort by name
            return a.name.compareToIgnoreCase(b.name);
        });
        // Recurse
        for (ClassNode child : children) {
            child.sortChildren();
        }
    }

    private int getPriority(Type t) {
        switch (t) {
            case CLASS: return 0;
            case NAMESPACE: return 1;
            default: return 2;
        }
    }

    @Override
    public String toString() {
        return name;
    }
}
