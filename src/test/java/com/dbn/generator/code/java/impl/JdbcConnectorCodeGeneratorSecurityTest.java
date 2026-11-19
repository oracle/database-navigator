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

package com.dbn.generator.code.java.impl;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

public class JdbcConnectorCodeGeneratorSecurityTest {

    @Test
    public void escapesJavaStringLiteralContent() {
        String payload = "\"; throw new RuntimeException(); //\n\\";

        String escaped = JdbcConnectorCodeGenerator.toJavaStringLiteralContent(payload);

        assertEquals("\\\"; throw new RuntimeException(); //\\n\\\\", escaped);
    }

    @Test
    public void rendersCustomPropertiesAsEscapedSourceLines() {
        List<JdbcConnectorProperty> properties = List.of(
                new JdbcConnectorProperty("normal", "value", "<configure-value>"),
                new JdbcConnectorProperty("bad\", ignored", "\"; throw new RuntimeException(); //", "<configure-value>"),
                new JdbcConnectorProperty("comma=value", "a,b=c", "<configure-value>"));
        properties.forEach(property -> property.setSelected(true));

        String source = JdbcConnectorCodeGenerator.toPropertiesSource(properties);

        assertEquals(
                "properties.put(\"normal\", \"value\");\n" +
                "properties.put(\"bad\\\", ignored\", \"\\\"; throw new RuntimeException(); //\");\n" +
                "properties.put(\"comma=value\", \"a,b=c\");",
                source);
    }

    @Test
    public void usesPlaceholdersForAllCustomPropertiesByDefault() {
        List<JdbcConnectorProperty> properties = List.of(
                new JdbcConnectorProperty("password", "secret-password", "<configure-value>"),
                new JdbcConnectorProperty("provider.token", "secret-token", "<configure-value>"),
                new JdbcConnectorProperty("unknownProviderOption", "secret-under-arbitrary-name", "<configure-value>"));

        String source = JdbcConnectorCodeGenerator.toPropertiesSource(properties);

        assertEquals(
                "properties.put(\"password\", \"<configure-value>\");\n" +
                "properties.put(\"provider.token\", \"<configure-value>\");\n" +
                "properties.put(\"unknownProviderOption\", \"<configure-value>\");",
                source);
        properties.forEach(property -> {
            assertFalse(property.isSelected());
            assertFalse(source.contains(property.getValue()));
        });
    }

    @Test
    public void embedsOnlyExplicitlySelectedPropertyValues() {
        JdbcConnectorProperty ordinaryProperty = new JdbcConnectorProperty("charset", "UTF-8", "<configure-value>");
        JdbcConnectorProperty secretProperty = new JdbcConnectorProperty("clientSecret", "do-not-export", "<configure-value>");
        ordinaryProperty.setSelected(true);

        String source = JdbcConnectorCodeGenerator.toPropertiesSource(List.of(ordinaryProperty, secretProperty));

        assertEquals(
                "properties.put(\"charset\", \"UTF-8\");\n" +
                "properties.put(\"clientSecret\", \"<configure-value>\");",
                source);
        assertFalse(source.contains("do-not-export"));
    }

    @Test
    public void keepsMetadataAndCustomPropertySelectionsIndependent() {
        JdbcConnectorProperty metadata = new JdbcConnectorProperty("USER_NAME", "metadata-user", "<user-name>");
        JdbcConnectorProperty customProperty = new JdbcConnectorProperty("USER_NAME", "custom-user", "<configure-value>");
        metadata.setSelected(true);

        assertEquals("metadata-user", metadata.getGeneratedValue());
        assertEquals("properties.put(\"USER_NAME\", \"<configure-value>\");",
                JdbcConnectorCodeGenerator.toPropertiesSource(List.of(customProperty)));

        metadata.setSelected(false);
        assertEquals("<user-name>", metadata.getGeneratedValue());
    }

    @Test
    public void rejectsInvalidDriverClassNames() {
        assertEquals("oracle.jdbc.OracleDriver", JdbcConnectorCodeGenerator.getValidDriverClassName("oracle.jdbc.OracleDriver"));
        assertNull(JdbcConnectorCodeGenerator.getValidDriverClassName("oracle.jdbc.OracleDriver; throw new RuntimeException();"));
        assertNull(JdbcConnectorCodeGenerator.getValidDriverClassName("oracle.jdbc.\"OracleDriver\""));
    }
}
