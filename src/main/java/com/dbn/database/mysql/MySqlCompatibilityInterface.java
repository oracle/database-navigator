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

package com.dbn.database.mysql;

import com.dbn.common.util.Chars;
import com.dbn.common.util.Strings;
import com.dbn.connection.ConnectorProperties;
import com.dbn.connection.config.ConnectionSettings;
import com.dbn.connection.config.ConnectionSslSettings;
import com.dbn.data.sorting.SortDirection;
import com.dbn.database.DatabaseFeature;
import com.dbn.database.DatabaseObjectTypeId;
import com.dbn.database.common.DatabaseCompatibilityInterfaceImpl;
import com.dbn.editor.session.SessionStatus;
import com.dbn.language.common.quotes.QuoteDefinition;
import com.dbn.language.common.quotes.QuotePair;
import com.dbn.object.DBConstraint;
import com.dbn.object.common.DBObject;
import com.dbn.object.event.ObjectChangeAction;
import com.dbn.object.factory.model.DBObjectTypeSpec;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

import static com.dbn.database.DatabaseFeature.CHANGE_EXPIRED_PASSWORD;
import static com.dbn.database.DatabaseFeature.CHANGE_PASSWORD;
import static com.dbn.database.DatabaseFeature.CONSTRAINT_MANIPULATION;
import static com.dbn.database.DatabaseFeature.CURRENT_SCHEMA;
import static com.dbn.database.DatabaseFeature.OBJECT_CHANGE_MONITORING;
import static com.dbn.database.DatabaseFeature.OBJECT_COMMENT_EDITING;
import static com.dbn.database.DatabaseFeature.OBJECT_DDL_EXTRACTION;
import static com.dbn.database.DatabaseFeature.OBJECT_DISABLING;
import static com.dbn.database.DatabaseFeature.OBJECT_COMMENTS;
import static com.dbn.database.DatabaseFeature.OBJECT_SOURCE_EDITING;
import static com.dbn.database.DatabaseFeature.READONLY_CONNECTIVITY;
import static com.dbn.database.DatabaseFeature.SESSION_BROWSING;
import static com.dbn.database.DatabaseFeature.SESSION_KILL;
import static com.dbn.database.DatabaseFeature.UPDATABLE_RESULT_SETS;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_BODY;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_BODY_TEMPLATE;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_EVENTS;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_FOR_EACH_ROW;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_TARGET_DATASET;
import static com.dbn.object.factory.model.DBObjectAttributeType.TRIGGER_TYPE;
import static com.dbn.object.type.DBConstraintType.CHECK;
import static com.dbn.object.type.DBTriggerEvent.DELETE;
import static com.dbn.object.type.DBTriggerEvent.INSERT;
import static com.dbn.object.type.DBTriggerEvent.UPDATE;
import static com.dbn.object.type.DBTriggerType.AFTER;
import static com.dbn.object.type.DBTriggerType.BEFORE;

@NonNls
public class MySqlCompatibilityInterface extends DatabaseCompatibilityInterfaceImpl {
    private static final QuoteDefinition IDENTIFIER_QUOTE_DEFINITION = new QuoteDefinition(new QuotePair('`', '`'));

    private interface Property {
        String DISCONNECT_ON_EXPIRED_PASSWORDS = "disconnectOnExpiredPasswords";
    }

    @Override
    public boolean supportsObjectAction(DatabaseObjectTypeId objectTypeId, ObjectChangeAction action) {
        if (action == ObjectChangeAction.RENAME) {
            return objectTypeId.isOneOf(
                    DatabaseObjectTypeId.TABLE,
                    DatabaseObjectTypeId.COLUMN,
                    DatabaseObjectTypeId.INDEX);
        }
        return super.supportsObjectAction(objectTypeId, action);
    }

    @Override
    public void initializeTransactionIsolation(@NotNull Connection connection) throws SQLException {
        if (connection.getTransactionIsolation() != Connection.TRANSACTION_READ_COMMITTED) {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        }
    }

    @Override
    public List<DatabaseObjectTypeId> getSupportedObjectTypes() {
        return Arrays.asList(
                DatabaseObjectTypeId.CONSOLE,
                DatabaseObjectTypeId.CHARSET,
                DatabaseObjectTypeId.USER,
                DatabaseObjectTypeId.SCHEMA,
                DatabaseObjectTypeId.TABLE,
                DatabaseObjectTypeId.VIEW,
                DatabaseObjectTypeId.JSON_VIEW,
                DatabaseObjectTypeId.COLUMN,
                DatabaseObjectTypeId.CONSTRAINT,
                DatabaseObjectTypeId.INDEX,
                DatabaseObjectTypeId.DATASET_TRIGGER,
                DatabaseObjectTypeId.FUNCTION,
                DatabaseObjectTypeId.PROCEDURE,
                DatabaseObjectTypeId.ARGUMENT,
                DatabaseObjectTypeId.SYSTEM_PRIVILEGE,
                DatabaseObjectTypeId.GRANTED_PRIVILEGE);
    }

