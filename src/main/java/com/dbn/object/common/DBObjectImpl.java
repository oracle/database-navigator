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

package com.dbn.object.common;

import com.dbn.browser.DatabaseBrowserManager;
import com.dbn.browser.model.BrowserTreeNode;
import com.dbn.browser.ui.HtmlToolTipBuilder;
import com.dbn.browser.ui.ToolTipProvider;
import com.dbn.code.common.lookup.LookupItemBuilder;
import com.dbn.code.sql.color.SQLTextAttributesKeys;
import com.dbn.common.consumer.CancellableConsumer;
import com.dbn.common.consumer.ListCollector;
import com.dbn.common.content.DynamicContent;
import com.dbn.common.content.DynamicContentType;
import com.dbn.common.dispose.Disposer;
import com.dbn.common.dispose.Failsafe;
import com.dbn.common.environment.EnvironmentType;
import com.dbn.common.ref.WeakRefCache;
import com.dbn.common.routine.Consumer;
import com.dbn.common.string.StringDeBuilder;
import com.dbn.common.thread.Synchronized;
import com.dbn.common.util.Strings;
import com.dbn.connection.ConnectionHandler;
import com.dbn.connection.ConnectionId;
import com.dbn.connection.DatabaseEntity;
import com.dbn.connection.SchemaId;
import com.dbn.connection.security.DatabaseIdentifierCache;
import com.dbn.database.DatabaseFeature;
import com.dbn.database.common.metadata.DBObjectMetadata;
import com.dbn.editor.DBContentType;
import com.dbn.language.common.DBLanguage;
import com.dbn.language.common.DBLanguageDialect;
import com.dbn.language.sql.SQLLanguage;
import com.dbn.object.DBSchema;
import com.dbn.object.DBUser;
import com.dbn.object.comment.DBObjectComments;
import com.dbn.object.common.list.DBObjectList;
import com.dbn.object.common.list.DBObjectListContainer;
import com.dbn.object.common.list.DBObjectListVisitor;
import com.dbn.object.common.property.DBObjectProperties;
import com.dbn.object.common.property.DBObjectProperty;
import com.dbn.object.filter.type.ObjectTypeFilterSettings;
import com.dbn.object.lookup.DBObjectRef;
import com.dbn.object.type.DBObjectType;
import com.dbn.vfs.DatabaseFileSystem;
import com.dbn.vfs.file.DBEditableObjectVirtualFile;
import com.dbn.vfs.file.DBObjectVirtualFile;
import com.intellij.navigation.ItemPresentation;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiInvalidElementAccessException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.dbn.common.color.Colors.getContextHelpForeground;
import static com.dbn.common.dispose.Failsafe.nd;
import static com.dbn.common.util.Unsafe.cast;
import static com.dbn.object.common.property.DBObjectProperty.DISPOSED;
import static com.dbn.object.common.property.DBObjectProperty.EDITABLE;
import static com.dbn.object.common.property.DBObjectProperty.LISTS_LOADED;
import static com.dbn.object.common.property.DBObjectProperty.REFRESHING;
import static com.dbn.object.common.property.DBObjectProperty.ROOT_OBJECT;
import static com.dbn.object.common.property.DBObjectProperty.SCHEMA_OBJECT;
import static com.dbn.object.type.DBObjectType.SCHEMA;
import static com.intellij.openapi.util.text.StringUtil.escapeXmlEntities;
import static com.intellij.ui.ColorUtil.toHex;
import static java.util.Collections.emptyList;

public abstract class DBObjectImpl<M extends DBObjectMetadata> extends DBObjectTreeNodeBase implements DBObject, ToolTipProvider {

    protected DBObjectRef<?> ref;
    protected DBObjectProperties properties = new DBObjectProperties();

    private static final WeakRefCache<DBObjectImpl, DBObjectListContainer> childObjects = WeakRefCache.weakKey();

    protected DBObjectImpl(@NotNull DBObject parentObject, M metadata) throws SQLException {
        init(parentObject.getConnection(), parentObject, metadata);
    }

    protected DBObjectImpl(@NotNull ConnectionHandler connection, M metadata) throws SQLException {
        init(connection, null, metadata);
    }

    protected DBObjectImpl(@Nullable ConnectionHandler connection, DBObjectType objectType, String name) {
        ref = new DBObjectRef<>(this, objectType, name);
        ref.setParent(connection);
    }

