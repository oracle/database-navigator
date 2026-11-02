/*
 * Copyright 2026 Oracle and/or its affiliates
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.dbn.diagnostics;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.dbn.diagnostics.ParserDiagnosticsManager.writeObfuscatedFile;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeNoException;

public class ParserDiagnosticsManagerTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void writesNestedOutputWithSourceEncodingAndSupportsOverwrite() throws Exception {
        Path root = temporaryFolder.getRoot().toPath().toRealPath();
        String relativePath = "package_01/package_02/script_01.sql";
        writeObfuscatedFile(root.toFile(), relativePath, "Grüße", StandardCharsets.ISO_8859_1);
        Path output = root.resolve(relativePath);
        assertArrayEquals("Grüße".getBytes(StandardCharsets.ISO_8859_1), Files.readAllBytes(output));

        writeObfuscatedFile(root.toFile(), relativePath, "x", StandardCharsets.UTF_8);
        assertEquals("x", Files.readString(output));
    }

    @Test
    public void rejectsPathsOutsideSelectedRoot() throws Exception {
        Path parent = temporaryFolder.getRoot().toPath().toRealPath();
        Path root = Files.createDirectory(parent.resolve("export"));
        Path sentinel = parent.resolve("outside.sql");
        Files.writeString(sentinel, "original");

        assertThrows(IOException.class, () -> writeObfuscatedFile(root.toFile(), "../outside.sql", "changed", StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> writeObfuscatedFile(root.toFile(), sentinel.toString(), "changed", StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> writeObfuscatedFile(root.toFile(), ".", "changed", StandardCharsets.UTF_8));
        assertEquals("original", Files.readString(sentinel));
    }

    @Test
    public void rejectsExistingAndDanglingLinkedOutputFiles() throws Exception {
        Path root = temporaryFolder.getRoot().toPath().toRealPath();
        Path export = Files.createDirectory(root.resolve("export"));
        Path sentinel = root.resolve("sentinel.sql");
        Files.writeString(sentinel, "original");
        Path output = export.resolve("script_01.sql");
        link(output, sentinel);

        assertThrows(IOException.class, () -> writeObfuscatedFile(export.toFile(), "script_01.sql", "changed", StandardCharsets.UTF_8));
        assertEquals("original", Files.readString(sentinel));

        Files.delete(output);
        Path missing = root.resolve("missing.sql");
        link(output, missing);
        assertThrows(IOException.class, () -> writeObfuscatedFile(export.toFile(), "script_01.sql", "changed", StandardCharsets.UTF_8));
        assertFalse(Files.exists(missing));
    }

    @Test
    public void rejectsLinkedPackageDirectoryWithoutChangingOutsideFiles() throws Exception {
        Path root = temporaryFolder.getRoot().toPath().toRealPath();
        Path export = Files.createDirectory(root.resolve("export"));
        Path outside = Files.createDirectory(root.resolve("outside"));
        Path sentinel = outside.resolve("script_01.sql");
        Files.writeString(sentinel, "original");
        link(export.resolve("package_01"), outside);

        assertThrows(IOException.class, () -> writeObfuscatedFile(export.toFile(), "package_01/script_01.sql", "changed", StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> writeObfuscatedFile(export.toFile(), "package_01/nested/script_02.sql", "changed", StandardCharsets.UTF_8));
        assertEquals("original", Files.readString(sentinel));
        assertFalse(Files.exists(outside.resolve("nested")));
    }

    @Test
    public void rejectsLinkedExportRoot() throws Exception {
        Path root = temporaryFolder.getRoot().toPath().toRealPath();
        Path outside = Files.createDirectory(root.resolve("outside"));
        Path export = root.resolve("export");
        link(export, outside);

        assertThrows(IOException.class, () -> writeObfuscatedFile(export.toFile(), "package_01/script_01.sql", "changed", StandardCharsets.UTF_8));
        assertFalse(Files.exists(outside.resolve("package_01")));
    }

    private static void link(Path link, Path target) throws IOException {
        try {
            Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            assumeNoException("Symbolic links are unavailable on this filesystem", e);
        }
    }
}
