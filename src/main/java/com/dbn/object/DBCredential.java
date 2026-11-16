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

package com.dbn.object;

import com.dbn.object.common.DBSchemaObject;
import com.dbn.object.type.DBAttributeType;
import com.dbn.object.type.DBCredentialType;
import org.jetbrains.annotations.NonNls;

import java.util.Map;

public interface DBCredential extends DBSchemaObject {
    DBCredentialType getType();

    String getUserName();

    Map<DBAttributeType, String> getAttributes();

    void setAttribute(DBAttributeType attr, @NonNls String value);

    String getAttribute(DBAttributeType attr);

    char[] getSecret();

    void setSecret(char[] secret);

    void clearSecret();
}
