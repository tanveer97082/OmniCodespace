package com.omnicodespace.ide.server;

import android.content.Context;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.omnicodespace.ide.terminal.TerminalSessionManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

import fi.iki.elonen.NanoHTTPD;
import fi.iki.elonen.NanoWSD;

/**
 * Phase 3 Embedded Localhost & LAN Web IDE Server (NanoHTTPD + NanoWSD WebSocket).
 * Serves the lightweight Web IDE client from assets/web_ide/index.html, exposes
 * workspace File Tree / Read / Write / Delete REST endpoints, hosts static previews
 * under /preview/*, and bridges /ws/terminal WebSocket frames directly into
 * TerminalSessionManager for real-time PC/Chrome remote shell execution.
 */
public final class LocalWebIdeServer extends NanoWSD {

    private final Context appContext;
    private final File workspaceRoot;
    private final TerminalSessionManager terminalSessionManager;
    private final String canonicalWorkspaceRoot;
    private final boolean loopbackOnly;
    private final Object authLock = new Object();
    private volatile String pairingPin;
    private volatile String sessionToken;
    private int failedAuthAttempts;
    private long blockedUntilElapsed;
    private static final int MAX_AUTH_FAILURES = 5;
    private static final long AUTH_LOCKOUT_MS = 60_000L;
    private static final long MAX_WEB_FILE_BYTES = 2L * 1024L * 1024L;

    public LocalWebIdeServer(
            @NonNull Context context,
            @NonNull File workspaceRoot,
            @NonNull TerminalSessionManager terminalSessionManager,
            int port,
            @NonNull String pairingPin
    ) {
        this(context, workspaceRoot, terminalSessionManager, "0.0.0.0", port, pairingPin);
    }

    public LocalWebIdeServer(
            @NonNull Context context,
            @NonNull File workspaceRoot,
            @NonNull TerminalSessionManager terminalSessionManager,
            @NonNull String bindHost,
            int port,
            @NonNull String pairingPin
    ) {
        this(context, workspaceRoot, terminalSessionManager, bindHost, port, pairingPin, "");
    }

    public LocalWebIdeServer(
            @NonNull Context context,
            @NonNull File workspaceRoot,
            @NonNull TerminalSessionManager terminalSessionManager,
            @NonNull String bindHost,
            int port,
            @NonNull String pairingPin,
            @NonNull String sessionToken
    ) {
        super(bindHost, port);
        this.appContext = context.getApplicationContext();
        this.workspaceRoot = workspaceRoot;
        this.terminalSessionManager = terminalSessionManager;
        this.canonicalWorkspaceRoot = canonicalPath(workspaceRoot);
        this.loopbackOnly = "127.0.0.1".equals(bindHost) || "::1".equals(bindHost);
        this.pairingPin = pairingPin;
        this.sessionToken = sessionToken;
        if (!workspaceRoot.exists()) {
            //noinspection ResultOfMethodCallIgnored
            workspaceRoot.mkdirs();
        }
    }

    public void updatePairingPin(@NonNull String newPin) {
        this.pairingPin = newPin;
    }

    public void updateCredentials(@NonNull String newPin, @NonNull String newSessionToken) {
        synchronized (authLock) {
            pairingPin = newPin;
            sessionToken = newSessionToken;
            failedAuthAttempts = 0;
            blockedUntilElapsed = 0;
        }
    }

    @NonNull
    public String getPairingPin() {
        return pairingPin;
    }

    private boolean isLocalhostClient(@NonNull IHTTPSession session) {
        String ip = session.getRemoteIpAddress();
        return "127.0.0.1".equals(ip)
                || "::1".equals(ip)
                || "0:0:0:0:0:0:0:1".equals(ip)
                || "localhost".equalsIgnoreCase(ip);
    }

