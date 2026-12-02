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

package com.dbn.database.oracle;

import com.dbn.code.common.style.DBLCodeStyleManager;
import com.dbn.code.common.style.options.CodeStyleCaseOption;
import com.dbn.code.common.style.options.CodeStyleCaseSettings;
import com.dbn.code.psql.style.PSQLCodeStyle;
import com.dbn.common.util.Lists;
import com.dbn.common.util.Strings;
import com.dbn.connection.Resources;
import com.dbn.connection.jdbc.DBNConnection;
import com.dbn.database.DatabaseObjectTypeId;
import com.dbn.database.common.DatabaseDataDefinitionInterfaceImpl;
import com.dbn.database.interfaces.DatabaseInterfaces;
import com.dbn.ddl.options.DDLFileSettings;
import com.dbn.editor.DBContentType;
import com.dbn.editor.code.content.SourceCodeContent;
import com.dbn.language.sql.SQLLanguage;
import com.dbn.object.factory.model.DBObjectSpec;
import com.dbn.object.factory.model.DBObjectSpecList;
import com.dbn.object.type.DBTriggerEvent;
import com.dbn.object.type.DBTriggerTarget;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.Clob;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;

import static com.dbn.common.util.Commons.nvl;
import static com.dbn.common.util.Lists.toCsv;
import static com.dbn.common.util.Strings.cachedLowerCase;
import static com.dbn.database.DatabaseObjectTypeId.DATABASE_TRIGGER;
import static com.dbn.database.DatabaseObjectTypeId.DATASET_TRIGGER;
import static com.dbn.database.DatabaseObjectTypeId.JAVA_CLASS;
import static com.dbn.database.DatabaseObjectTypeId.JSON_VIEW;
import static com.dbn.database.DatabaseObjectTypeId.MATERIALIZED_VIEW;
import static com.dbn.database.DatabaseObjectTypeId.TRIGGER;
import static com.dbn.database.DatabaseObjectTypeId.VIEW;
import static com.dbn.database.oracle.OracleStatementWrappers.executeImmediate;
import static com.dbn.object.factory.model.DBObjectAttributeType.CONSTRAINT_COLUMNS;
import static com.dbn.object.factory.model.DBObjectAttributeType.CONSTRAINT_TYPE;
import static com.dbn.object.factory.model.DBObjectAttributeType.DATA_TYPE;
import static com.dbn.object.factory.model.DBObjectAttributeType.INDEX_COLUMNS;
import static com.dbn.object.factory.model.DBObjectAttributeType.INDEX_DEFINITION;
import static com.dbn.object.factory.model.DBObjectAttributeType.IS_INPUT;
import static com.dbn.object.factory.model.DBObjectAttributeType.IS_NOT_NULL;
import static com.dbn.object.factory.model.DBObjectAttributeType.IS_OUTPUT;
import static com.dbn.object.factory.model.DBObjectAttributeType.IS_PRIMARY_KEY;
import static com.dbn.object.factory.model.DBObjectAttributeType.OBJECT_DETAIL;
import static com.dbn.object.factory.model.DBObjectAttributeType.RETURN_ARGUMENT;
import static com.dbn.object.factory.model.DBObjectAttributeType.SEQUENCE_CACHE_SIZE;
import static com.dbn.object.factory.model.DBObjectAttributeType.SEQUENCE_CYCLE;
import static com.dbn.object.factory.model.DBObjectAttributeType.SEQUENCE_INCREMENT_BY;
import static com.dbn.object.factory.model.DBObjectAttributeType.SEQUENCE_MAX_VALUE;
import static com.dbn.object.factory.model.DBObjectAttributeType.SEQUENCE_MIN_VALUE;
import static com.dbn.object.factory.model.DBObjectAttributeType.SEQUENCE_START_WITH;
import static com.dbn.object.factory.model.DBObjectAttributeType.SYNONYM_TARGET_OBJECT_NAME;
import static com.dbn.object.factory.model.DBObjectAttributeType.SYNONYM_TARGET_SCHEMA;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_BODY;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_EVENTS;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_FOR_EACH_ROW;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_TARGET;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_TARGET_DATASET;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_TARGET_SCHEMA;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_TYPE;
import static com.dbn.object.type.DBObjectType.ARGUMENT;
import static com.dbn.object.type.DBObjectType.COLUMN;
import static com.dbn.object.type.DBObjectType.CONSTRAINT;
import static com.dbn.object.type.DBObjectType.FUNCTION;

