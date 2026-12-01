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

package com.dbn.object.comment;

import com.dbn.common.content.DynamicContentElement;
import com.dbn.common.content.DynamicContentType;
import com.dbn.common.dispose.StatefulDisposableBase;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;

@Getter
public class DBObjectComment extends StatefulDisposableBase implements DynamicContentElement {
    private final Key key;
    private final String comment;

    DBObjectComment(Key key, String comment) {
        this.key = key;
        this.comment = comment;
    }

    @Override
    public @NotNull String getName() {
        return key.parentName();
    }

    @Override
    public DynamicContentType getDynamicContentType() {
        return Type.COMMENT;
    }

    @Override
    public int compareTo(@NotNull Object other) {
        return getName().compareTo(((DBObjectComment) other).getName());
    }

    @Override
    public void disposeInner() {
    }

    public enum Type implements DynamicContentType<Type> { COMMENT }

    record Key(String parentName, String childName) { }
}
