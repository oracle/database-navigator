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

package com.dbn.driver.approval;

import com.dbn.common.approval.UserApprovalCancelledException;
import com.dbn.common.approval.UserApprovalManager;
import com.dbn.common.util.Files;
import com.dbn.driver.DriverLibraryStage;
import com.dbn.driver.download.PackageChecksumData;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.Nullable;

import java.io.File;

import static com.dbn.common.approval.UserApprovalAction.DRIVER_LIBRARY_LOAD;
import static com.dbn.driver.download.DriverDownloadManager.getDriverPackageChecksumsLocation;

@UtilityClass
public class DriverLibraryApprovalUtil {

    @Nullable
    @SneakyThrows
    public static DriverLibraryStage ensureApproved(@Nullable File libraryFile) {
        if (libraryFile == null || !libraryFile.exists()) return null;
        if (isManagedDriverLibrary(libraryFile)) return null;

        DriverLibraryStage stage = DriverLibraryStage.create(libraryFile);
        boolean approved = false;
        try {
            DriverLibraryApproval approval = new DriverLibraryApproval(stage);
            UserApprovalManager approvalManager = UserApprovalManager.getInstance();
            approvalManager.ensureApproved(DRIVER_LIBRARY_LOAD, approval);
            if (!approval.getFingerprint().equals(approval.getCurrentFingerprint())) {
                throw new UserApprovalCancelledException("Driver library changed during approval");
            }
            approved = true;
            return stage;
        } finally {
            if (!approved) stage.dispose();
        }
    }

    private boolean isManagedDriverLibrary(File libraryFile) throws Exception {
        File library = libraryFile.getCanonicalFile();
        File deploymentRoot = Files.getPluginDeploymentRoot().getCanonicalFile();
        if (!isSameOrChild(deploymentRoot, library)) return false;

        if (isBundledDriverLibrary(deploymentRoot, library)) return true;

        File driverPackages = new File(deploymentRoot, "driver-packages").getCanonicalFile();
        return isVerifiedDriverPackageLibrary(driverPackages, library);
    }

    private boolean isBundledDriverLibrary(File deploymentRoot, File library) throws Exception {
        File current = library;
        while (current != null && isSameOrChild(deploymentRoot, current)) {
            if (current.getName().startsWith("bundled-jdbc-")) return true;
            current = current.getParentFile();
        }
        return false;
    }

    private boolean isVerifiedDriverPackageLibrary(File driverPackages, File library) throws Exception {
        if (!isSameOrChild(driverPackages, library)) return false;

        File checksumRoot = new File(getDriverPackageChecksumsLocation()).getCanonicalFile();
        if (isSameOrChild(checksumRoot, library)) return false;

        File packageRoot = resolvePackageRoot(driverPackages, library);
        if (packageRoot == null || !packageRoot.isDirectory()) return false;

        PackageChecksumData checksumData = new PackageChecksumData(packageRoot.getName());
        if (!checksumData.fileExists()) return false;

        checksumData.readChecksums();
        return checksumData.verifyStrongChecksums(packageRoot);
    }

    @Nullable
    private File resolvePackageRoot(File driverPackages, File library) throws Exception {
        File current = library.isDirectory() ? library : library.getParentFile();
        while (current != null && !current.equals(driverPackages)) {
            File parent = current.getParentFile();
            if (parent != null && parent.getCanonicalFile().equals(driverPackages)) {
                return current.getCanonicalFile();
            }
            current = parent;
        }
        return null;
    }

    private boolean isSameOrChild(File ancestor, File file) throws Exception {
        String ancestorPath = ancestor.getCanonicalPath();
        String filePath = file.getCanonicalPath();
        return filePath.equals(ancestorPath) || filePath.startsWith(ancestorPath + File.separator);
    }
}
