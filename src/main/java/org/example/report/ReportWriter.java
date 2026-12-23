package org.example.report;

import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public class ReportWriter {

    public void write(Path output, AnalysisReport report) throws IOException {
        Path target = output.toAbsolutePath().normalize();
        try {
            Files.createDirectories(target.getParent());
            try (var writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
                new JsonMapper().writerWithDefaultPrettyPrinter()
                    .writeValue(writer, report);
            }
        } catch (IOException e) {
            throw new IOException("Cannot write JSON report '" + target + "': " + e.getMessage(), e);
        }
    }

    public void printSummary(PrintStream out, Path output, AnalysisReport report) {
        var counts = report.counts();
        var metrics = report.project();
        out.println("Input JAR: " + report.input());
        out.println("Class entries: " + counts.classEntries());
        out.println("Classes: " + counts.classes());
        out.println("Interfaces: " + counts.interfaces());
        out.println("Ignored metadata: " + counts.ignoredMetadata());
        out.println("Maximum inheritance depth: " + metrics.maxInheritanceDepth());
        out.println("Average inheritance depth: " + average(metrics.averageInheritanceDepth()));
        out.println("Average overridden methods: " + average(metrics.averageOverriddenMethods()));
        out.println("Average field count: " + average(metrics.averageFieldCount()));
        var abc = metrics.abc();
        out.printf(Locale.ROOT, "ABC: A=%d, B=%d, C=%d, value=%.10f%n", abc.a(), abc.b(), abc.c(), abc.value());
        out.println("JSON report: " + output.toAbsolutePath().normalize());
    }

    private static String average(Double value) {
        return value == null ? "n/a (no classes)" : value.toString();
    }
}
