package com.dbn.mcp.build;

import com.dbn.common.thread.Progress;
import com.dbn.common.util.Messages;
import com.dbn.connection.ConnectionHandler;
import com.dbn.connection.ConnectionRef;
import com.dbn.mcp.model.McpServerDefinition;
import com.dbn.mcp.model.McpServerImplementation;
import com.dbn.mcp.model.McpTransportType;
import com.dbn.mcp.registry.McpServerRegistry;
import com.dbn.mcp.util.McpServerName;
import com.dbn.mcp.util.McpToolDefinitions;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import static com.dbn.common.notification.NotificationCategory.MCP;
import static com.dbn.common.notification.NotificationSupport.sendInfoNotification;
import static com.dbn.common.util.LinkRejectingFiles.copyFileNoFollow;
import static com.dbn.common.util.LinkRejectingFiles.createDirectoriesNoFollow;
import static com.dbn.common.util.LinkRejectingFiles.deleteIfExistsNoFollow;
import static com.dbn.common.util.LinkRejectingFiles.validateTreeNoFollow;
import static com.dbn.common.util.LinkRejectingFiles.writeStringNoFollow;
import static com.dbn.common.util.Messages.options;
import static com.dbn.common.util.Messages.showErrorDialog;
import static com.dbn.diagnostics.Diagnostics.conditionallyLog;
import static com.dbn.mcp.build.McpMavenPluginSupport.verifyMavenAvailability;
import static com.dbn.nls.NlsResources.txt;

public class McpBuildTask {
    private final Project project;
    // Retained as a lightweight reference so successful builds can record their originating connection.
    private final ConnectionRef connection;
    private final McpServerDefinition definition;
    private final McpBuilderResult result = new McpBuilderResult();
    private final McpServerConfigBuilder serverConfigBuilder;
    private final McpWalletBuilder walletBuilder;
    private final McpReadmeWriter readmeWriter;
    private final McpClientConfiguration clientConfiguration;

    private McpServerGenerator generator;

    public McpBuildTask(Project project, ConnectionHandler connection, McpServerDefinition definition) {
        this.project = project;
        this.connection = ConnectionRef.of(connection);
        this.definition = definition;
        this.serverConfigBuilder = new McpServerConfigBuilder(connection, definition);
        this.walletBuilder = new McpWalletBuilder(connection);
        this.readmeWriter = new McpReadmeWriter(project, definition);
        this.clientConfiguration = new McpClientConfiguration(definition);
    }

    public void execute(Runnable onInitSuccess, Runnable onBuildFailure) {
        // Verification is brief and reports its own problems as dialogs, so it needs no progress
        // dialog of its own; it would only flash before the build opens the dashboard.
        Progress.background(project, null, true,
                txt("prc.mcp.title.BuildingMcpServer"),
                txt("prc.mcp.text.VerifyingBuildPrerequisites"),
                indicator -> {
                    verifyBuilt(indicator);
                    onInitSuccess.run();
                    buildServerPackage(onBuildFailure);
                });
    }

    private void verifyBuilt(ProgressIndicator indicator) {
        indicator.setText2(txt("prc.mcp.text.VerifyingServerDefinition"));
        verifyServerDefinition();
        initServerGenerator();

        indicator.setText2(txt("prc.mcp.text.VerifyingMavenAvailability"));
        verifyMavenAvailability(project);

        // Only the plain-native build needs local GraalVM; the container build
        // compiles inside the builder image, so it requires no GraalVM here.
        if (definition.getImplementation().isNative() && !definition.getImplementation().isContainer()) {
            indicator.setText2(txt("prc.mcp.text.VerifyingGraalVmAvailability"));
            McpGraalVmSupport.verifyGraalVmAvailability(project);
        }

        indicator.setText2(txt("prc.mcp.text.VerifyingProjectJavaVersion"));
        verifyJavaVersion(project, definition.getImplementation());

        indicator.setText2(txt("prc.mcp.text.VerifyingConnectionUrl"));
        verifyConnectionUrl();

        indicator.setText2(txt("prc.mcp.text.InitializingOutputDirectory"));
        initOutputDirectory();

        indicator.setText2(txt("prc.mcp.text.PreparingServerConfigurationContent"));
        initServerConfig();

        indicator.setText2(txt("prc.mcp.text.PreparingMainClassContent"));
        initServerContent();
    }

    private void initServerGenerator() {
        try {
            generator = McpServerGenerator.create(project, definition);
        } catch (UnsupportedOperationException e) {
            conditionallyLog(e);
            showErrorDialog(project, txt("msg.mcp.title.McpBuildError"), e);
            cancelProcess();
        }
    }

