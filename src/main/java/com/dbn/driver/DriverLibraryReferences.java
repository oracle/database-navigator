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

package com.dbn.driver;

import lombok.experimental.UtilityClass;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.StringTokenizer;
import java.util.TreeSet;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import static com.dbn.diagnostics.Diagnostics.conditionallyLog;
import static com.dbn.nls.NlsResources.txt;
import static com.intellij.openapi.progress.ProgressManager.checkCanceled;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Finds classpath references without opening or executing files outside the staged library. */
@UtilityClass
final class DriverLibraryReferences {
    private static final int MAX_METADATA_BYTES = 1024 * 1024;
    private static final int MAX_EXTERNAL_REFERENCES = 256;

    static List<String> findExternalReferences(List<File> jars, Path protectedDirectory) throws IOException {
        Set<String> references = new TreeSet<>();
        for (File jar : jars) {
            checkCanceled();
            try (JarFile jarFile = new JarFile(jar)) {
                byte[] manifestBytes = readMetadata(jarFile, "META-INF/MANIFEST.MF");
                if (manifestBytes != null) {
                    Manifest manifest = new Manifest(new ByteArrayInputStream(manifestBytes));
                    String classPath = manifest.getMainAttributes().getValue(Attributes.Name.CLASS_PATH);
                    if (classPath != null) {
                        StringTokenizer tokens = new StringTokenizer(classPath);
                        while (tokens.hasMoreTokens()) addReference(jar, tokens.nextToken(), protectedDirectory, references);
                    }
                }

                byte[] indexBytes = readMetadata(jarFile, "META-INF/INDEX.LIST");
                if (indexBytes != null) readIndex(jar, indexBytes, protectedDirectory, references);
            }
        }
        return List.copyOf(references);
    }

    private static byte[] readMetadata(JarFile jar, String name) throws IOException {
        JarEntry entry = jar.getJarEntry(name);
        if (entry == null) return null;
        try (InputStream input = jar.getInputStream(entry)) {
            byte[] bytes = input.readNBytes(MAX_METADATA_BYTES + 1);
            if (bytes.length > MAX_METADATA_BYTES) throw new IOException(txt("cfg.connection.error.InvalidDriverLibrary"));
            return bytes;
        }
    }

    private static void readIndex(File jar, byte[] bytes, Path protectedDirectory, Set<String> references) throws IOException {
        try (BufferedReader reader = new BufferedReader(new StringReader(new String(bytes, UTF_8)))) {
            reader.readLine(); // JarIndex-Version header
            boolean sectionHeader = false;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) sectionHeader = true;
                else if (sectionHeader) {
                    addReference(jar, line, protectedDirectory, references);
                    sectionHeader = false;
                }
            }
        }
    }

    private static void addReference(File jar, String reference, Path protectedDirectory, Set<String> references) throws IOException {
        checkCanceled();
        try {
            URL resolved = new URL(jar.toURI().toURL(), reference);
            if ("file".equalsIgnoreCase(resolved.getProtocol())) {
                Path path = new File(resolved.toURI()).toPath().toAbsolutePath().normalize();
                Path canonicalPath = path.toFile().getCanonicalFile().toPath();
                if (!path.startsWith(protectedDirectory) || !canonicalPath.startsWith(protectedDirectory)) {
                    references.add(path.equals(canonicalPath) ? path.toString() : path + " -> " + canonicalPath);
                }
            } else {
                references.add(resolved.toExternalForm());
            }
        } catch (IOException | URISyntaxException | IllegalArgumentException e) {
            conditionallyLog(e);
            // Keep unresolved references visible for acknowledgement instead of rejecting the driver.
            references.add(jar.getName() + " -> " + reference);
        }
        if (references.size() > MAX_EXTERNAL_REFERENCES) {
            throw new IOException(txt("cfg.connection.error.InvalidDriverLibrary"));
        }
    }
}
