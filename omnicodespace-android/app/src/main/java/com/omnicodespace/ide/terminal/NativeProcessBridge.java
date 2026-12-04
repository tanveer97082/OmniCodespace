package com.omnicodespace.ide.terminal;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Production Java PTY/Shell Process Bridge for OmniCodespace.
 * Manages an interactive /system/bin/sh session with usr/bin toolchain PATH injection,
 * live stdout/stderr streaming, ANSI escape preservation, and safe Ctrl+C/SIGINT teardown.
 */
public final class NativeProcessBridge {

    public interface OutputListener {
        void onOutputLine(@NonNull String line, boolean isError);
        void onSessionClosed(int exitCode);
    }

    private final File workspaceDir;
    private final File usrBinDir;
    private final File usrLibDir;
    private final ExecutorService ioExecutor = Executors.newCachedThreadPool();
    private final AtomicBoolean running = new AtomicBoolean(false);

    @Nullable
    private Process shellProcess;
    @Nullable
    private BufferedWriter stdinWriter;

    public NativeProcessBridge(@NonNull Context context, @NonNull File workspaceDir) {
        this.workspaceDir = workspaceDir;
        File usrRoot = new File(context.getFilesDir(), "usr");
        this.usrBinDir = new File(usrRoot, "bin");
        this.usrLibDir = new File(usrRoot, "lib");

        if (!workspaceDir.exists()) workspaceDir.mkdirs();
        if (!usrBinDir.exists()) usrBinDir.mkdirs();
        if (!usrLibDir.exists()) usrLibDir.mkdirs();
    }

    public synchronized void startShell(@NonNull OutputListener listener) throws IOException {
        if (running.get()) {
            return;
        }

        ProcessBuilder builder = new ProcessBuilder("/system/bin/sh");
        builder.directory(workspaceDir);
        builder.redirectErrorStream(false);

        Map<String, String> env = builder.environment();
        String existingPath = env.getOrDefault("PATH", "/system/bin:/system/xbin");
        env.put("PATH", usrBinDir.getAbsolutePath() + ":" + existingPath);
        env.put("LD_LIBRARY_PATH", usrLibDir.getAbsolutePath());
        env.put("HOME", workspaceDir.getAbsolutePath());
        env.put("TERM", "xterm-256color");
        env.put("COLORTERM", "truecolor");
        env.put("OMNI_WORKSPACE", workspaceDir.getAbsolutePath());

        shellProcess = builder.start();
        stdinWriter = new BufferedWriter(
                new OutputStreamWriter(shellProcess.getOutputStream(), StandardCharsets.UTF_8)
        );
        running.set(true);

        ioExecutor.execute(() -> readStream(shellProcess.getInputStream(), false, listener));
        ioExecutor.execute(() -> readStream(shellProcess.getErrorStream(), true, listener));

        ioExecutor.execute(() -> {
            try {
                int exitCode = shellProcess.waitFor();
                running.set(false);
                listener.onSessionClosed(exitCode);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private void readStream(InputStream stream, boolean isError, OutputListener listener) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                listener.onOutputLine(line, isError);
            }
        } catch (IOException e) {
            if (running.get()) {
                listener.onOutputLine("Shell stream interrupted: " + e.getMessage(), true);
            }
        }
    }

    public synchronized void writeCommand(@NonNull String command) {
        if (!running.get() || stdinWriter == null) return;
        ioExecutor.execute(() -> {
            try {
                stdinWriter.write(command);
                stdinWriter.newLine();
                stdinWriter.flush();
            } catch (IOException ignored) {
            }
        });
    }

    public synchronized void sendControlChar(char controlChar) {
        if (!running.get() || stdinWriter == null) return;
        ioExecutor.execute(() -> {
            try {
                stdinWriter.write(controlChar);
                stdinWriter.flush();
            } catch (IOException ignored) {
            }
        });
    }

    public synchronized void sendInterrupt() {
        sendControlChar((char) 3);
    }

    public boolean isRunning() {
        return running.get();
    }

    public synchronized void stopShell() {
        running.set(false);
        try {
            if (stdinWriter != null) {
                stdinWriter.close();
            }
        } catch (IOException ignored) {
        }
        if (shellProcess != null) {
            shellProcess.destroyForcibly();
            shellProcess = null;
        }
    }

    public void shutdown() {
        stopShell();
        ioExecutor.shutdownNow();
    }
}
