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

package com.dbn.database.common.util;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Reads each row into a typed element and closes the result set through {@link ResultSetConsumer}. */
public abstract class ResultSetListReader<T> extends ResultSetConsumer<List<T>> {
    @Override
    protected final List<T> read(ResultSet resultSet) throws SQLException {
        List<T> elements = new ArrayList<>();
        while (resultSet.next()) {
            elements.add(readRow(resultSet));
        }
        return elements;
    }

    protected abstract T readRow(ResultSet resultSet) throws SQLException;
}
