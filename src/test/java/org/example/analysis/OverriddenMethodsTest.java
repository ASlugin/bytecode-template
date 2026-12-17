package org.example.analysis;

import org.example.model.AbcMetrics;
import org.example.model.TypeInfo;
import org.example.model.TypeInfo.MethodInfo;
import org.example.model.TypeInfo.MethodSignature;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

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
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.objectweb.asm.Opcodes.*;

class OverriddenMethodsTest {
    @TempDir
    Path tempDir;

    private final HierarchyAnalyzer analyzer = new HierarchyAnalyzer();

    @ParameterizedTest(name = "{0}")
    @MethodSource("accessCases")
    void honorsAccessAndExcludedFlags(String description, int parentFlags, int childFlags,
                                      boolean samePackage, int expected) throws IOException {
        var parent = type("p/Parent", "java/lang/Object", List.of(), method("m", "()V", parentFlags));
        String childName = samePackage ? "p/Child" : "q/Child";
        var child = type(childName, parent.name(), List.of(), method("m", "()V", childFlags));

        var result = analyzer.analyze(types(parent, child));

        assertEquals(expected, result.classes().get(childName).overriddenMethods());
        assertEquals(expected / 2.0, result.averageOverriddenMethods(), 1e-9);
    }

    static Stream<Arguments> accessCases() {
        return Stream.of(
                arguments("public across packages", ACC_PUBLIC, ACC_PUBLIC, false, 1),
                arguments("protected across packages", ACC_PROTECTED, ACC_PUBLIC, false, 1),
                arguments("package-private same package", 0, ACC_PUBLIC, true, 1),
                arguments("package-private different packages", 0, ACC_PUBLIC, false, 0),
                arguments("private ancestor", ACC_PRIVATE, ACC_PUBLIC, true, 0),
                arguments("static ancestor", ACC_PUBLIC | ACC_STATIC, ACC_PUBLIC, true, 0),
                arguments("synthetic ancestor", ACC_PUBLIC | ACC_SYNTHETIC, ACC_PUBLIC, true, 0),
                arguments("bridge ancestor", ACC_PUBLIC | ACC_BRIDGE, ACC_PUBLIC, true, 0),
                arguments("final ancestor", ACC_PUBLIC | ACC_FINAL, ACC_PUBLIC, true, 0),
                arguments("private candidate", ACC_PUBLIC, ACC_PRIVATE, true, 0),
                arguments("static candidate", ACC_PUBLIC, ACC_PUBLIC | ACC_STATIC, true, 0),
                arguments("synthetic candidate", ACC_PUBLIC, ACC_PUBLIC | ACC_SYNTHETIC, true, 0),
                arguments("bridge candidate", ACC_PUBLIC, ACC_PUBLIC | ACC_BRIDGE, true, 0),
                arguments("final candidate", ACC_PUBLIC, ACC_PUBLIC | ACC_FINAL, true, 1),
                arguments("abstract declarations", ACC_PUBLIC | ACC_ABSTRACT, ACC_PUBLIC | ACC_ABSTRACT, false, 1),
                arguments("native candidate", ACC_PUBLIC, ACC_PUBLIC | ACC_NATIVE, false, 1),
                arguments("package-private candidate", 0, 0, true, 1));
    }

    @Test
    void searchesGrandparentsAndInterfacesOfParentsTransitively() throws IOException {
        var root = type("Root", "java/lang/Object", List.of(), method("base", "()V", ACC_PUBLIC));
        var api = api("Api", List.of(), method("fromApi", "()V", ACC_PUBLIC | ACC_ABSTRACT));
        var subApi = api("SubApi", List.of("Api"));
        var parent = type("Parent", "Root", List.of("SubApi"));
        var child = type("Child", "Parent", List.of(),
                method("base", "()V", ACC_PUBLIC), method("fromApi", "()V", ACC_PUBLIC));

        var result = analyzer.analyze(types(root, api, subApi, parent, child));

        assertEquals(2, result.classes().get("Child").overriddenMethods());
        assertEquals(0, result.classes().get("Parent").overriddenMethods());
        assertEquals(2.0 / 3, result.averageOverriddenMethods(), 1e-9);
    }