    public static void verifyJavaVersion(
            @NotNull Project project,
            @NotNull McpServerImplementation implementation) {
        try {
            McpJavaVersionManager manager = McpJavaVersionManager.getInstance(project);
            if (manager == null) return;

            String javaVersion = manager.getConfiguredRunnerJavaVersion();
            if (javaVersion == null) return;

            int minVersion = McpJavaVersionManager.minJavaVersion(implementation);
            int feature = Integer.parseInt(javaVersion);
            if (feature < minVersion) {
                int option = Messages.showConfirmationDialog(project,
                        txt("msg.mcp.title.JdkVersionRequired"),
                        txt("msg.mcp.error.JdkVersionRequired", minVersion, javaVersion),
                        options(txt("msg.mcp.button.OpenMavenSettings"), txt("msg.shared.button.Cancel")), 0);
                if (option == 0) {
                    McpMavenPluginSupport.openMavenRunnerSettings(project);
                }
                cancelProcess();
            }
        } catch (ProcessCanceledException e) {
            throw e;
        } catch (Exception e) {
            conditionallyLog(e);
            showErrorDialog(project, txt("msg.mcp.title.McpBuildError"),
                    txt("msg.mcp.error.JavaVersionVerificationFailed"), e);
            cancelProcess();
        }
    }

    private void verifyServerDefinition() {
        String serverName = definition.getServerName();
        String serverNameError = McpServerName.validationError(
                serverName, definition.getImplementation().isContainer());
        if (serverNameError != null) {
            showErrorDialog(project, txt("msg.mcp.title.McpBuildError"), serverNameError);
            cancelProcess();
        }

        String toolValidationError = McpToolDefinitions.validationError(definition.getTools());
        if (toolValidationError != null) {
            showErrorDialog(project, txt("msg.mcp.title.McpBuildError"), toolValidationError);
            cancelProcess();
        }
    }

    private void verifyConnectionUrl() {
        try {
            serverConfigBuilder.getRedactedConnectionUrl(); // Fail fast before dialogs or file writing.
        } catch (UnsupportedOperationException e) {
            showErrorDialog(project, txt("msg.mcp.title.McpBuildError"), e);
            cancelProcess();
        }
    }

    private void initOutputDirectory() {
        String serverName = definition.getServerName();
        Path distPath = McpDistPaths.distRoot(project);
        Path outputDirectory = distPath.resolve(serverName).normalize();
        if (!outputDirectory.startsWith(distPath)) {
            showErrorDialog(project, txt("msg.mcp.title.McpBuildError"),
                    txt("msg.mcp.error.InvalidServerName"));
            cancelProcess();
        }

        try {
            validateTreeNoFollow(outputDirectory);
        } catch (IOException e) {
            conditionallyLog(e);
            showErrorDialog(project, txt("msg.mcp.title.McpBuildError"), e);
            cancelProcess();
        }

        result.setOutputDirectory(outputDirectory);
        if (Files.exists(outputDirectory, LinkOption.NOFOLLOW_LINKS)) {
            int option = Messages.showConfirmationDialog(project,
                    txt("msg.mcp.title.OverrideExistingServer"),
                    txt("msg.mcp.question.OverrideExistingServer", serverName),
                    options(txt("msg.mcp.button.Override"), txt("msg.shared.button.Cancel")), 0);
            if (option != 0) {
                cancelProcess();
            }
        }
    }

    private void initServerConfig() {
        try {
            Path baseDirectory = McpDistPaths.distRoot(project).getParent();
            Path walletDirectory = result.getOutputDirectory().resolve(McpDistPaths.WALLET);
            String yaml = serverConfigBuilder.build(walletDirectory);
            Path configFile = baseDirectory.resolve(McpDistPaths.CONFIG);

            writeStringNoFollow(configFile, yaml, StandardCharsets.UTF_8);
            result.setBaseDirectory(baseDirectory);
            result.setConfigFile(configFile);
        } catch (Exception e) {
            conditionallyLog(e);
            showErrorDialog(project, txt("msg.mcp.title.McpBuildError"),
                    txt("msg.mcp.error.ConfigFileWriteFailed"), e);
            cancelProcess();
        }
    }

    private void initServerContent() {
        try {
            generator.prepareContent();
        } catch (Exception e) {
            conditionallyLog(e);
            showErrorDialog(project, txt("msg.mcp.title.McpBuildError"),
                    txt("msg.mcp.error.MainClassBuildFailed"), e);
            cancelProcess();
        }
    }

