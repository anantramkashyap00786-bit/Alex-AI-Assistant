package com.alexai;

import java.util.List;

public interface AiProvider {

    interface Callback {
        void onResponse(String response);
        void onError(String error);
    }

    void respond(List<ConversationMessage> conversation, Callback callback);

    default void cancelCurrent() {}

    void close();
}