public class OracleDataDefinitionInterface extends DatabaseDataDefinitionInterfaceImpl {
    private static final String DEBUG_COMPILE_PARAMETERS = "PLSCOPE_SETTINGS='IDENTIFIERS:ALL'";

    public OracleDataDefinitionInterface(DatabaseInterfaces provider) {
        super("oracle_ddl_interface.xml", provider);
    }

    @Override
    public void compileObject(String ownerName, String objectName, String objectType, boolean debug, DBNConnection connection) throws SQLException {
        executeUpdate(connection, "compile-object", ownerName, objectName, objectType,
                debug ? "DEBUG" : "", debug ? DEBUG_COMPILE_PARAMETERS : "");
    }

    @Override
    public void compileObjectBody(String ownerName, String objectName, String objectType, boolean debug, DBNConnection connection) throws SQLException {
        executeUpdate(connection, "compile-object-body", ownerName, objectName, objectType,
                debug ? "DEBUG" : "", debug ? DEBUG_COMPILE_PARAMETERS : "");
    }

    @Override
    public String createDDLStatement(Project project, DatabaseObjectTypeId objectTypeId, String userName, String schemaName, String objectName, DBContentType contentType, String code, String alternativeDelimiter) {
        schemaName = quoted(schemaName);
        objectName = quoted(objectName);

        DDLFileSettings ddlFileSettings = DDLFileSettings.getInstance(project);
        boolean useQualified = ddlFileSettings.getGeneralSettings().isUseQualifiedObjectNames();
        boolean makeRerunnable = ddlFileSettings.getGeneralSettings().isMakeScriptsRerunnable();

        CodeStyleCaseSettings styleCaseSettings = DBLCodeStyleManager.getInstance(project).getCodeStyleCaseSettings(SQLLanguage.INSTANCE);
        CodeStyleCaseOption kco = styleCaseSettings.getKeywordCaseOption();

        if (objectTypeId.isOneOf(DATABASE_TRIGGER, DATASET_TRIGGER)) {
            objectTypeId = TRIGGER;
        }

        if(objectTypeId == JAVA_CLASS){
            String className = objectName.replace("/", ".");
            return executeImmediate(
                    kco.format("create" + (makeRerunnable ? " or replace" : "") + " and compile java source named " ) +
                            className +
                            kco.format(" as\n") +
                            code,
                    kco);
        }

        if (objectTypeId == VIEW) {
            return kco.format("create" + (makeRerunnable ? " or replace" : "") + " view ") + (useQualified ? schemaName + "." : "") + objectName + kco.format(" as\n") + code + "\n/";
        }

        String objectType = cachedLowerCase(objectTypeId.toString());
        if (contentType == DBContentType.CODE_BODY) {
            objectType = objectType + " body";
        }
        code = updateNameQualification(code, useQualified, objectType, schemaName, objectName, styleCaseSettings);
        return kco.format("create" + (makeRerunnable ? " or replace" : "") + " ") + code + "\n/";
    }

