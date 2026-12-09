package org.example.analysis;

import org.example.model.AbcMetrics;
import org.example.model.TypeInfo;
import org.example.model.TypeInfo.MethodInfo;
import org.example.model.TypeInfo.MethodSignature;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;

import static org.objectweb.asm.Opcodes.ACC_BRIDGE;

public class JarAnalyzer {

    public Result analyze(Path input) throws IOException {
        var types = new LinkedHashMap<String, TypeInfo>();
        var calculator = new AbcCalculator();
        AbcMetrics abc = AbcMetrics.ZERO;
        int classEntries = 0;
        int ignoredMetadata = 0;

        try (var jar = new JarFile(input.toFile())) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(".class")
                        || entry.getName().startsWith("META-INF/versions/")) {
                    continue;
                }
                classEntries++;
                ClassNode node;
                try (var bytes = jar.getInputStream(entry)) {
                    byte[] bytecode = bytes.readAllBytes();
                    if (bytecode.length < 8 || bytecode[0] != (byte) 0xCA || bytecode[1] != (byte) 0xFE
                            || bytecode[2] != (byte) 0xBA || bytecode[3] != (byte) 0xBE) {
                        throw new IOException("Invalid class-file header");
                    }
                    node = new ClassNode();
                    new ClassReader(bytecode).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    if (node.name == null || node.name.isEmpty()) {
                        throw new IOException("Missing internal type name");
                    }
                } catch (IOException | RuntimeException e) {
                    throw new IOException("Cannot read class entry '" + entry.getName() + "': " + e.getMessage(), e);
                }

                if (node.name.equals("module-info") || node.name.equals("package-info")
                        || node.name.endsWith("/package-info")) {
                    ignoredMetadata++;
                    continue;
                }

                var type = new TypeInfo(node.name, node.access, node.superName, node.interfaces,
                        readMethods(node), node.fields.size(), calculator.calculate(node));
                if (types.putIfAbsent(type.name(), type) != null) {
                    throw new IOException("Duplicate type '" + type.name() + "' in entry '" + entry.getName() + "'");
                }
                abc = abc.plus(type.abc());
            }
        } catch (IOException e) {
            throw new IOException("Cannot read JAR '" + input + "': " + e.getMessage(), e);
        }
        return new Result(types, classEntries, ignoredMetadata, abc);
    }

    private static List<MethodInfo> readMethods(ClassNode type) {
        var methods = new ArrayList<MethodInfo>();
        for (var method : type.methods) {

            var bridgeCalls = new ArrayList<MethodSignature>();
            if ((method.access & ACC_BRIDGE) != 0) {

                for (var instruction : method.instructions) {

                    if (instruction instanceof MethodInsnNode call && type.name.equals(call.owner)) {
                        var target = new MethodSignature(call.name, call.desc);
                        if (!bridgeCalls.contains(target)) {
                            bridgeCalls.add(target);
                        }
                    }
                }
            }
            methods.add(new MethodInfo(method.name, method.desc, method.access, bridgeCalls));
        }
        return methods;
    }

    public record Result(
        Map<String, TypeInfo> types,
        int classEntries,
        int ignoredMetadata,
        AbcMetrics abc
    ) {

        public Result {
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
