package org.example;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MainTest {
    @TempDir
    Path tempDir;

    @Test
    void explicitAsmModesProduceSameReportAsDefault() throws IOException {
        String input = "src/main/resources/sample.jar";
        Path defaultReport = tempDir.resolve("default.json");
        Path treeReport = tempDir.resolve("tree.json");
        Path visitorReport = tempDir.resolve("visitor.json");
        var errors = new ByteArrayOutputStream();
        try (var out = new PrintStream(new ByteArrayOutputStream()); var err = new PrintStream(errors)) {
            assertEquals(0, Main.run(new String[]{input, defaultReport.toString()}, out, err), errors::toString);
            assertEquals(0, Main.run(new String[]{"--asm=tree", input, treeReport.toString()}, out, err),
                    errors::toString);
            assertEquals(0, Main.run(new String[]{input, visitorReport.toString(), "--asm=visitor"}, out, err),
                    errors::toString);
        }

        byte[] expected = Files.readAllBytes(defaultReport);
        assertArrayEquals(expected, Files.readAllBytes(treeReport));
        assertArrayEquals(expected, Files.readAllBytes(visitorReport));
    }

    @ParameterizedTest
    @ValueSource(strings = {"--asm=unknown", "--asm="})
    void rejectsInvalidAsmMode(String flag) {
        Path report = tempDir.resolve("report.json");
        var errors = new ByteArrayOutputStream();
        try (var out = new PrintStream(new ByteArrayOutputStream()); var err = new PrintStream(errors)) {
            assertEquals(2, Main.run(new String[]{flag, "src/main/resources/sample.jar", report.toString()}, out, err));
        }
        assertTrue(errors.toString().contains("Invalid ASM mode"));
        assertFalse(Files.exists(report));
    }
}
