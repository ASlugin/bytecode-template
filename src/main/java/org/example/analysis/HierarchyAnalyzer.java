package org.example.analysis;

import org.example.model.TypeInfo;
import org.example.model.TypeInfo.MethodInfo;
import org.example.model.TypeInfo.MethodSignature;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.objectweb.asm.Opcodes.*;

public final class HierarchyAnalyzer {
    public Result analyze(Map<String, TypeInfo> types) throws IOException {
        var depths = new HashMap<String, Integer>();
        for (var type : types.values()) {
            if (!type.isInterface()) {
                depth(type.name(), types, depths);
            }
        }
        var checkedInterfaces = new HashSet<String>();
        for (var type : types.values()) {
            if (type.isInterface()) {
                checkInterfaceCycles(type, types, new HashSet<>(), checkedInterfaces);
            }
        }
        var declarations = indexMethods(types);
        var classes = new HashMap<String, ClassMetrics>();
        int maxDepth = 0;
        long depthSum = 0;
        long fieldSum = 0;
        long overriddenSum = 0;
        for (var type : types.values()) {
            if (type.isInterface()) {
                continue;
            }
            int depth = depths.get(type.name());
            int overridden = overriddenMethods(type, types, declarations);
            classes.put(type.name(), new ClassMetrics(depth, type.fieldCount(), overridden));
            maxDepth = Math.max(maxDepth, depth);
            depthSum += depth;
            fieldSum += type.fieldCount();
            overriddenSum += overridden;
        }
        int count = classes.size();
        return new Result(classes, maxDepth,
                count == 0 ? null : (double) depthSum / count,
                count == 0 ? null : (double) fieldSum / count,
                count == 0 ? null : (double) overriddenSum / count);
    }

    private static int depth(String name, Map<String, TypeInfo> types, Map<String, Integer> depths)
            throws IOException {
        var path = new ArrayList<String>();
        var visiting = new HashSet<String>();
        TypeInfo current = types.get(name);
        while (current != null && !current.isInterface() && !depths.containsKey(current.name())) {
            if (!visiting.add(current.name())) {
                throw new IOException("Cycle in class hierarchy at '" + current.name() + "'");
            }
            path.add(current.name());
            current = current.superName() == null ? null : types.get(current.superName());
        }
        int value = current == null || current.isInterface() ? -1 : depths.get(current.name());
        for (int i = path.size() - 1; i >= 0; i--) {
            depths.put(path.get(i), ++value);
        }
        return depths.get(name);
    }

    private static void checkInterfaceCycles(TypeInfo type, Map<String, TypeInfo> types,
                                             Set<String> visiting, Set<String> checked) throws IOException {
        if (checked.contains(type.name())) {
            return;
        }
        if (!visiting.add(type.name())) {
            throw new IOException("Cycle in interface hierarchy at '" + type.name() + "'");
        }
        for (String name : type.interfaces()) {
            var parent = types.get(name);
            if (parent != null && parent.isInterface()) {
                checkInterfaceCycles(parent, types, visiting, checked);
            }
        }
        visiting.remove(type.name());
        checked.add(type.name());
    }

    private static Map<String, Map<MethodSignature, MethodInfo>> indexMethods(Map<String, TypeInfo> types) {
        var declarations = new HashMap<String, Map<MethodSignature, MethodInfo>>();
        for (var type : types.values()) {
            var methods = new HashMap<MethodSignature, MethodInfo>();
            for (var method : type.methods()) {
                methods.put(signature(method), method);
            }
            declarations.put(type.name(), methods);
        }
        return declarations;
    }

