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

import com.dbn.browser.ui.HtmlToolTipBuilder;
import com.dbn.common.util.Chars;
import com.dbn.connection.ConnectionHandler;
import com.dbn.database.common.metadata.def.DBCredentialMetadata;
import com.dbn.object.DBCredential;
import com.dbn.object.DBSchema;
import com.dbn.object.common.DBObject;
import com.dbn.object.common.DBSchemaObjectImpl;
import com.dbn.object.type.DBAttributeType;
import com.dbn.object.type.DBCredentialType;
import com.dbn.object.type.DBObjectType;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

import static com.dbn.object.common.property.DBObjectProperty.DISABLEABLE;
import static com.dbn.object.common.property.DBObjectProperty.SCHEMA_OBJECT;
import static com.dbn.object.common.status.DBObjectStatus.DISABLED;

@Getter
public class DBCredentialImpl extends DBSchemaObjectImpl<DBCredentialMetadata> implements DBCredential {
    private DBCredentialType type;
    private String userName;
    private String comments;
    private final Map<DBAttributeType, String> attributes = new HashMap<>();
    private char[] secret;

    public DBCredentialImpl(DBSchema parent, String name, DBCredentialType type, boolean enabled) throws SQLException {
        super(parent, DBCredentialMetadata.Record
                .builder()
                .credentialName(name)
                .credentialType(type.name())
                .userName("")
                .comments("")
                .disabled(!enabled)
                .build());
    }

    DBCredentialImpl(DBSchema parent, DBCredentialMetadata metadata) throws SQLException {
        super(parent, metadata);
    }

    @Override
    protected String initObject(ConnectionHandler connection, DBObject parentObject, DBCredentialMetadata metadata) throws SQLException {
        String name = metadata.getCredentialName();
        type = DBCredentialType.valueOf(metadata.getCredentialType());
        userName = metadata.getUserName();
        comments= metadata.getComments();

        return name;
    }

    @Override
    protected void initProperties() {
        properties.set(SCHEMA_OBJECT, true);
        properties.set(DISABLEABLE, true);
    }

    @Override
    public void initStatus(DBCredentialMetadata metadata) throws SQLException {
        setStatus(DISABLED, metadata.isDisabled());
    }


    @NotNull
    @Override
    public DBObjectType getObjectType() {
        return DBObjectType.CREDENTIAL;
    }

    @Override
    public void setAttribute(DBAttributeType attr, String value) {
        attributes.put(attr, value);
    }

    public String getAttribute(DBAttributeType attr) {
        return attributes.get(attr);
    }

    @Override
    public void setSecret(char[] secret) {
        if (this.secret == secret) return;
        clearSecret();
        this.secret = secret;
    }

    @Override
    public void clearSecret() {
        Chars.clear(secret);
        secret = null;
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
    public boolean isLeaf() {
        return true;
    }

}
