package org.example.visitor;

import org.example.model.AbcMetrics;
import org.example.model.TypeInfo;
import org.example.model.TypeInfo.MethodInfo;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;

import java.util.ArrayList;
import java.util.List;

import static org.objectweb.asm.Opcodes.ASM9;

public class ClassMetricsVisitor extends ClassVisitor {

    private String className;
    private int classAccess;
    private String superName;
    private List<String> interfaces = List.of();
    private final List<MethodInfo> methods = new ArrayList<>();
    private int fieldCount;
    private AbcMetrics abc = AbcMetrics.ZERO;

    private ClassMetricsVisitor() {
        super(ASM9);
    }

    public static TypeInfo read(ClassReader reader, int readerFlags) {
        var visitor = new ClassMetricsVisitor();
        reader.accept(visitor, readerFlags);
        return visitor.toTypeInfo();
    }

    @Override
    public void visit(int version, int access, String name, String signature, String superName,
                      String[] interfaces) {
        this.className = name;
        this.classAccess = access;
        this.superName = superName;
        this.interfaces = interfaces == null ? List.of() : List.of(interfaces);
    }

    @Override
    public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
        fieldCount++;
        return null;
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                                     String[] exceptions) {
        return new MethodMetricsVisitor(className, access, name, descriptor, this::addMethod);
    }

    private void addMethod(MethodInfo method, AbcMetrics methodAbc) {
        methods.add(method);
        abc = abc.plus(methodAbc);
    }

    private TypeInfo toTypeInfo() {
        return new TypeInfo(
            className,
            classAccess,
            superName,
            interfaces,
            methods,
            fieldCount,
            abc
        );
    }
}