    @Override
    public void computeSourceCodeOffsets(SourceCodeContent content, DatabaseObjectTypeId objectTypeId, String objectName) {
        String sourceCode = content.getText().toString();
        if (Strings.isEmpty(sourceCode)) return;

        if (objectTypeId.isOneOf(DATASET_TRIGGER, DATABASE_TRIGGER)) {
            if (!sourceCode.isEmpty()) {
                int startIndex = Strings.indexOfIgnoreCase(sourceCode, objectName, 0) + objectName.length();
                int headerEndOffset = Strings.indexOfIgnoreCase(sourceCode, "declare", startIndex);
                if (headerEndOffset == -1) headerEndOffset = Strings.indexOfIgnoreCase(sourceCode, "begin", startIndex);
                if (headerEndOffset == -1) headerEndOffset = Strings.indexOfIgnoreCase(sourceCode, "call", startIndex);
                if (headerEndOffset == -1) headerEndOffset = 0;
                content.getOffsets().setHeaderEndOffset(headerEndOffset);
            }
        }

        // view source-code does not contain the view name, hence exempted from guarded-block logic
        // TODO add custom guarded block logic for java classes (excluded for now)
        if (!objectTypeId.isOneOf(VIEW, JSON_VIEW, MATERIALIZED_VIEW, JAVA_CLASS)) {
            int nameIndex = Strings.indexOfIgnoreCase(sourceCode, objectName, 0);
            if (nameIndex > -1) {
                int guardedBlockEndOffset = nameIndex + objectName.length();
                if (guardedBlockEndOffset < sourceCode.length()) {
                    if (sourceCode.charAt(guardedBlockEndOffset) == '"'){
                        guardedBlockEndOffset++;
                    }
                    content.getOffsets().addGuardedBlock(0, guardedBlockEndOffset);
                }
            }
        }
    }


    @Override
    public String extractDDLStatement(String ownerName, String objectName, String objectType, DBNConnection connection) throws SQLException {
        ResultSet resultSet = null;
        try {
            resultSet = executeQuery(connection, "extract-ddl-statement", objectType, unquoted(ownerName), unquoted(objectName));
            resultSet.next();
            Clob clob = resultSet.getClob(1);
            return Resources.readClob(clob);
        } finally {
            Resources.close(resultSet);
        }
    }

    /*********************************************************
     *                   CHANGE statements                   *
     *********************************************************/
    @Override
    public void updateView(String ownerName, String viewName, String code, boolean editionable, DBNConnection connection) throws SQLException {
        executeUpdate(connection, "change-view", ownerName, viewName, code, editionable ? "editionable" : "noneditionable");
    }

    @Override
    public void updateJsonView(String ownerName, String viewName, String code, boolean editionable, DBNConnection connection) throws SQLException {
        executeUpdate(connection, "change-json-view", ownerName, viewName, code, editionable ? "editionable" : "noneditionable");
    }

    @Override
    public void updateTrigger(String ownerName, String tableName, String triggerName, String oldCode, String newCode, DBNConnection connection) throws SQLException {
        updateObject(ownerName, triggerName, "trigger", oldCode, newCode, connection);
    }

    @Override
    public void updateObject(String ownerName, String objectName, String objectType, String oldCode, String newCode, DBNConnection connection) throws SQLException {
        // code assumed to contain object type and name
        executeUpdate(connection, "update-object", newCode);
    }


    /*********************************************************
     *                   CREATE statements                   *
     *********************************************************/
    @Override
    public void createSequence(DBObjectSpec sequenceSpec, DBNConnection connection) throws SQLException {
        @NonNls
        StringBuilder builder = new StringBuilder("sequence ")
                .append(sequenceSpec.getSchemaName(true))
                .append('.')
                .append(sequenceSpec.getAdjustedObjectName());

        appendOption(builder, " start with ", SEQUENCE_START_WITH.value(sequenceSpec));
        appendOption(builder, " increment by ", SEQUENCE_INCREMENT_BY.value(sequenceSpec));
        appendOption(builder, " minvalue ", SEQUENCE_MIN_VALUE.value(sequenceSpec));
        appendOption(builder, " maxvalue ", SEQUENCE_MAX_VALUE.value(sequenceSpec));
        appendOption(builder, " cache ", SEQUENCE_CACHE_SIZE.value(sequenceSpec));
        if (SEQUENCE_CYCLE.is(sequenceSpec)) builder.append(" cycle");

        createObject(builder.toString(), connection);
    }

    @Override
    public void createSynonym(DBObjectSpec synonymSpec, DBNConnection connection) throws SQLException {
        executeUpdate(connection, "create-synonym",
                synonymSpec.getSchemaName(),
                synonymSpec.getAdjustedObjectName(),
                SYNONYM_TARGET_SCHEMA.value(synonymSpec),
                SYNONYM_TARGET_OBJECT_NAME.value(synonymSpec));
    }