    @Test
    void countsOneOwnMethodOnceAcrossClassAndInterfaceDiamond() throws IOException {
        var declaration = method("m", "()V", ACC_PUBLIC);
        var rootApi = api("RootApi", List.of(), declaration);
        var left = api("Left", List.of("RootApi"));
        var right = api("Right", List.of("RootApi"), declaration);
        var parent = type("Parent", "java/lang/Object", List.of("Left", "Right"), declaration);
        var child = type("Child", "Parent", List.of("RootApi"), declaration);

        var result = analyzer.analyze(types(rootApi, left, right, parent, child));

        assertEquals(1, result.classes().get("Child").overriddenMethods());
        assertEquals(1, result.classes().get("Parent").overriddenMethods());
        assertEquals(1.0, result.averageOverriddenMethods(), 1e-9);
    }

    @Test
    void overloadsAndDifferentReturnDescriptorsWithoutBridgeAreNotOverrides() throws IOException {
        var parent = type("Parent", "java/lang/Object", List.of(),
                method("m", "(I)V", ACC_PUBLIC), method("value", "()Ljava/lang/Number;", ACC_PUBLIC));
        var child = type("Child", "Parent", List.of(),
                method("m", "(Ljava/lang/String;)V", ACC_PUBLIC),
                method("value", "()Ljava/lang/Integer;", ACC_PUBLIC));

        assertEquals(0, analyzer.analyze(types(parent, child)).classes().get("Child").overriddenMethods());
    }

    @Test
    void constructorsAndInitializersAreNeverOverrides() throws IOException {
        var constructor = method("<init>", "()V", ACC_PUBLIC);
        var initializer = method("<clinit>", "()V", ACC_STATIC);
        var parent = type("Parent", "java/lang/Object", List.of(), constructor, initializer);
        var child = type("Child", "Parent", List.of(), constructor, initializer);

        assertEquals(0, analyzer.analyze(types(parent, child)).classes().get("Child").overriddenMethods());
    }

    @Test
    void missingSuperclassStopsOnlyItsBranchAndObjectIsNotLoaded() throws IOException {
        var api = api("Api", List.of(), method("m", "()V", ACC_PUBLIC));
        var child = type("Child", "Missing", List.of("Api", "MissingApi"),
                method("m", "()V", ACC_PUBLIC), method("toString", "()Ljava/lang/String;", ACC_PUBLIC));

        var result = analyzer.analyze(types(api, child));

        assertEquals(1, result.classes().get("Child").overriddenMethods());
        assertEquals(0, result.classes().get("Child").inheritanceDepth());
    }

    @Test
    void interfaceSuperNameDoesNotBypassMissingClassAncestor() throws IOException {
        var object = type("java/lang/Object", null, List.of(), method("toString", "()Ljava/lang/String;", ACC_PUBLIC));
        var api = api("Api", List.of());
        var child = type("Child", "Missing", List.of("Api"), method("toString", "()Ljava/lang/String;", ACC_PUBLIC));

        assertEquals(0, analyzer.analyze(types(object, api, child)).classes().get("Child").overriddenMethods());
    }

    @Test
    void interfaceImplementationRequiresPublicOwnMethod() throws IOException {
        var api = api("Api", List.of(), method("m", "()V", ACC_PUBLIC | ACC_ABSTRACT));
        for (int access : new int[]{0, ACC_PROTECTED, ACC_PRIVATE, ACC_PUBLIC}) {
            var child = type("Child", "java/lang/Object", List.of("Api"), method("m", "()V", access));
            assertEquals(access == ACC_PUBLIC ? 1 : 0,
                    analyzer.analyze(types(api, child)).classes().get("Child").overriddenMethods());
        }
    }

