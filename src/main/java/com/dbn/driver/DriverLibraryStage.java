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

import com.dbn.common.util.FilePermissions;
import com.dbn.common.util.LinkRejectingFiles;
import com.dbn.common.util.TemporaryDirectories;
import com.intellij.openapi.Disposable;
import lombok.Getter;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.dbn.driver.DriverLibraryReferences.*;
import static com.dbn.driver.DriverLibraryScanner.*;

/**
 * Private copy of an external driver library used for both approval and class loading.
 */
@Getter
public class DriverLibraryStage implements Disposable {
    private final File sourceLibrary;
    private final File stagedLibrary;
    private final TemporaryDirectories.Directory temporaryDirectory;

    private DriverLibraryStage(File sourceLibrary, File stagedLibrary, TemporaryDirectories.Directory temporaryDirectory) {
        this.sourceLibrary = sourceLibrary;
        this.stagedLibrary = stagedLibrary;
        this.temporaryDirectory = temporaryDirectory;
    }

    public static DriverLibraryStage create(File library) throws IOException {
        File sourceLibrary = library.getCanonicalFile();
        List<File> sourceJars = getLoadableJars(sourceLibrary);
        if (sourceJars.isEmpty()) throw new IOException("No files found at location");

        TemporaryDirectories.Directory temporaryDirectory = TemporaryDirectories.create("jdbc-driver");
        Path stagingDirectory = temporaryDirectory.getPath();

        try {
            File stagedLibrary;
            if (sourceLibrary.isDirectory()) {
                Path stagedDirectory = stagingDirectory.resolve("library");
                Files.createDirectory(stagedDirectory);
                FilePermissions.restrictToOwner(stagedDirectory);

                for (File sourceJar : sourceJars) {
                    Path stagedJar = stagedDirectory.resolve(sourceJar.getName());
                    copyJar(sourceJar, stagedJar);
                }
                stagedLibrary = stagedDirectory.toFile();
            } else {
                Path stagedJar = stagingDirectory.resolve(sourceLibrary.getName());
                copyJar(sourceLibrary, stagedJar);
                stagedLibrary = stagedJar.toFile();
            }

            FilePermissions.restrictToOwner(stagingDirectory);
            return new DriverLibraryStage(sourceLibrary, stagedLibrary, temporaryDirectory);
        } catch (IOException | RuntimeException | Error e) {
            temporaryDirectory.dispose();
            throw e;
        }
    }

    private static void copyJar(File source, Path target) throws IOException {
        LinkRejectingFiles.copyFileNoFollow(source.toPath(), target);
        FilePermissions.restrictToOwner(target);
    }

    public List<String> getExternalReferences() throws IOException {
        return findExternalReferences(
                getLoadableJars(stagedLibrary),
                temporaryDirectory.getPath());
    }

    @Override
    public void dispose() {
        temporaryDirectory.dispose();
    }
}
