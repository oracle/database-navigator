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

import com.dbn.database.interfaces.DatabaseDataDefinitionInterface;
import com.dbn.object.DBView;
import com.dbn.object.management.ObjectManagementAdapterBase;
import com.dbn.object.management.ObjectManagementRequest;
import com.dbn.object.type.DBObjectType;

import java.sql.SQLException;

import static com.dbn.common.constant.Constant.array;
import static com.dbn.object.management.ObjectManagementRequest.COMMENT_PARENT_NAME;
import static com.dbn.object.management.ObjectManagementRequest.COMMENT_TEXT;
import static com.dbn.object.type.DBObjectType.VIEW;

public class DBViewManagementAdapter extends ObjectManagementAdapterBase<DBView> {
    @Override
    public DBObjectType[] getObjectTypes() {
        return array(VIEW);
    }

    @Override
    protected void commentObject(ObjectManagementRequest<DBView> request) throws SQLException {
        DBView view = request.object();
        request.attributes().set(COMMENT_PARENT_NAME, view.getName());

        DatabaseDataDefinitionInterface definitionInterface = request.getDataDefinitionInterface();
        definitionInterface.updateViewComment(
                view.getSchemaName(),
                view.getName(),
                request.getAttribute(COMMENT_TEXT),
                request.conn());
    }

    @Override
    protected void deleteObject(ObjectManagementRequest<DBView> request) throws SQLException {
        DBView view = request.object();

        DatabaseDataDefinitionInterface definitionInterface = request.getDataDefinitionInterface();
        definitionInterface.dropObject(
                "view",
                view.getSchemaName(true),
                view.getName(true),
                request.conn());
    }
}
