package org.example.analysis;

import org.example.model.TypeInfo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

public final class HierarchyAnalyzer {
    public Result analyze(Map<String, TypeInfo> types) throws IOException {
        var depths = new HashMap<String, Integer>();
        var classes = new HashMap<String, ClassMetrics>();
        int maxDepth = 0;
        long depthSum = 0;
        long fieldSum = 0;
        for (var type : types.values()) {
            if (type.isInterface()) {
                continue;
            }
            int depth = depth(type.name(), types, depths);
            classes.put(type.name(), new ClassMetrics(depth, type.fieldCount()));
            maxDepth = Math.max(maxDepth, depth);
            depthSum += depth;
            fieldSum += type.fieldCount();
        }
        int count = classes.size();
        return new Result(classes, maxDepth,
                count == 0 ? null : (double) depthSum / count,
                count == 0 ? null : (double) fieldSum / count);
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

    public record ClassMetrics(int inheritanceDepth, int fieldCount) {
    }

    public record Result(Map<String, ClassMetrics> classes, int maxInheritanceDepth,
                         Double averageInheritanceDepth, Double averageFieldCount) {
        public Result {
            classes = Map.copyOf(classes);
        }
    }
}
