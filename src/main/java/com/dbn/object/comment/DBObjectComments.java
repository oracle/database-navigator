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

import com.dbn.common.content.DynamicContentBase;
import com.dbn.common.content.DynamicContentType;
import com.dbn.common.content.loader.DynamicContentLoader;
import com.dbn.common.dispose.Checks;
import com.dbn.common.thread.Synchronized;
import com.dbn.object.DBSchema;
import com.dbn.object.comment.DBObjectComment.Key;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.dbn.common.content.DynamicContentProperty.ERROR;
import static com.dbn.common.content.DynamicContentProperty.INTERNAL;
import static com.dbn.common.content.DynamicContentProperty.MASTER;
import static com.dbn.common.dispose.Checks.isNotValid;
import static com.dbn.database.DatabaseFeature.OBJECT_COMMENTS;

/** Schema-wide comments, loaded independently of the corresponding DB objects. */
public class DBObjectComments extends DynamicContentBase<DBObjectComment> {
    private final DBObjectCommentDependencyAdapter revision;
    private final DBObjectCommentLoader loader;
    private volatile Map<Key, String> comments = Map.of();

    public DBObjectComments(DBSchema schema) {
        this(schema, new DBObjectCommentDependencyAdapter());
    }

    private DBObjectComments(DBSchema schema, DBObjectCommentDependencyAdapter revision) {
        super(schema, revision, INTERNAL, MASTER);
        this.revision = revision;
        this.loader = new DBObjectCommentLoader(revision);
    }

    public String getComment(String parentName, String childName) {
        if (!isAvailable()) return null;
        getElements();
        if (!isReady()) return null;

        return comments.get(new Key(parentName, childName));
    }

    public boolean loadComments() {
        if (!isAvailable()) return false;
        load();
        return isReady() && isNot(ERROR);
    }

    private boolean isAvailable() {
        if (isDisposed()) return false;

        DBSchema schema = getParentEntity();
        if (isNotValid(schema)) return false;

        return OBJECT_COMMENTS.isSupported(schema);
    }

    public void updateComment(String parentName, @Nullable String childName, @Nullable String comment) {
        Synchronized.on(this, cache -> {
            if (cache.isDisposed()) return;

            DBSchema schema = cache.getParentEntity();
            if (schema.isDisposed()) return;
            if (!cache.isReady()) return;
            if (cache.is(ERROR)) return;

            Key key = new Key(parentName, childName);
            List<DBObjectComment> updated = new ArrayList<>(comments.size() + 1);
            comments.forEach((existingKey, value) -> {
                if (!existingKey.equals(key)) {
                    updated.add(new DBObjectComment(existingKey, value));
                }
            });
            if (comment != null) {
                updated.add(new DBObjectComment(key, comment));
            }
            cache.setElements(updated);
        });
    }

    public void invalidate() {
        if (isDisposed()) return;

        DBSchema schema = getParentEntity();
        if (isNotValid(schema)) return;

        revision.getCurrent().incrementAndGet();
    }

    @Override
    public DynamicContentLoader<DBObjectComment, ?> getLoader() {
        return loader;
    }

    @Override
    protected void afterUpdate() {
        Map<Key, String> index = new HashMap<>();
        for (DBObjectComment entry : elements) index.put(entry.getKey(), entry.getComment());
        comments = Map.copyOf(index);
    }

    @Override
    protected void sortElements(List<DBObjectComment> elements) { }

    @Override
    public DynamicContentType getContentType() { return DBObjectComment.Type.COMMENT; }

    @Override
    public @NotNull String getName() { return "Comments"; }

    @Override
    public String getContentDescription() { return getName(); }

    @Override
    public @NotNull Project getProject() { return getParentEntity().getProject(); }

    @Override
    public void notifyChangeListeners() { }

}
