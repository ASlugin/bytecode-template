package org.example;

import org.example.analysis.HierarchyAnalyzer;
import org.example.analysis.JarAnalyzer;
import org.example.analysis.JarAnalyzer.AsmMode;
import org.example.report.AnalysisReport;
import org.example.report.ReportWriter;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;

public class Main {

    private static final String USAGE = """
            Usage: bytecode-template [--asm=tree|visitor] <input.jar> <report.json>
                   bytecode-template --help

            Arguments:
              input.jar    Path to the input JAR file.
              report.json  Path to the output JSON report (must differ from input).

            Options:
              --asm=tree     Read classes using ASM's tree API (default).
              --asm=visitor  Read classes using ASM visitors.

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

        Arguments arguments;
        try {
            arguments = parseArgs(args);
        } catch (InvalidPathException e) {
            return argumentError("Invalid path: " + e.getMessage(), err);
        } catch (IllegalArgumentException e) {
            return argumentError(e.getMessage(), err);
        }

        try {
            Path input = arguments.input().toAbsolutePath().normalize();
            Path output = arguments.output().toAbsolutePath().normalize();
            int filesStatus = checkInputAndOutputFiles(input, output, err);
            if (filesStatus != 0)
                return filesStatus;

            JarAnalyzer.JarAnalysis result = new JarAnalyzer().analyze(input, arguments.mode());
            var hierarchy = new HierarchyAnalyzer().analyze(result.types());
            var report = AnalysisReport.from(input, result, hierarchy);

            var writer = new ReportWriter();
            writer.write(output, report);
            writer.printSummary(out, output, report);
            return 0;

        } catch (IOException | SecurityException e) {
            err.println("Error: " + e.getMessage());
            return 1;
        }
    }

    private static Arguments parseArgs(String[] args) {
        var paths = new ArrayList<String>(2);
        AsmMode mode = null;
        for (String arg : args) {
            if (arg.isBlank()) {
                throw new IllegalArgumentException("Paths must not be blank.");
            }
            if (arg.startsWith("--asm=")) {
                if (mode != null) {
                    throw new IllegalArgumentException("--asm can only be specified once.");
                }
                mode = switch (arg) {
                    case "--asm=tree" -> AsmMode.TREE;
                    case "--asm=visitor" -> AsmMode.VISITOR;
                    default -> throw new IllegalArgumentException("Invalid ASM mode: " + arg
                            + ". Use --asm=tree or --asm=visitor.");
                };
            } else if (arg.startsWith("-")) {
                throw new IllegalArgumentException("Unknown option: " + arg + ". Use --help on its own.");
            } else {
                paths.add(arg);
            }
        }
        if (paths.size() != 2) {
            throw new IllegalArgumentException("Expected two positional arguments: input JAR and output JSON.");
        }
        return new Arguments(
            Path.of(paths.get(0)),
            Path.of(paths.get(1)),
            mode == null ? AsmMode.TREE : mode
        );
    }

    private record Arguments(
        Path input,
        Path output,
        AsmMode mode
    ) { }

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
