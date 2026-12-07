package kz.uniplan.app.data.chat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Pattern;
import kz.uniplan.app.BuildConfig;
import kz.uniplan.app.data.auth.SupabaseHttp;

/** Stream raw bytes to/from one private, authenticated bucket. No public URLs or auto-opening. */
public final class ChatAttachmentFiles {
    private static final String BUCKET = "uniplan-chat-attachments";
    private static final String UUID = "[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}";
    private static final Pattern PATH = Pattern.compile(UUID + "/" + UUID + "/" + UUID);

    private ChatAttachmentFiles() {}

    public static boolean validPath(String room, String path) {
        return room != null && path != null && PATH.matcher(path).matches()
                && path.startsWith(room + "/");
    }

    private static HttpURLConnection connection(String token, String room, String path,
                                                 String method, boolean authenticatedRead) throws IOException {
        if (!validPath(room, path) || token == null || token.isEmpty()) throw new IOException("Invalid attachment");
        String base = BuildConfig.SUPABASE_URL.replaceAll("/+$", "");
        if (!new SupabaseHttp(base, BuildConfig.SUPABASE_PUBLISHABLE_KEY).configured())
            throw new IOException("Storage is unavailable");
        String target = base + "/storage/v1/object/" + (authenticatedRead?"authenticated/":"") + BUCKET + "/" + path;
        HttpURLConnection http = (HttpURLConnection) new URL(target).openConnection();
        http.setInstanceFollowRedirects(false);
        http.setConnectTimeout(20_000);
        http.setReadTimeout(35_000);
        http.setRequestMethod(method);
        http.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY);
        http.setRequestProperty("Authorization", "Bearer " + token);
        http.setRequestProperty("Cache-Control", "no-store");
        http.setRequestProperty("Accept-Encoding", "identity");
        http.setUseCaches(false);
        return http;
    }

    static void upload(String token, String room, String path, File file) throws IOException {
        long size = file.length();
        if (size < 1 || size > ChatShareData.FILE_LIMIT) throw new IOException("Invalid attachment size");
        HttpURLConnection http = connection(token, room, path, "POST", false);
        try {
            http.setRequestProperty("Content-Type", "application/octet-stream");
            http.setRequestProperty("x-upsert", "false");
            http.setFixedLengthStreamingMode(size);
            http.setDoOutput(true);
            try (OutputStream output = http.getOutputStream(); InputStream input = new FileInputStream(file)) {
                if (copy(input, output, size) != size) throw new IOException("Attachment changed");
            }
            check(http);
        } finally { http.disconnect(); }
    }

    static void download(String token, String room, String path, int size, File file) throws IOException {
        if (size < 1 || size > ChatShareData.FILE_LIMIT) throw new IOException("Invalid attachment size");
        HttpURLConnection http = connection(token, room, path, "GET", true);
        try {
            check(http);
            try (InputStream input = http.getInputStream(); OutputStream output = new FileOutputStream(file)) {
                if (copy(input, output, size) != size) throw new IOException("Attachment size changed");
            }
        } finally { http.disconnect(); }
    }

    static void delete(String token, String room, String path) throws IOException {
        HttpURLConnection http = connection(token, room, path, "DELETE", false);
        try {
            int status = http.getResponseCode();
            if (status != 404 && (status < 200 || status >= 300)) throw new ChatApi.Failure(status, "");
        } finally { http.disconnect(); }
    }

    private static void check(HttpURLConnection http) throws IOException {
        int status = http.getResponseCode();
        if (status < 200 || status >= 300) throw new ChatApi.Failure(status, "");
    }

    public static final class LimitExceeded extends IOException {}

    public static long copy(InputStream input, OutputStream output, long maximum) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        long count = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Transfer cancelled");
            count += read;
            if (count > maximum) throw new LimitExceeded();
            output.write(buffer, 0, read);
        }
        return count;
    }
}
