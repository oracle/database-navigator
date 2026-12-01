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

package com.dbn.object.impl;

import com.dbn.browser.DatabaseBrowserUtils;
import com.dbn.browser.model.BrowserTreeNode;
import com.dbn.browser.ui.HtmlToolTipBuilder;
import com.dbn.common.dispose.Disposer;
import com.dbn.common.dispose.Sticky;
import com.dbn.common.icon.Icons;
import com.dbn.common.latent.Latent;
import com.dbn.common.load.ProgressMonitor;
import com.dbn.common.util.Lists;
import com.dbn.common.util.Strings;
import com.dbn.connection.ConnectionHandler;
import com.dbn.connection.DatabaseEntity;
import com.dbn.connection.SchemaId;
import com.dbn.database.common.metadata.def.DBSchemaMetadata;
import com.dbn.object.DBAIProfile;
import com.dbn.object.DBCluster;
import com.dbn.object.DBColumn;
import com.dbn.object.DBConstraint;
import com.dbn.object.DBCredential;
import com.dbn.object.DBDatabaseLink;
import com.dbn.object.DBDatabaseTrigger;
import com.dbn.object.DBDataset;
import com.dbn.object.DBDatasetTrigger;
import com.dbn.object.DBDatasourceConfig;
import com.dbn.object.DBDimension;
import com.dbn.object.DBFunction;
import com.dbn.object.DBIndex;
import com.dbn.object.DBJavaClass;
import com.dbn.object.DBJavaMethod;
import com.dbn.object.DBJavaResource;
import com.dbn.object.DBJsonView;
import com.dbn.object.DBMaterializedView;
import com.dbn.object.DBMethod;
import com.dbn.object.DBMiningModel;
import com.dbn.object.DBPackage;
import com.dbn.object.DBProcedure;
import com.dbn.object.DBProgram;
import com.dbn.object.DBSchema;
import com.dbn.object.DBSequence;
import com.dbn.object.DBSynonym;
import com.dbn.object.DBTable;
import com.dbn.object.DBType;
import com.dbn.object.DBUser;
import com.dbn.object.DBView;
import com.dbn.object.common.DBObject;
import com.dbn.object.common.DBRootObjectImpl;
import com.dbn.object.common.DBSchemaObject;
import com.dbn.object.description.DBObjectDescriptionCache;
import com.dbn.object.common.list.DBObjectList;
import com.dbn.object.common.list.DBObjectListContainer;
import com.dbn.object.common.list.DBObjectListVisitor;
import com.dbn.object.filter.type.ObjectTypeFilterSettings;
import com.dbn.object.type.DBObjectType;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.dbn.common.content.DynamicContentProperty.ERROR;
import static com.dbn.common.content.DynamicContentProperty.GROUPED;
import static com.dbn.common.content.DynamicContentProperty.HIDDEN;
import static com.dbn.common.content.DynamicContentProperty.INTERNAL;
import static com.dbn.common.dispose.Failsafe.nd;
import static com.dbn.common.util.Commons.coalesce;
import static com.dbn.common.util.Commons.nvl;
import static com.dbn.common.util.Unsafe.cast;
import static com.dbn.database.DatabaseFeature.OBJECT_DESCRIPTIONS;
import static com.dbn.object.common.property.DBObjectProperty.DEBUGGABLE;
import static com.dbn.object.common.property.DBObjectProperty.EMPTY_SCHEMA;
import static com.dbn.object.common.property.DBObjectProperty.INVALIDABLE;
import static com.dbn.object.common.property.DBObjectProperty.PUBLIC_SCHEMA;
import static com.dbn.object.common.property.DBObjectProperty.ROOT_OBJECT;
import static com.dbn.object.common.property.DBObjectProperty.SCHEMA_OBJECT;
import static com.dbn.object.common.property.DBObjectProperty.SYSTEM_SCHEMA;
import static com.dbn.object.common.property.DBObjectProperty.USER_SCHEMA;
import static com.dbn.object.common.status.DBObjectStatus.DEBUG;
import static com.dbn.object.common.status.DBObjectStatus.VALID;
import static com.dbn.object.type.DBObjectRelationType.COLUMN_COLUMN;
import static com.dbn.object.type.DBObjectRelationType.CONSTRAINT_COLUMN;
import static com.dbn.object.type.DBObjectRelationType.INDEX_COLUMN;
import static com.dbn.object.type.DBObjectRelationType.JSON_VIEW_TABLE;
import static com.dbn.object.type.DBObjectType.AI_PROFILE;
import static com.dbn.object.type.DBObjectType.ANY;
import static com.dbn.object.type.DBObjectType.ARGUMENT;
import static com.dbn.object.type.DBObjectType.CLUSTER;
import static com.dbn.object.type.DBObjectType.COLUMN;
import static com.dbn.object.type.DBObjectType.CONSTRAINT;
import static com.dbn.object.type.DBObjectType.CREDENTIAL;
import static com.dbn.object.type.DBObjectType.DATABASE_TRIGGER;
import static com.dbn.object.type.DBObjectType.DATASET_TRIGGER;
import static com.dbn.object.type.DBObjectType.DATASOURCE_CONFIG;
import static com.dbn.object.type.DBObjectType.DBLINK;
import static com.dbn.object.type.DBObjectType.DIMENSION;
import static com.dbn.object.type.DBObjectType.FUNCTION;
import static com.dbn.object.type.DBObjectType.INDEX;
import static com.dbn.object.type.DBObjectType.JAVA_CLASS;
import static com.dbn.object.type.DBObjectType.JAVA_FIELD;
import static com.dbn.object.type.DBObjectType.JAVA_INNER_CLASS;
import static com.dbn.object.type.DBObjectType.JAVA_METHOD;
import static com.dbn.object.type.DBObjectType.JAVA_PARAMETER;
import static com.dbn.object.type.DBObjectType.JAVA_PRIMITIVE;
import static com.dbn.object.type.DBObjectType.JAVA_RESOURCE;
import static com.dbn.object.type.DBObjectType.JSON_VIEW;
import static com.dbn.object.type.DBObjectType.MATERIALIZED_VIEW;
import static com.dbn.object.type.DBObjectType.MINING_MODEL;
import static com.dbn.object.type.DBObjectType.NESTED_TABLE;
import static com.dbn.object.type.DBObjectType.NESTED_TABLE_COLUMN;
import static com.dbn.object.type.DBObjectType.PACKAGE;
import static com.dbn.object.type.DBObjectType.PACKAGE_FUNCTION;
import static com.dbn.object.type.DBObjectType.PACKAGE_PROCEDURE;
import static com.dbn.object.type.DBObjectType.PACKAGE_TYPE;
import static com.dbn.object.type.DBObjectType.PROCEDURE;
import static com.dbn.object.type.DBObjectType.SCHEMA;
import static com.dbn.object.type.DBObjectType.SEQUENCE;
import static com.dbn.object.type.DBObjectType.SYNONYM;
import static com.dbn.object.type.DBObjectType.TABLE;
import static com.dbn.object.type.DBObjectType.TYPE;
import static com.dbn.object.type.DBObjectType.TYPE_ATTRIBUTE;
import static com.dbn.object.type.DBObjectType.TYPE_FUNCTION;
import static com.dbn.object.type.DBObjectType.TYPE_PROCEDURE;
import static com.dbn.object.type.DBObjectType.VIEW;

