package org.example.report;

import com.fasterxml.jackson.databind.json.JsonMapper;
import org.example.analysis.HierarchyAnalyzer;
import org.example.analysis.JarAnalyzer;
import org.example.model.AbcMetrics;
import org.example.model.TypeInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

class AnalysisReportTest {
    @TempDir
    Path tempDir;

    @Test
    void sampleReportContainsCompleteMetricsAndStableSortedTypes() throws IOException {
        Path input = Path.of("src/main/resources/sample.jar");
        var jar = new JarAnalyzer().analyze(input);
        var report = AnalysisReport.from(input, jar, new HierarchyAnalyzer().analyze(jar.types()));
        var writer = new ReportWriter();
        Path output = tempDir.resolve("nested/report.json");
        writer.write(output, report);
        Path repeated = tempDir.resolve("repeat.json");
        writer.write(repeated, report);
        assertArrayEquals(Files.readAllBytes(output), Files.readAllBytes(repeated));

        var json = new JsonMapper().readTree(output.toFile());
        assertEquals(1, json.get("schemaVersion").intValue());
        assertEquals(input.toAbsolutePath().normalize().toString(), json.get("input").textValue());
        assertEquals(10, json.at("/counts/classEntries").intValue());
        assertEquals(8, json.at("/counts/classes").intValue());
        assertEquals(2, json.at("/counts/interfaces").intValue());
        assertEquals(0, json.at("/counts/ignoredMetadata").intValue());
        assertEquals(1, json.at("/project/maxInheritanceDepth").intValue());
        assertEquals(0.625, json.at("/project/averageInheritanceDepth").doubleValue(), 1e-9);
        assertEquals(0.75, json.at("/project/averageOverriddenMethods").doubleValue(), 1e-9);
        assertEquals(0.875, json.at("/project/averageFieldCount").doubleValue(), 1e-9);
        assertEquals(6, json.at("/project/abc/a").longValue());
        assertEquals(35, json.at("/project/abc/b").longValue());
        assertEquals(7, json.at("/project/abc/c").longValue());
        assertEquals(Math.sqrt(1310), json.at("/project/abc/value").doubleValue(), 1e-9);
        assertEquals(10, json.get("types").size());
        assertEquals(report.types().stream().map(AnalysisReport.TypeMetrics::name).sorted().toList(),
                report.types().stream().map(AnalysisReport.TypeMetrics::name).toList());
        var point = report.types().stream().filter(type -> type.name().equals("Point")).findFirst().orElseThrow();
        assertEquals(1, point.inheritanceDepth());
        assertEquals(1, point.overriddenMethods());
        assertEquals(1, point.fieldCount());
        var api = json.get("types").findValues("kind");
        assertEquals(2, api.stream().filter(kind -> kind.asText().equals("interface")).count());
        for (var type : json.get("types")) {
            if (type.get("kind").asText().equals("interface")) {
                assertTrue(type.has("inheritanceDepth") && type.get("inheritanceDepth").isNull());
                assertTrue(type.has("overriddenMethods") && type.get("overriddenMethods").isNull());
            }
        }
    }

    @Test
    void zeroClassReportsRetainNullAveragesAndIncludeInterfaceAbc() throws IOException {
        var api = new TypeInfo("p/Api", ACC_PUBLIC | ACC_INTERFACE, "java/lang/Object",
                List.of(), List.of(), 3, new AbcMetrics(0, 1, 0));
        for (var types : List.of(Map.<String, TypeInfo>of(), Map.of(api.name(), api))) {
            var abc = types.isEmpty() ? AbcMetrics.ZERO : api.abc();
            var jar = new JarAnalyzer.JarAnalysis(types, types.size(), 0, abc);
            var report = AnalysisReport.from(Path.of("empty-or-interface.jar"), jar,
                    new HierarchyAnalyzer().analyze(types));
            Path output = tempDir.resolve("report.json");
            new ReportWriter().write(output, report);
            var json = new JsonMapper().readTree(output.toFile());

            assertEquals(0, json.at("/counts/classes").intValue());
            assertEquals(0, json.at("/project/maxInheritanceDepth").intValue());
            for (String average : List.of("averageInheritanceDepth", "averageFieldCount", "averageOverriddenMethods")) {
                assertTrue(json.get("project").has(average));
                assertTrue(json.get("project").get(average).isNull());
            }
            assertEquals(abc.b(), json.at("/project/abc/b").longValue());
            if (!types.isEmpty()) {
                assertEquals(3, json.at("/types/0/fieldCount").intValue());
                assertTrue(json.at("/types/0/inheritanceDepth").isNull());
                assertTrue(json.at("/types/0/overriddenMethods").isNull());
            }
        }
    }

    @Test
    void namesAndKindsFollowReportContractForEveryTypeCategory() throws IOException {
        var flags = Map.of("class", ACC_PUBLIC, "enum", ACC_ENUM, "record", ACC_RECORD,
                "interface", ACC_INTERFACE, "annotation", ACC_INTERFACE | ACC_ANNOTATION);
        var types = flags.entrySet().stream().map(entry -> new TypeInfo("p/" + entry.getKey() + "$Nested",
                entry.getValue(), "java/lang/Object", List.of(), List.of(), 0, AbcMetrics.ZERO))
                .collect(Collectors.toMap(TypeInfo::name, type -> type));
        var jar = new JarAnalyzer.JarAnalysis(types, 5, 0, AbcMetrics.ZERO);
        var report = AnalysisReport.from(Path.of("types.jar"), jar, new HierarchyAnalyzer().analyze(types));

        assertEquals(3, report.counts().classes());
        assertEquals(2, report.counts().interfaces());
        report.types().forEach(type -> assertEquals("p." + type.kind() + "$Nested", type.name()));
    }
}