    private boolean isAuthorized(@NonNull IHTTPSession session, boolean webSocket) {
        if (loopbackOnly && !isLocalhostClient(session)) return false;
        synchronized (authLock) {
            long now = SystemClock.elapsedRealtime();
            if (now < blockedUntilElapsed) return false;
            Map<String, String> headers = session.getHeaders();
            List<String> tokenParams = session.getParameters().get("token");
            String suppliedToken = headers.get("x-omni-token");
            if ((suppliedToken == null || suppliedToken.isEmpty()) &&
                    tokenParams != null && !tokenParams.isEmpty()) {
                suppliedToken = tokenParams.get(0);
            }
            String suppliedPin = headers.get("x-omni-pin");
            if ((suppliedPin == null || suppliedPin.isEmpty()) && webSocket) {
                List<String> queryPins = session.getParameters().get("pin");
                if (queryPins != null && !queryPins.isEmpty()) suppliedPin = queryPins.get(0);
            }
            boolean tokenMatches = constantTimeEquals(sessionToken, suppliedToken);
            boolean pinMatches = !pairingPin.isEmpty() && constantTimeEquals(pairingPin, suppliedPin);
            if (tokenMatches || (!loopbackOnly && pinMatches)) {
                failedAuthAttempts = 0;
                return true;
            }
            failedAuthAttempts++;
            if (failedAuthAttempts >= MAX_AUTH_FAILURES) {
                failedAuthAttempts = 0;
                blockedUntilElapsed = now + AUTH_LOCKOUT_MS;
            }
            return false;
        }
    }