class DBSchemaImpl extends DBRootObjectImpl<DBSchemaMetadata> implements DBSchema {
    @Sticky
    private final DBObjectDescriptionCache descriptions = new DBObjectDescriptionCache(this);
    private Latent<List<DBColumn>> primaryKeyColumns;
    private Latent<List<DBColumn>> foreignKeyColumns;

    DBSchemaImpl(ConnectionHandler connection, DBSchemaMetadata metadata) throws SQLException {
        super(connection, metadata);
    }

    @Override
    public String getObjectDescription(String parentName, String childName) {
        if (isDisposed()) return null;
        if (!OBJECT_DESCRIPTIONS.isSupported(this)) return  null;

        return descriptions.getDescription(parentName, childName);
    }

    @Override
    public boolean loadObjectDescriptions() {
        if (isDisposed() || !OBJECT_DESCRIPTIONS.isSupported(this)) return false;
        descriptions.load();
        return descriptions.isReady() && descriptions.isNot(ERROR);
    }

    @Override
    public void refreshObjectComments() {
        if (!isDisposed()) descriptions.invalidate();
    }

    @Override
    public void disposeInner() {
        Disposer.dispose(descriptions);
        super.disposeInner();
    }

    @Override
    protected String initObject(ConnectionHandler connection, DBObject parentObject, DBSchemaMetadata metadata) throws SQLException {
        String name = metadata.getSchemaName();
        set(PUBLIC_SCHEMA, metadata.isPublic());
        set(SYSTEM_SCHEMA, metadata.isSystem());
        set(EMPTY_SCHEMA, metadata.isEmpty());
        set(USER_SCHEMA, Strings.equalsIgnoreCase(name, connection.getUserName()));
        return name;
    }

