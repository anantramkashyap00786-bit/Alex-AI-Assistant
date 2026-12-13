package com.alexai;

import com.google.mlkit.genai.common.DownloadCallback;
import com.google.mlkit.genai.common.FeatureStatus;
import com.google.mlkit.genai.prompt.GenerateContentRequest;
import com.google.mlkit.genai.prompt.GenerateContentResponse;
import com.google.mlkit.genai.prompt.Generation;
import com.google.mlkit.genai.prompt.TextPart;
import com.google.mlkit.genai.prompt.java.GenerativeModelFutures;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public final class LocalAiProvider implements AiProvider {

    private static final int MAX_HISTORY_CHARS = 7000;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final GenerativeModelFutures model;
    private volatile Future<?> activeOperation;
    private volatile boolean modelDownloadAllowed;

    public LocalAiProvider() {
        model = GenerativeModelFutures.from(Generation.INSTANCE.getClient());
    }

    public void setModelDownloadAllowed(boolean allowed) {
        modelDownloadAllowed = allowed;
    }

    @Override
    public void respond(
            List<ConversationMessage> conversation, Callback callback) {
        if (closed.get()) {
            callback.onError("The offline AI provider is closed.");
            return;
        }
        List<ConversationMessage> messages = new ArrayList<>(conversation);
        try {
            activeOperation = executor.submit(() -> {
                try {
                    int status = model.checkStatus().get();
                    if (status == FeatureStatus.DOWNLOADABLE) {
                        if (!modelDownloadAllowed) {
                            throw new IllegalStateException(
                                "Gemini Nano must be downloaded before offline "
                                    + "answers are available. Select Offline AI "
                                    + "in Settings to confirm the model download."
                            );
                        }
                        activeOperation = model.download(new DownloadCallback() {});
                        activeOperation.get();
                        status = model.checkStatus().get();
                    }
                    if (status == FeatureStatus.UNAVAILABLE) {
                        throw new IllegalStateException(
                            "Gemini Nano is not supported on this device."
                        );
                    }
                    if (status != FeatureStatus.AVAILABLE) {
                        throw new IllegalStateException(
                            "The offline AI model is still downloading. "
                                + "Please try again shortly."
                        );
                    }

                    GenerateContentRequest.Builder requestBuilder =
                        new GenerateContentRequest.Builder(
                            new TextPart(buildPrompt(messages))
                        );
                    requestBuilder.setMaxOutputTokens(512);
                    requestBuilder.setTemperature(0.2f);
                    GenerateContentRequest request = requestBuilder.build();
                    activeOperation = model.generateContent(request);
                    GenerateContentResponse response =
                        (GenerateContentResponse) activeOperation.get();
                    if (closed.get()) {
                        return;
                    }
                    if (response.getCandidates().isEmpty()) {
                        throw new IllegalStateException(
                            "The offline AI model returned no answer."
                        );
                    }
                    String answer = response.getCandidates().get(0)
                        .getText()
                        .trim();
                    if (answer.isEmpty()) {
                        throw new IllegalStateException(
                            "The offline AI model returned an empty answer."
                        );
                    }
                    callback.onResponse(answer);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    if (!closed.get()) {
                        callback.onError("Offline AI processing was interrupted.");
                    }
                } catch (Exception exception) {
                    if (!closed.get()) {
                        Throwable cause = exception.getCause() == null
                            ? exception
                            : exception.getCause();
                        String message = cause.getMessage();
                        callback.onError(message == null
                            || message.trim().isEmpty()
                            ? "Offline AI could not answer this request."
                            : message);
                    }
                }
            });
        } catch (RuntimeException exception) {
            callback.onError("The offline AI request could not be started.");
        }
    }

    static String buildPrompt(List<ConversationMessage> conversation) {
        String systemInstruction = "";
        List<String> turns = new ArrayList<>();
        int remaining = MAX_HISTORY_CHARS;
        for (int i = conversation.size() - 1; i >= 0; i--) {
            ConversationMessage message = conversation.get(i);
            if ("system".equals(message.getRole())) {
                systemInstruction = message.getContent();
                continue;
            }
            String prefix = "user".equals(message.getRole())
                ? "User: "
                : "Alex: ";
            String content = message.getContent();
            int available = remaining - prefix.length();
            if (available <= 0) {
                break;
            }
            if (content.length() > available) {
                if (turns.isEmpty()) {
                    content = content.substring(content.length() - available);
                    turns.add(0, prefix + content);
                }
                break;
            }
            String turn = prefix + content;
            turns.add(0, turn);
            remaining -= turn.length();
        }

        StringBuilder prompt = new StringBuilder(systemInstruction)
            .append("\n\n");
        for (String turn : turns) {
            prompt.append(turn).append('\n');
        }
        return prompt.append("Alex:").toString();
    }

    @Override
    public void cancelCurrent() {
        Future<?> operation = activeOperation;
        if (operation != null) {
            operation.cancel(true);
        }
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            cancelCurrent();
            executor.shutdownNow();
        }
    }
}
