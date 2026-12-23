package org.example.analysis;

import org.example.analysis.JarAnalyzer.AsmMode;
import org.example.model.AbcMetrics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassWriter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

class JarAnalyzerTest {
    @TempDir
    Path tempDir;

    private final JarAnalyzer analyzer = new JarAnalyzer();

    @ParameterizedTest
    @ValueSource(strings = {"sample.jar", "fescar.jar", "guava.jar"})
    void visitorProducesSameAnalysisAsTree(String fileName) throws IOException {
        Path jar = Path.of("src/main/resources", fileName);
        var tree = analyzer.analyze(jar, AsmMode.TREE);
        var visitor = analyzer.analyze(jar, AsmMode.VISITOR);

        assertEquals(tree.classEntries(), visitor.classEntries());
        assertEquals(tree.ignoredMetadata(), visitor.ignoredMetadata());
        assertEquals(tree.abc(), visitor.abc());
        assertEquals(tree.types().keySet(), visitor.types().keySet());
        tree.types().forEach((name, type) -> assertEquals(type, visitor.types().get(name), name));
    }

    @Test
    void sampleMatchesIndependentAbcReferenceForProjectAndEachClass() throws IOException {
        var result = analyzer.analyze(Path.of("src/main/resources/sample.jar"));

        assertEquals(10, result.classEntries());
        assertEquals(8, result.classCount());
        assertEquals(2, result.interfaceCount());
        assertEquals(0, result.ignoredMetadata());
        assertEquals(new AbcMetrics(6, 35, 7), result.abc());
        assertEquals(Math.sqrt(1310), result.abc().value(), 1e-9);
        var expected = Map.of(
                "X", new AbcMetrics(0, 1, 0), "YImpl", new AbcMetrics(0, 1, 0),
                "Point", new AbcMetrics(0, 1, 0), "AKt", new AbcMetrics(6, 20, 7),
                "P1", new AbcMetrics(0, 3, 0), "P2", new AbcMetrics(0, 3, 0),
                "P3", new AbcMetrics(0, 3, 0), "P4", new AbcMetrics(0, 3, 0));
        expected.forEach((name, abc) -> assertEquals(abc, result.types().get(name).abc(), name));
        assertEquals(AbcMetrics.ZERO, result.types().get("Y").abc());
        assertEquals(AbcMetrics.ZERO, result.types().get("Abstract").abc());
    }

    @Test
    void readsDeepPathsAndInternalNamesIncludesInterfaceAbcAndSkipsExcludedEntries() throws IOException {
        byte[] nestedJar = jarBytes(Map.of("Hidden.class", typeBytes("Hidden", ACC_PUBLIC, false)));
        Path jar = writeJar("paths.jar", Map.of(
                "project/target/test-classes/wrong/path.class", typeBytes("actual/Root", ACC_PUBLIC, true),
                "other/Interface.class", typeBytes("actual/Interface", ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, true),
                "deep/module-info.class", typeBytes("module-info", ACC_MODULE, false),
                "deep/package-info.class", typeBytes("actual/package-info", ACC_INTERFACE | ACC_ABSTRACT, false),
                "META-INF/versions/99/Root.class", new byte[]{0},
                "lib/dependency.jar", nestedJar,
                "directory/", new byte[0],
                "resource.txt", new byte[]{1, 2, 3}));

        var result = analyzer.analyze(jar);

        assertEquals(4, result.classEntries());
        assertEquals(2, result.ignoredMetadata());
        assertEquals(1, result.classCount());
        assertEquals(1, result.interfaceCount());
        assertEquals(new AbcMetrics(2, 2, 0), result.abc());
        assertEquals(2, result.types().size());
        assertEquals("actual/Root", result.types().get("actual/Root").name());
        assertTrue(result.types().get("actual/Interface").isInterface());
    }

    @Test
    void handlesEmptyJarAndJarContainingOnlyInterfaces() throws IOException {
        var empty = analyzer.analyze(writeJar("empty.jar", Map.of()));
        assertEquals(0, empty.classCount());
        assertEquals(0, empty.interfaceCount());
        assertEquals(0, empty.classEntries());
        assertEquals(AbcMetrics.ZERO, empty.abc());

        var interfaces = analyzer.analyze(writeJar("interfaces.jar", Map.of(
                "Api.class", typeBytes("Api", ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, true))));
        assertEquals(0, interfaces.classCount());
        assertEquals(1, interfaces.interfaceCount());
        assertEquals(new AbcMetrics(1, 1, 0), interfaces.abc());
    }

    @Test
    void rejectsDuplicateInternalNamesInsteadOfDoubleCounting() throws IOException {
        byte[] type = typeBytes("duplicate/Type", ACC_PUBLIC, true);
        Path jar = writeJar("duplicates.jar", Map.of("one.class", type, "other/path.class", type));

        var error = assertThrows(IOException.class, () -> analyzer.analyze(jar));

        assertTrue(error.getMessage().contains("Duplicate type 'duplicate/Type'"));
        assertTrue(error.getMessage().contains("entry '"));
    }

    @Test
    void rejectsDamagedJarAndClassWithEntryContext() throws IOException {
        Path brokenJar = tempDir.resolve("broken.jar");
        Files.writeString(brokenJar, "not a ZIP archive");
        assertThrows(IOException.class, () -> analyzer.analyze(brokenJar));

        Path brokenClass = writeJar("broken-class.jar", Map.of("deep/Broken.class", new byte[]{0, 1, 2}));
        var error = assertThrows(IOException.class, () -> analyzer.analyze(brokenClass));
        assertTrue(error.getMessage().contains("deep/Broken.class"));
        assertTrue(error.getMessage().contains("Invalid class-file header"));
    }

    @Test
    void reportsUnsupportedClassVersionWithEntryContext() throws IOException {
        byte[] future = typeBytes("Future", ACC_PUBLIC, false);
        future[6] = 0;
        future[7] = 66; // Java 22, outside the fixed ASM 9.5 contract.
        Path jar = writeJar("future.jar", Map.of("deep/Future.class", future));

        var error = assertThrows(IOException.class, () -> analyzer.analyze(jar));

        assertTrue(error.getMessage().contains("deep/Future.class"));
        assertTrue(error.getMessage().contains("Unsupported class file major version 66"));
    }

    private Path writeJar(String name, Map<String, byte[]> entries) throws IOException {
        return Files.write(tempDir.resolve(name), jarBytes(entries));
    }

    private static byte[] jarBytes(Map<String, byte[]> entries) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var jar = new JarOutputStream(bytes)) {
            for (var entry : entries.entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey()));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static byte[] typeBytes(String name, int access, boolean withCode) {
        var writer = new ClassWriter(0);
        writer.visit(V21, access, name, null, (access & ACC_MODULE) != 0 ? null : "java/lang/Object", null);
        if (withCode) {
            var method = writer.visitMethod(ACC_PUBLIC | ACC_STATIC, "work", "()V", null, null);
            method.visitCode();
            method.visitInsn(ICONST_0);
            method.visitVarInsn(ISTORE, 0);
            method.visitMethodInsn(INVOKESTATIC, "external/Missing", "call", "()V", false);
            method.visitInsn(RETURN);
            method.visitMaxs(1, 1);
            method.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }
}
