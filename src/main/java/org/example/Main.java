package org.example;

import org.example.analysis.HierarchyAnalyzer;
import org.example.analysis.JarAnalyzer;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;

public final class Main {
    private static final String USAGE = """
            Usage: bytecode-template <input.jar> <report.json>
                   bytecode-template --help

            Arguments:
              input.jar    Path to the input JAR file.
              report.json  Path to the output JSON report (must differ from input).

            Exit codes: 0 = success/help, 2 = invalid arguments, 1 = read/analysis/write error.
            Stage 4: all metrics are computed; JSON report generation is not implemented yet.
            """;

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length == 1 && "--help".equals(args[0])) {
            out.print(USAGE);
            return 0;
        }
        if (args.length != 2) {
            return argumentError("Expected two positional arguments: input JAR and output JSON.", err);
        }
        for (String arg : args) {
            if (arg.isBlank()) {
                return argumentError("Paths must not be blank.", err);
            }
            if (arg.startsWith("-")) {
                return argumentError("Unknown option: " + arg + ". Use --help on its own.", err);
            }
        }

        try {
            Path input = Path.of(args[0]).toAbsolutePath().normalize();
            Path output = Path.of(args[1]).toAbsolutePath().normalize();
            if (input.equals(output)) {
                return argumentError("Input JAR and output JSON must be different files.", err);
            }
            if (!Files.isRegularFile(input) || !Files.isReadable(input)) {
                err.println("Error: input JAR is not a readable regular file: " + input);
                return 1;
            }
            if (Files.exists(output)) {
                if (Files.isSameFile(input, output)) {
                    return argumentError("Input JAR and output JSON must be different files.", err);
                }
                if (!Files.isRegularFile(output) || !Files.isWritable(output)) {
                    err.println("Error: output JSON is not a writable regular file: " + output);
                    return 1;
                }
            }

            var result = new JarAnalyzer().analyze(input);
            var hierarchy = new HierarchyAnalyzer().analyze(result.types());
            out.println("Stage 4: all metrics (JSON report pending).");
            out.println("Class entries: " + result.classEntries());
            out.println("Classes: " + result.classCount());
            out.println("Interfaces: " + result.interfaceCount());
            out.println("Ignored metadata: " + result.ignoredMetadata());
            out.printf(Locale.ROOT, "ABC: A=%d, B=%d, C=%d, value=%.10f%n",
                    result.abc().a(), result.abc().b(), result.abc().c(), result.abc().value());
            out.println("Maximum inheritance depth: " + hierarchy.maxInheritanceDepth());
            out.println("Average inheritance depth: " + hierarchy.averageInheritanceDepth());
            out.println("Average field count: " + hierarchy.averageFieldCount());
            out.println("Average overridden methods: " + hierarchy.averageOverriddenMethods());
            err.println("JSON report generation is not implemented yet. No report was written.");
            return 1;
        } catch (InvalidPathException e) {
            return argumentError("Invalid path: " + e.getMessage(), err);
        } catch (IOException | SecurityException e) {
            err.println("Error: cannot read input JAR or access output path: " + e.getMessage());
            return 1;
        }
    }

    private static int argumentError(String message, PrintStream err) {
        err.println("Error: " + message);
        err.print(USAGE);
        return 2;
    }
}