    @Override
    protected void initLists(ConnectionHandler connection) {
        DBObjectListContainer childObjects = ensureChildObjects();

        DBObjectList<DBObject> tables = childObjects.createObjectList(TABLE, this);
        DBObjectList<DBObject> jsonViews = childObjects.createObjectList(JSON_VIEW, this);
        childObjects.createObjectList(VIEW,              this);
        childObjects.createObjectList(MATERIALIZED_VIEW, this);
        childObjects.createObjectList(SYNONYM,           this);
        childObjects.createObjectList(SEQUENCE,          this);
        childObjects.createObjectList(PROCEDURE,         this);
        childObjects.createObjectList(FUNCTION,          this);
        childObjects.createObjectList(PACKAGE,           this);
        childObjects.createObjectList(TYPE,              this);
        childObjects.createObjectList(DATABASE_TRIGGER,  this);
        childObjects.createObjectList(JAVA_PRIMITIVE,    this);
        childObjects.createObjectList(JAVA_CLASS,        this);
        childObjects.createObjectList(JAVA_RESOURCE,     this);
        childObjects.createObjectList(DIMENSION,         this);
        childObjects.createObjectList(CLUSTER,           this);
        childObjects.createObjectList(DBLINK,            this);
        childObjects.createObjectList(CREDENTIAL,        this);
        childObjects.createObjectList(AI_PROFILE,        this);
        childObjects.createObjectList(MINING_MODEL,      this);
        childObjects.createObjectList(DATASOURCE_CONFIG, this);
        DBObjectList<DBConstraint> constraints = childObjects.createObjectList(CONSTRAINT, this, INTERNAL, GROUPED);
        DBObjectList<DBIndex> indexes          = childObjects.createObjectList(INDEX,      this, INTERNAL, GROUPED);
        DBObjectList<DBColumn> columns         = childObjects.createObjectList(COLUMN,     this, INTERNAL, GROUPED, HIDDEN);

        childObjects.createObjectList(DATASET_TRIGGER,     this, INTERNAL, GROUPED);
        childObjects.createObjectList(NESTED_TABLE,        this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(NESTED_TABLE_COLUMN, this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(PACKAGE_FUNCTION,    this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(PACKAGE_PROCEDURE,   this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(PACKAGE_TYPE,        this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(TYPE_ATTRIBUTE,      this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(TYPE_FUNCTION,       this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(TYPE_PROCEDURE,      this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(JAVA_FIELD,          this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(JAVA_METHOD,         this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(JAVA_PARAMETER,      this, INTERNAL, GROUPED, HIDDEN);
        childObjects.createObjectList(JAVA_INNER_CLASS,    this, INTERNAL, GROUPED);
        childObjects.createObjectList(ARGUMENT,            this, INTERNAL, GROUPED, HIDDEN);

        //ol.createHiddenObjectList(DBObjectType.TYPE_METHOD, this, TYPE_METHODS_LOADER);

        childObjects.createObjectRelationList(CONSTRAINT_COLUMN, this, constraints, columns, INTERNAL, GROUPED);
        childObjects.createObjectRelationList(COLUMN_COLUMN, this, columns, columns, INTERNAL, GROUPED);
        childObjects.createObjectRelationList(INDEX_COLUMN, this, indexes, columns, INTERNAL, GROUPED);
        childObjects.createObjectRelationList(JSON_VIEW_TABLE, this, jsonViews, tables, INTERNAL, GROUPED);

        this.primaryKeyColumns = Latent.mutable(
                () -> nd(columns).getSignature(),
                () -> nvl(Lists.filter(nd(columns).getObjects(), c -> c.isPrimaryKey()), Collections.emptyList()));

        this.foreignKeyColumns = Latent.mutable(
                () -> nd(columns).getSignature(),
                () -> nvl(Lists.filter(nd(columns).getObjects(), c -> c.isForeignKey()), Collections.emptyList()));
    }

    @Override
    public void initProperties() {
        properties.set(ROOT_OBJECT, true);
    }

    @Nullable
    @Override
    public DBUser getOwner() {
        return getObjectBundle().getUser(getName());
    }

    @Override
    public DBSchema getSchema() {
        return this;
    }

    @Override
    public SchemaId getSchemaId() {
        return SchemaId.get(getName());
    }

    @Override
    public @Nullable Icon getIcon() {
        return isSystemSchema() ? Icons.DBO_SCHEMA_DISABLED : Icons.DBO_SCHEMA;
    }

    @NotNull
    @Override
    public DBObjectType getObjectType() {
        return SCHEMA;
    }

    @Override
    public boolean isPublicSchema() {
        return is(PUBLIC_SCHEMA);
    }

    @Override
    public boolean isUserSchema() {
        return is(USER_SCHEMA);
    }

    @Override
    public boolean isSystemSchema() {
        return is(SYSTEM_SCHEMA);
    }

    @Override
    public boolean isEmptySchema() {
        return is(EMPTY_SCHEMA);
    }

    @Override
    public <T extends DBObject> T  getChildObject(DBObjectType type, String name, short overload, boolean lookupHidden) {
        if (type != ANY && !type.isSchemaObject()) return null;

        DBObject object;
        if (type == JAVA_CLASS) {
            object = coalesce(
                    () -> super.getChildObject(JAVA_CLASS, name, overload, lookupHidden),
                    () -> super.getChildObject(JAVA_PRIMITIVE, name, overload, lookupHidden),
                    () -> super.getChildObject(JAVA_INNER_CLASS, name, overload, lookupHidden));
        } else {
            object = super.getChildObject(type, name, overload, lookupHidden);
        }

        if (object == null && type != SYNONYM) {
            DBSynonym synonym = super.getChildObject(SYNONYM, name, overload, lookupHidden);
            if (synonym != null) {
                DBObjectType underlyingObjectType = synonym.getUnderlyingObjectType();
                if (underlyingObjectType != null && underlyingObjectType.matches(type)) {
                    return cast(synonym);
                }
            }
        } else {
            return cast(object);
        }
        return null;
    }

    @Override
    public List<DBTable> getTables() {
        return getChildObjects(TABLE);
    }

    @Override
    public List<DBView> getViews() {
        return getChildObjects(VIEW);
    }

    @Override
    public List<DBMaterializedView> getMaterializedViews() {
        return getChildObjects(MATERIALIZED_VIEW);
    }

    @Override
    public List<DBJsonView> getJsonViews() {
        return getChildObjects(JSON_VIEW);
    }

    @Override
    public List<DBIndex> getIndexes() {
        return getChildObjects(INDEX);
    }

    @Override
    public List<DBSynonym> getSynonyms() {
        return getChildObjects(SYNONYM);
    }

    @Override
    public List<DBSequence> getSequences() {
        return getChildObjects(SEQUENCE);
    }

    @Override
    public List<DBProcedure> getProcedures() {
        return getChildObjects(PROCEDURE);
    }

    @Override
    public List<DBFunction> getFunctions() {
        return getChildObjects(FUNCTION);
    }

    @Override
    public List<DBPackage> getPackages() {
        return getChildObjects(PACKAGE);
    }

    public List<DBColumn> getPrimaryKeyColumns() {
        return primaryKeyColumns.get();
    }

    public List<DBColumn> getForeignKeyColumns() {
        return foreignKeyColumns.get();
    }

    @Override
    public List<DBDatasetTrigger> getDatasetTriggers() {
        return getChildObjects(DATASET_TRIGGER);
    }

    @Override
    public List<DBDatabaseTrigger> getDatabaseTriggers() {
        return getChildObjects(DATABASE_TRIGGER);
    }

    @Override
    public List<DBType> getTypes() {
        return getChildObjects(TYPE);
    }

    @Override
    public List<DBDimension> getDimensions() {
        return getChildObjects(DIMENSION);
    }

    @Override
    public List<DBCluster> getClusters() {
        return getChildObjects(CLUSTER);
    }

    @Override
    public List<DBCredential> getCredentials() {
        return getChildObjects(CREDENTIAL);
    }

    @Override
    public List<DBDatasourceConfig> getDatasourceConfigs() {
        return getChildObjects(DATASOURCE_CONFIG);
    }

    @Override
    public List<DBAIProfile> getAIProfiles() {
        return getChildObjects(AI_PROFILE);
    }

    @Override
    public List<DBMiningModel> getMiningModels() {
        return getChildObjects(MINING_MODEL);
    }



    @Override
    public List<DBDatabaseLink> getDatabaseLinks() {
        return getChildObjects(DBLINK);
    }

    @Override
    public List<DBJavaClass> getJavaPrimitives() {
        return getChildObjects(JAVA_PRIMITIVE);
    }

    @Override
    public List<DBJavaClass> getJavaClasses() {
        return getChildObjects(JAVA_CLASS);
    }

    @Override
    public List<DBJavaMethod> getJavaMethods() {
        return getChildObjects(JAVA_METHOD);
    }

    @Override
    public List<DBJavaResource> getJavaResources() {
        return getChildObjects(JAVA_RESOURCE);
    }

    @Override
    public DBTable getTable(String name) {
        return getChildObject(TABLE, name);
    }

    @Override
    public DBView getView(String name) {
        return getChildObject(VIEW, name);
    }

    @Override
    public DBJsonView getJsonView(String name) {
        return getChildObject(JSON_VIEW, name);
    }

    @Override
    public DBMaterializedView getMaterializedView(String name) {
        return getChildObject(MATERIALIZED_VIEW, name);
    }

    @Override
    public DBIndex getIndex(String name) {
        return getChildObject(INDEX, name);
    }

    @Override
    public DBCluster getCluster(String name) {
        return getChildObject(CLUSTER, name);
    }

    @Override
    public DBCredential getCredential(String name) {
        return getChildObject(CREDENTIAL, name);
    }

    @Override
    public DBDatasourceConfig getDatasourceConfig(String name) {
        return getChildObject(DATASOURCE_CONFIG, name);
    }

    @Override
    public DBCredential getAIProfile(String name) {
        return getChildObject(AI_PROFILE, name);
    }

    @Override
    public DBMiningModel getAIModel(String name) {
        return getChildObject(MINING_MODEL, name);
    }

    @Override
    public DBDatabaseLink getDatabaseLink(String name) {
        return getChildObject(DBLINK, name);
    }

    @Override
    public DBJavaClass getJavaPrimitive(String name) {
        return getChildObject(JAVA_PRIMITIVE, name);
    }

    @Override
    public DBJavaClass getJavaClass(String name) {
        return coalesce(
                () -> getChildObject(JAVA_PRIMITIVE, name),
                () -> getChildObject(JAVA_CLASS, name),
                () -> getChildObject(JAVA_INNER_CLASS, name));
    }

    @Override
    public DBJavaResource getJavaResource(String name) {
        return getChildObject(JAVA_RESOURCE, name);
    }


    @Override
    public List<DBDataset> getDatasets() {
        List<DBDataset> datasets = new ArrayList<>();
        datasets.addAll(getTables());
        datasets.addAll(getViews());
        datasets.addAll(getMaterializedViews());
        return datasets;
    }


    @Override
    public DBDataset getDataset(String name) {
        DBDataset dataset = getTable(name);
        if (dataset != null) return dataset;

        dataset = getView(name);
        if (dataset != null) return dataset;


        if (JSON_VIEW.isSupported(this)) {
            dataset = getJsonView(name);
            if (dataset != null) return dataset;
        }

        if (MATERIALIZED_VIEW.isSupported(this)) {
            dataset = getMaterializedView(name);
            if (dataset != null) return dataset;
        }

        return dataset;
    }

    @Nullable
    private <T extends DBSchemaObject> T getObjectFallbackOnSynonym(DBObjectType objectType, String name) {
        DBObjectList<T> objects = getChildObjectList(objectType);
        if (objects == null) return null;

        T object = objects.getObject(name);
        if (object != null) return object;

        if (!SYNONYM.isSupported(this)) return null;
        DBSynonym synonym = getChildObject(SYNONYM, name);
        if (synonym == null) return null;

        DBObject underlyingObject = synonym.getUnderlyingObject();
        if (underlyingObject == null) return null;
        if (underlyingObject.getObjectType() != objects.getObjectType()) return null;

        return cast(underlyingObject);

    }

    @Override
    public DBType getType(String name) {
        return getObjectFallbackOnSynonym(TYPE, name);
    }

    @Override
    public DBPackage getPackage(String name) {
        return getObjectFallbackOnSynonym(PACKAGE, name);
    }

    @Override
    public DBProcedure getProcedure(String name, short overload) {
        return overload > 0 ?
                getChildObject(PROCEDURE, name, overload) :
                getObjectFallbackOnSynonym(PROCEDURE, name);
    }

    @Override
    public DBFunction getFunction(String name, short overload) {
        return overload > 0 ?
                getChildObject(FUNCTION, name, overload) :
                getObjectFallbackOnSynonym(FUNCTION, name);
    }

    @Override
    public DBSynonym getSynonym(String name) {
        return getChildObject(SYNONYM, name);
    }

    @Override
    public DBProgram getProgram(String name) {
        DBProgram program = getPackage(name);
        if (program == null) program = getType(name);
        return program;
    }

    @Override
    public DBMethod getMethod(String name, DBObjectType methodType, short overload) {
        if (methodType == null) {
            DBMethod method = getProcedure(name, overload);
            if (method == null) method = getFunction(name, overload);
            return method;
        } else if (methodType == PROCEDURE) {
            return getProcedure(name, overload);
        } else if (methodType == FUNCTION) {
            return getFunction(name, overload);
        }
        return null;
    }

    @Override
    public DBMethod getMethod(String name, short overload) {
        return getMethod(name, null, overload);
    }

    @Override
    public boolean isParentOf(DBObject object) {
        if (object instanceof DBSchemaObject schemaObject) {
            return schemaObject.is(SCHEMA_OBJECT) && this.equals(schemaObject.getSchema());

        }
        return false;
    }

    @Override
    public SchemaId getIdentifier() {
        return SchemaId.get(getName());
    }

    public Set<DatabaseEntity> resetObjectsStatus() {
        ObjectStatusUpdater updater = new ObjectStatusUpdater();
        ensureChildObjects().visit(updater, true);
        return updater.getRefreshNodes();
    }

    @Getter
    static class ObjectStatusUpdater implements DBObjectListVisitor {
        private final Set<DatabaseEntity> refreshNodes = new HashSet<>();

        @Override
        public void visit(DBObjectList<?> objectList) {
            if (objectList.isDirty()) return;
            if (objectList.isLoading()) return;
            if (objectList.isInternal()) return;
            if (!objectList.isLoaded()) return;

            List<DBObject> objects = cast(objectList.getObjects());
            for (DBObject object : objects) {
                ProgressMonitor.checkCancelled();

                if (object instanceof DBSchemaObject schemaObject) {
                    if (schemaObject.is(INVALIDABLE)) {
                        if (schemaObject.setStatus(VALID, true)) {
                            refreshNodes.add(object.getParent());
                        }
                    }
                    if (schemaObject.is(DEBUGGABLE)) {
                        if (schemaObject.setStatus(DEBUG, false)) {
                            refreshNodes.add(object.getParent());
                        }
                    }
                } else {
                    break;
                }
            }
        }
    }

    @Override
    public void buildToolTip(HtmlToolTipBuilder ttb) {
        ttb.append(true, getObjectType().getName(), true);
        ttb.createEmptyRow();
        super.buildToolTip(ttb);
    }

    /*********************************************************
     *                     TreeElement                       *
     *********************************************************/
    @Override
    @NotNull
    public List<BrowserTreeNode> buildPossibleTreeChildren() {
        return DatabaseBrowserUtils.createList(
                getChildObjectList(TABLE),
                getChildObjectList(VIEW),
                getChildObjectList(JSON_VIEW),
                getChildObjectList(MATERIALIZED_VIEW),
                getChildObjectList(SYNONYM),
                getChildObjectList(SEQUENCE),
                getChildObjectList(PROCEDURE),
                getChildObjectList(FUNCTION),
                getChildObjectList(PACKAGE),
                getChildObjectList(TYPE),
                getChildObjectList(DATABASE_TRIGGER),
                getChildObjectList(JAVA_CLASS),
                getChildObjectList(JAVA_RESOURCE),
                getChildObjectList(DIMENSION),
                getChildObjectList(CLUSTER),
                getChildObjectList(DBLINK),
                getChildObjectList(CREDENTIAL),
                getChildObjectList(AI_PROFILE),
                getChildObjectList(MINING_MODEL),
                getChildObjectList(DATASOURCE_CONFIG));
    }

    @Override
    public boolean hasVisibleTreeChildren() {
        ObjectTypeFilterSettings settings = getObjectTypeFilterSettings();
        return
            settings.isVisible(TABLE) ||
            settings.isVisible(VIEW) ||
            settings.isVisible(JSON_VIEW) ||
            settings.isVisible(MATERIALIZED_VIEW) ||
            settings.isVisible(SYNONYM) ||
            settings.isVisible(SEQUENCE) ||
            settings.isVisible(PROCEDURE) ||
            settings.isVisible(FUNCTION) ||
            settings.isVisible(PACKAGE) ||
            settings.isVisible(TYPE) ||
            settings.isVisible(DATABASE_TRIGGER) ||
            settings.isVisible(JAVA_CLASS) ||
            settings.isVisible(JAVA_RESOURCE) ||
            settings.isVisible(DIMENSION) ||
            settings.isVisible(CLUSTER) ||
            settings.isVisible(DBLINK) ||
            settings.isVisible(CREDENTIAL) ||
            settings.isVisible(AI_PROFILE) ||
            settings.isVisible(MINING_MODEL) ||
            settings.isVisible(DATASOURCE_CONFIG);
    }
}
