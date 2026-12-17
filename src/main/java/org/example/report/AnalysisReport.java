package org.example.report;

import org.example.analysis.HierarchyAnalyzer.HierarchyMetrics;
import org.example.analysis.JarAnalyzer.JarAnalysis;
import org.example.model.AbcMetrics;
import org.example.model.TypeInfo;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

import static org.objectweb.asm.Opcodes.*;

public record AnalysisReport(
    int schemaVersion,
    String input,
    Counts counts,
    ProjectMetrics project,
    List<TypeMetrics> types
) {

    public AnalysisReport {
        types = List.copyOf(types);
    }

    public static AnalysisReport from(Path input, JarAnalysis jar, HierarchyMetrics hierarchy) {

        var counts = new Counts(jar.classEntries(), jar.classCount(), jar.interfaceCount(), jar.ignoredMetadata());
        var project = new ProjectMetrics(
            hierarchy.maxInheritanceDepth(),
            hierarchy.averageInheritanceDepth(),
            hierarchy.averageOverriddenMethods(),
            hierarchy.averageFieldCount(),
            Abc.from(jar.abc())
        );
        var types = jar.types().values().stream().
            map(type -> {
                var metrics = hierarchy.classes().get(type.name());
                return new TypeMetrics(
                    type.name().replace('/', '.'),
                    kind(type),
                    metrics == null ? null : metrics.inheritanceDepth(),
                    metrics == null ? null : metrics.overriddenMethods(),
                    type.fieldCount(),
                    Abc.from(type.abc())
                );
            })
            .sorted(Comparator.comparing(TypeMetrics::name))
            .toList();
        return new AnalysisReport(
            1,
            input.toAbsolutePath().normalize().toString(),
            counts,
            project,
            types
        );
    }

    private static String kind(TypeInfo type) {
        if ((type.access() & ACC_ANNOTATION) != 0) {
            return "annotation";
        }
        if (type.isInterface()) {
            return "interface";
        }
        if ((type.access() & ACC_ENUM) != 0) {
            return "enum";
        }
        return (type.access() & ACC_RECORD) != 0 ? "record" : "class";
    }

    public record Counts(
        int classEntries,
        long classes,
        long interfaces,
        int ignoredMetadata
    ) { }

    public record ProjectMetrics(
        int maxInheritanceDepth,
        Double averageInheritanceDepth,
        Double averageOverriddenMethods,
        Double averageFieldCount,
        Abc abc
    ) { }

    public record TypeMetrics(
        String name,
        String kind,
        Integer inheritanceDepth,
        Integer overriddenMethods,
        int fieldCount,
        Abc abc
    ) { }

    public record Abc(
        long a,
        long b,
        long c,
        double value
    ) {
        private static Abc from(AbcMetrics metrics) {
            return new Abc(metrics.a(), metrics.b(), metrics.c(), metrics.value());
        }
    }
}