    private void buildServerPackage(Runnable onBuildFailure) {
        // The dashboard opens on the server being built and streams its output.
        Progress.background(project, null, true,
                txt("prc.mcp.title.BuildingMcpServer"),
                txt("prc.mcp.text.MavenBuild"),
                indicator -> {
                    indicator.setIndeterminate(true);

                    Path outputDirectory = result.getOutputDirectory();
                    String recordKey = outputDirectory.toAbsolutePath().normalize().toString();
                    McpServerRegistry registry = McpServerRegistry.getInstance(project);
                    StringBuilder buildOutput = new StringBuilder();
                    long startTime = System.currentTimeMillis();

                    registry.registerBuildStarted(connection.getConnectionId(), definition, outputDirectory);
                    registry.showDashboard(recordKey);

                    try {
                        indicator.setText2(txt("prc.mcp.text.PreparingProject"));
                        validateTreeNoFollow(outputDirectory);
                        Path sourceDirectory = outputDirectory.resolve(McpDistPaths.SOURCE_PROJECT)
                                .toAbsolutePath().normalize();
                        result.setSourceDirectory(sourceDirectory);

                        indicator.setText2(txt("prc.mcp.text.RunningMavenBuild"));
                        Path serverArtifact = McpMavenBuilder.build(
                                project,
                                McpDistPaths.distRoot(project),
                                outputDirectory,
                                generator,
                                sourceDirectory,
                                indicator,
                                line -> {
                                    buildOutput.append(line).append('\n');
                                    registry.getBuildLogs().append(recordKey, line);
                                });

                        indicator.setText2(txt("prc.mcp.text.FinalizingOutput"));
                        if (definition.getImplementation().isContainer()) {
                            result.setImageName(definition.getServerName() + ":latest");
                        } else {
                            result.setServerJar(serverArtifact);
                        }

                        Path payloadDirectory = McpDistPaths.payloadDirectory(
                                outputDirectory, definition.getImplementation());
                        createDirectoriesNoFollow(payloadDirectory);

                        Path outputConfigFile = payloadDirectory.resolve(McpDistPaths.CONFIG)
                                .toAbsolutePath().normalize();
                        copyFileNoFollow(result.getConfigFile(), outputConfigFile);
                        result.setConfigFile(outputConfigFile);

                        deleteIfExistsNoFollow(outputDirectory.resolve("Main.java"));

                        indicator.setText2(txt("prc.mcp.text.CreatingWallet"));
                        walletBuilder.build(payloadDirectory);

                        indicator.setText2(txt("prc.mcp.text.WritingReadme"));
                        readmeWriter.write(outputDirectory);

                        indicator.setText2(txt("prc.mcp.text.Done"));
                        writeBuildLog(outputDirectory, buildOutput);
                        registry.getBuildLogs().release(recordKey);
                        showResult(System.currentTimeMillis() - startTime);
                    } catch (ProcessCanceledException e) {
                        registry.getBuildLogs().release(recordKey);
                        throw e;
                    } catch (Throwable e) {
                        conditionallyLog(e);
                        String message =
                                definition.getImplementation().isContainer()
                                        ? txt("msg.mcp.error.ContainerServerBuildFailed")
                                        : definition.getImplementation().isNative()
                                        ? txt("msg.mcp.error.NativeServerBuildFailed")
                                        : txt("msg.mcp.error.McpServerBuildFailed");

                        buildOutput.append('\n').append(message).append('\n').append(e);
                        writeBuildLog(outputDirectory, buildOutput);
                        registry.getBuildLogs().release(recordKey);
                        registry.registerFailedBuild(
                                connection.getConnectionId(), definition, outputDirectory,
                                System.currentTimeMillis() - startTime);

                        showErrorDialog(project, txt("msg.mcp.title.McpBuildError"), message, e);
                        onBuildFailure.run();
                    }
                });
    }

    /** Best effort: losing the log must not turn a successful build into a failed one. */
    private static void writeBuildLog(Path outputDirectory, StringBuilder output) {
        try {
            if (!Files.isDirectory(outputDirectory, LinkOption.NOFOLLOW_LINKS)) return;
            writeStringNoFollow(outputDirectory.resolve(McpDistPaths.BUILD_LOG),
                    output.toString(), StandardCharsets.UTF_8);
        } catch (Throwable e) {
            conditionallyLog(e);
        }
    }

    private void showResult(long buildDuration) {
        Path outputDirectory = result.getOutputDirectory();
        Path payloadDirectory = McpDistPaths.payloadDirectory(
                outputDirectory, definition.getImplementation());

        McpTransportType transportType = definition.getTransportType();
        result.setWalletDirectory(
                payloadDirectory.resolve(McpDistPaths.WALLET).toAbsolutePath().normalize());

        McpServerRegistry registry = McpServerRegistry.getInstance(project);
        registry.registerBuild(connection.getConnectionId(), definition, result, buildDuration);
        sendInfoNotification(project, MCP,
                txt("ntf.mcp.info.ServerBuildSuccessful", definition.getServerName()));
        registry.showDashboard(outputDirectory.toAbsolutePath().normalize().toString());
    }

    private static void cancelProcess() {
        throw new ProcessCanceledException();
    }
}