    protected void init(@Nullable ConnectionHandler connection, @Nullable DBObject parentObject, M metadata) throws SQLException {
        String name = initObject(connection, parentObject, metadata);
        ref = new DBObjectRef<>(this, name);
        ref.setParent(parentObject == null ? connection : parentObject);

        initStatus(metadata);
        initProperties();
    }

    protected abstract String initObject(ConnectionHandler connection, DBObject parentObject, M metadata) throws SQLException;

    public void initStatus(M metadata) throws SQLException {}

    protected void initProperties() {}

    protected void initLists(ConnectionHandler connection) {}

    @Override
    public boolean set(DBObjectProperty status, boolean value) {
        return properties.set(status, value);
    }

    @Override
    public boolean is(DBObjectProperty property) {
        return properties.is(property);
    }

    @Override
    public DBContentType getContentType() {
        return getObjectType().getContentType();
    }

    @Override
    public DBObjectRef ref() {
        return ref;
    }

    @Override
    public boolean isParentOf(DBObject object) {
        return this.equals(object.getParentObject());
    }

    @Override
    public DBSchema getSchema() {
        return DBObjectRef.get(ref.getParentRef(SCHEMA));
    }

    public SchemaId getSchemaId() {
        return SchemaId.from(getSchema());
    }

    @Override
    public <T extends DBObject> T getParentObject() {
        return DBObjectRef.get(getParentObjectRef());
    }

    @Override
    @Nullable
    public <T extends DBObject> T getParentObject(Predicate<DBObject> predicate) {
        DBObject object = this;
        while (object != null) {
            object = object.getParentObject();
            if (predicate.test(object) ) return cast(object);
        }
        return null;
    }

    public <T extends DBObject> DBObjectRef<T> getParentObjectRef() {
        Object parent = ref.getParent();
        if (parent instanceof DBObjectRef) return cast(parent);
        return null;
    }

    @Override
    public boolean isRootObject() {
        return is(ROOT_OBJECT);
    }

    @Override
    public boolean isSchemaObject() {
        return is(SCHEMA_OBJECT);
    }

    @Override
    public boolean isChildObject() {
        return !isRootObject() && !isSchemaObject();
    }

    @Override
    public boolean isOfType(DBObjectType objectType) {
        return getObjectType().matches(objectType);
    }

    @Nullable
    @Override
    public <E extends DatabaseEntity> E getParentEntity() {
        return cast(getParentObject());
    }

    @Override
    public String getTypeName() {
        return getObjectType().getName();
    }

    @Override
    @NotNull
    public String getName() {
        return ref.getObjectName();
    }

    @Override
    @NotNull
    public String getName(boolean quoted) {
        String objectName = ref.getObjectName();
        if (quoted) {
            DatabaseIdentifierCache identifierCache = getConnection().getIdentifierCache();
            return identifierCache.getQuotedIdentifier(objectName);
        }
        return objectName;
    }

    @Override
    public boolean needsNameQuoting() {
        String name = getName();
        return name.indexOf('-') > 0 ||
                name.indexOf('.') > 0 ||
                name.indexOf('#') > 0 ||
                getLanguageDialect(SQLLanguage.INSTANCE).isReservedWord(name) ||
                Strings.isMixedCase(name);
    }

    @Override
    @Nullable
    public Icon getIcon() {
        return getObjectType().getIcon();
    }

    @Override
    public String getQualifiedName() {
        return ref.getPath();
    }

    @NotNull
    @Override
    public String getQualifiedName(boolean quoted) {
        if (quoted) {
            DBObject parent = getParentObject();
            if (parent == null) {
                return getName(true);
            } else {
                StringDeBuilder builder = new StringDeBuilder();
                builder.append(getName(true));
                while(parent != null) {
                    builder.prepend('.');
                    builder.prepend(parent.getName(true));
                    parent = parent.getParentObject();
                }
                return builder.toString();
            }
        }
        return ref.getPath();
    }

    @Override
    public String getQualifiedNameWithType() {
        return ref.getQualifiedNameWithType();
    }

    @Override
    @Nullable
    public DBUser getOwner() {
        DBObject parentObject = getParentObject();
        return parentObject == null ? null : parentObject.getOwner();
    }

    @Override
    public Icon getOriginalIcon() {
        return getIcon();
    }

