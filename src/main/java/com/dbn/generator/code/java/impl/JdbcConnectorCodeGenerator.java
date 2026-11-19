/*
 * Copyright 2024 Oracle and/or its affiliates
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

package com.dbn.generator.code.java.impl;

import com.dbn.common.database.AuthenticationInfo;
import com.dbn.common.database.DatabaseInfo;
import com.dbn.common.outcome.OutcomeType;
import com.dbn.common.util.Chars;
import com.dbn.common.util.Dialogs;
import com.dbn.connection.AuthenticationTokenType;
import com.dbn.connection.AuthenticationType;
import com.dbn.connection.ConnectionHandler;
import com.dbn.connection.config.ConnectionDatabaseSettings;
import com.dbn.connection.config.ConnectionSettings;
import com.dbn.connection.config.EasyConnectParameters;
import com.dbn.connection.context.DatabaseContext;
import com.dbn.generator.code.CodeGeneratorType;
import com.dbn.generator.code.java.JavaCodeGenerator;
import com.dbn.generator.code.java.ui.JdbcConnectorPropertiesDialog;
import com.intellij.ide.fileTemplates.FileTemplate;
import com.intellij.ide.fileTemplates.FileTemplateManager;
import com.intellij.ide.fileTemplates.FileTemplateUtil;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

import static com.dbn.common.util.JdbcUrls.redactSensitiveParameters;
import static com.dbn.common.util.Parameters.toParameterString;
import static com.dbn.common.util.Strings.isEmpty;
import static com.dbn.common.util.Strings.isNotEmpty;
import static com.dbn.nls.NlsResources.txt;

public class JdbcConnectorCodeGenerator extends JavaCodeGenerator<JdbcConnectorCodeGeneratorInput, JdbcConnectorCodeGeneratorResult> {
    private static final @NonNls String PLACEHOLDER_PROPERTY_VALUE = "<configure-value>";
    private static final @NonNls String PLACEHOLDER_USER_NAME = "<user-name>";
    private static final @NonNls String PLACEHOLDER_TOKEN_CONFIG_FILE = "<oci-token-config-file>";
    private static final @NonNls String PLACEHOLDER_TOKEN_PROFILE = "<oci-token-profile>";
    private static final @NonNls String PLACEHOLDER_OCI_COMPARTMENT = "<oci-compartment-ocid>";
    private static final @NonNls String PLACEHOLDER_OCI_DATABASE = "<oci-database-ocid>";
    private static final @NonNls String JAVA_IDENTIFIER = "[A-Za-z_$][A-Za-z\\d_$]*";
    private static final @NonNls String JAVA_QUALIFIED_IDENTIFIER = JAVA_IDENTIFIER + "(\\." + JAVA_IDENTIFIER + ")*";

    public JdbcConnectorCodeGenerator(CodeGeneratorType type) {
        super(type);
    }

    @Override
    public boolean supports(DatabaseContext context) {
        if (!super.supports(context)) return false;

        if (context instanceof ConnectionHandler connection) {
            return !connection.isVirtual();
        }
        return false;
    }

    @Override
    public JdbcConnectorCodeGeneratorInput createInput(DatabaseContext databaseContext) {
        return new JdbcConnectorCodeGeneratorInput(databaseContext);
    }

    @Override
    public boolean prepareDestination(JdbcConnectorCodeGeneratorInput input) {
        boolean destinationPrepared = super.prepareDestination(input);
        if (!destinationPrepared) return false;

        initSelectableProperties(input);
        if (input.getAuthenticationProperties().isEmpty() && input.getConnectionProperties().isEmpty()) return true;

        return Dialogs.prompt(() -> new JdbcConnectorPropertiesDialog(input)) == DialogWrapper.OK_EXIT_CODE;
    }

    @Nullable
    @Override
    public JdbcConnectorCodeGeneratorResult generateCode(JdbcConnectorCodeGeneratorInput input) throws Exception {
        // prepare template and properties
        FileTemplate template = initTemplate(input);
        Properties properties = initProperties(input);

        // generate and format class
        VirtualFile javaFile = generateClass(input, template, properties);
        return new JdbcConnectorCodeGeneratorResult(input, javaFile);
    }

    @NotNull
    private FileTemplate initTemplate(JdbcConnectorCodeGeneratorInput input) {
        String templateName = getType().getTemplate();

        Project project = input.getProject();
        FileTemplateManager templateManager = FileTemplateManager.getInstance(project);
        return templateManager.getTemplate(templateName);
    }

    @NotNull
    private Properties initProperties(JdbcConnectorCodeGeneratorInput input) throws ConfigurationException {
        DatabaseContext context = input.getDatabaseContext();

        Properties properties = new Properties();
        addInputProperties(input, properties);
        addConnectionProperties(input, context, properties);
        return properties;
    }

    private static VirtualFile generateClass(JdbcConnectorCodeGeneratorInput input, FileTemplate template, Properties properties) throws Exception {
        String className = input.getClassName();
        PsiDirectory directory = input.getTargetDirectory();

        PsiElement javaClass = FileTemplateUtil.createFromTemplate(template, className, properties, directory);
        reformatClass(javaClass);

        return javaClass.getContainingFile().getVirtualFile();
    }

    private static void addInputProperties(JdbcConnectorCodeGeneratorInput input, Properties properties) throws ConfigurationException {
        addProperty(properties, "CLASS_NAME", input.getClassName());
        addProperty(properties, "PACKAGE_NAME", input.getPackageName());
    }

    private static void addConnectionProperties(JdbcConnectorCodeGeneratorInput input, DatabaseContext context, Properties properties) {
        ConnectionHandler connection = context.ensureConnection();
        ConnectionSettings settings = connection.getSettings();

        ConnectionDatabaseSettings databaseSettings = settings.getDatabaseSettings();
        addProperty(properties, "DATABASE_TYPE", databaseSettings.getDatabaseType());
        addProperty(properties, "JDBC_URL", redactSensitiveParameters(databaseSettings.getConnectionUrl()));
        addProperty(properties, "JDBC_DRIVER", getValidDriverClassName(databaseSettings.getDriver()));
        addProperty(properties, "JDBC_URL_PATTERN", databaseSettings.getUrlPattern().getUrlTemplate());

        DatabaseInfo databaseInfo = databaseSettings.getDatabaseInfo();
        addProperty(properties, "JDBC_URL_TYPE", databaseInfo.getUrlType());
        addProperty(properties, "JDBC_URL_TYPE_NAME", databaseInfo.getUrlType().getName());
        addProperty(properties, "HOST", databaseInfo.getHost());
        addProperty(properties, "PORT", databaseInfo.getPort());
        addProperty(properties, "DATABASE", databaseInfo.getDatabase());
        addProperty(properties, "PROTOCOL", databaseInfo.getProtocol());
        addProperty(properties, "SERVER_TYPE", databaseInfo.getServerType());
        addProperty(properties, "PARAMETERS",
                toParameterString(EasyConnectParameters.ensureParametersIfEasyConnect(
                        databaseInfo.getParameters(), databaseInfo, false)));
        addProperty(properties, "TNS_FOLDER", databaseInfo.getTnsFolder());
        addProperty(properties, "TNS_PROFILE", databaseInfo.getTnsProfile());

        AuthenticationInfo authenticationInfo = databaseSettings.getAuthenticationInfo();
        AuthenticationType authType = authenticationInfo.getType();
        AuthenticationTokenType authTokenType = authenticationInfo.getTokenType();
        addProperty(properties, "AUTH_TYPE", authType);
        addProperty(properties, "AUTH_TYPE_NAME", authType == null ? null : authType.getName());
        addProperty(properties, "AUTH_TOKEN_TYPE", authTokenType);
        addProperty(properties, "AUTH_TOKEN_TYPE_NAME", authTokenType == null ? null : authTokenType.getName());

        for (JdbcConnectorProperty property : input.getAuthenticationProperties()) {
            addProperty(properties, property.getName(), property.getGeneratedValue());
        }
        // The database login password is never generated.

        // add AZURE token properties
        addProperty(properties, "AZURE_TOKEN_CLIENT_ID", authenticationInfo.getAzureClientId());
        addProperty(properties, "AZURE_TOKEN_TENANT_ID", authenticationInfo.getAzureTenantId());
        addProperty(properties, "AZURE_TOKEN_DATABASE_ID_URI", authenticationInfo.getAzureDatabaseApplicationIdUri());
        addProperty(properties, "AZURE_TOKEN_CLIENT_SECRET_FILE", authenticationInfo.getAzureClientCertificateFile());
        char[] azureClientSecretFilePassword = authenticationInfo.getAzureClientCertificatePassword();
        if (Chars.isNotEmpty(azureClientSecretFilePassword)) {
            addProperty(properties, "AZURE_TOKEN_CLIENT_SECRET_FILE_PASSWORD", azureClientSecretFilePassword);
        }
        addProperty(properties, "AZURE_TOKEN_CLIENT_SECRET_TOKEN", authenticationInfo.getAzureClientSecret());

        addRawProperty(properties, "PROPERTIES", toPropertiesSource(input.getConnectionProperties()));
    }

    private static void initSelectableProperties(JdbcConnectorCodeGeneratorInput input) {
        ConnectionHandler connection = input.getDatabaseContext().ensureConnection();
        ConnectionSettings settings = connection.getSettings();
        AuthenticationInfo authenticationInfo = settings.getDatabaseSettings().getAuthenticationInfo();

        List<JdbcConnectorProperty> authenticationProperties = input.getAuthenticationProperties();
        authenticationProperties.clear();
        addSelectableProperty(authenticationProperties, "USER_NAME", authenticationInfo.getUser(), PLACEHOLDER_USER_NAME);
        addSelectableProperty(authenticationProperties, "TOKEN_CONFIG_FILE", authenticationInfo.getTokenConfigFile(), PLACEHOLDER_TOKEN_CONFIG_FILE);
        addSelectableProperty(authenticationProperties, "TOKEN_PROFILE", authenticationInfo.getTokenProfile(), PLACEHOLDER_TOKEN_PROFILE);
        addSelectableProperty(authenticationProperties, "OCI_COMPARTMENT", authenticationInfo.getCompartmentOcid(), PLACEHOLDER_OCI_COMPARTMENT);
        addSelectableProperty(authenticationProperties, "OCI_DATABASE", authenticationInfo.getDatabaseOcid(), PLACEHOLDER_OCI_DATABASE);

        List<JdbcConnectorProperty> connectionProperties = input.getConnectionProperties();
        connectionProperties.clear();
        settings.getPropertiesSettings().getProperties().entrySet().stream()
                .filter(e -> isNotEmpty(e.getKey()))
                .filter(e -> isNotEmpty(e.getValue()))
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> addSelectableProperty(connectionProperties, e.getKey(), e.getValue(), PLACEHOLDER_PROPERTY_VALUE));
    }

    private static void addSelectableProperty(List<JdbcConnectorProperty> properties, @NonNls String key, @Nullable String value, @NonNls String placeholder) {
        if (isEmpty(value)) return;
        properties.add(new JdbcConnectorProperty(key, value, placeholder));
    }

    private static void addProperty(Properties properties, @NonNls String key, Object value) {
        if (value == null) return;
        properties.put(key, toJavaStringLiteralContent(value.toString()));
    }

    private static void addRawProperty(Properties properties, @NonNls String key, Object value) {
        if (value == null) return;
        properties.put(key, value.toString());
    }

    @Nullable
    static String getValidDriverClassName(@Nullable String driverClassName) {
        if (isEmpty(driverClassName)) return null;
        if (!driverClassName.matches(JAVA_QUALIFIED_IDENTIFIER)) return null;

        return driverClassName;
    }

    @NotNull
    static String toPropertiesSource(@NotNull List<JdbcConnectorProperty> properties) {
        return properties.stream()
                .map(property -> "properties.put(\"" +
                          toJavaStringLiteralContent(property.getName()) +
                          "\", \"" +
                          toJavaStringLiteralContent(property.getGeneratedValue()) +
                          "\");")
                .collect(Collectors.joining("\n"));
    }

    @NotNull
    static String toJavaStringLiteralContent(@NotNull String value) {
        StringBuilder builder = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\b' -> builder.append("\\b");
                case '\t' -> builder.append("\\t");
                case '\n' -> builder.append("\\n");
                case '\f' -> builder.append("\\f");
                case '\r' -> builder.append("\\r");
                case '"' -> builder.append("\\\"");
                case '\'' -> builder.append("\\'");
                case '\\' -> builder.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        builder.append(String.format("\\u%04x", (int) c));
                    } else {
                        builder.append(c);
                    }
                }
            }
        }
        return builder.toString();
    }

    @Override
    protected String getTitle(OutcomeType outcomeType) {
        return switch (outcomeType) {
            case SUCCESS -> txt("msg.shared.title.Success");
            case FAILURE -> txt("msg.shared.title.Failure");
            default -> "";
        };
    }

    @Override
    protected String getMessage(OutcomeType outcomeType) {
        return switch (outcomeType) {
            case SUCCESS -> "Successfully created Jdbc Connector";
            case FAILURE -> "Failed to create Jdbc Connector";
            default -> "";
        };
    }

    @Override
    public AnAction createAction(DatabaseContext context) {
        return super.createAction(context);
    }
}
