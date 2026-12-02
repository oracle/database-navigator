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

package com.dbn.object.management.adapter;

import com.dbn.common.attributes.Attributes;
import com.dbn.common.outcome.BasicOutcomeHandler;
import com.dbn.common.outcome.OutcomeType;
import com.dbn.object.comment.DBObjectComments;
import com.dbn.object.common.DBObject;
import com.dbn.object.event.ObjectChangeAction;
import org.jetbrains.annotations.Nls;

import static com.dbn.common.Priority.HIGH;
import static com.dbn.nls.NlsResources.txt;
import static com.dbn.object.management.ObjectManagementRequest.COMMENT_CHILD_NAME;
import static com.dbn.object.management.ObjectManagementRequest.COMMENT_PARENT_NAME;
import static com.dbn.object.management.ObjectManagementRequest.COMMENT_TEXT;
import static com.intellij.openapi.util.NlsContexts.DialogMessage;
import static com.intellij.openapi.util.NlsContexts.DialogTitle;
import static com.intellij.openapi.util.NlsContexts.ProgressText;
import static com.intellij.openapi.util.NlsContexts.ProgressTitle;

public final class DBObjectCommentAdapter<T extends DBObject> extends ObjectManagementAdapterBase<T> {
    public DBObjectCommentAdapter(T object, Attributes attributes, InterfaceInvoker<T> invoker) {
        super(object, ObjectChangeAction.COMMENT, attributes, invoker);
        if (!attributes.contains(COMMENT_TEXT)) throw new IllegalArgumentException("Missing comment attribute");
        addOutcomeHandler(OutcomeType.SUCCESS, BasicOutcomeHandler.create(HIGH, outcome -> updateComment()));
    }

    private void updateComment() {
        Attributes attributes = getAttributes();
        DBObjectComments comments = getObject().getSchema().getObjectComments();
        try {
            comments.updateComment(
                    attributes.require(COMMENT_PARENT_NAME),
                    attributes.get(COMMENT_CHILD_NAME),
                    attributes.get(COMMENT_TEXT));
        } catch (RuntimeException exception) {
            comments.invalidate();
            throw exception;
        }
    }

    @Nls
    @Override
    @ProgressTitle
    protected String getProcessTitle() {
        return txt("prc.object.title.UpdatingObject", getObjectTypeName());
    }

    @Nls
    @Override
    @ProgressText
    protected String getProcessText() {
        return txt("prc.object.text.UpdatingObject", getObjectTypeName(), getObjectName());
    }

    @Nls
    @Override
    @DialogTitle
    protected String getSuccessTitle() {
        return txt("msg.objects.title.ActionSuccess_UPDATE");
    }

    @Nls
    @Override
    @DialogTitle
    protected String getFailureTitle() {
        return txt("msg.objects.title.EditComment");
    }

    @Nls
    @Override
    @DialogMessage
    protected String getSuccessMessage() {
        return txt("msg.object.info.ObjectUpdateSuccess", getObjectTypeName(), getObjectName());
    }

    @Nls
    @Override
    @DialogMessage
    protected String getFailureMessage() {
        return txt("msg.objects.error.CommentSaveFailed");
    }
}