    private static boolean constantTimeEquals(@Nullable String expected, @Nullable String supplied) {
        if (expected == null || supplied == null || expected.isEmpty() || supplied.isEmpty()) return false;
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8)
        );
    }

    private long lockoutRemainingSeconds() {
        synchronized (authLock) {
            return Math.max(0L, (blockedUntilElapsed - SystemClock.elapsedRealtime() + 999L) / 1000L);
        }
    }

    private Response unauthorizedResponse() {
        long remaining = lockoutRemainingSeconds();
        Response response = jsonResponse(
                Response.Status.FORBIDDEN,
                remaining > 0
                        ? "{\"error\":\"Too many failed pairing attempts; try again later\"}"
                        : "{\"error\":\"Pairing PIN or session token required\"}"
        );
        if (remaining > 0) response.addHeader("Retry-After", Long.toString(remaining));
        return response;
    }

    private static String canonicalPath(File file) {
        try {
            return file.getCanonicalPath();
        } catch (IOException error) {
            throw new IllegalArgumentException("Could not resolve workspace root.", error);
        }
    }

    @Override
    protected Response serveHttp(IHTTPSession session) {
        String uri = session.getUri();
        Method method = session.getMethod();

        if (Method.OPTIONS.equals(method)) {
            return withCors(newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, ""));
        }

        // Serve main Web IDE shell publicly so remote browser can enter 6-digit Pairing PIN
        if ("/".equals(uri) || "/index.html".equals(uri)) {
            return serveAssetHtml("web_ide/index.html");
        }

        if ("/api/auth/verify".equals(uri)) {
            if (isAuthorized(session, false)) {
                return jsonResponse(Response.Status.OK, "{\"ok\":true,\"localhost\":" + isLocalhostClient(session) + "}");
            }
            return unauthorizedResponse();
        }

        // All workspace & preview APIs enforce localhost or valid PIN
        if (!isAuthorized(session, false)) {
            return unauthorizedResponse();
        }

        try {
            if ("/api/tree".equals(uri) && Method.GET.equals(method)) {
                return handleGetTree();
            }
            if ("/api/file".equals(uri) && Method.GET.equals(method)) {
                return handleReadFile(session);
            }
            if (("/api/file".equals(uri) || "/api/file/save".equals(uri)) && Method.POST.equals(method)) {
                return handleWriteFile(session);
            }
            if ("/api/file".equals(uri) && Method.DELETE.equals(method)) {
                return handleDeleteFile(session);
            }
            if ("/api/mkdir".equals(uri) && Method.POST.equals(method)) {
                return handleMkdir(session);
            }
            if (uri.startsWith("/preview/") || "/preview".equals(uri)) {
                return handleStaticPreview(uri);
            }
            return jsonResponse(Response.Status.NOT_FOUND, "{\"error\":\"Endpoint not found\"}");
        } catch (SecurityException se) {
            return jsonResponse(Response.Status.FORBIDDEN, "{\"error\":\"Path outside workspace\"}");
        } catch (PayloadTooLargeException error) {
            return jsonResponse(Response.Status.PAYLOAD_TOO_LARGE, "{\"error\":\"Web IDE files are limited to 2 MiB\"}");
        } catch (Exception e) {
            return jsonResponse(
                    Response.Status.INTERNAL_ERROR,
                    "{\"error\":" + JSONObject.quote(e.getMessage() != null ? e.getMessage() : "Server error") + "}"
            );
        }
    }

    @Override
    protected WebSocket openWebSocket(IHTTPSession handshake) {
        boolean authorized = isAuthorized(handshake, true);
        return new RemoteTerminalWebSocket(handshake, authorized);
    }

    private Response handleGetTree() throws JSONException {
        List<String> files = new ArrayList<>();
        collectRelativeFiles(workspaceRoot, "", files, new HashSet<>());
        Collections.sort(files);
        JSONArray arr = new JSONArray();
        for (String path : files) {
            arr.put(path);
        }
        JSONObject payload = new JSONObject();
        payload.put("workspace", workspaceRoot.getName());
        payload.put("files", arr);
        return jsonResponse(Response.Status.OK, payload.toString());
    }

    private void collectRelativeFiles(File dir, String prefix, List<String> out, Set<String> visitedDirectories) {
        try {
            String canonicalDir = dir.getCanonicalPath();
            if (!canonicalDir.equals(canonicalWorkspaceRoot) &&
                    !canonicalDir.startsWith(canonicalWorkspaceRoot + File.separator)) return;
            if (!visitedDirectories.add(canonicalDir)) return;
        } catch (IOException error) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String name = child.getName();
            if (".git".equals(name) || "node_modules".equals(name) || ".gradle".equals(name)) {
                continue;
            }
            String rel = prefix.isEmpty() ? name : prefix + "/" + name;
            try {
                String canonicalChild = child.getCanonicalPath();
                if (!canonicalChild.equals(canonicalWorkspaceRoot) &&
                        !canonicalChild.startsWith(canonicalWorkspaceRoot + File.separator)) continue;
            } catch (IOException error) {
                continue;
            }
            if (child.isDirectory()) {
                collectRelativeFiles(child, rel, out, visitedDirectories);
            } else {
                out.add(rel);
            }
        }
    }

    private Response handleReadFile(IHTTPSession session) throws IOException, JSONException {
        List<String> paths = session.getParameters().get("path");
        if (paths == null || paths.isEmpty()) {
            return jsonResponse(Response.Status.BAD_REQUEST, "{\"error\":\"Missing path parameter\"}");
        }
        File target = resolveSafeFile(paths.get(0));
        if (!target.exists() || target.isDirectory()) {
            return jsonResponse(Response.Status.NOT_FOUND, "{\"error\":\"File not found\"}");
        }
        if (target.length() > MAX_WEB_FILE_BYTES) throw new PayloadTooLargeException();
        String content = readFileUtf8(target);
        JSONObject res = new JSONObject();
        res.put("path", paths.get(0));
        res.put("content", content);
        return jsonResponse(Response.Status.OK, res.toString());
    }

    private Response handleWriteFile(IHTTPSession session) throws IOException, ResponseException, JSONException {
        String rawBody = readRequestBody(session);
        JSONObject json = new JSONObject(rawBody);
        String relPath = json.getString("path");
        String content = json.optString("content", "");
        byte[] contentBytes = content.getBytes(StandardCharsets.UTF_8);
        if (contentBytes.length > MAX_WEB_FILE_BYTES) throw new PayloadTooLargeException();

        File target = resolveSafeFile(relPath);
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        try (FileOutputStream fos = new FileOutputStream(target)) {
            fos.write(contentBytes);
        }
        JSONObject res = new JSONObject();
        res.put("ok", true);
        res.put("path", relPath);
        res.put("bytes", contentBytes.length);
        return jsonResponse(Response.Status.OK, res.toString());
    }

    private Response handleDeleteFile(IHTTPSession session) throws IOException, JSONException {
        List<String> paths = session.getParameters().get("path");
        if (paths == null || paths.isEmpty()) {
            return jsonResponse(Response.Status.BAD_REQUEST, "{\"error\":\"Missing path parameter\"}");
        }
        File target = resolveSafeFile(paths.get(0));
        if (target.equals(new File(canonicalWorkspaceRoot))) {
            return jsonResponse(Response.Status.FORBIDDEN, "{\"error\":\"Workspace root cannot be deleted\"}");
        }
        if (target.isDirectory()) {
            return jsonResponse(Response.Status.FORBIDDEN, "{\"error\":\"Only individual files can be deleted\"}");
        }
        boolean deleted = deleteRecursively(target);
        JSONObject res = new JSONObject();
        res.put("ok", deleted);
        return jsonResponse(Response.Status.OK, res.toString());
    }

    private Response handleMkdir(IHTTPSession session) throws IOException, ResponseException, JSONException {
        String rawBody = readRequestBody(session);
        JSONObject json = new JSONObject(rawBody);
        String relPath = json.getString("path");
        File dir = resolveSafeFile(relPath);
        boolean created = dir.exists() || dir.mkdirs();
        JSONObject res = new JSONObject();
        res.put("ok", created);
        return jsonResponse(Response.Status.OK, res.toString());
    }

    private Response handleStaticPreview(String uri) throws IOException {
        String subPath = uri.equals("/preview") || uri.equals("/preview/")
                ? "index.html"
                : uri.substring("/preview/".length());
        File target = resolveSafeFile(subPath);
        if (target.isDirectory()) {
            target = resolveSafeFile(new File(target, "index.html").getPath());
        }
        if (!target.exists()) {
            // Fallback search for first index.html inside workspace subdirectories
            File discovered = findFirstIndexHtml(workspaceRoot);
            if (discovered != null && "index.html".equals(subPath)) {
                target = discovered;
            } else {
                return withCors(newFixedLengthResponse(
                        Response.Status.NOT_FOUND,
                        "text/html",
                        "<html><body style='background:#000;color:#fff;font-family:monospace;padding:24px'>"
                                + "<h3>No index.html found in active workspace</h3>"
                                + "<p>Create an HTML/JS project from Templates or save index.html to preview live.</p>"
                                + "</body></html>"
                ));
            }
        }
        String mime = guessMimeType(target.getName());
        FileInputStream fis = new FileInputStream(target);
        return withCors(newFixedLengthResponse(Response.Status.OK, mime, fis, target.length()));
    }

    @Nullable
    private File findFirstIndexHtml(File dir) {
        File direct = new File(dir, "index.html");
        if (direct.exists() && direct.isFile() && isInsideWorkspace(direct)) return direct;
        File[] children = dir.listFiles();
        if (children == null) return null;
        for (File child : children) {
            if (child.isDirectory() && !child.getName().startsWith(".")) {
                File nested = new File(child, "index.html");
                if (nested.exists() && nested.isFile() && isInsideWorkspace(nested)) return nested;
            }
        }
        return null;
    }

    private boolean isInsideWorkspace(File file) {
        try {
            String path = file.getCanonicalPath();
            return path.equals(canonicalWorkspaceRoot)
                    || path.startsWith(canonicalWorkspaceRoot + File.separator);
        } catch (IOException error) {
            return false;
        }
    }

    private Response serveAssetHtml(String assetPath) {
        try (InputStream is = appContext.getAssets().open(assetPath)) {
            byte[] bytes = readAllBytes(is);
            return withCors(newFixedLengthResponse(
                    Response.Status.OK,
                    "text/html; charset=utf-8",
                    new String(bytes, StandardCharsets.UTF_8)
            ));
        } catch (IOException e) {
            return newFixedLengthResponse(
                    Response.Status.INTERNAL_ERROR,
                    MIME_PLAINTEXT,
                    "Failed to load Web IDE asset: " + e.getMessage()
            );
        }
    }

    private File resolveSafeFile(String relativePath) throws IOException {
        if (relativePath == null || relativePath.indexOf('\0') >= 0) {
            throw new SecurityException("Invalid workspace path.");
        }
        String cleaned = relativePath.replace("\\", "/");
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        File candidate = new File(canonicalWorkspaceRoot, cleaned);
        String candidateCanonical = candidate.getCanonicalPath();
        if (!candidateCanonical.equals(canonicalWorkspaceRoot)
                && !candidateCanonical.startsWith(canonicalWorkspaceRoot + File.separator)) {
            throw new SecurityException("Blocked path traversal: " + relativePath);
        }
        return new File(candidateCanonical);
    }

    private String readRequestBody(IHTTPSession session) throws IOException, ResponseException {
        String contentLength = session.getHeaders().get("content-length");
        if (contentLength != null) {
            try {
                if (Long.parseLong(contentLength) > MAX_WEB_FILE_BYTES + 16_384L) {
                    throw new PayloadTooLargeException();
                }
            } catch (NumberFormatException ignored) {
                // NanoHTTPD will reject malformed request framing during parsing.
            }
        }
        Map<String, String> files = new HashMap<>();
        session.parseBody(files);
        String postData = files.get("postData");
        String body = postData != null ? postData : "{}";
        if (body.getBytes(StandardCharsets.UTF_8).length > MAX_WEB_FILE_BYTES + 16_384L) {
            throw new PayloadTooLargeException();
        }
        return body;
    }

    private static final class PayloadTooLargeException extends IOException {
        PayloadTooLargeException() {
            super("Web IDE request exceeds the 2 MiB limit.");
        }
    }

    private static String readFileUtf8(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file)) {
            return new String(readAllBytes(fis), StandardCharsets.UTF_8);
        }
    }

    private static byte[] readAllBytes(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = is.read(buffer)) != -1) {
            baos.write(buffer, 0, read);
        }
        return baos.toByteArray();
    }

    private static boolean deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        return file.delete();
    }

    private static String guessMimeType(String filename) {
        String lower = filename.toLowerCase(Locale.US);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html; charset=utf-8";
        if (lower.endsWith(".css")) return "text/css; charset=utf-8";
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) return "application/javascript; charset=utf-8";
        if (lower.endsWith(".json")) return "application/json; charset=utf-8";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".wasm")) return "application/wasm";
        return "text/plain; charset=utf-8";
    }

    private Response jsonResponse(Response.Status status, String body) {
        return withCors(newFixedLengthResponse(status, "application/json; charset=utf-8", body));
    }

    private Response withCors(Response response) {
        response.addHeader("Access-Control-Allow-Origin", "*");
        response.addHeader("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
        response.addHeader("Access-Control-Allow-Headers", "Content-Type, X-Omni-Pin, X-Omni-Token");
        response.addHeader("Cache-Control", "no-store");
        return response;
    }

    /**
     * WebSocket session bridging PC browser terminal I/O directly to Android's native shell.
     */
    private final class RemoteTerminalWebSocket extends WebSocket {
        private final boolean authorized;
        @Nullable
        private String sessionId;

        RemoteTerminalWebSocket(IHTTPSession handshakeRequest, boolean authorized) {
            super(handshakeRequest);
            this.authorized = authorized;
        }

        @Override
        protected void onOpen() {
            if (!authorized) {
                try {
                    sendJson("stderr", "Unauthorized WebSocket connection: invalid Pairing PIN.");
                    close(WebSocketFrame.CloseCode.PolicyViolation, "Unauthorized", false);
                } catch (IOException ignored) {
                }
                return;
            }
            try {
                TerminalSessionManager.TerminalSession session = terminalSessionManager.createSession(
                        "remote-web-ide",
                        new TerminalSessionManager.SessionListener() {
                            @Override
                            public void onOutput(@NonNull String id, @NonNull String line, boolean isError) {
                                sendJson(isError ? "stderr" : "stdout", line);
                            }

                            @Override
                            public void onSessionExited(@NonNull String id, int exitCode) {
                                sendJson("exit", "Shell exited with code " + exitCode);
                            }
                        }
                );
                this.sessionId = session.id;
                sendJson("ready", "Connected to OmniCodespace Android Shell [" + session.id + "]");
                terminalSessionManager.sendCommand(session.id, "pwd && ls -la");
            } catch (IOException e) {
                sendJson("stderr", "Failed to spawn native shell: " + e.getMessage());
            }
        }

        @Override
        protected void onClose(WebSocketFrame.CloseCode code, String reason, boolean initiatedByRemote) {
            if (sessionId != null) {
                terminalSessionManager.closeSession(sessionId);
                sessionId = null;
            }
        }

        @Override
        protected void onMessage(WebSocketFrame message) {
            if (!authorized || sessionId == null) return;
            String cmd = message.getTextPayload();
            if (cmd == null) return;
            if ("__CTRL_C__".equals(cmd)) {
                terminalSessionManager.sendRawKey(sessionId, "\u0003");
                return;
            }
            terminalSessionManager.sendCommand(sessionId, cmd);
        }

        @Override
        protected void onPong(WebSocketFrame pong) {
            // No-op keepalive
        }

        @Override
        protected void onException(IOException exception) {
            if (sessionId != null) {
                terminalSessionManager.closeSession(sessionId);
                sessionId = null;
            }
        }

        private void sendJson(String type, String data) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("type", type);
                obj.put("data", data);
                send(obj.toString());
            } catch (Exception ignored) {
            }
        }
    }
}
