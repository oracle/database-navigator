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

package com.dbn.object.management.adapter.impl;

import com.dbn.common.util.Chars;
import com.dbn.common.util.Strings;
import com.dbn.connection.jdbc.DBNConnection;
import com.dbn.database.interfaces.DatabaseAssistantInterface;
import com.dbn.object.DBCredential;
import com.dbn.object.management.ObjectManagementAdapterBase;
import com.dbn.object.management.ObjectManagementAdapterExtension;
import com.dbn.object.management.ObjectManagementRequest;
import com.dbn.object.type.DBAttributeType;
import com.dbn.object.type.DBCredentialType;
import com.dbn.object.type.DBObjectType;

import java.sql.SQLException;
import java.util.Map;

import static com.dbn.common.constant.Constant.array;
import static com.dbn.object.type.DBAttributeType.FINGERPRINT;
import static com.dbn.object.type.DBAttributeType.PASSWORD;
import static com.dbn.object.type.DBAttributeType.PRIVATE_KEY;
import static com.dbn.object.type.DBAttributeType.TENANCY_OCID;
import static com.dbn.object.type.DBAttributeType.USER_NAME;
import static com.dbn.object.type.DBAttributeType.USER_OCID;
import static com.dbn.object.type.DBObjectType.CREDENTIAL;

/**
 * Implementation of {@link ObjectManagementAdapterExtension} for objects of type {@link DBCredential}
 * @author Dan Cioca (Oracle)
 */
public class DBCredentialManagementAdapter extends ObjectManagementAdapterBase<DBCredential> {

    @Override
    public DBObjectType[] getObjectTypes() {
        return array(CREDENTIAL);
    }

    @Override
    protected void createObject(ObjectManagementRequest<DBCredential> request) throws SQLException {
        DBCredential object = request.object();

        try {
            DatabaseAssistantInterface databaseInterface = request.getAssistantInterface();
            DBNConnection conn = request.conn();
            String credentialName = object.getName(true);
            DBCredentialType credentialType = object.getType();

            if (credentialType.isOneOf(DBCredentialType.PASSWORD, DBCredentialType.TOKEN)) {
                databaseInterface.createSecretCredential(conn,
                        credentialName,
                        object.getAttribute(USER_NAME),
                        object.getSecret());

            } else if (credentialType == DBCredentialType.OCI) {
                databaseInterface.createOciCredential(conn,
                        credentialName,
                        object.getAttribute(USER_OCID),
                        object.getAttribute(TENANCY_OCID),
                        object.getAttribute(PRIVATE_KEY),
                        object.getAttribute(FINGERPRINT));
            }
            // update status
            if (object.isEnabled())
                databaseInterface.enableCredential(conn, credentialName);
            else
                databaseInterface.disableCredential(conn, credentialName);
        } finally {
            object.clearSecret();
        }
    }

    @Override
    protected void updateObject(ObjectManagementRequest<DBCredential> request) throws SQLException {
        DBCredential object = request.object();

        try {
            DatabaseAssistantInterface databaseInterface = request.getAssistantInterface();
            DBNConnection conn = request.conn();
            Map<DBAttributeType, String> attributes = object.getAttributes();
            String credentialName = object.getName(true);

            // update attributes
            for (DBAttributeType attribute : attributes.keySet()) {
                String value = attributes.get(attribute);
                if (Strings.isEmpty(value)) continue;
                databaseInterface.updateCredentialAttribute(conn, credentialName, attribute.getId(), value);
            }

            if (Chars.isNotEmpty(object.getSecret())) {
                databaseInterface.updateCredentialSecret(conn, credentialName, PASSWORD.getId(), object.getSecret());
            }

            // update status
            if (object.isEnabled())
                databaseInterface.enableCredential(conn, credentialName); else
                databaseInterface.disableCredential(conn, credentialName);
        } finally {
            object.clearSecret();
        }
    }

    @Override
    protected void deleteObject(ObjectManagementRequest<DBCredential> request) throws SQLException {
        DBCredential object = request.object();

        DatabaseAssistantInterface databaseInterface = request.getAssistantInterface();
        databaseInterface.deleteCredential(request.conn(), object.getName(true));
    }

    @Override
    protected void enableObject(ObjectManagementRequest<DBCredential> request) throws SQLException {
        DBCredential object = request.object();

        DatabaseAssistantInterface databaseInterface = request.getAssistantInterface();
        databaseInterface.enableCredential(request.conn(), object.getName(true));
    }

    @Override
    protected void disableObject(ObjectManagementRequest<DBCredential> request) throws SQLException {
        DBCredential object = request.object();

        DatabaseAssistantInterface databaseInterface = request.getAssistantInterface();
        databaseInterface.disableCredential(request.conn(), object.getName(true));
    }
}