    @Override
    public String getComments() {
        return null;
    }

    @Override
    public String getToolTip() {
        if (isDisposed()) {
            return null;
        }
        return new HtmlToolTipBuilder() {
            @Override
            public void buildToolTip() {
                DBObjectImpl.this.buildToolTip(this);
                String comments = DBObjectImpl.this.getComments();
                if (Strings.isEmptyOrSpaces(comments)) return;

                createEmptyRow();
                String text = escapeXmlEntities(comments).replace("\r\n", "\n").replace("\r", "\n").replace("\n", "<br>");
                append(true, text, null, "#" + toHex(getContextHelpForeground()), false);
            }
        }.getToolTip();
    }

    public void buildToolTip(HtmlToolTipBuilder ttb) {
        ConnectionHandler connection = this.getConnection();
        ttb.append(true, getQualifiedName(), false);
        ttb.append(true, "Connection: ", null, null, false );
        ttb.append(false, connection.getName(), false);
    }

    @NotNull
    @Override
    public ConnectionId getConnectionId() {
        return getConnection().getConnectionId();
    }

    @Override
    @NotNull
    public ConnectionHandler getConnection() {
        return ref.ensureConnection();
    }

    @NotNull
    @Override
    public EnvironmentType getEnvironmentType() {
        ConnectionHandler connection = this.getConnection();
        return connection.getEnvironmentType();
    }

    @Override
    public DBLanguageDialect getLanguageDialect(DBLanguage language) {
        ConnectionHandler connection = this.getConnection();
        return connection.getLanguageDialect(language);
    }

    @Nullable
    @Override
    public DBObjectListContainer getChildObjects() {
        if (isNot(LISTS_LOADED)) {
            return Synchronized.on(this, DBObjectListContainer.class, object -> {
                if (object.isNot(LISTS_LOADED)) {
                    object.initLists(object.getConnection());
                    object.set(LISTS_LOADED, true);
                }
                return childObjects.get(object);
            });
        }
        return childObjects.get(this);
    }

    @NotNull
    protected DBObjectListContainer ensureChildObjects() {
        return childObjects.computeIfAbsent(this, k -> new DBObjectListContainer(k));
    }

    public void visitChildObjects(DBObjectListVisitor visitor, boolean visitInternal) {
        DBObjectListContainer childObjects = getChildObjects();
        if (childObjects != null) childObjects.visit(visitor, visitInternal);
    }

    @Override
    public boolean isEditable() {
        if (isNot(EDITABLE)) return false;

        DBContentType contentType = getContentType();
        if (contentType.has(DBContentType.DATA)) return true;

        if (DatabaseFeature.OBJECT_SOURCE_EDITING.isSupported(this)) return true;
        return false;
    }

    @Nullable
    @Override
    public DBEditableObjectVirtualFile getCachedVirtualFile() {
        return DatabaseFileSystem.getInstance().findDatabaseFile(this);
    }

    @Override
    public <T extends DBObject> T  getChildObject(DBObjectType type, String name, boolean lookupHidden) {
        return cast(getChildObject(type, name, (short) 0, lookupHidden));
    }

    @Override
    public List<String> getChildObjectNames(DBObjectType objectType) {
        DBObjectListContainer childObjects = getChildObjects();
        if (childObjects == null) return Collections.emptyList();

        DBObjectList<?> objectList = childObjects.getObjectList(objectType);
        if (objectList == null || objectList.isEmpty()) return Collections.emptyList();

        return objectList.getObjects().stream().map(o -> o.getName()).collect(Collectors.toList());
    }

    @Override
    public <T extends DBObject> T  getChildObject(DBObjectType type, String name, short overload, boolean lookupHidden) {
        DBObjectListContainer objects = getChildObjects();
        return objects == null ? null : objects.getObject(type, name, overload);
    }

    @Override
    @Nullable
    public <T extends DBObject> T  getChildObject(String name, short overload) {
        DBObjectListContainer objects = getChildObjects();
        return objects == null ? null : objects.getObjectForParentType(getObjectType(), name, overload);
    }

    public <T extends DBObject> T getChildObjectNoLoad(String name) {
        return getChildObjectNoLoad(name, (short) 0);
    }

    public <T extends DBObject> T getChildObjectNoLoad(String name, short overload) {
        DBObjectListContainer childObjects = getChildObjects();
        return childObjects == null ? null : childObjects.getObjectNoLoad(name, overload);
    }