    @Test
    void packagePrivateUsesDeclaringPackagesEvenAcrossForeignIntermediateClass() throws IOException {
        var root = type("p/Root", "java/lang/Object", List.of(), method("m", "()V", 0));
        var middle = type("q/Middle", "p/Root", List.of());
        var samePackage = type("p/Child", "q/Middle", List.of(), method("m", "()V", ACC_PUBLIC));
        var otherPackage = type("q/Child", "q/Middle", List.of(), method("m", "()V", ACC_PUBLIC));

        var result = analyzer.analyze(types(root, middle, samePackage, otherPackage));

        assertEquals(1, result.classes().get("p/Child").overriddenMethods());
        assertEquals(0, result.classes().get("q/Child").overriddenMethods());
    }

    @Test
    void actualJavacCovariantAndGenericBridgesCountOnlyRealMethods() throws IOException {
        var jar = fixtureJar("NumberParent", "IntegerChild", "Converter", "StringConverter",
                "GenericParent", "GenericChild", "FurtherChild");
        var result = analyzer.analyze(jar.types());
        String prefix = fixturePrefix();

        for (String name : List.of("IntegerChild", "StringConverter", "GenericChild", "FurtherChild")) {
            assertEquals(1, result.classes().get(prefix + name).overriddenMethods(), name);
            assertTrue(jar.types().get(prefix + name).methods().stream().anyMatch(m -> (m.access() & ACC_BRIDGE) != 0));
        }
        assertFalse(jar.types().containsKey("java/lang/Number"));
        assertFalse(jar.types().containsKey("java/lang/Integer"));
        assertEquals(4.0 / 6, result.averageOverriddenMethods(), 1e-9);
    }

    @Test
    void bridgeToInheritedMethodDoesNotCreateOwnOverride() throws IOException {
        var jar = fixtureJar("Supplier", "StringSupplierParent", "InheritedSupplier");
        var child = jar.types().get(fixturePrefix() + "InheritedSupplier");

        assertTrue(child.methods().stream().anyMatch(method -> (method.access() & ACC_BRIDGE) != 0));
        assertEquals(0, analyzer.analyze(jar.types()).classes().get(child.name()).overriddenMethods());
    }

    @Test
    void resolvesLocalBridgeChainAndCountsTargetOnceForSeveralAliases() throws IOException {
        var api = api("Api", List.of(), method("convert", "(Ljava/lang/Object;)Ljava/lang/Object;", ACC_PUBLIC));
        var other = api("Other", List.of(), method("convert", "(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;", ACC_PUBLIC));
        var real = method("convert", "(Ljava/lang/String;)Ljava/lang/String;", ACC_PUBLIC);
        var intermediate = new MethodInfo("convert", "(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;",
                ACC_PUBLIC | ACC_BRIDGE | ACC_SYNTHETIC, List.of(new MethodSignature(real.name(), real.descriptor())));
        var bridge = new MethodInfo("convert", "(Ljava/lang/Object;)Ljava/lang/Object;",
                ACC_PUBLIC | ACC_BRIDGE | ACC_SYNTHETIC,
                List.of(new MethodSignature(intermediate.name(), intermediate.descriptor())));
        var child = type("Child", "java/lang/Object", List.of("Api", "Other"), real, intermediate, bridge);

        assertEquals(1, analyzer.analyze(types(api, other, child)).classes().get("Child").overriddenMethods());
    }

    @Test
    void unresolvedBridgeCannotLinkToAbsentOrAmbiguousOwnTarget() throws IOException {
        var api = api("Api", List.of(), method("get", "()Ljava/lang/Object;", ACC_PUBLIC));
        var real = method("get", "()Ljava/lang/String;", ACC_PUBLIC);
        var realSignature = new MethodSignature(real.name(), real.descriptor());
        var missing = new MethodSignature("get", "()Ljava/lang/CharSequence;");
        for (var calls : List.of(List.of(missing), List.of(realSignature, missing))) {
            var bridge = new MethodInfo("get", "()Ljava/lang/Object;", ACC_PUBLIC | ACC_BRIDGE | ACC_SYNTHETIC, calls);
            var child = type("Child", "java/lang/Object", List.of("Api"), real, bridge);
            assertEquals(0, analyzer.analyze(types(api, child)).classes().get("Child").overriddenMethods());
        }
    }