    @Override
    public void createTrigger(DBObjectSpec triggerSpec, DBNConnection connection) throws SQLException {
        @NonNls
        StringBuilder builder = new StringBuilder("trigger ");
        builder.append(triggerSpec.getSchemaName(true));
        builder.append('.');
        builder.append(triggerSpec.getAdjustedObjectName());
        builder.append('\n');
        builder.append(TRIGGER_TYPE.value(triggerSpec).getName());
        builder.append(' ');

        DBTriggerEvent[] triggerEvents = TRIGGER_EVENTS.values(triggerSpec);
        for (int i = 0; i < triggerEvents.length; i++) {
            if (i > 0) builder.append(" or ");
            builder.append(triggerEvents[i].getName());
        }

        DBTriggerTarget triggerTarget = TRIGGER_TARGET.value(triggerSpec);
        if (triggerTarget == null) {
            triggerTarget = triggerSpec.getObjectTypeId() == DATASET_TRIGGER ?
                    DBTriggerTarget.DATASET :
                    DBTriggerTarget.DATABASE;
        }

        switch (triggerTarget) {
            case DATASET -> {
                builder.append(" on ");
                builder.append(triggerSpec.getSchemaName(true));
                builder.append('.');
                builder.append(quoted(
                        TRIGGER_TARGET_DATASET.value(triggerSpec), connection
                ));
                if (TRIGGER_FOR_EACH_ROW.is(triggerSpec)) {
                    builder.append("\nfor each row");
                }
            }
            case SCHEMA -> builder.append(" on ")
                    .append(quoted(
                            TRIGGER_TARGET_SCHEMA.value(triggerSpec), connection
                    ))
                    .append(".schema");
            case DATABASE, UNKNOWN -> builder.append(" on database");
        }

        builder.append('\n').append(TRIGGER_BODY.value(triggerSpec));
        createObject(builder.toString(), connection);
    }

    @Override
    public void createMethod(@NotNull DBObjectSpec methodSpec, DBNConnection connection) throws SQLException {
        Project project = methodSpec.getSchema().getProject();
        CodeStyleCaseSettings styleCaseSettings = PSQLCodeStyle.caseSettings(project);
        CodeStyleCaseOption kco = styleCaseSettings.getKeywordCaseOption();
        CodeStyleCaseOption dco = styleCaseSettings.getDatatypeCaseOption();
        boolean function = methodSpec.getObjectType() == FUNCTION;

        @NonNls
        StringBuilder buffer = new StringBuilder();
        String methodType = function ? "function " : "procedure ";
        buffer.append(kco.format(methodType));
        buffer.append(methodSpec.getAdjustedObjectName());
        buffer.append("(");
        
        int maxArgNameLength = 0;
        int maxArgDirectionLength = 0;
        DBObjectSpecList arguments = methodSpec.getChildren(ARGUMENT);
        for (DBObjectSpec argument : arguments) {
            boolean in = IS_INPUT.is(argument);
            boolean out = IS_OUTPUT.is(argument);
            String argumentName = argument.getAdjustedObjectName();
            maxArgNameLength = Math.max(maxArgNameLength, argumentName.length());
            maxArgDirectionLength = Math.max(maxArgDirectionLength, in && out ? 6 : in ? 2 : out ? 3 : 0);
        }

        for (DBObjectSpec argument : arguments) {
            boolean in = IS_INPUT.is(argument);
            boolean out = IS_OUTPUT.is(argument);

            buffer.append("\n    ");
            String argumentName = argument.getAdjustedObjectName();
            buffer.append(argumentName);
            buffer.append(Strings.repeatSymbol(' ', maxArgNameLength - argumentName.length() + 1));
            String direction =
                    in && out ? kco.format("in out") :
                    in ? kco.format("in") :
                    out ? kco.format("out") : "";
            buffer.append(direction);
            buffer.append(Strings.repeatSymbol(' ', maxArgDirectionLength - direction.length() + 1));
            buffer.append(dco.format(DATA_TYPE.value(argument)));
            if (argument != Lists.lastElement(arguments)) {
                buffer.append(",");
            }
        }

        buffer.append(")\n");
        if (function) {
            DBObjectSpec returnArgument = RETURN_ARGUMENT.value(methodSpec);
            buffer.append(kco.format("return "));
            buffer.append(dco.format(DATA_TYPE.value(returnArgument)));
            buffer.append("\n");
        }
        buffer.append(kco.format("is\nbegin\n\n"));
        if (function) buffer.append(kco.format("    return null;\n\n"));
        buffer.append("end;");
        createObject(buffer.toString(), connection);
    }