    private static int overriddenMethods(TypeInfo type, Map<String, TypeInfo> types,
                                         Map<String, Map<MethodSignature, MethodInfo>> declarations) {
        var ancestors = ancestors(type, types);
        var ownMethods = declarations.get(type.name());
        var bridgeAliases = new HashMap<MethodSignature, Set<MethodSignature>>();
        for (var bridge : type.methods()) {
            if ((bridge.access() & ACC_BRIDGE) == 0 || (bridge.access() & (ACC_STATIC | ACC_PRIVATE)) != 0) {
                continue;
            }
            MethodInfo target = bridgeTarget(bridge, ownMethods);
            if (target != null) {
                bridgeAliases.computeIfAbsent(signature(target), ignored -> new HashSet<>()).add(signature(bridge));
            }
        }

        int count = 0;
        for (var method : type.methods()) {
            if (!overrideCandidate(method)) {
                continue;
            }
            var signatures = new HashSet<MethodSignature>();
            signatures.add(signature(method));
            signatures.addAll(bridgeAliases.getOrDefault(signature(method), Set.of()));
            if (overridesAncestor(type, method, signatures, ancestors, declarations)) {
                count++;
            }
        }
        return count;
    }

    private static MethodInfo bridgeTarget(MethodInfo bridge, Map<MethodSignature, MethodInfo> ownMethods) {
        var visited = new HashSet<MethodSignature>();
        MethodInfo current = bridge;
        while (current != null && (current.access() & ACC_BRIDGE) != 0) {
            if (!visited.add(signature(current)) || current.bridgeCalls().size() != 1) {
                return null;
            }
            current = ownMethods.get(current.bridgeCalls().getFirst());
        }
        return current != null && overrideCandidate(current) ? current : null;
    }

    private static boolean overridesAncestor(TypeInfo type, MethodInfo method, Set<MethodSignature> signatures,
                                             List<TypeInfo> ancestors,
                                             Map<String, Map<MethodSignature, MethodInfo>> declarations) {
        for (var ancestor : ancestors) {
            for (var signature : signatures) {
                var inherited = declarations.get(ancestor.name()).get(signature);
                if (inherited == null || !overrideCandidate(inherited) || (inherited.access() & ACC_FINAL) != 0) {
                    continue;
                }
                if (ancestor.isInterface()) {
                    if ((method.access() & ACC_PUBLIC) != 0 && (inherited.access() & ACC_PUBLIC) != 0) {
                        return true;
                    }
                } else if ((inherited.access() & (ACC_PUBLIC | ACC_PROTECTED)) != 0
                        || packageName(type.name()).equals(packageName(ancestor.name()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<TypeInfo> ancestors(TypeInfo type, Map<String, TypeInfo> types) {
        var ancestors = new ArrayList<TypeInfo>();
        var pending = new ArrayDeque<String>();
        var visited = new HashSet<String>();
        addParents(type, pending);
        while (!pending.isEmpty()) {
            String name = pending.removeFirst();
            if (!visited.add(name)) {
                continue;
            }
            var ancestor = types.get(name);
            if (ancestor != null) {
                ancestors.add(ancestor);
                addParents(ancestor, pending);
            }
        }
        return ancestors;
    }

    private static void addParents(TypeInfo type, ArrayDeque<String> pending) {
        // An interface's class-file superName is Object, not a class-inheritance edge.
        if (!type.isInterface() && type.superName() != null) {
            pending.addLast(type.superName());
        }
        pending.addAll(type.interfaces());
    }

    private static boolean overrideCandidate(MethodInfo method) {
        return !method.name().equals("<init>") && !method.name().equals("<clinit>")
                && (method.access() & (ACC_STATIC | ACC_PRIVATE | ACC_SYNTHETIC | ACC_BRIDGE)) == 0;
    }

    private static MethodSignature signature(MethodInfo method) {
        return new MethodSignature(method.name(), method.descriptor());
    }

    private static String packageName(String name) {
        int separator = name.lastIndexOf('/');
        return separator < 0 ? "" : name.substring(0, separator);
    }

    public record ClassMetrics(int inheritanceDepth, int fieldCount, int overriddenMethods) {
    }

    public record Result(Map<String, ClassMetrics> classes, int maxInheritanceDepth,
                         Double averageInheritanceDepth, Double averageFieldCount, Double averageOverriddenMethods) {
        public Result {
            classes = Map.copyOf(classes);
        }
    }
}