    @Test
    void rejectsInterfaceCyclesIncludingJarWithoutClasses() {
        var first = api("First", List.of("Second"));
        var second = api("Second", List.of("First"));

        var error = assertThrows(IOException.class, () -> analyzer.analyze(types(first, second)));

        assertTrue(error.getMessage().contains("Cycle in interface hierarchy"));
    }

    @Test
    void sampleMatchesCompleteIndependentReference() throws IOException {
        var jar = new JarAnalyzer().analyze(Path.of("src/main/resources/sample.jar"));
        var result = analyzer.analyze(jar.types());

        assertEquals(1, result.maxInheritanceDepth());
        assertEquals(0.625, result.averageInheritanceDepth(), 1e-9);
        assertEquals(0.875, result.averageFieldCount(), 1e-9);
        assertEquals(0.75, result.averageOverriddenMethods(), 1e-9);
        assertEquals(new AbcMetrics(6, 35, 7), jar.abc());
        assertEquals(Math.sqrt(1310), jar.abc().value(), 1e-9);
        result.classes().forEach((name, metrics) -> assertEquals(
                name.equals("X") || name.equals("AKt") ? 0 : 1, metrics.overriddenMethods(), name));
    }

    private JarAnalyzer.JarAnalysis fixtureJar(String... names) throws IOException {
        Path path = tempDir.resolve("fixtures.jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(path))) {
            for (String name : names) {
                String resource = fixturePrefix() + name + ".class";
                try (var bytes = getClass().getResourceAsStream("/" + resource)) {
                    assertNotNull(bytes);
                    jar.putNextEntry(new JarEntry(resource));
                    bytes.transferTo(jar);
                    jar.closeEntry();
                }
            }
        }
        return new JarAnalyzer().analyze(path);
    }

    private static String fixturePrefix() {
        return "org/example/analysis/OverriddenMethodsTest$";
    }

    private static MethodInfo method(String name, String descriptor, int access) {
        return new MethodInfo(name, descriptor, access, List.of());
    }

    private static TypeInfo type(String name, String parent, List<String> interfaces, MethodInfo... methods) {
        return new TypeInfo(name, ACC_PUBLIC, parent, interfaces, List.of(methods), 0, AbcMetrics.ZERO);
    }

    private static TypeInfo api(String name, List<String> parents, MethodInfo... methods) {
        return new TypeInfo(name, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, "java/lang/Object",
                parents, List.of(methods), 0, AbcMetrics.ZERO);
    }

    private static Map<String, TypeInfo> types(TypeInfo... types) {
        return Stream.of(types).collect(Collectors.toMap(TypeInfo::name, type -> type));
    }

    private static class NumberParent {
        public Number value() { return 0; }
    }

    private static class IntegerChild extends NumberParent {
        @Override public Integer value() { return 1; }
    }

    private interface Converter<T> {
        T convert(T value);
    }

    private static class StringConverter implements Converter<String> {
        @Override public String convert(String value) { return value; }
    }

    private static class GenericParent<T> {
        public T convert(T value) { return value; }
    }

    private static class GenericChild extends GenericParent<String> {
        @Override public String convert(String value) { return value; }
    }

    private static class FurtherChild extends GenericChild {
        @Override public String convert(String value) { return value; }
    }

    private interface Supplier<T> {
        T get();
    }

    private static class StringSupplierParent {
        public String get() { return "value"; }
    }

    private static class InheritedSupplier extends StringSupplierParent implements Supplier<String> {
    }
}
