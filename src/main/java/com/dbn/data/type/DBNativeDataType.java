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

package com.dbn.data.type;

import com.dbn.common.content.DynamicContentElement;
import com.dbn.common.content.DynamicContentType;
import com.dbn.common.dispose.StatefulDisposableBase;
import com.dbn.common.util.Strings;
import com.dbn.connection.jdbc.DBNCallableStatement;
import com.dbn.data.value.ValueAdapter;
import com.dbn.database.common.util.DataTypeParseAdapter;
import lombok.Getter;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;

import static com.dbn.common.util.Unsafe.silent;
import static com.dbn.connection.ResultSets.getColumnValue;
import static com.dbn.connection.ResultSets.updateColumnValue;
import static com.dbn.connection.Statements.setParameterValue;
import static com.dbn.data.type.GenericDataType.ARRAY;
import static com.dbn.data.type.GenericDataType.BLOB;
import static com.dbn.data.type.GenericDataType.CLOB;
import static com.dbn.data.type.GenericDataType.COLLECTION;
import static com.dbn.data.type.GenericDataType.CURSOR;
import static com.dbn.data.type.GenericDataType.FILE;
import static com.dbn.data.type.GenericDataType.ROWID;
import static com.dbn.data.type.GenericDataType.TABLE;
import static com.dbn.data.type.GenericDataType.XMLTYPE;
import static com.dbn.diagnostics.Diagnostics.conditionallyLog;

@Slf4j
@NonNls
@Getter
public class DBNativeDataType extends StatefulDisposableBase implements DynamicContentElement{
    private final DataTypeDefinition definition;

    public DBNativeDataType(DataTypeDefinition definition) {
        this.definition = definition;
    }

    @NotNull
    @Override
    public String getName() {
        return definition.getName();
    }

    public GenericDataType getGenericDataType() {
        return definition.getGenericDataType();
    }

    public boolean isPseudoNative() {
        return definition.isPseudoNative();
    }

    public boolean isLargeObject() {
        return getGenericDataType().isLOB();
    }

    public boolean isCollection() {
        return getGenericDataType().is(ARRAY, COLLECTION, TABLE);
    }

    public Object getValueFromResultSet(ResultSet resultSet, int columnIndex) {
        // FIXME: add support for stream updatable types

        GenericDataType genericDataType = definition.getGenericDataType();
        if (genericDataType == ROWID) return "[ROWID]";
        if (genericDataType == FILE) return "[FILE]";

        Object valueAdapter = createValueAdapter(resultSet, columnIndex, genericDataType);
        if (valueAdapter != null) return valueAdapter;

        Class<?> clazz = definition.getTypeClass();
        try {
            if (Number.class.isAssignableFrom(clazz) && resultSet.getString(columnIndex) == null) {
                // mysql converts null numbers to 0!!!
                // FIXME make this database dependent (e.g. in CompatibilityInterface).
                return null;
            }

            DataTypeParseAdapter parseAdapter = definition.getParseAdapter();
            if (parseAdapter != null) {
                String stringValue = resultSet.getString(columnIndex);
                return parseAdapter.parse(stringValue);
            }

            return getColumnValue(resultSet, columnIndex, clazz);
        } catch (Throwable e) {
            conditionallyLog(e);
            return silent(null, () -> resolveConversionFailure(resultSet, columnIndex, clazz, e));
        }
    }

    @Nullable
    private Object createValueAdapter(ResultSet resultSet, int columnIndex, GenericDataType genericDataType) {
        try {
            return ValueAdapter.create(genericDataType, resultSet, columnIndex);
        } catch (Throwable e) {
            conditionallyLog(e);
            return silent(null, () -> {
                Object object = resultSet.getObject(columnIndex);
                log.error("Error creating result-set value for {} '{}'. (data type definition {})", genericDataType, object, definition, e);
                return null;
            });
        }
    }