    @Override
    public DBObjectTypeSpec getObjectTypeSpec(DatabaseObjectTypeId objectTypeId) {
        return switch (objectTypeId) {
            case DATASET_TRIGGER -> new DBObjectTypeSpec(objectTypeId)
                    .withAttribute(TRIGGER_TYPE, List.of(BEFORE, AFTER), false, true)
                    .withAttribute(TRIGGER_EVENTS, List.of(INSERT, UPDATE, DELETE), false, true)
                    .withAttribute(TRIGGER_TARGET_DATASET, List.of(), false, true)
                    .withAttribute(TRIGGER_FOR_EACH_ROW, true, true)
                    .withAttribute(TRIGGER_BODY_TEMPLATE, "begin\n\nend;", false)
                    .withAttribute(TRIGGER_BODY, List.of(), false, true);
            default -> super.getObjectTypeSpec(objectTypeId);
        };
    }

    @Override
    public boolean supportsObjectType(DatabaseObjectTypeId objectTypeId, double databaseVersion) {
        return switch (objectTypeId) {
            case JSON_VIEW -> databaseVersion >= 9.0;
            default -> supportsObjectType(objectTypeId);
        };
    }

    @Override
    public List<DatabaseFeature> getSupportedFeatures() {
        return Arrays.asList(
                SESSION_BROWSING,
                SESSION_KILL,
                OBJECT_CHANGE_MONITORING,
                OBJECT_DISABLING,
                OBJECT_SOURCE_EDITING,
                OBJECT_COMMENTS,
                OBJECT_COMMENT_EDITING,
                OBJECT_DDL_EXTRACTION,
                UPDATABLE_RESULT_SETS,
                CURRENT_SCHEMA,
                CHANGE_PASSWORD,
                CHANGE_EXPIRED_PASSWORD,
                CONSTRAINT_MANIPULATION,
                READONLY_CONNECTIVITY);
    }

    @Override
    public boolean supportsFeature(DatabaseFeature feature, DatabaseObjectTypeId objectTypeId) {
        if (!super.supportsFeature(feature, objectTypeId)) return false;
        if (feature == OBJECT_COMMENT_EDITING) {
            return objectTypeId == DatabaseObjectTypeId.TABLE;
        }
        return true;
    }

    @Override
    public boolean supportsFeature(DatabaseFeature feature, DBObject object) {
        if (feature == OBJECT_DISABLING) {
            return object instanceof DBConstraint constraint && constraint.getConstraintType() == CHECK;
        }
        return super.supportsFeature(feature, object);
    }

    @Override
    public QuoteDefinition getIdentifierQuotes() {
        return IDENTIFIER_QUOTE_DEFINITION;
    }

    @Override
    public String getDefaultAlternativeStatementDelimiter() {
        return "$$";
    }

    @Override
    public String getOrderByClause(String columnName, SortDirection sortDirection, boolean nullsFirst) {
        nullsFirst = (nullsFirst && sortDirection == SortDirection.ASCENDING) || (!nullsFirst && sortDirection == SortDirection.DESCENDING);
        return "(" + columnName + " is" + (nullsFirst ? "" : " not") + " null), " + columnName + " " + sortDirection.getSqlToken();
    }

    @Override
    public String getExplainPlanStatementPrefix() {
        return null;
    }

    @Override
    public String getSessionBrowserColumnName(String columnName) {
        if (columnName.equalsIgnoreCase("id")) return "SESSION_ID";
        if (columnName.equalsIgnoreCase("user")) return "USER";
        if (columnName.equalsIgnoreCase("host")) return "HOST";
        if (columnName.equalsIgnoreCase("db")) return "DATABASE";
        if (columnName.equalsIgnoreCase("command")) return "COMMAND";
        if (columnName.equalsIgnoreCase("time")) return "TIME";
        if (columnName.equalsIgnoreCase("state")) return "STATUS";
        if (columnName.equalsIgnoreCase("info")) return "CLIENT_INFO";
        return super.getSessionBrowserColumnName(columnName);
    }

    @Override
    public SessionStatus getSessionStatus(String statusName) {
        if (Strings.isEmpty(statusName)) return SessionStatus.INACTIVE;
        else return SessionStatus.ACTIVE;
    }

    @Override
    public boolean useMetadataIdentifierQuoting() {
        // strangely enough, mysql driver decides to use double quotes when Statement.enquoteIdentifier() is invoked,
        // though fails with syntax error when a statement with such quoted identifiers is executed
        // TODO see if we are missing something here
        return true;
    }

    @Override
    public void initConnectorPasswordChange(@NotNull ConnectorProperties properties, @Nullable char[] newPassword) {
        if (newPassword == null) return;
        properties.add(Property.DISCONNECT_ON_EXPIRED_PASSWORDS, "false");
    }

    @Override
    public void completeConnectorPasswordChange(@NotNull Connection connection, @Nullable char[] newPassword) throws SQLException {
        if (newPassword == null) return;
        try (PreparedStatement statement = connection.prepareStatement("SET PASSWORD = ?")) {
            statement.setString(1, Chars.toStringAcceptEmpty(newPassword));
            statement.execute();
        }
    }

    @Override
    public void initConnectorSslConnection(ConnectorProperties properties, ConnectionSettings settings) {
        ConnectionSslSettings sslSettings = settings.getSslSettings();
        if (!sslSettings.isActive()) return;

        super.initConnectorSslConnection(properties, settings);
        properties.add("sslMode", "VERIFY_IDENTITY");

        // Legacy Connector/J SSL properties retained for older user-provided drivers.
        properties.add("useSSL", "true");
        properties.add("requireSSL", "true");
        properties.add("verifyServerCertificate", "true");
    }

    @Override
    public String getLiquibaseCatalogName(@NotNull String schemaName) {
        return schemaName;
    }
}
