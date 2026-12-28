package com.limelight.profiles;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Polls artemis_watcher.exe over local HTTP for the active foreground Windows executable
 * and fetches the list of visible running applications for the Android rule picker.
 */
public class AppWatcherClient {
    public static final int DEFAULT_PORT = 47999;
    private static final long POLL_INTERVAL_MS = 1500L;
    private static final Gson GSON = new Gson();
    private static final Type RULE_LIST_TYPE = new TypeToken<List<AppWatcherRule>>(){}.getType();

    public static final class AppInfo {
        public final String exe;
        public final String title;

        public AppInfo(@NonNull String exe, @NonNull String title) {
            this.exe = exe;
            this.title = title;
        }
    }

    public interface Listener {
        void onActiveAppChanged(@NonNull AppInfo app);
    }

    public interface StatusListener {
        void onPollStatus(boolean connected, @Nullable AppInfo app, @Nullable String error);
    }

    public interface RunningAppsCallback {
        void onResult(@NonNull List<AppInfo> apps);
    }

    private final OkHttpClient httpClient;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean running = new AtomicBoolean(false);

    private ScheduledExecutorService scheduler;
    private String lastExe = null;
    private String lastTitle = null;
    private Boolean lastConnected = null;
    private String lastError = null;

    public AppWatcherClient() {
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(900, TimeUnit.MILLISECONDS)
                .readTimeout(900, TimeUnit.MILLISECONDS)
                .build();
    }

    public void start(@NonNull String host, int port, @NonNull Listener listener) {
        start(host, port, listener, null);
    }

    public void start(@NonNull String host, int port, @NonNull Listener listener, @Nullable StatusListener statusListener) {
        stop();
        final String cleanHost = host.trim();
        if (cleanHost.isEmpty()) {
            if (statusListener != null) {
                mainHandler.post(() -> statusListener.onPollStatus(false, null, "Host vacio"));
            }
            return;
        }
        final int safePort = (port > 0 && port <= 65535) ? port : DEFAULT_PORT;
        final String url = "http://" + cleanHost + ":" + safePort + "/active-app";

        running.set(true);
        lastExe = null;
        lastTitle = null;
        lastConnected = null;
        lastError = null;
        scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleWithFixedDelay(() -> {
            if (!running.get()) {
                return;
            }
            Request req = new Request.Builder().url(url).build();
            try (Response resp = httpClient.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) {
                    notifyStatus(statusListener, false, null, "HTTP " + resp.code());
                    return;
                }
                AppInfo info = parseActiveApp(resp.body().string());
                if (info == null || info.exe.isEmpty()) {
                    notifyStatus(statusListener, true, null, null);
                    return;
                }
                notifyStatus(statusListener, true, info, null);
                if (!info.exe.equals(lastExe) || !info.title.equals(lastTitle)) {
                    lastExe = info.exe;
                    lastTitle = info.title;
                    mainHandler.post(() -> {
                        if (running.get()) {
                            listener.onActiveAppChanged(info);
                        }
                    });
                }
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                notifyStatus(statusListener, false, null, msg);
            }
        }, 250, POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void notifyStatus(@Nullable StatusListener statusListener,
                              boolean connected,
                              @Nullable AppInfo app,
                              @Nullable String error) {
        if (statusListener == null) {
            return;
        }
        boolean changed = (lastConnected == null || lastConnected != connected)
                || (error != null && !error.equals(lastError))
                || (error == null && lastError != null);
        if (changed) {
            lastConnected = connected;
            lastError = error;
            mainHandler.post(() -> {
                if (running.get()) {
                    statusListener.onPollStatus(connected, app, error);
                }
            });
        }
    }

    public void stop() {
        running.set(false);
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        lastExe = null;
        lastTitle = null;
        lastConnected = null;
        lastError = null;
    }

    public void fetchRunningApps(@NonNull String host, int port, @NonNull RunningAppsCallback callback) {
        final String cleanHost = host.trim();
        final int safePort = (port > 0 && port <= 65535) ? port : DEFAULT_PORT;
        final String url = "http://" + cleanHost + ":" + safePort + "/running-apps";

        Executors.newSingleThreadExecutor().execute(() -> {
            List<AppInfo> result = new ArrayList<>();
            if (!cleanHost.isEmpty()) {
                Request req = new Request.Builder().url(url).build();
                try (Response resp = httpClient.newCall(req).execute()) {
                    if (resp.isSuccessful() && resp.body() != null) {
                        result = parseRunningApps(resp.body().string());
                    }
                } catch (Exception ignored) {
                }
            }
            final List<AppInfo> finalResult = result;
            mainHandler.post(() -> callback.onResult(finalResult));
        });
    }

    @Nullable
    static AppInfo parseActiveApp(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            String exe = obj.has("exe") && !obj.get("exe").isJsonNull()
                    ? obj.get("exe").getAsString().trim().toLowerCase(Locale.ROOT)
                    : "";
            String title = obj.has("title") && !obj.get("title").isJsonNull()
                    ? obj.get("title").getAsString().trim()
                    : "";
            if (exe.isEmpty()) {
                return null;
            }
            return new AppInfo(exe, title);
        } catch (Exception e) {
            return null;
        }
    }

