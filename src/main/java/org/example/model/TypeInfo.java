package org.example.model;

import java.util.List;

import static org.objectweb.asm.Opcodes.ACC_INTERFACE;

/** Compact class-file data; instruction trees are not retained after reading a type. */
public record TypeInfo(String name, int access, String superName, List<String> interfaces,
                       List<MethodInfo> methods, int fieldCount, AbcMetrics abc) {
    public TypeInfo {
        interfaces = List.copyOf(interfaces);
        methods = List.copyOf(methods);
    }

    public boolean isInterface() {
        return (access & ACC_INTERFACE) != 0;
    }

    public record MethodInfo(String name, String descriptor, int access, List<MethodSignature> bridgeCalls) {
        public MethodInfo {
            bridgeCalls = List.copyOf(bridgeCalls);
        }
    }

    public record MethodSignature(String name, String descriptor) {
    }
}
