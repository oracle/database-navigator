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

package com.dbn.object.description;

import com.dbn.common.content.DynamicContent;
import com.dbn.common.content.loader.DynamicContentResultSetLoader;
import com.dbn.connection.jdbc.DBNConnection;
import com.dbn.database.common.metadata.DBObjectMetadata;
import com.dbn.object.DBSchema;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;

import static com.dbn.nls.NlsResources.txt;
import static com.dbn.object.description.DBObjectDescription.Type.DESCRIPTION;
import static com.dbn.object.type.DBObjectType.SCHEMA;

class DBObjectDescriptionLoader extends DynamicContentResultSetLoader<DBObjectDescription, DBObjectDescriptionLoader.DescriptionMetadata> {
    private final DBObjectDescriptionDependencyAdapter revision;
    private long loadVersion;
    private boolean loaded;

    DBObjectDescriptionLoader(DBObjectDescriptionDependencyAdapter revision) {
        super("OBJECT_DESCRIPTIONS", SCHEMA, DESCRIPTION, false, true);
        this.revision = revision;
    }

    @Override
    public void loadContent(DynamicContent<DBObjectDescription> content) throws SQLException {
        loaded = false;
        super.loadContent(content);
        if (!loaded) throw new SQLTimeoutException(txt("msg.shared.exception.LoadProcessCanceled"));
    }

    @Override
    public ResultSet createResultSet(DynamicContent<DBObjectDescription> content, DBNConnection connection) throws SQLException {
        loadVersion = revision.getCurrent().get();
        DBSchema schema = content.ensureParentEntity();
        return content.getMetadataInterface().loadObjectDescriptions(schema.getName(), connection);
    }

    @Override
    protected DescriptionMetadata createMetadata(DynamicContent<DBObjectDescription> content, ResultSet resultSet, DBNConnection connection) {
        return new DescriptionMetadata(resultSet);
    }

    @Override
    public DBObjectDescription createElement(DynamicContent<DBObjectDescription> content, DescriptionMetadata metadata, LoaderCache cache) throws SQLException {
        ResultSet resultSet = metadata.resultSet();
        String parentName = resultSet.getString("PARENT_NAME");
        String comment = resultSet.getString("COMMENTS");
        if (parentName == null || comment == null) return null;

        String childName = resultSet.getString("CHILD_NAME");
        return new DBObjectDescription(new DBObjectDescription.Key(parentName, childName), comment);
    }

    @Override
    protected void contentLoaded(DynamicContent<DBObjectDescription> content) {
        revision.setVersion(loadVersion);
        loaded = true;
    }

    record DescriptionMetadata(ResultSet resultSet) implements DBObjectMetadata { }
}
