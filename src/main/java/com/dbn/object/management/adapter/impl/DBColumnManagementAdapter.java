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

package com.dbn.object.management.adapter.impl;

import com.dbn.common.attributes.Attributes;
import com.dbn.database.interfaces.DatabaseDataDefinitionInterface;
import com.dbn.object.DBColumn;
import com.dbn.object.DBDataset;
import com.dbn.object.management.ObjectManagementAdapterBase;
import com.dbn.object.management.ObjectManagementRequest;
import com.dbn.object.type.DBObjectType;

import java.sql.SQLException;

import static com.dbn.common.constant.Constant.array;
import static com.dbn.object.management.ObjectManagementRequest.COMMENT_CHILD_NAME;
import static com.dbn.object.management.ObjectManagementRequest.COMMENT_PARENT_NAME;
import static com.dbn.object.management.ObjectManagementRequest.COMMENT_TEXT;
import static com.dbn.object.management.ObjectManagementRequest.NEW_NAME;
import static com.dbn.object.type.DBObjectType.COLUMN;

public class DBColumnManagementAdapter extends ObjectManagementAdapterBase<DBColumn> {
    @Override
    public DBObjectType[] getObjectTypes() {
        return array(COLUMN);
    }

    @Override
    protected void commentObject(ObjectManagementRequest<DBColumn> request) throws SQLException {
        DBColumn column = request.object();
        DBDataset dataset = column.getDataset();
        Attributes attributes = request.attributes();
        attributes.set(COMMENT_PARENT_NAME, dataset.getName());
        attributes.set(COMMENT_CHILD_NAME, column.getName());

        DatabaseDataDefinitionInterface definitionInterface = request.getDataDefinitionInterface();
        definitionInterface.updateColumnComment(
                dataset.getSchemaName(),
                dataset.getName(),
                column.getName(),
                request.getAttribute(COMMENT_TEXT),
                request.conn());
    }

    @Override
    protected void renameObject(ObjectManagementRequest<DBColumn> request) throws SQLException {
        DBColumn object = request.object();

        DatabaseDataDefinitionInterface databaseInterface = request.getDataDefinitionInterface();
        databaseInterface.renameColumn(
                object.getSchemaName(),
                object.getDataset().getName(),
                object.getName(),
                request.requireAttribute(NEW_NAME),
                request.conn());
    }
}