    @NonNull
    static List<AppInfo> parseRunningApps(@Nullable String json) {
        List<AppInfo> result = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) {
            return result;
        }
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("apps") || !root.get("apps").isJsonArray()) {
                return result;
            }
            JsonArray arr = root.getAsJsonArray("apps");
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject obj = el.getAsJsonObject();
                String exe = obj.has("exe") && !obj.get("exe").isJsonNull()
                        ? obj.get("exe").getAsString().trim().toLowerCase(Locale.ROOT)
                        : "";
                String title = obj.has("title") && !obj.get("title").isJsonNull()
                        ? obj.get("title").getAsString().trim()
                        : "";
                if (!exe.isEmpty()) {
                    result.add(new AppInfo(exe, title));
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    public static boolean matchesRule(@Nullable AppWatcherRule rule,
                                      @Nullable String exe,
                                      @Nullable String title) {
        if (rule == null || rule.exeName == null || exe == null || exe.trim().isEmpty()) {
            return false;
        }
        String ruleExe = rule.exeName.trim().toLowerCase(Locale.ROOT);
        String normExe = exe.trim().toLowerCase(Locale.ROOT);
        if (!ruleExe.equals(normExe)) {
            return false;
        }
        String filter = rule.titleFilter != null ? rule.titleFilter.trim().toLowerCase(Locale.ROOT) : "";
        if (filter.isEmpty()) {
            return true;
        }
        String normTitle = title != null ? title.trim().toLowerCase(Locale.ROOT) : "";
        return normTitle.contains(filter);
    }

    @Nullable
    public static AppWatcherRule resolveRule(@Nullable List<AppWatcherRule> rules,
                                             @Nullable String exe,
                                             @Nullable String title) {
        if (rules == null || rules.isEmpty() || exe == null || exe.trim().isEmpty()) {
            return null;
        }
        String normExe = exe.trim().toLowerCase(Locale.ROOT);
        String normTitle = title != null ? title.trim().toLowerCase(Locale.ROOT) : "";

        AppWatcherRule fallbackExeMatch = null;
        for (AppWatcherRule rule : rules) {
            if (rule == null || rule.exeName == null) {
                continue;
            }
            String ruleExe = rule.exeName.trim().toLowerCase(Locale.ROOT);
            if (!ruleExe.equals(normExe)) {
                continue;
            }
            String filter = rule.titleFilter != null ? rule.titleFilter.trim().toLowerCase(Locale.ROOT) : "";
            if (!filter.isEmpty()) {
                if (normTitle.contains(filter)) {
                    return rule;
                }
            } else if (fallbackExeMatch == null) {
                fallbackExeMatch = rule;
            }
        }
        return fallbackExeMatch;
    }

    @NonNull
    public static List<AppWatcherRule> parseRules(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            List<AppWatcherRule> parsed = GSON.fromJson(json, RULE_LIST_TYPE);
            return parsed != null ? parsed : new ArrayList<>();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    @NonNull
    public static String serializeRules(@NonNull List<AppWatcherRule> rules) {
        return GSON.toJson(rules);
    }
}
