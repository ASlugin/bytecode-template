package org.example.analysis;

import org.example.model.AbcMetrics;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import static org.objectweb.asm.Opcodes.*;

public class AbcCalculator {

    public static AbcMetrics calculate(ClassNode type) {
        long a = 0;
        long b = 0;
        long c = 0;
        for (MethodNode method : type.methods) {
            for (AbstractInsnNode instruction : method.instructions) {
                switch (instruction.getOpcode()) {
                    case ISTORE, LSTORE, FSTORE, DSTORE, ASTORE -> a++;
                    case INVOKEVIRTUAL, INVOKESTATIC, INVOKESPECIAL, INVOKEINTERFACE, INVOKEDYNAMIC -> b++;
                    case IFEQ, IFNE, IFLT, IFGE, IFGT, IFLE,
                         IF_ICMPEQ, IF_ICMPNE, IF_ICMPLT, IF_ICMPGE, IF_ICMPGT, IF_ICMPLE,
                         IF_ACMPEQ, IF_ACMPNE, IFNULL, IFNONNULL, TABLESWITCH, LOOKUPSWITCH -> c++;
                    default -> {
                        // IINC
                        // field/array writes
                        // unconditional jumps and pseudo-instructions
                    }
                }
            }
        }
        return new AbcMetrics(a, b, c);
    }
}
