package com.alexai;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LocalAiProviderTest {

    @Test
    public void promptIncludesInstructionsAndRecentConversationRoles() {
        String prompt = LocalAiProvider.buildPrompt(Arrays.asList(
            new ConversationMessage("system", "Be honest."),
            new ConversationMessage("user", "Hi."),
            new ConversationMessage("assistant", "Hello."),
            new ConversationMessage("user", "What time is it?")
        ));

        assertTrue(prompt.startsWith("Be honest."));
        assertTrue(prompt.contains("User: Hi."));
        assertTrue(prompt.contains("Alex: Hello."));
        assertTrue(prompt.contains("User: What time is it?"));
    }

    @Test
    public void promptBoundsHistoryAndKeepsTheNewestQuestion() {
        String oldMessage = String.join(
            "",
            Collections.nCopies(8000, "old ")
        );
        String prompt = LocalAiProvider.buildPrompt(Arrays.asList(
            new ConversationMessage("system", "Be honest."),
            new ConversationMessage("user", oldMessage),
            new ConversationMessage("user", "Newest question")
        ));

        assertTrue(prompt.contains("Newest question"));
        assertFalse(prompt.contains("old "));
        assertTrue(prompt.length() < 7100);
    }
}