    @Nullable
    @SneakyThrows
    private Object resolveConversionFailure(ResultSet resultSet, int columnIndex, Class<?> expectedClass, Throwable err) {
        Object object;
        try {
            object = resultSet.getObject(columnIndex);
        } catch (SQLException e) {
            if (!Number.class.isAssignableFrom(expectedClass)) throw e;
            conditionallyLog(e);
            return resultSet.getString(columnIndex);
        }
        // TODO odd values resolvers
        if (object instanceof String && Strings.isEmpty((String) object)) {
            return null;
        } else if (object instanceof Double && ((Double) object).isNaN()) {
            // DBNE-4151
            return null;
        } else if (object instanceof Long && Integer.class.isAssignableFrom(expectedClass)) {
            // odd jdbc implementations allowing long for data type int java.sql.Types.INTEGER
            return object;
        } else if (object instanceof Timestamp && Long.class.isAssignableFrom(expectedClass)) {
            // DBNE-432
            return ((Timestamp) object).getTime();
        } else if (object instanceof Number number && java.util.Date.class.isAssignableFrom(expectedClass)) {
            // fallback for dates stored as milliseconds (sqlite?)
            long longValue = number.longValue();
            return expectedClass == Date.class ? new Date(longValue) :
                    expectedClass == Time.class ? new Time(longValue) :
                    expectedClass == Timestamp.class ? new Timestamp(longValue) : null;
        } else {
            String objectClass = object == null ? "" : object.getClass().getName();
            log.error("Error resolving result-set value for {} '{}'. (data type definition {})", objectClass, object, definition, err);
            return object;
        }
    }

    public void setValueToResultSet(ResultSet resultSet, int columnIndex, Object value) throws SQLException {
        // FIXME: add support for stream updatable types
        GenericDataType genericDataType = definition.getGenericDataType();
        if (genericDataType == BLOB) return;
        if (genericDataType == CLOB) return;
        if (genericDataType == XMLTYPE) return;
        if (genericDataType == ROWID) return;
        if (genericDataType == FILE) return;
        if (genericDataType == ARRAY) return;

        if (value == null) {
            updateColumnValue(resultSet, columnIndex, null);
        } else {
            Class clazz = definition.getTypeClass();
            Object typedValue = convertValue(value, clazz);
            updateColumnValue(resultSet, columnIndex, typedValue, clazz);
        }
    }

    public Object getValueFromStatement(DBNCallableStatement callableStatement, int parameterIndex) throws SQLException {
        GenericDataType genericDataType = definition.getGenericDataType();
        @Nullable ValueAdapter<?> valueAdapter = ValueAdapter.create(genericDataType, callableStatement, parameterIndex);
        if (valueAdapter != null) return valueAdapter;
        return callableStatement.getObject(parameterIndex);
    }

    public <T> void setValueToStatement(PreparedStatement statement, int parameterIndex, T value) throws SQLException {
        GenericDataType genericDataType = definition.getGenericDataType();
        @Nullable ValueAdapter<T> valueAdapter = ValueAdapter.create(genericDataType);
        if (valueAdapter != null) {
            valueAdapter.write(statement.getConnection(), statement, parameterIndex, value);
            return;
        }
        if (genericDataType == CURSOR) return;// not supported

        DataTypeParseAdapter<T> parseAdapter = definition.getParseAdapter();
        if (parseAdapter != null) {
            String stringValue =  parseAdapter.toString(value);
            statement.setString(parameterIndex, stringValue);
            return;
        }

        if (value == null) {
            setParameterValue(statement, parameterIndex, null);
        } else {
            Class clazz = definition.getTypeClass();
            Object typedValue = convertValue(value, clazz);
            setParameterValue(statement, parameterIndex, typedValue, clazz);
        }
    }

    private Object convertValue(Object value, Class clazz) throws SQLException {
        if (clazz.isAssignableFrom(value.getClass())) return value;

        try {
            Object convertedValue = definition.convert(value);
            if (convertedValue == null || clazz.isAssignableFrom(convertedValue.getClass())) return convertedValue;
        } catch (Throwable e) {
            throw new SQLException("Can not convert \"" + value + "\" into " + definition.getName(), e);
        }

        throw new SQLException("Can not convert \"" + value + "\" into " + definition.getName());
    }

    public int getSqlType(){
        return definition.getSqlType();
    }


    public String toString() {
        return definition.getName();
    }

    /*********************************************************
     *                 DynamicContentElement                 *
     *********************************************************/

    @Override
    public String getDescription() {
        return null;
    }

    @Override
    public DynamicContentType getDynamicContentType() {
        return null;
    }

    @Override
    public int compareTo(@NotNull Object o) {
        DBNativeDataType remote = (DBNativeDataType) o;
        return getName().compareTo(remote.getName());
    }

    @Override
    public void disposeInner() {
        nullify();
    }
}
