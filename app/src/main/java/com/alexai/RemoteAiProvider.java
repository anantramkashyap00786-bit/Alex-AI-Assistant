package com.alexai;

import org.json.JSONArray;
import org.json.JSONObject;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RemoteAiProvider implements AiProvider {

    private final String endpoint;
    private final FirebaseAuth firebaseAuth;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile HttpURLConnection activeConnection;

    public RemoteAiProvider(String endpoint, FirebaseAuth firebaseAuth) {
        if (endpoint == null || endpoint.trim().isEmpty()) {
            throw new IllegalArgumentException(
                "The AI backend URL is not configured."
            );
        }
        try {
            URL url = new URL(endpoint.trim());
            if (!"https".equalsIgnoreCase(url.getProtocol())
                    || url.getHost().isEmpty()) {
                throw new IllegalArgumentException(
                    "The AI backend URL must be a valid HTTPS URL."
                );
            }
        } catch (java.net.MalformedURLException exception) {
            throw new IllegalArgumentException(
                "The AI backend URL is invalid.",
                exception
            );
        }
        if (firebaseAuth == null) {
            throw new IllegalArgumentException(
                "Firebase authentication is not configured."
            );
        }
        this.endpoint = endpoint.trim();
        this.firebaseAuth = firebaseAuth;
    }

    @Override
    public void respond(List<ConversationMessage> conversation, Callback callback) {
        if (closed.get()) {
            callback.onError("The AI backend provider is closed.");
            return;
        }
        List<ConversationMessage> requestMessages = new ArrayList<>(conversation);
        try {
            executor.execute(() -> {
                HttpURLConnection connection = null;
                try {
                    URL url = new URL(endpoint);
                    JSONObject payload = new JSONObject();
                    JSONArray messages = new JSONArray();
                    for (ConversationMessage message : requestMessages) {
                        JSONObject item = new JSONObject();
                        item.put("role", message.getRole());
                        item.put("content", message.getContent());
                        messages.put(item);
                    }
                    payload.put("messages", messages);

                    String idToken = getFirebaseIdToken();
                    connection = (HttpURLConnection) url.openConnection();
                    activeConnection = connection;
                    connection.setRequestMethod("POST");
                    connection.setConnectTimeout(10000);
                    connection.setReadTimeout(20000);
                    connection.setDoOutput(true);
                    connection.setRequestProperty(
                        "Content-Type",
                        "application/json; charset=utf-8"
                    );
                    connection.setRequestProperty("Accept", "application/json");
                    connection.setRequestProperty(
                        "Authorization",
                        "Bearer " + idToken
                    );
                    try (OutputStreamWriter writer = new OutputStreamWriter(
                            connection.getOutputStream(),
                            StandardCharsets.UTF_8)) {
                        writer.write(payload.toString());
                    }

                    int statusCode = connection.getResponseCode();
                    if (statusCode < 200 || statusCode >= 300) {
                        throw new IllegalStateException(
                            "The AI backend returned HTTP " + statusCode + "."
                        );
                    }

                    String body = readResponse(connection.getInputStream());
                    Object reply = new JSONObject(body).opt("reply");
                    if (!(reply instanceof String)
                            || ((String) reply).trim().isEmpty()) {
                        throw new IllegalStateException(
                            "The AI backend response did not contain a reply."
                        );
                    }
                    String response = ((String) reply).trim();
                    if (!closed.get()) {
                        callback.onResponse(response);
                    }
                } catch (Exception exception) {
                    if (!closed.get()) {
                        String message = exception.getMessage();
                        callback.onError(
                            message == null || message.trim().isEmpty()
                                ? "The AI backend request failed."
                                : message
                        );
                    }
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                        if (activeConnection == connection) {
                            activeConnection = null;
                        }
                    }
                }
            });
        } catch (RejectedExecutionException exception) {
            callback.onError("The AI backend request could not be started.");
        }
    }

    private String getFirebaseIdToken() throws Exception {
        FirebaseUser user = firebaseAuth.getCurrentUser();
        if (user == null) {
            Tasks.await(
                firebaseAuth.signInAnonymously(),
                10,
                TimeUnit.SECONDS
            );
            user = firebaseAuth.getCurrentUser();
        }
        if (user == null) {
            throw new IllegalStateException(
                "Firebase sign-in completed without an authenticated user."
            );
        }
        String token = Tasks.await(
            user.getIdToken(false),
            10,
            TimeUnit.SECONDS
        ).getToken();
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalStateException(
                "Firebase did not provide an authentication token."
            );
        }
        return token;
    }

    private String readResponse(InputStream inputStream) throws Exception {
        StringBuilder response = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line);
            }
        }
        return response.toString();
    }

    @Override
    public void cancelCurrent() {
        HttpURLConnection connection = activeConnection;
        if (connection != null) {
            connection.disconnect();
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