    @Override
    public <T extends DBObject> List<T> getChildObjects(DBObjectType objectType) {
        DBObjectList<T> objects = getChildObjectList(objectType);
        return objects == null ? emptyList() : objects.getObjects();
    }

    @Override
    @Nullable
    public <T extends DBObject> T getChildObject(DBObjectType objectType, String name) {
        DBObjectList<T> objects = getChildObjectList(objectType);
        return objects == null ? null : objects.getObject(name);
    }

    @Override
    public <T extends DBObject> T getChildObject(DBObjectType objectType, String name, short overload) {
        DBObjectList<T> objects = getChildObjectList(objectType);
        return objects == null ? null : objects.getObject(name, overload);
    }

    @Override
    @NotNull
    public <T extends DBObject> List<T> collectChildObjects(DBObjectType objectType) {
        ListCollector<DBObject> collector = ListCollector.basic();
        collectChildObjects(objectType, collector);
        return cast(collector.elements());
    }

    @Override
    public void collectChildObjects(DBObjectType objectType, Consumer<? super DBObject> consumer) {
        DBObjectListContainer childObjects = getChildObjects();
        if (childObjects == null) return;

        Set<DBObjectType> familyTypes = objectType.getFamilyTypes();
        if (familyTypes.size() > 1) {
            for (DBObjectType familyType : familyTypes) {
                CancellableConsumer.checkCancelled(consumer);
                if (objectType != familyType) {
                    if (getObjectType().isParentOf(familyType)) {
                        collectChildObjects(familyType, consumer);
                    }
                } else {
                    DBObjectList<?> objectList = childObjects.getObjectList(objectType);
                    if (objectList != null) {
                        objectList.collectObjects(consumer);
                    }
                }
            }
        } else {
            if (objectType == DBObjectType.ANY) {
                childObjects.visit(o -> o.collectObjects(consumer), false);
            } else {
                DBObjectList<?> objectList = childObjects.getObjectList(objectType);
                if (objectList != null) objectList.collectObjects(consumer);
            }
        }
    }

    @Override
    public DBObjectList<?>[] getChildObjectLists() {
        DBObjectListContainer objects = getChildObjects();
        return objects == null ? DBObjectList.EMPTY_ARRAY : objects.getObjects();
    }

    @Nullable
    @Override
    public <T extends DBObject> DBObjectList<T> getChildObjectList(DBObjectType objectType) {
        DBObjectListContainer objects = getChildObjects();
        return objects == null ? null : objects.getObjectList(objectType);
    }

    @Override
    @NotNull
    public LookupItemBuilder getLookupItemBuilder(DBLanguage language) {
        return LookupItemBuilder.of(this, language);
    }

    @Override
    @NotNull
    public DBObjectVirtualFile<?> getVirtualFile() {
        return DBObjectVirtualFile.of(this);
    }

    @Override
    @Nullable
    public <E extends DatabaseEntity> E getUndisposedEntity() {
        return cast(ref.get());
    }

    @Override
    @Nullable
    public DynamicContent getDynamicContent(DynamicContentType contentType) {
        DBObjectListContainer objects = getChildObjects();
        return objects == null ? null : objects.getDynamicContent(contentType);
    }

    @Override
    public final void reload() {
        refreshObjectComments();
        DBObjectListContainer childObjects = getChildObjects();
        if (childObjects == null) return;

        childObjects.reloadObjects();
    }

    @Override
    public final void refresh() {
        refreshObjectComments();
        Synchronized.on(this, DBObjectImpl.class, object -> {
            if (object.is(REFRESHING)) return;
            try {
                object.set(REFRESHING, true);
                DBObjectListContainer childObjects = object.getChildObjects();
                if (childObjects == null) return;

                childObjects.refreshObjects();
            } finally {
                object.set(REFRESHING, false);
            }
        });
    }

    public final void refresh(@NotNull DBObjectType childObjectType) {
        refreshObjectComments();
        DBObjectList objects = getChildObjectList(childObjectType);
        if (objects == null) return;

        objects.refresh();
    }

    private void refreshObjectComments() {
        if (!(this instanceof DBSchema || this instanceof com.dbn.object.DBDataset || this instanceof com.dbn.object.DBColumn)) return;
        DBSchema schema = getSchema();
        if (schema != null) {
            DBObjectComments comments = schema.getObjectComments();
            comments.invalidate();
        }
    }