    @Override
    public void createTable(DBObjectSpec tableSpec, DBNConnection connection) throws SQLException {
        @NonNls
        StringBuilder builder = new StringBuilder();
        builder.append("table ");
        builder.append(tableSpec.getSchemaName(true));
        builder.append(".");
        builder.append(tableSpec.getAdjustedObjectName());
        builder.append(" (\n");

        boolean first = true;
        DBObjectSpecList columnSpecs = tableSpec.getChildren(COLUMN);
        for (DBObjectSpec columnSpec : columnSpecs) {
            if (first) {
                first = false;
            } else {
                builder.append(",\n");
            }
            builder.append("    ");
            builder.append(columnSpec.getAdjustedObjectName());
            builder.append(" ");
            builder.append(DATA_TYPE.value(columnSpec));
            builder.append(IS_NOT_NULL.is(columnSpec) ? " not null" : "");
            builder.append(IS_PRIMARY_KEY.is(columnSpec) ? " primary key" : "");
        }

        DBObjectSpecList constraintSpecs = tableSpec.getChildren(CONSTRAINT);
        for (DBObjectSpec constraintSpec : constraintSpecs) {
            String constraintType = CONSTRAINT_TYPE.value(constraintSpec);
            String[] constraintColumns = CONSTRAINT_COLUMNS.values(constraintSpec);

            builder.append(",\n");
            builder.append("    ");
            builder.append(constraintType);
            builder.append(" ");
            builder.append(nvl(constraintSpec.getObjectName(), ""));
            builder.append("(");
            builder.append(toCsv(Arrays.asList(constraintColumns), s -> s));
            builder.append(")");
        }

        builder.append(")\n");
        builder.append(nvl(OBJECT_DETAIL.value(tableSpec), ""));

        createObject(builder.toString(), connection);
    }

    @Override
    public void createIndex(DBObjectSpec indexSpec, DBNConnection connection) throws SQLException {
        DBObjectSpec tableSpec = indexSpec.getParent();
        String schemaName = tableSpec.getSchemaName(true);
        String indexName = indexSpec.getAdjustedObjectName();
        String tableName = tableSpec.getAdjustedObjectName();

        @NonNls
        StringBuilder builder = new StringBuilder();
        builder.append("index ");

        builder.append(schemaName);
        builder.append(".");
        builder.append(indexName);
        builder.append("\n");

        builder.append("on ");
        builder.append(schemaName);
        builder.append(".");
        builder.append(tableName);
        builder.append("\n(");

        String indexDefinition = INDEX_DEFINITION.value(indexSpec);
        String[] indexColumns = INDEX_COLUMNS.values(indexSpec);
        if (Strings.isNotEmpty(indexDefinition)) {
            builder.append(indexDefinition);
        } else {
            builder.append(toCsv(Arrays.asList(indexColumns), s -> s));
        }

        builder.append(")\n");

        createObject(builder.toString(), connection);
    }


    /*********************************************************
     *                   COMMENT statements                  *
     *********************************************************/
    @Override
    public void updateTableComment(String ownerName, String tableName, @Nullable String comment, DBNConnection connection) throws SQLException {
        super.updateTableComment(ownerName, tableName, formatComment(comment), connection);
    }

    @Override
    public void updateViewComment(String ownerName, String viewName, @Nullable String comment, DBNConnection connection) throws SQLException {
        super.updateViewComment(ownerName, viewName, formatComment(comment), connection);
    }

    @Override
    public void updateColumnComment(String ownerName, String datasetName, String columnName, @Nullable String comment, DBNConnection connection) throws SQLException {
        super.updateColumnComment(ownerName, datasetName, columnName, formatComment(comment), connection);
    }

    private static @NotNull String formatComment(@Nullable String comment) {
        return nvl(comment, "");
    }
}
