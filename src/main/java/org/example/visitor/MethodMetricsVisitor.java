package org.example.visitor;

import org.example.model.AbcMetrics;
import org.example.model.TypeInfo.MethodInfo;
import org.example.model.TypeInfo.MethodSignature;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import static org.objectweb.asm.Opcodes.*;

public class MethodMetricsVisitor extends MethodVisitor {

    private final String className;
    private final int access;
    private final String name;
    private final String descriptor;
    private final BiConsumer<MethodInfo, AbcMetrics> onMethodEnd;
    private final List<MethodSignature> bridgeCalls = new ArrayList<>();
    private long assignments;
    private long calls;
    private long conditions;

    public MethodMetricsVisitor(String className, int access, String name, String descriptor,
                         BiConsumer<MethodInfo, AbcMetrics> onMethodEnd) {
        super(ASM9);
        this.className = className;
        this.access = access;
        this.name = name;
        this.descriptor = descriptor;
        this.onMethodEnd = onMethodEnd;
    }

    @Override
    public void visitVarInsn(int opcode, int varIndex) {
        if (opcode >= ISTORE && opcode <= ASTORE) {
            assignments++;
        }
    }

    @Override
    public void visitMethodInsn(int opcode, String owner, String targetName, String targetDescriptor,
                                boolean isInterface) {
        calls++;
        if ((access & ACC_BRIDGE) != 0 && owner.equals(className)) {
            var target = new MethodSignature(targetName, targetDescriptor);
            if (!bridgeCalls.contains(target)) {
                bridgeCalls.add(target);
            }
        }
    }

    @Override
    public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrapMethodHandle,
                                       Object... bootstrapMethodArguments) {
        calls++;
    }

    @Override
    public void visitJumpInsn(int opcode, Label label) {
        if ((opcode >= IFEQ && opcode <= IF_ACMPNE)
            || opcode == IFNULL
            || opcode == IFNONNULL
        ) {
            conditions++;
        }
    }

    @Override
    public void visitTableSwitchInsn(int min, int max, Label defaultLabel, Label... labels) {
        conditions++;
    }

    @Override
    public void visitLookupSwitchInsn(Label defaultLabel, int[] keys, Label[] labels) {
        conditions++;
    }

    @Override
    public void visitEnd() {
        onMethodEnd.accept(
            new MethodInfo(name, descriptor, access, bridgeCalls),
            new AbcMetrics(assignments, calls, conditions)
        );
    }
}
