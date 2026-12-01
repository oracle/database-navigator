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

package com.dbn.object.comment;

import com.dbn.common.content.DynamicContent;
import com.dbn.common.content.loader.DynamicContentResultSetLoader;
import com.dbn.connection.jdbc.DBNConnection;
import com.dbn.database.common.metadata.DBObjectMetadata;
import com.dbn.object.DBSchema;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;

import static com.dbn.nls.NlsResources.txt;
import static com.dbn.object.comment.DBObjectComment.Type.COMMENT;
import static com.dbn.object.type.DBObjectType.SCHEMA;

class DBObjectCommentLoader extends DynamicContentResultSetLoader<DBObjectComment, DBObjectCommentLoader.CommentMetadata> {
    private final DBObjectCommentDependencyAdapter revision;
    private long loadVersion;
    private boolean loaded;

    DBObjectCommentLoader(DBObjectCommentDependencyAdapter revision) {
        super("OBJECT_COMMENTS", SCHEMA, COMMENT, false, true);
        this.revision = revision;
    }

    @Override
    public void loadContent(DynamicContent<DBObjectComment> content) throws SQLException {
        loaded = false;
        super.loadContent(content);
        if (!loaded) throw new SQLTimeoutException(txt("msg.shared.exception.LoadProcessCanceled"));
    }

    @Override
    public ResultSet createResultSet(DynamicContent<DBObjectComment> content, DBNConnection connection) throws SQLException {
        loadVersion = revision.getCurrent().get();
        DBSchema schema = content.ensureParentEntity();
        return content.getMetadataInterface().loadObjectComments(schema.getName(), connection);
    }

    @Override
    protected CommentMetadata createMetadata(DynamicContent<DBObjectComment> content, ResultSet resultSet, DBNConnection connection) {
        return new CommentMetadata(resultSet);
    }

    @Override
    public DBObjectComment createElement(DynamicContent<DBObjectComment> content, CommentMetadata metadata, LoaderCache cache) throws SQLException {
        ResultSet resultSet = metadata.resultSet();
        String parentName = resultSet.getString("PARENT_NAME");
        String comment = resultSet.getString("COMMENTS");
        if (parentName == null || comment == null) return null;

        String childName = resultSet.getString("CHILD_NAME");
        return new DBObjectComment(new DBObjectComment.Key(parentName, childName), comment);
    }

    @Override
    protected void contentLoaded(DynamicContent<DBObjectComment> content) {
        revision.setVersion(loadVersion);
        loaded = true;
    }

    record CommentMetadata(ResultSet resultSet) implements DBObjectMetadata { }
}
