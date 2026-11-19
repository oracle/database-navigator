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

package com.dbn.debugger.common.process;

import com.dbn.connection.ConnectionHandler;
import com.dbn.connection.ConnectionRef;
import com.intellij.execution.ExecutionException;
import com.intellij.xdebugger.XDebugProcessStarter;

public abstract class DBDebugProcessStarter extends XDebugProcessStarter {
    private final ConnectionRef connection;

    public DBDebugProcessStarter(ConnectionHandler connection) {
        this.connection = ConnectionRef.of(connection);
    }

    public ConnectionHandler getConnection() {
        return connection.ensure();
    }

    /** Prepares resources on the database debugger executor before session creation. */
    public void prepare() throws ExecutionException {}

    /** Releases prepared resources on the debugger executor if session creation fails or is abandoned. */
    public void cancelPreparation() {}
}
