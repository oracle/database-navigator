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

import com.dbn.common.content.DynamicContentBase;
import com.dbn.common.content.DynamicContentType;
import com.dbn.common.content.loader.DynamicContentLoader;
import com.dbn.object.DBSchema;
import com.dbn.object.description.DBObjectDescription.Key;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.dbn.common.content.DynamicContentProperty.INTERNAL;
import static com.dbn.common.content.DynamicContentProperty.MASTER;

/** Schema-wide comments, loaded independently of the corresponding DB objects. */
public class DBObjectDescriptionCache extends DynamicContentBase<DBObjectDescription> {
    private final DBObjectDescriptionDependencyAdapter revision;
    private final DBObjectDescriptionLoader loader;
    private volatile Map<Key, String> descriptions = Map.of();

    public DBObjectDescriptionCache(DBSchema schema) {
        this(schema, new DBObjectDescriptionDependencyAdapter());
    }

    private DBObjectDescriptionCache(DBSchema schema, DBObjectDescriptionDependencyAdapter revision) {
        super(schema, revision, INTERNAL, MASTER);
        this.revision = revision;
        this.loader = new DBObjectDescriptionLoader(revision);
    }

    public String getDescription(String parentName, String childName) {
        getElements();
        if (!isReady()) return null;

        return descriptions.get(new Key(parentName, childName));
    }

    public void invalidate() {
        revision.getCurrent().incrementAndGet();
    }

    @Override
    public DynamicContentLoader<DBObjectDescription, ?> getLoader() {
        return loader;
    }

    @Override
    protected void afterUpdate() {
        Map<Key, String> index = new HashMap<>();
        for (DBObjectDescription entry : elements) index.put(entry.getKey(), entry.getComment());
        descriptions = Map.copyOf(index);
    }

    @Override
    protected void sortElements(List<DBObjectDescription> elements) { }

    @Override
    public DynamicContentType getContentType() { return DBObjectDescription.Type.DESCRIPTION; }

    @Override
    public @NotNull String getName() { return "Descriptions"; }

    @Override
    public String getContentDescription() { return getName(); }

    @Override
    public @NotNull Project getProject() { return getParentEntity().getProject(); }

    @Override
    public void notifyChangeListeners() { }

}
