package org.example;

import org.example.analysis.HierarchyAnalyzer;
import org.example.analysis.JarAnalyzer;
import org.example.report.AnalysisReport;
import org.example.report.ReportWriter;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public class Main {

    private static final String USAGE = """
            Usage: bytecode-template <input.jar> <report.json>
                   bytecode-template --help

            Arguments:
              input.jar    Path to the input JAR file.
              report.json  Path to the output JSON report (must differ from input).

            Exit codes: 0 = success/help, 2 = invalid arguments, 1 = read/analysis/write error.
            Analyzes bytecode without running or loading target classes.
            Creates missing output directories and writes a formatted UTF-8 JSON report.
            """;

    public static void main(String[] args) {
        System.exit(
            run(args, System.out, System.err)
        );
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length == 1 && "--help".equals(args[0])) {
            out.print(USAGE);
            return 0;
        }

        try {
            int argsStatus = checkArgs(args, err);
            if (argsStatus != 0) return argsStatus;

            Path input = Path.of(args[0]).toAbsolutePath().normalize();
            Path output = Path.of(args[1]).toAbsolutePath().normalize();
            int filesStatus = checkInputAndOutputFiles(input, output, err);
            if (filesStatus != 0) return filesStatus;

            var result = new JarAnalyzer().analyze(input);
            var hierarchy = new HierarchyAnalyzer().analyze(result.types());
            var report = AnalysisReport.from(input, result, hierarchy);

            var writer = new ReportWriter();
            writer.write(output, report);
            writer.printSummary(out, output, report);
            return 0;

        } catch (InvalidPathException e) {
            return argumentError("Invalid path: " + e.getMessage(), err);
        } catch (IOException | SecurityException e) {
            err.println("Error: " + e.getMessage());
            return 1;
        }
    }

    private static int checkArgs(String[] args, PrintStream err) {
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
        return 0;
    }

    private static int checkInputAndOutputFiles(Path input, Path output, PrintStream err) throws IOException {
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
        return 0;
    }

    private static int argumentError(String message, PrintStream err) {
        err.println("Error: " + message);
        err.print(USAGE);
        return 2;
    }
}
