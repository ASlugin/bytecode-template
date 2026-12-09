package org.example.analysis;

import org.example.model.AbcMetrics;
import org.example.model.TypeInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

class HierarchyAnalyzerTest {
    @TempDir
    Path tempDir;

    private final HierarchyAnalyzer analyzer = new HierarchyAnalyzer();

    @Test
    void countsClassEdgesWithRootAtZero() throws IOException {
        var result = analyzer.analyze(types(type("C", "B", 0), type("B", "A", 0), type("A", "java/lang/Object", 0)));

        assertEquals(0, result.classes().get("A").inheritanceDepth());
        assertEquals(1, result.classes().get("B").inheritanceDepth());
        assertEquals(2, result.classes().get("C").inheritanceDepth());
        assertEquals(2, result.maxInheritanceDepth());
        assertEquals(1.0, result.averageInheritanceDepth(), 1e-9);
    }

    @Test
    void acceptsKnownRootWithNoSuperClass() throws IOException {
        var result = analyzer.analyze(types(type("java/lang/Object", null, 0), type("A", "java/lang/Object", 0)));

        assertEquals(0, result.classes().get("java/lang/Object").inheritanceDepth());
        assertEquals(1, result.classes().get("A").inheritanceDepth());
        assertEquals(0.5, result.averageInheritanceDepth(), 1e-9);
    }

    @Test
    void missingParentStartsNewRootAndDoesNotAddInheritedFields() throws IOException {
        var result = analyzer.analyze(types(type("B", "Missing", 3), type("C", "B", 1)));

        assertEquals(0, result.classes().get("B").inheritanceDepth());
        assertEquals(1, result.classes().get("C").inheritanceDepth());
        assertEquals(0.5, result.averageInheritanceDepth(), 1e-9);
        assertEquals(3, result.classes().get("B").fieldCount());
        assertEquals(1, result.classes().get("C").fieldCount());
        assertEquals(2.0, result.averageFieldCount(), 1e-9);
    }

    @Test
    void interfacesAndAnnotationsDoNotAffectClassMetrics() throws IOException {
        var baseInterface = new TypeInfo("I", ACC_INTERFACE, "java/lang/Object", List.of(), List.of(), 50, AbcMetrics.ZERO);
        var annotation = new TypeInfo("Annotation", ACC_INTERFACE | ACC_ANNOTATION, "java/lang/Object",
                List.of("I"), List.of(), 20, AbcMetrics.ZERO);
        var implementation = new TypeInfo("Impl", ACC_ABSTRACT, "java/lang/Object", List.of("Annotation"),
                List.of(), 0, AbcMetrics.ZERO);

        var result = analyzer.analyze(types(baseInterface, annotation, implementation));

        assertEquals(1, result.classes().size());
        assertEquals(0, result.maxInheritanceDepth());
        assertEquals(0.0, result.averageInheritanceDepth(), 1e-9);
        assertEquals(0.0, result.averageFieldCount(), 1e-9);
    }

    @Test
    void emptyJarAndOnlyInterfacesHaveNullAverages() throws IOException {
        var onlyInterface = new TypeInfo("I", ACC_INTERFACE, "java/lang/Object", List.of(), List.of(), 1, AbcMetrics.ZERO);
        for (var types : List.of(Map.<String, TypeInfo>of(), types(onlyInterface))) {
            var result = analyzer.analyze(types);
            assertEquals(0, result.maxInheritanceDepth());
            assertNull(result.averageInheritanceDepth());
            assertNull(result.averageFieldCount());
            assertNull(result.averageOverriddenMethods());
            assertTrue(result.classes().isEmpty());
        }
    }

    @Test
    void rejectsCyclesRatherThanLoopingOrReturningPartialMetrics() {
        var error = assertThrows(IOException.class,
                () -> analyzer.analyze(types(type("A", "B", 0), type("B", "A", 0))));
        assertTrue(error.getMessage().contains("Cycle in class hierarchy"));
        assertThrows(IOException.class, () -> analyzer.analyze(types(type("Self", "Self", 0))));
    }

    @Test
    void countsActualRecordEnumStaticAndSyntheticFields() throws IOException {
        String prefix = "org/example/analysis/HierarchyAnalyzerTest$";
        var names = List.of("RecordFixture", "EnumFixture", "FieldsFixture", "FieldsFixture$InnerFixture");
        Path jarPath = tempDir.resolve("fields.jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(jarPath))) {
            for (String name : names) {
                String resource = prefix + name + ".class";
                try (var bytes = getClass().getResourceAsStream("/" + resource)) {
                    assertNotNull(bytes);
                    jar.putNextEntry(new JarEntry(resource));
                    bytes.transferTo(jar);
                    jar.closeEntry();
                }
            }
        }
        var result = analyzer.analyze(new JarAnalyzer().analyze(jarPath).types());

        assertEquals(2, result.classes().get(prefix + "RecordFixture").fieldCount());
        assertEquals(3, result.classes().get(prefix + "EnumFixture").fieldCount());
        assertEquals(3, result.classes().get(prefix + "FieldsFixture").fieldCount());
        assertEquals(2, result.classes().get(prefix + "FieldsFixture$InnerFixture").fieldCount());
        assertEquals(2.5, result.averageFieldCount(), 1e-9);
        assertEquals(0, result.maxInheritanceDepth()); // java.lang.Record and Enum are outside this JAR.
    }

    @Test
    void sampleMatchesIndependentDepthAndFieldReference() throws IOException {
        var result = analyzer.analyze(new JarAnalyzer().analyze(Path.of("src/main/resources/sample.jar")).types());

        assertEquals(1, result.maxInheritanceDepth());
        assertEquals(0.625, result.averageInheritanceDepth(), 1e-9);
        assertEquals(0.875, result.averageFieldCount(), 1e-9);
        for (String name : List.of("X", "YImpl", "AKt")) {
            assertEquals(0, result.classes().get(name).inheritanceDepth(), name);
        }
        for (String name : List.of("Point", "P1", "P2", "P3", "P4")) {
            assertEquals(1, result.classes().get(name).inheritanceDepth(), name);
        }
        result.classes().forEach((name, metrics) -> assertEquals(name.equals("AKt") ? 0 : 1, metrics.fieldCount(), name));
    }

    private static TypeInfo type(String name, String parent, int fields) {
        return new TypeInfo(name, ACC_PUBLIC, parent, List.of(), List.of(), fields, AbcMetrics.ZERO);
    }

    private static Map<String, TypeInfo> types(TypeInfo... types) {
        return Stream.of(types).collect(Collectors.toMap(TypeInfo::name, type -> type));
    }

    private record RecordFixture(int x, int y) {
    }

    private enum EnumFixture { FIRST, SECOND }

    private static class FieldsFixture {
        int instance;
        static long shared;
        final String text = "constant";

        class InnerFixture {
            int own;

            int read() {
                return instance + own;
            }
        }
    }
}
