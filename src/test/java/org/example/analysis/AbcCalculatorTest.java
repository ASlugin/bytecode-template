package org.example.analysis;

import org.example.model.AbcMetrics;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.objectweb.asm.Opcodes.*;

class AbcCalculatorTest {
    private final AbcCalculator calculator = new AbcCalculator();

    @Test
    void countsOnlyTheFiveLocalStoresAsAssignments() {
        var type = new ClassNode();
        var method = new MethodNode();
        type.methods.add(method);
        for (int opcode : new int[]{ISTORE, LSTORE, FSTORE, DSTORE, ASTORE}) {
            method.instructions.add(new VarInsnNode(opcode, 0));
        }
        method.instructions.add(new IincInsnNode(0, 1));
        method.instructions.add(new FieldInsnNode(PUTFIELD, "Owner", "field", "I"));
        method.instructions.add(new FieldInsnNode(PUTSTATIC, "Owner", "field", "I"));
        for (int opcode : new int[]{IASTORE, LASTORE, FASTORE, DASTORE, AASTORE, BASTORE, CASTORE, SASTORE}) {
            method.instructions.add(new InsnNode(opcode));
        }
        var label = new LabelNode();
        method.instructions.add(new JumpInsnNode(GOTO, label));
        method.instructions.add(new JumpInsnNode(JSR, label));
        method.instructions.add(new VarInsnNode(RET, 0));
        method.instructions.add(label);
        method.instructions.add(new LineNumberNode(1, label));
        method.instructions.add(new FrameNode(F_SAME, 0, null, 0, null));

        assertEquals(new AbcMetrics(5, 0, 0), calculator.calculate(type));
    }

    @Test
    void countsAllFiveInvocationOpcodes() {
        var type = new ClassNode();
        var method = new MethodNode();
        type.methods.add(method);
        for (int opcode : new int[]{INVOKEVIRTUAL, INVOKESTATIC, INVOKESPECIAL, INVOKEINTERFACE}) {
            method.instructions.add(new MethodInsnNode(opcode, "Owner", "call", "()V", opcode == INVOKEINTERFACE));
        }
        var bootstrap = new Handle(H_INVOKESTATIC, "Bootstrap", "bootstrap", "()V", false);
        method.instructions.add(new InvokeDynamicInsnNode("call", "()V", bootstrap));

        assertEquals(new AbcMetrics(0, 5, 0), calculator.calculate(type));
    }

    @Test
    void countsEveryConditionalJumpAndEachSwitchOnce() {
        var type = new ClassNode();
        var method = new MethodNode();
        type.methods.add(method);
        var target = new LabelNode();
        for (int opcode : new int[]{IFEQ, IFNE, IFLT, IFGE, IFGT, IFLE,
                IF_ICMPEQ, IF_ICMPNE, IF_ICMPLT, IF_ICMPGE, IF_ICMPGT, IF_ICMPLE,
                IF_ACMPEQ, IF_ACMPNE, IFNULL, IFNONNULL}) {
            method.instructions.add(new JumpInsnNode(opcode, target));
        }
        method.instructions.add(new TableSwitchInsnNode(0, 2, target, target, target, target));
        method.instructions.add(new LookupSwitchInsnNode(target, new int[]{0, 100, 1000},
                new LabelNode[]{target, target, target}));
        method.instructions.add(target);

        assertEquals(new AbcMetrics(0, 0, 18), calculator.calculate(type));
    }

    @Test
    void includesConstructorsInitializersAndPrivateStaticSyntheticBridgeBodies() {
        var type = new ClassNode();
        String[] names = {"<init>", "<clinit>", "privateMethod", "staticMethod", "syntheticMethod", "bridgeMethod"};
        int[] flags = {ACC_PUBLIC, ACC_STATIC, ACC_PRIVATE, ACC_STATIC, ACC_SYNTHETIC, ACC_BRIDGE | ACC_SYNTHETIC};
        for (int i = 0; i < names.length; i++) {
            var method = new MethodNode(flags[i], names[i], "()V", null, null);
            method.instructions.add(new MethodInsnNode(INVOKESTATIC, "Owner", "call", "()V", false));
            type.methods.add(method);
        }
        type.methods.add(new MethodNode(ACC_ABSTRACT, "abstractMethod", "()V", null, null));
        type.methods.add(new MethodNode(ACC_NATIVE, "nativeMethod", "()V", null, null));

        assertEquals(new AbcMetrics(0, 6, 0), calculator.calculate(type));
    }

    @Test
    void computesLengthAfterSummingComponentsWithoutIntegerSquareOverflow() {
        var project = new AbcMetrics(3, 0, 0).plus(new AbcMetrics(0, 4, 0));

        assertEquals(new AbcMetrics(3, 4, 0), project);
        assertEquals(5.0, project.value(), 1e-9);
        assertEquals(5_000_000_000.0, new AbcMetrics(3_000_000_000L, 4_000_000_000L, 0).value(), 1e-6);
    }
}
