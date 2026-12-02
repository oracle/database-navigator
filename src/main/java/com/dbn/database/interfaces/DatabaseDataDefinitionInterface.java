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

package com.dbn.database.interfaces;

import com.dbn.connection.jdbc.DBNConnection;
import com.dbn.database.DatabaseObjectTypeId;
import com.dbn.editor.DBContentType;
import com.dbn.editor.code.content.SourceCodeContent;
import com.dbn.object.factory.model.DBObjectSpec;
import com.dbn.object.type.DBConstraintType;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;

import static com.dbn.database.interfaces.DatabaseInterfaceType.DATA_DEFINITION;

/**
 * Provides database-specific DDL operations for creating, changing, dropping, compiling, and extracting schema object definitions.
 */
@NonNls
public interface DatabaseDataDefinitionInterface extends DatabaseInterface {
    @Override
    default DatabaseInterfaceType getInterfaceType() {
        return DATA_DEFINITION;
    }

    String createDDLStatement(Project project, DatabaseObjectTypeId objectTypeId, String userName, String schemaName, String objectName, DBContentType contentType, String code, String alternativeDelimiter);

    void computeSourceCodeOffsets(SourceCodeContent content, DatabaseObjectTypeId objectTypeId, String objectName);

    boolean includesTypeAndNameInSourceContent(DatabaseObjectTypeId objectTypeId);

    String extractDDLStatement(String ownerName, String objectName, String objectType, DBNConnection connection) throws SQLException;

    /*********************************************************
     *                   CREATE statements                   *
     *********************************************************/
    void createView(String viewName, String code, DBNConnection connection) throws SQLException;

    void createMethod(DBObjectSpec methodSpec, DBNConnection connection) throws SQLException;

    void createTable(DBObjectSpec tableSpec, DBNConnection connection) throws SQLException;

    void createIndex(DBObjectSpec indexSpec, DBNConnection connection) throws SQLException;

    void createObject(String code, DBNConnection connection) throws SQLException;

    void createSequence(DBObjectSpec sequenceSpec, DBNConnection connection) throws SQLException;

    void createSynonym(DBObjectSpec synonymSpec, DBNConnection connection) throws SQLException;

    void createTrigger(DBObjectSpec triggerSpec, DBNConnection connection) throws SQLException;

    /*********************************************************
     *                   RENAME statements                   *
     *********************************************************/
    void renameTable(String ownerName, String tableName, String newName, DBNConnection connection) throws SQLException;

    void renameColumn(String ownerName, String tableName, String columnName, String newName, DBNConnection connection) throws SQLException;

    void renameIndex(String ownerName, String tableName, String indexName, String newName, DBNConnection connection) throws SQLException;

    void renameConstraint(String ownerName, String tableName, String constraintName, String newName, DBNConnection connection) throws SQLException;

    /*********************************************************
     *                   UPDATE statements                   *
     *********************************************************/
    void updateView(String ownerName, String viewName, String code, boolean editionable, DBNConnection connection) throws SQLException;

    void updateMaterializedView(String ownerName, String viewName, String oldCode, String newCode, DBNConnection connection) throws SQLException;

    void updateJsonView(String ownerName, String viewName, String code, boolean editionable, DBNConnection connection) throws SQLException;

    void updateTrigger(String ownerName, String tableName, String triggerName, String oldCode, String newCode, DBNConnection connection) throws SQLException;

    void updateObject(String ownerName, String objectName, String objectType, String oldCode, String newCode, DBNConnection connection) throws SQLException;

    void updateTableComment(String ownerName, String tableName, @Nullable String comment, DBNConnection connection) throws SQLException;

    void updateViewComment(String ownerName, String viewName, @Nullable String comment, DBNConnection connection) throws SQLException;

    void updateColumnComment(String ownerName, String datasetName, String columnName, @Nullable String comment, DBNConnection connection) throws SQLException;

    /*********************************************************
    *                   DROP statements                     *
    *********************************************************/
    void dropObject(String objectType, String ownerName, String objectName, DBNConnection connection) throws SQLException;

    default void dropDatasetTrigger(String ownerName, String tableName, String triggerName, DBNConnection connection) throws SQLException {
        dropObject("trigger", ownerName, triggerName, connection);
    }

    default void dropDatabaseTrigger(String ownerName, String triggerName, DBNConnection connection) throws SQLException {
        dropObject("trigger", ownerName, triggerName, connection);
    }

    default void dropEventTrigger(String triggerName, DBNConnection connection) throws SQLException {
        dropObject("event trigger", null, triggerName, connection);
    }

    void dropUser(String userName, DBNConnection connection) throws SQLException;

    void dropConstraint(String ownerName, String tableName, String constraintName, DBConstraintType constraintType, DBNConnection connection) throws SQLException;

    void dropObjectBody(String objectType, String ownerName, String objectName, DBNConnection connection) throws SQLException;

    /*********************************************************
     *                   COMPILE statements                  *
     *********************************************************/

    void compileObject(String ownerName, String objectName, String objectType, boolean debug, DBNConnection connection) throws SQLException;

    void compileObjectBody(String ownerName, String objectName, String objectType, boolean debug, DBNConnection connection) throws SQLException;

    /*********************************************************
     *                   STATUS statements                   *
     *********************************************************/

    void enableUser(String userName, DBNConnection connection) throws SQLException;

    void disableUser(String userName, DBNConnection connection) throws SQLException;

    void lockUser(String userName, DBNConnection connection) throws SQLException;

    void unlockUser(String userName, DBNConnection connection) throws SQLException;

    /*********************************************************
     *                  REFRESH statements                  *
     *********************************************************/

    void refreshMaterializedView(String ownerName, String viewName, DBNConnection connection) throws SQLException;
}
