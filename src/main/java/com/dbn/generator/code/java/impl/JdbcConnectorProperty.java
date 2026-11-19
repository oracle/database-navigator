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

import com.dbn.common.ui.list.Selectable;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

@Getter
@RequiredArgsConstructor
public class JdbcConnectorProperty implements Selectable<JdbcConnectorProperty> {
    private final @NotNull @NonNls String name;
    private final @NotNull @NonNls String value;
    private final @NotNull @NonNls String placeholder;
    private @Setter boolean selected;

    public @NotNull @NonNls String getGeneratedValue() {
        return selected ? value : placeholder;
    }
}
