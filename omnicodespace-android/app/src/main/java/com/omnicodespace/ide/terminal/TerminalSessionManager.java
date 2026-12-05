package com.omnicodespace.ide.terminal;

import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Phase 2 Multi-Session Java PTY/Shell Terminal Manager.
 * Manages concurrent /system/bin/sh sessions with dynamic PATH discovery across
 * filesDir/usr/bin and all installed ARM64 SDK subdirectories (python, node, go, rust, jdk, llvm, git).
 */
public final class TerminalSessionManager {

    public interface SessionListener {
        void onOutput(@NonNull String sessionId, @NonNull String line, boolean isError);
        void onSessionExited(@NonNull String sessionId, int exitCode);
    }

    public static final class TerminalSession {
        public final String id;
        public final String title;
        final Process process;
        final long processId;
        final BufferedWriter stdin;
        final AtomicBoolean alive = new AtomicBoolean(true);
        final List<String> history = new ArrayList<>();

        TerminalSession(String id, String title, Process process, long processId) {
            this.id = id;
            this.title = title;
            this.process = process;
            this.processId = processId;
            this.stdin = new BufferedWriter(
                    new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8)
            );
        }

        public List<String> getHistory() {
            return Collections.unmodifiableList(history);
        }
    }

    private final File workspaceDir;
    private final File usrRootDir;
    private final File usrBinDir;
    private final File usrLibDir;
    private final File rootfsDir;
    private final File prootBinary;
    private final File tmpDir;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<String, TerminalSession> sessions = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, String> injectedSecrets = Collections.synchronizedMap(new LinkedHashMap<>());
    private static final int MAX_SESSION_HISTORY = 500;

    public TerminalSessionManager(@NonNull Context context, @NonNull File workspaceDir) {
        this.workspaceDir = workspaceDir;
        this.usrRootDir = new File(context.getFilesDir(), "usr");
        this.usrBinDir = new File(usrRootDir, "bin");
        this.usrLibDir = new File(usrRootDir, "lib");
        this.rootfsDir = new File(usrRootDir, "rootfs");
        this.prootBinary = new File(usrBinDir, "proot");
        this.tmpDir = new File(usrRootDir, "tmp");

        if (!workspaceDir.exists()) workspaceDir.mkdirs();
        if (!usrBinDir.exists()) usrBinDir.mkdirs();
        if (!usrLibDir.exists()) usrLibDir.mkdirs();
        if (!tmpDir.exists()) tmpDir.mkdirs();
    }

    public void setInjectedEnvironment(@NonNull Map<String, String> secrets) {
        injectedSecrets.clear();
        injectedSecrets.putAll(secrets);
        if (!secrets.isEmpty()) {
            StringBuilder exportCmd = new StringBuilder();
            for (Map.Entry<String, String> entry : secrets.entrySet()) {
                if (exportCmd.length() > 0) exportCmd.append(" && ");
                String safeVal = entry.getValue().replace("'", "'\"'\"'");
                exportCmd.append("export ").append(entry.getKey()).append("='").append(safeVal).append("'");
            }
            for (String id : new ArrayList<>(sessions.keySet())) {
                sendCommand(id, exportCmd.toString());
            }
        }
    }

    /**
     * Dynamically constructs PATH and LD_LIBRARY_PATH including all installed official ARM64 toolchains.
     */
    @NonNull
    public String buildDynamicPath(@Nullable String existingPath) {
        StringBuilder pathBuilder = new StringBuilder();
        pathBuilder.append(usrBinDir.getAbsolutePath());

        File[] sdkDirs = usrRootDir.listFiles();
        if (sdkDirs != null) {
            for (File dir : sdkDirs) {
                if ("rootfs".equals(dir.getName())) continue;
                if (dir.isDirectory()) {
                    File nestedBin = new File(dir, "bin");
                    if (nestedBin.exists() && nestedBin.isDirectory()) {
                        pathBuilder.append(":").append(nestedBin.getAbsolutePath());
                    }
                    // Handle single top-level extracted folder (e.g. node-v22.11.0-linux-arm64/bin)
                    File[] children = dir.listFiles();
                    if (children != null) {
                        for (File child : children) {
                            File subBin = new File(child, "bin");
                            if (subBin.exists() && subBin.isDirectory()) {
                                pathBuilder.append(":").append(subBin.getAbsolutePath());
                            }
                        }
                    }
                }
            }
        }

        pathBuilder.append(":").append(existingPath != null ? existingPath : "/system/bin:/system/xbin");
        return pathBuilder.toString();
    }

    @NonNull
    public String buildDynamicLdLibraryPath() {
        StringBuilder libBuilder = new StringBuilder();
        libBuilder.append(usrLibDir.getAbsolutePath());

        File[] sdkDirs = usrRootDir.listFiles();
        if (sdkDirs != null) {
            for (File dir : sdkDirs) {
                if ("rootfs".equals(dir.getName())) continue;
                if (dir.isDirectory()) {
                    File nestedLib = new File(dir, "lib");
                    if (nestedLib.exists() && nestedLib.isDirectory()) {
                        libBuilder.append(":").append(nestedLib.getAbsolutePath());
                    }
                }
            }
        }
        return libBuilder.toString();
    }

    @NonNull
    public synchronized TerminalSession createSession(@NonNull String title, @NonNull SessionListener listener)
            throws IOException {
        String sessionId = UUID.randomUUID().toString().substring(0, 8);

        boolean useProot = prootBinary.isFile()
                && prootBinary.canExecute()
                && new File(rootfsDir, "bin/sh").isFile();
        List<String> shellCommand = new ArrayList<>();
        if (useProot) {
            shellCommand.add(prootBinary.getAbsolutePath());
            Collections.addAll(shellCommand,
                    "-r", rootfsDir.getAbsolutePath(),
                    "-b", "/dev",
                    "-b", "/proc",
                    "-b", "/sys",
                    "-b", "/system",
                    "-b", usrRootDir.getAbsolutePath() + ":" + usrRootDir.getAbsolutePath(),
                    "-b", workspaceDir.getAbsolutePath() + ":/workspace",
                    "-w", "/workspace",
                    "/bin/sh");
        } else {
            shellCommand.add("/system/bin/sh");
        }
        File processIdFile = new File(tmpDir, "terminal-" + sessionId + ".pid");
        List<String> wrappedCommand = new ArrayList<>();
        Collections.addAll(wrappedCommand, "/system/bin/sh", "-c",
                "echo $$ > \"$1\"; shift; exec \"$@\"",
                "omni-terminal", processIdFile.getAbsolutePath());
        wrappedCommand.addAll(shellCommand);
        ProcessBuilder pb = new ProcessBuilder(wrappedCommand);
        pb.directory(workspaceDir);
        pb.redirectErrorStream(false);

        Map<String, String> env = pb.environment();
        env.put("PATH", buildDynamicPath(env.get("PATH")));
        if (useProot) {
            env.remove("LD_LIBRARY_PATH");
            env.put("HOME", "/root");
            env.put("OMNI_PROOT", prootBinary.getAbsolutePath());
        } else {
            env.put("LD_LIBRARY_PATH", buildDynamicLdLibraryPath());
            env.put("HOME", workspaceDir.getAbsolutePath());
            env.remove("OMNI_PROOT");
        }
        env.put("TMPDIR", tmpDir.getAbsolutePath());
        env.put("TERM", "xterm-256color");
        env.put("COLORTERM", "truecolor");
        env.put("LANG", "C.UTF-8");
        env.put("OMNI_USR", usrRootDir.getAbsolutePath());
        synchronized (injectedSecrets) {
            env.putAll(injectedSecrets);
        }

        Process proc = pb.start();
        long processId;
        try {
            processId = awaitProcessId(processIdFile, proc);
        } catch (IOException error) {
            proc.destroyForcibly();
            processIdFile.delete();
            throw error;
        }
        processIdFile.delete();
        TerminalSession session = new TerminalSession(sessionId, title, proc, processId);
        sessions.put(sessionId, session);

        executor.execute(() -> pumpStream(session, proc.getInputStream(), false, listener));
        executor.execute(() -> pumpStream(session, proc.getErrorStream(), true, listener));
        executor.execute(() -> {
            try {
                int code = proc.waitFor();
                session.alive.set(false);
                listener.onSessionExited(sessionId, code);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });

        return session;
    }

    private void pumpStream(TerminalSession session, InputStream stream, boolean isError, SessionListener listener) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                listener.onOutput(session.id, line, isError);
            }
        } catch (IOException e) {
            if (session.alive.get()) {
                listener.onOutput(session.id, "Stream error: " + e.getMessage(), true);
            }
        }
    }

    public void sendCommand(@NonNull String sessionId, @NonNull String command) {
        TerminalSession session = sessions.get(sessionId);
        if (session == null || !session.alive.get()) return;
        if (!command.trim().isEmpty()) {
            session.history.add(command);
            if (session.history.size() > MAX_SESSION_HISTORY) {
                session.history.remove(0);
            }
        }
        executor.execute(() -> {
            try {
                session.stdin.write(command);
                session.stdin.newLine();
                session.stdin.flush();
            } catch (IOException ignored) {
            }
        });
    }

    public void exportUpdatedPathToAllSessions() {
        String exportCmd = "export PATH=\"" + buildDynamicPath("/system/bin:/system/xbin")
                + "\" LD_LIBRARY_PATH=\"" + buildDynamicLdLibraryPath() + "\"";
        for (String id : new ArrayList<>(sessions.keySet())) {
            sendCommand(id, exportCmd);
        }
    }

    public void sendRawKey(@NonNull String sessionId, @NonNull String sequence) {
        TerminalSession session = sessions.get(sessionId);
        if (session == null || !session.alive.get()) return;
        executor.execute(() -> {
            try {
                session.stdin.write(sequence);
                session.stdin.flush();
            } catch (IOException ignored) {
            }
        });
    }

    public void closeSession(@NonNull String sessionId) {
        TerminalSession session = sessions.remove(sessionId);
        if (session == null) return;
        session.alive.set(false);
        terminateProcessTree(session.process, session.processId);
        try {
            session.stdin.close();
        } catch (IOException ignored) {
        }
    }

    private long awaitProcessId(@NonNull File processIdFile, @NonNull Process process) throws IOException {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
        while (process.isAlive() && System.nanoTime() < deadline) {
            if (processIdFile.isFile()) {
                try (BufferedReader reader = new BufferedReader(new java.io.FileReader(processIdFile))) {
                    String value = reader.readLine();
                    if (value != null) {
                        try {
                            long processId = Long.parseLong(value.trim());
                            if (processId > 0) return processId;
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while starting terminal session", error);
            }
        }
        throw new IOException("Unable to determine terminal process ID");
    }

    private void terminateProcessTree(@NonNull Process process, long processId) {
        Map<Long, String> processIdentities = new LinkedHashMap<>();
        collectChildProcessIds(processId, processIdentities);
        processIdentities.put(processId, readProcessStartTime(processId));
        for (Map.Entry<Long, String> entry : processIdentities.entrySet()) {
            signalProcess(entry.getKey(), entry.getValue(), OsConstants.SIGTERM);
        }
        try {
            process.waitFor(300, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
        for (Map.Entry<Long, String> entry : processIdentities.entrySet()) {
            signalProcess(entry.getKey(), entry.getValue(), OsConstants.SIGKILL);
        }
        if (process.isAlive()) process.destroyForcibly();
    }

    private void collectChildProcessIds(long parentPid, @NonNull Map<Long, String> output) {
        File childrenFile = new File("/proc/" + parentPid + "/task/" + parentPid + "/children");
        if (!childrenFile.isFile()) return;
        try (BufferedReader reader = new BufferedReader(new java.io.FileReader(childrenFile))) {
            String children = reader.readLine();
            if (children == null) return;
            for (String value : children.trim().split("\\s+")) {
                try {
                    long childPid = Long.parseLong(value);
                    if (!output.containsKey(childPid)) {
                        output.put(childPid, readProcessStartTime(childPid));
                        collectChildProcessIds(childPid, output);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
    }

    @Nullable
    private String readProcessStartTime(long pid) {
        File statFile = new File("/proc/" + pid + "/stat");
        if (!statFile.isFile()) return null;
        try (BufferedReader reader = new BufferedReader(new java.io.FileReader(statFile))) {
            String stat = reader.readLine();
            if (stat == null) return null;
            int commandEnd = stat.lastIndexOf(')');
            if (commandEnd < 0 || commandEnd + 2 >= stat.length()) return null;
            String[] fields = stat.substring(commandEnd + 2).trim().split("\\s+");
            return fields.length > 19 ? fields[19] : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    private void signalProcess(long pid, @Nullable String expectedStartTime, int signal) {
        if (pid <= 0 || pid == android.os.Process.myPid()) return;
        if (expectedStartTime == null || !expectedStartTime.equals(readProcessStartTime(pid))) return;
        try {
            Os.kill((int) pid, signal);
        } catch (ErrnoException ignored) {
        }
    }

    public int getActiveSessionCount() {
        return sessions.size();
    }

    public void shutdownAll() {
        for (String id : new ArrayList<>(sessions.keySet())) {
            closeSession(id);
        }
        executor.shutdownNow();
    }
}
