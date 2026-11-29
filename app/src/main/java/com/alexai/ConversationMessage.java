package com.alexai;

public final class ConversationMessage {

    private final String role;
    private final String content;

    public ConversationMessage(String role, String content) {
        this.role = role;
        this.content = content;
    }

    public String getRole() {
        return role;
    }

    public String getContent() {
        return content;
    }
}
