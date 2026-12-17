package org.example.analysis;

import org.example.model.AbcMetrics;
import org.example.model.TypeInfo;
import org.example.model.TypeInfo.MethodInfo;
import org.example.model.TypeInfo.MethodSignature;
import org.example.visitor.ClassMetricsVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.objectweb.asm.Opcodes.ACC_BRIDGE;

public class JarAnalyzer {

    private static final int READER_FLAGS = ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES;
    private static final int CLASS_FILE_MAGIC = 0xCAFEBABE;

    public enum AsmMode {
        TREE, VISITOR
    }

    public JarAnalysis analyze(Path input) throws IOException {
        return analyze(input, AsmMode.TREE);
    }

    public JarAnalysis analyze(Path input, AsmMode mode) throws IOException {
        var types = new LinkedHashMap<String, TypeInfo>();
        AbcMetrics abc = AbcMetrics.ZERO;
        int classEntries = 0;
        int ignoredMetadata = 0;

        try (var jar = new JarFile(input.toFile())) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();

                if (entry.isDirectory()
                    || !entry.getName().endsWith(".class")
                    || entry.getName().startsWith("META-INF/versions/")
                ) {
                    continue;
                }

                classEntries++;
                TypeInfo type;
                try (var bytes = jar.getInputStream(entry)) {

                    byte[] bytecode = bytes.readAllBytes();
                    if (bytecode.length < 8 || ByteBuffer.wrap(bytecode).getInt() != CLASS_FILE_MAGIC) {
                        throw new IOException("Invalid class-file header");
                    }

                    type = readClass(new ClassReader(bytecode), mode);

                    if (type.name() == null || type.name().isEmpty()) {
                        throw new IOException("Missing internal type name");
                    }

                } catch (IOException | RuntimeException e) {
                    throw new IOException("Cannot read class entry '" + entry.getName() + "': " + e.getMessage(), e);
                }

                if (type.name().equals("module-info")
                    || type.name().equals("package-info")
                    || type.name().endsWith("/package-info")
                ) {
                    ignoredMetadata++;
                    continue;
                }

                if (types.putIfAbsent(type.name(), type) != null) {
                    throw new IOException("Duplicate type '" + type.name() + "' in entry '" + entry.getName() + "'");
                }

                abc = abc.plus(type.abc());
            }
        } catch (IOException e) {
            throw new IOException("Cannot read JAR '" + input + "': " + e.getMessage(), e);
        }
        return new JarAnalysis(types, classEntries, ignoredMetadata, abc);
    }

    private static TypeInfo readClass(ClassReader reader, AsmMode mode) {
        return switch (mode) {
            case TREE -> {
                var node = new ClassNode();
                reader.accept(node, READER_FLAGS);
                yield new TypeInfo(
                    node.name,
                    node.access,
                    node.superName,
                    node.interfaces,
                    readMethods(node),
                    node.fields.size(),
                    AbcCalculator.calculate(node)
                );
            }
            case VISITOR -> ClassMetricsVisitor.read(reader, READER_FLAGS);
        };
    }

    private static List<MethodInfo> readMethods(ClassNode type) {
        List<MethodInfo> methods = new ArrayList<>();
        for (MethodNode method : type.methods) {

            List<MethodSignature> bridgeCalls = new ArrayList<>();
            if ((method.access & ACC_BRIDGE) != 0) {

                for (AbstractInsnNode instruction : method.instructions) {

                    if (instruction instanceof MethodInsnNode call && type.name.equals(call.owner)) {
                        var target = new MethodSignature(call.name, call.desc);
                        if (!bridgeCalls.contains(target)) {
                            bridgeCalls.add(target);
                        }
                    }
                }
            }
            methods.add(
                new MethodInfo(
                    method.name,
                    method.desc,
                    method.access,
                    bridgeCalls
                )
            );
        }
        return methods;
    }

    public record JarAnalysis(
        Map<String, TypeInfo> types,
        int classEntries,
        int ignoredMetadata,
        AbcMetrics abc
    ) {

        public JarAnalysis {
            types = Map.copyOf(types);
        }

        public long classCount() {
            return types.values().stream()
                .filter(type -> !type.isInterface())
                .count();
        }

        public long interfaceCount() {
            return types.values().stream()
                .filter(TypeInfo::isInterface)
                .count();
        }
    }
}
