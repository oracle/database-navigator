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

package com.dbn.database.common.statement;

import com.dbn.common.data.Data;
import com.dbn.common.routine.ThrowableFunction;
import com.dbn.common.util.TransientId;
import com.dbn.connection.DatabaseInterfacesBundle;
import com.dbn.connection.DatabaseType;
import com.dbn.connection.jdbc.DBNCallableStatement;
import com.dbn.connection.jdbc.DBNConnection;
import com.dbn.connection.jdbc.DBNPreparedStatement;
import com.dbn.database.interfaces.DatabaseCompatibilityInterface;
import com.dbn.database.interfaces.DatabaseInterfaces;
import com.dbn.language.common.quotes.QuoteDefinition;
import lombok.Getter;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.io.CharArrayReader;
import java.io.InputStream;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@NonNls
@Getter
public class StatementDefinition {
    private static final Pattern parameterPattern = Pattern.compile("\\{#(\\d+)}");
    private static final Pattern identifierPattern = Pattern.compile("\\{@(\\d+)}");
    private static final Pattern literalPattern = Pattern.compile("\\{\\$(\\d+)}");
    private static final Pattern placeholderPattern = Pattern.compile("\\{(\\d+)}");

    private final String statementText;
    private final double sinceVersion;

    private final List<Integer> parameterIndices;
    private final List<Integer> identifierIndices;
    private final List<Integer> literalIndices;
    private final List<Integer> placeholderIndices;
    private final List<Integer> silentErrorCodes;

    private final TransientId id = TransientId.create();

    StatementDefinition(String statementText, String prefix, String silentErrorCodes, double sinceVersion) {
        this.sinceVersion = sinceVersion;
        this.parameterIndices = getDynamicContentIndices(statementText, parameterPattern);
        this.identifierIndices = getDynamicContentIndices(statementText, identifierPattern);
        this.literalIndices = getDynamicContentIndices(statementText, literalPattern);
        this.placeholderIndices = getDynamicContentIndices(statementText, placeholderPattern);
        this.silentErrorCodes = Data.csvToList(silentErrorCodes, Integer.class);

        statementText = statementText.trim();
        statementText = statementText.replaceAll("\\t", "    ");
        statementText = statementText.replaceAll("(?m)^ {12}", "");
        if (prefix != null) {
            statementText = statementText.replaceAll("\\[PREFIX]", prefix);
        }


        for (Integer parameterIndex : parameterIndices) {
            statementText = statementText.replaceAll("\\{#" + parameterIndex + "}", "?");
        }

        this.statementText = statementText;
    }

    public boolean isSilentError(SQLException exception) {
        return silentErrorCodes.contains(exception.getErrorCode());
    }

    private List<Integer> getDynamicContentIndices(String statementText, Pattern pattern) {
        ArrayList<Integer> indices = new ArrayList<>();
        Matcher matcher = pattern.matcher(statementText);
        while (matcher.find()) {
            String indexString = matcher.group(1);
            indices.add(Integer.parseInt(indexString));
        }
        return indices;
    }

    public boolean supports(double databaseVersion) {
        return databaseVersion >= sinceVersion;
    }


    DBNPreparedStatement<?> prepareStatement(DBNConnection connection, Object[] arguments) throws SQLException {
        String statementText = prepareStatementText(connection, arguments);

        DBNPreparedStatement<?> preparedStatement = connection.prepareStatementCached(statementText);
        for (int i = 0; i < parameterIndices.size(); i++) {
            Integer argumentIndex = parameterIndices.get(i);
            Object argumentValue = arguments[argumentIndex];
            //todo this is just a workaround . i need to recheck it again .
            if (argumentValue instanceof InputStream inputStream) {
                preparedStatement.setBinaryStream(i + 1, inputStream);
            } else if (argumentValue instanceof char[] chars) {
                preparedStatement.setCharacterStream(i + 1, new CharArrayReader(chars), chars.length);
            } else {
                preparedStatement.setObject(i + 1, argumentValue);
            }
        }
        return preparedStatement;
    }

    DBNCallableStatement prepareCall(DBNConnection connection, Object[] arguments) throws SQLException {
        String statementText = prepareStatementText(connection, arguments);

        DBNCallableStatement callableStatement = connection.prepareCallCached(statementText);
        for (int i = 0; i < parameterIndices.size(); i++) {
            Integer argumentIndex = parameterIndices.get(i);
            Object argumentValue = arguments[argumentIndex];
            callableStatement.setObject(i + 1, argumentValue);
        }
        return callableStatement;
    }

    String prepareStatementText(@NotNull DBNConnection connection, Object... arguments) throws SQLException {
        return prepareStatementText(identifier -> enquoteIdentifier(connection, identifier), arguments);
    }

    String prepareStatementLogText() {
        String statementText = this.statementText;
        for (Integer placeholderIndex : placeholderIndices) {
            statementText = statementText.replaceAll("\\{" + placeholderIndex + "}", "<value>");
        }
        for (Integer identifierIndex : identifierIndices) {
            statementText = statementText.replaceAll("\\{@" + identifierIndex + "}", "<identifier>");
        }
        for (Integer literalIndex : literalIndices) {
            statementText = statementText.replaceAll("\\{\\$" + literalIndex + "}", "<literal>");
        }
        return statementText;
    }

    String prepareStatementText(@NotNull ThrowableFunction<String, String, SQLException> identifierQuoter, Object... arguments) throws SQLException {
        String statementText = this.statementText;
        for (Integer placeholderIndex : placeholderIndices) {
            String placeholderValue = Objects.toString(arguments[placeholderIndex]);
            placeholderValue = Matcher.quoteReplacement(placeholderValue);

            statementText = statementText.replaceAll("\\{" + placeholderIndex + "}", placeholderValue);
        }
        for (Integer identifierIndex : identifierIndices) {
            String identifierValue = identifierQuoter.apply(Objects.toString(arguments[identifierIndex]));
            identifierValue = Matcher.quoteReplacement(identifierValue);

            statementText = statementText.replaceAll("\\{@" + identifierIndex + "}", identifierValue);
        }
        for (Integer literalIndex : literalIndices) {
            String literalValue = SqlLiterals.renderLiteral(arguments[literalIndex]);
            literalValue = Matcher.quoteReplacement(literalValue);

            statementText = statementText.replaceAll("\\{\\$" + literalIndex + "}", literalValue);
        }
        return statementText;
    }

    private static String enquoteIdentifier(@NotNull DBNConnection connection, String identifier) throws SQLException {
        DatabaseType databaseType = connection.getDatabaseType();
        DatabaseInterfaces databaseInterfaces = DatabaseInterfacesBundle.get(databaseType);
        DatabaseCompatibilityInterface compatibilityInterface = databaseInterfaces.getCompatibilityInterface();
        QuoteDefinition identifierQuotes = compatibilityInterface.getIdentifierQuotes();

        if (identifierQuotes.isValidQuoted(identifier)) return identifier;

        return connection.enquoteIdentifier(identifier);
    }

    public int getParameterCount() {
        return parameterIndices.size();
    }

    @Override
    public String toString() {
        return statementText;
    }
}
