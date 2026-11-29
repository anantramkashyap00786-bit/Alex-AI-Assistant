package com.alexai;

import android.content.Context;
import android.os.StatFs;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class WakeWordModelManager implements AutoCloseable {

    public static final String MODEL_NAME =
        "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01";
    public static final long ARCHIVE_SIZE_BYTES = 17626723L;
    private static final String ARCHIVE_SHA256 =
        "f170013b4716e41b62b9bfd809687c207cef798ef9bc6534d524e17af9b6561a";
    private static final String ROOT_NAME = MODEL_NAME + "/";
    private static final String DOWNLOAD_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/"
            + MODEL_NAME + ".tar.bz2";
    private static final long MINIMUM_FREE_BYTES = 45L * 1024L * 1024L;
    private static final long EXTRACTED_MODEL_BYTES = 20L * 1024L * 1024L;
    private static final String[] REQUIRED_FILES = {
        "encoder-epoch-12-avg-2-chunk-16-left-64.onnx",
        "decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
        "joiner-epoch-12-avg-2-chunk-16-left-64.onnx",
        "bpe.model",
        "tokens.txt"
    };
    private static final String[] WAKE_KEYWORDS = {
        "▁A LE X :1.5 #0.25 @ALEX",
        "▁HE Y ▁A LE X :1.5 #0.25 @HEY_ALEX",
        "▁HE L L O ▁A LE X :1.5 #0.25 @HELLO_ALEX"
    };

    public interface Listener {
        void onProgress(long downloadedBytes, long totalBytes);
        void onInstalled(File modelDirectory);
        void onError(String message);
    }

    private final File modelDirectory;
    private final File partialArchive;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean operationRunning = new AtomicBoolean();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private volatile HttpURLConnection activeConnection;
    private volatile boolean closed;

    public WakeWordModelManager(Context context) {
        File parent = new File(
            context.getApplicationContext().getFilesDir(),
            "models/wake-word"
        );
        modelDirectory = new File(parent, MODEL_NAME);
        partialArchive = new File(parent, MODEL_NAME + ".tar.bz2.part");
    }

    public File getModelDirectoryIfPresent() {
        for (String fileName : REQUIRED_FILES) {
            File file = new File(modelDirectory, fileName);
            if (!file.isFile() || file.length() == 0) {
                return null;
            }
        }
        File keywords = new File(modelDirectory, "alex_keywords.txt");
        return keywords.isFile() && keywords.length() > 0
            ? modelDirectory
            : null;
    }

    public void download(Listener listener) {
        if (closed) {
            listener.onError("Wake-word model manager is closed.");
            return;
        }
        if (!operationRunning.compareAndSet(false, true)) {
            listener.onError("Wake-word model installation is already running.");
            return;
        }
        cancelled.set(false);
        try {
            executor.execute(() -> {
                try {
                    install(listener);
                } catch (IOException exception) {
                    listener.onError(describeError(exception));
                } catch (RuntimeException exception) {
                    String message = exception.getMessage();
                    listener.onError(message == null || message.trim().isEmpty()
                        ? "Wake-word model installation failed. Retry."
                        : message);
                } finally {
                    activeConnection = null;
                    operationRunning.set(false);
                }
            });
        } catch (RuntimeException exception) {
            operationRunning.set(false);
            listener.onError("Could not start wake-word model installation.");
        }
    }

    public void cancel() {
        cancelled.set(true);
        HttpURLConnection connection = activeConnection;
        if (connection != null) {
            connection.disconnect();
        }
    }

    private void install(Listener listener) throws IOException {
        File parent = modelDirectory.getParentFile();
        if (parent == null) {
            throw new IOException("Could not locate wake-word model storage.");
        }
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create wake-word model storage.");
        }

        File installedModel = getModelDirectoryIfPresent();
        if (installedModel != null) {
            listener.onInstalled(installedModel);
            return;
        }
        removeDirectoryContents(modelDirectory);
        if (modelDirectory.exists() && !modelDirectory.delete()) {
            throw new IOException(
                "Could not remove an incomplete wake-word model."
            );
        }

        downloadArchive(listener);
        verifyArchive();

        File stagingDirectory = new File(parent, MODEL_NAME + ".pending");
        removeDirectoryContents(stagingDirectory);
        if (!stagingDirectory.isDirectory() && !stagingDirectory.mkdirs()) {
            throw new IOException("Could not prepare wake-word model files.");
        }
        try {
            extractRequiredFiles(stagingDirectory);
            writeWakeKeywords(stagingDirectory);
            validateExtractedFiles(stagingDirectory);
            checkCancelled();

            if (modelDirectory.exists()) {
                removeDirectoryContents(modelDirectory);
                if (!modelDirectory.delete()) {
                    throw new IOException(
                        "Could not replace the previous wake-word model."
                    );
                }
            }
            if (!stagingDirectory.renameTo(modelDirectory)) {
                throw new IOException(
                    "Could not finish installing the wake-word model."
                );
            }
            if (!partialArchive.delete() && partialArchive.exists()) {
                throw new IOException(
                    "The model was installed, but its temporary archive "
                        + "could not be removed."
                );
            }
            listener.onInstalled(modelDirectory);
        } catch (IOException exception) {
            removeDirectoryContents(stagingDirectory);
            stagingDirectory.delete();
            throw exception;
        }
    }

    private void downloadArchive(Listener listener) throws IOException {
        long offset = partialArchive.isFile() ? partialArchive.length() : 0L;
        if (offset > ARCHIVE_SIZE_BYTES) {
            if (!partialArchive.delete()) {
                throw new IOException(
                    "The partial wake-word download could not be restarted."
                );
            }
            offset = 0L;
        }
        if (!hasEnoughStorage(ARCHIVE_SIZE_BYTES - offset)) {
            throw new IOException(
                "Not enough free storage. Keep at least 45 MiB available "
                    + "to download and install wake-word detection."
            );
        }
        if (offset == ARCHIVE_SIZE_BYTES) {
            listener.onProgress(offset, ARCHIVE_SIZE_BYTES);
            return;
        }

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(DOWNLOAD_URL)
                .openConnection();
            activeConnection = connection;
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(60000);
            connection.setRequestProperty("User-Agent", "AlexAI-Android");
            if (offset > 0L) {
                connection.setRequestProperty("Range", "bytes=" + offset + "-");
            }

            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK
                    && responseCode != HttpURLConnection.HTTP_PARTIAL) {
                throw new IOException(
                    "Wake-word model server returned HTTP "
                        + responseCode + "."
                );
            }
            boolean append = offset > 0L
                && responseCode == HttpURLConnection.HTTP_PARTIAL;
            if (!append) {
                offset = 0L;
            }

            try (InputStream input = connection.getInputStream();
                    FileOutputStream output =
                        new FileOutputStream(partialArchive, append)) {
                byte[] buffer = new byte[64 * 1024];
                long downloaded = offset;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    checkCancelled();
                    downloaded += count;
                    if (downloaded > ARCHIVE_SIZE_BYTES) {
                        throw new IOException(
                            "The wake-word model archive exceeded its "
                                + "expected size."
                        );
                    }
                    output.write(buffer, 0, count);
                    listener.onProgress(downloaded, ARCHIVE_SIZE_BYTES);
                }
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
            activeConnection = null;
        }
        checkCancelled();
        if (!partialArchive.isFile()
                || partialArchive.length() != ARCHIVE_SIZE_BYTES) {
            throw new IOException(
                "The wake-word model download is incomplete. Retry it."
            );
        }
    }

    private void verifyArchive() throws IOException {
        if (!partialArchive.isFile()
                || partialArchive.length() != ARCHIVE_SIZE_BYTES) {
            throw new IOException(
                "The wake-word model archive has an unexpected size."
            );
        }
        String actualHash = sha256(partialArchive);
        if (!ARCHIVE_SHA256.equals(actualHash)) {
            partialArchive.delete();
            throw new IOException(
                "The wake-word model checksum did not match. Retry the download."
            );
        }
    }

    private void extractRequiredFiles(File stagingDirectory)
            throws IOException {
        Set<String> required = new HashSet<>(Arrays.asList(REQUIRED_FILES));
        Set<String> extracted = new HashSet<>();
        try (InputStream fileInput = new BufferedInputStream(
                    new FileInputStream(partialArchive));
                InputStream bzipInput =
                    new BZip2CompressorInputStream(fileInput);
                TarArchiveInputStream tar =
                    new TarArchiveInputStream(bzipInput)) {
            TarArchiveEntry entry;
            byte[] buffer = new byte[64 * 1024];
            while ((entry = tar.getNextTarEntry()) != null) {
                checkCancelled();
                if (!entry.isFile()) {
                    continue;
                }
                String name = entry.getName().replace('\\', '/');
                if (!name.startsWith(ROOT_NAME)) {
                    continue;
                }
                String relativeName = name.substring(ROOT_NAME.length());
                if (!required.contains(relativeName)) {
                    continue;
                }
                if (entry.getSize() <= 0L || entry.getSize() > 20L * 1024L * 1024L) {
                    throw new IOException(
                        "A wake-word model file had an invalid size."
                    );
                }
                File outputFile = new File(stagingDirectory, relativeName);
                try (FileOutputStream output = new FileOutputStream(outputFile)) {
                    int count;
                    while ((count = tar.read(buffer)) != -1) {
                        checkCancelled();
                        output.write(buffer, 0, count);
                    }
                }
                extracted.add(relativeName);
            }
        }
        if (!extracted.containsAll(required)) {
            throw new IOException(
                "The official archive did not contain every required "
                    + "wake-word model file."
            );
        }
    }

    public static void ensureWakeKeywords(File directory) throws IOException {
        if (directory == null || !directory.isDirectory()) {
            throw new IOException("The wake-word model directory is missing.");
        }
        File keywordsFile = new File(directory, "alex_keywords.txt");
        if (hasCurrentWakeKeywords(keywordsFile)) {
            return;
        }
        writeWakeKeywords(directory);
    }

    private static boolean hasCurrentWakeKeywords(File keywordsFile)
            throws IOException {
        if (!keywordsFile.isFile()) {
            return false;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(keywordsFile),
                StandardCharsets.UTF_8))) {
            for (String keyword : WAKE_KEYWORDS) {
                if (!keyword.equals(reader.readLine())) {
                    return false;
                }
            }
            return reader.readLine() == null;
        }
    }

    private static void writeWakeKeywords(File directory) throws IOException {
        File keywordsFile = new File(directory, "alex_keywords.txt");
        try (FileOutputStream output = new FileOutputStream(keywordsFile)) {
            for (String keyword : WAKE_KEYWORDS) {
                output.write(keyword.getBytes(StandardCharsets.UTF_8));
                output.write('\n');
            }
        }
    }

    private void validateExtractedFiles(File directory) throws IOException {
        for (String fileName : REQUIRED_FILES) {
            File file = new File(directory, fileName);
            if (!file.isFile() || file.length() == 0L) {
                throw new IOException(
                    "The extracted wake-word model is incomplete."
                );
            }
        }
        File keywordsFile = new File(directory, "alex_keywords.txt");
        if (!keywordsFile.isFile() || keywordsFile.length() == 0L) {
            throw new IOException("Could not create the Alex wake-word list.");
        }
    }

    private boolean hasEnoughStorage(long requiredBytes) {
        StatFs stats = new StatFs(modelDirectory.getParent());
        long minimumNeeded = Math.max(
            MINIMUM_FREE_BYTES,
            requiredBytes + EXTRACTED_MODEL_BYTES
        );
        return stats.getAvailableBytes() >= minimumNeeded;
    }

    private String sha256(File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = new FileInputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    checkCancelled();
                    digest.update(buffer, 0, count);
                }
            }
            StringBuilder result = new StringBuilder(64);
            for (byte value : digest.digest()) {
                result.append(String.format("%02x", value & 0xFF));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IOException("SHA-256 verification is unavailable.", exception);
        }
    }

    private void removeDirectoryContents(File directory) throws IOException {
        if (!directory.exists()) {
            return;
        }
        File[] children = directory.listFiles();
        if (children == null) {
            throw new IOException("Could not inspect wake-word model storage.");
        }
        for (File child : children) {
            if (!child.delete()) {
                throw new IOException(
                    "Could not remove an incomplete wake-word model file."
                );
            }
        }
    }

    private void checkCancelled() throws IOException {
        if (cancelled.get()) {
            throw new IOException("Wake-word model installation was paused.");
        }
    }

    private String describeError(IOException exception) {
        String message = exception.getMessage();
        return message == null || message.trim().isEmpty()
            ? "Wake-word model installation failed. Retry."
            : message;
    }

    @Override
    public void close() {
        closed = true;
        cancel();
        executor.shutdownNow();
    }
}