    /*********************************************************
     *                   NavigationItem                      *
     *********************************************************/
    @Override
    public ItemPresentation getPresentation() {
        return this;
    }

    public TextAttributesKey getTextAttributesKey() {
        return SQLTextAttributesKeys.IDENTIFIER;
    }

    @Override
    public Icon getIcon(boolean open) {
        return getIcon();
    }

    @Override
    public Icon getIcon(int flags) {
        return getIcon();
    }

    @Override
    public final String getPresentableText() {
        return getPresentableName();
    }

    @Override
    public String getPresentableName() {
        return getName();
    }

    @Override
    public String getPresentableTextDetails() {
        return null;
    }

    @Override
    public String getPresentableTextConditionalDetails() {
        return null;
    }

    @Override
    @NotNull
    public BrowserTreeNode getParent() {
        DBObjectType objectType = getObjectType();
        DBObjectRef<DBObject> parentObjectRef = getParentObjectRef();
        if (parentObjectRef != null){
            DBObject object = parentObjectRef.ensure();

            DBObjectListContainer childObjects = nd(object.getChildObjects());
            DBObjectList parentObjectList = childObjects.resolveObjectList(objectType);
            return nd(parentObjectList);

        } else {
            DBObjectList<?> parentObjectList = getObjectBundle().getObjectList(objectType);
            return nd(parentObjectList);
        }
    }


    // TODO review the need of equals / hashCode
    //    Current issue: weak ref caches cleanup on background disposal
    //     caches may be refreshed before disposer cleans up the data -> refreshed items are disposed
    @Override
    public boolean equals(Object obj) {
        return super.equals(obj);
/*
        if (obj == this) return true;
        if (obj instanceof DBObject) {
            DBObject object = (DBObject) obj;
            return objectRef.equals(object.ref());
        }
        return false;
*/
    }


    public int hashCode() {
        return super.hashCode();
        //return objectRef.hashCode();
    }

    @Override
    @NotNull
    public Project getProject() throws PsiInvalidElementAccessException {
        ConnectionHandler connection = Failsafe.nn(this.getConnection());
        return connection.getProject();
    }

    @Override
    public int compareTo(@NotNull Object o) {
        if (o instanceof DBObject object) {
            return ref.compareTo(object.ref());
        }
        return -1;
    }

    public String toString() {
        return getName();
    }

    protected ObjectTypeFilterSettings getObjectTypeFilterSettings() {
        return getConnection().getSettings().getFilterSettings().getObjectTypeFilterSettings();
    }

    @Override
    public boolean isValid() {
        return !isDisposed();
    }

    @Override
    public boolean isVirtual() {
        return false;
    }

    /*********************************************************
    *               DynamicContentElement                    *
    *********************************************************/

    @Override
    public String getDescription() {
        return getQualifiedName();
    }

    /*********************************************************
    *                      Navigatable                      *
    *********************************************************/
    @Override
    public void navigate(boolean requestFocus) {
        DatabaseBrowserManager browserManager = DatabaseBrowserManager.getInstance(getProject());
        browserManager.navigateToElement(this, requestFocus, true);
    }

    @Override
    public boolean canNavigate() {
        return true;
    }

    /*********************************************************
     *                   PsiElement                          *
     *********************************************************/

    //@Override
    public PsiFile getContainingFile() throws PsiInvalidElementAccessException {
        return DBObjectPsiCache.asPsiFile(this);
    }

    @Override
    public boolean canNavigateToSource() {
        return false;
    }

    @Override
    public boolean isDisposed() {
        return properties.is(DISPOSED);
    }

    @Override
    public void setDisposed(boolean disposed) {
        properties.set(DISPOSED, true);
    }

    @Override
    public void disposeInner() {
        super.disposeInner();
        DBObjectPsiCache.clear(this);
        DBObjectListContainer childObjects = DBObjectImpl.childObjects.remove(this);
        Disposer.dispose(childObjects);
        nullify();
    }

    @Override
    public DBEditableObjectVirtualFile getEditableVirtualFile() {
        return null;
    }

    @Nullable
    @Override
    public String getCodeParseRootId(DBContentType contentType) {
        return null;
    }
}
