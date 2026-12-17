package com.openpvz.perf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.json.JSONArray;
import org.json.JSONObject;

public final class SaveEditorActivity extends Activity {
    private static final String ORIGIN = "https://pvz-save.invalid";
    private static final String CSP = "default-src 'none'; script-src 'self' 'unsafe-inline' 'wasm-unsafe-eval'; "
            + "style-src 'unsafe-inline'; img-src data:; connect-src 'self'; worker-src 'self'; "
            + "object-src 'none'; frame-src 'none'; base-uri 'none'";
    private static final int IMPORT = 1;
    private WebView web;
    private Bridge bridge;
    private AndroidSaveFiles saves;
    private NativeSaveEditor ui;
    private final ExecutorService imports = Executors.newSingleThreadExecutor();
    private boolean lineupImport;
    private File imported;
    private String importName = "";
    private int sequence;
    private int waiting;
    private String operation;
    private boolean ready;
    private final Runnable timeout = () -> {
        ready = false;
        waiting = 0;
        ui.setBusy(true, "存档引擎没有响应。请返回后重试。");
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            saves = AndroidSaveFiles.open(this);
            if (saves.hasPendingGameSaves()) {
                throw new IOException("发现待恢复的游戏存档，请先启动并退出游戏。");
            }
            File legacy = getExternalFilesDir(null);
            if (!new File(saves.directory, ".user-data-migrated").exists()
                    && (hasLegacySaves(legacy) || hasLegacySaves(getFilesDir()))) {
                throw new IOException("请先启动并退出游戏，完成旧存档迁移后再编辑。");
            }
        } catch (IOException e) {
            new AlertDialog.Builder(this).setTitle("存档工具").setMessage(e.getMessage())
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> finish())
                    .setOnCancelListener(dialog -> finish()).show();
            return;
        }
        web = new WebView(this);
        ui = new NativeSaveEditor(this);
        setContentView(ui.view());
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        bridge = new Bridge();
        web.addJavascriptInterface(bridge, "ArkSave");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if ("GET".equals(request.getMethod()) && url.startsWith(ORIGIN + "/")) {
                    String file = url.substring(ORIGIN.length() + 1);
                    if (file.matches("save-[a-z-]+\\.js|lineup-library\\.js|harmony-save-host\\.js|native-engine\\.js|engine\\.html")) {
                        boolean html = file.endsWith(".html");
                        try {
                            InputStream input = getAssets().open("save-editor/" + file);
                            return new WebResourceResponse(html ? "text/html" : "text/javascript", "UTF-8",
                                    200, "OK", Collections.singletonMap("Content-Security-Policy", CSP), input);
                        } catch (IOException ignored) {
                            // Only packaged editor resources can be loaded.
                        }
                    }
                }
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                        Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
            }
        });
        web.loadUrl(ORIGIN + "/engine.html");
        ui.view().postDelayed(timeout, 15000);
    }

    void request(String op, JSONObject payload) {
        if (!ready || waiting != 0) return;
        operation = op;
        waiting = ++sequence;
        ui.setBusy(true, "处理中…");
        String js = "window.nativeDat64Call(" + waiting + "," + JSONObject.quote(op) + ","
                + JSONObject.quote(payload.toString()) + ")";
        web.evaluateJavascript(js, null);
        ui.view().postDelayed(timeout, 120000);
    }

    void selectImport(boolean lineup) {
        lineupImport = lineup;
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(lineup ? "application/json" : "*/*");
        try { startActivityForResult(picker, IMPORT); }
        catch (ActivityNotFoundException error) { message("系统文件选择器不可用。"); }
    }

    private boolean hasLegacySaves(File directory) {
        return directory != null && !directory.equals(saves.directory)
                && new File(directory, "users.dat").isFile();
    }

    private final class Bridge {
        private File draft;

        @JavascriptInterface
        public String lineupStorageKey() {
            return "pvz_devtools_lineup_library_v1";
        }
        @JavascriptInterface
        public void serviceReady(String error) {
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                ui.view().removeCallbacks(timeout);
                ready = error.isEmpty();
                if (ready) request("init", new JSONObject());
                else ui.setBusy(true, error);
            });
        }

        @JavascriptInterface
        public void deliver(int id, String text) {
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || waiting != id) return;
                waiting = 0;
                ui.view().removeCallbacks(timeout);
                try {
                    JSONObject result = new JSONObject(text);
                    String error = result.optString("error");
                    ui.setBusy(false, error);
                    if (error.isEmpty()) ui.receive(operation, result.optJSONObject("value"));
                } catch (Exception error) {
                    ui.setBusy(false, error.getMessage());
                }
            });
        }

        @JavascriptInterface
        public synchronized String action(String op, String name) {
            JSONObject result = new JSONObject();
            try {
                if (saves == null) throw new IOException("存档工具已关闭。");
                List<File> files = new ArrayList<>();
                switch (op) {
                    case "share":
                        if (name.equals("@profiles")) {
                            JSONArray available = saves.list();
                            for (int i = 0; i < available.length(); i++) {
                                String fileName = available.getString(i);
                                if (fileName.startsWith("user")) files.add(copyForShare(fileName));
                            }
                        } else {
                            files.add(copyForShare(name));
                        }
                        break;
                    case "sharePrepared":
                        if (draft == null || !draft.getName().equals(name)) throw new IOException("分享文件未准备好。");
                        files.add(draft);
                        draft = null;
                        break;
                    default: throw new IOException("未知分享操作。");
                }
                if (files.isEmpty()) throw new IOException("没有可分享的文件。");
                runOnUiThread(() -> share(files));
                result.put("value", "");
            } catch (Exception error) {
                try { result.put("error", error.getMessage()); } catch (org.json.JSONException ignored) {}
            }
            return result.toString();
        }

        private File copyForShare(String name) throws IOException {
            File file = SaveShareProvider.prepare(SaveEditorActivity.this, name);
            try (InputStream input = new java.io.FileInputStream(saves.file(name))) {
                copyBounded(input, file);
                return file;
            } catch (IOException error) {
                discard(file);
                throw error;
            }
        }

        @JavascriptInterface
        public synchronized String command(String op, String name, String data, int offset, boolean first) {
            JSONObject reply = new JSONObject();
            try {
                if (saves == null) throw new IOException("存档工具已关闭。");
                Object value = "";
                switch (op) {
                    case "list": value = saves.list().toString(); break;
                    case "read":
                        value = name.equals("@import") || name.equals("@lineups")
                                ? AndroidSaveFiles.readChunk(imported, offset) : saves.read(name, offset);
                        break;
                    case "begin": saves.begin(); break;
                    case "write": saves.write(name, data, first); break;
                    case "drop": saves.drop(name); break;
                    case "finish": saves.finish(); break;
                    case "abort": saves.abort(); break;
                    case "shareChunk": stageExport(name, data, first); break;
                    default: throw new IOException("未知存档操作。");
                }
                reply.put("value", value);
            } catch (Exception error) {
                try {
                    reply.put("error", error.getMessage() == null ? "存档操作失败。" : error.getMessage());
                } catch (org.json.JSONException ignored) {}
            }
            return reply.toString();
        }

        private void stageExport(String name, String data, boolean first) throws IOException {
            if (first) {
                if (draft != null) discard(draft);
                draft = SaveShareProvider.prepare(SaveEditorActivity.this, name);
            }
            if (draft == null || !draft.getName().equals(name)) throw new IOException("分享文件未准备好。");
            AndroidSaveFiles.append(draft, data, first);
        }
    }

    private void share(List<File> files) {
        if (isDestroyed() || isFinishing()) {
            for (File file : files) discard(file);
            return;
        }
        ArrayList<Uri> uris = new ArrayList<>(files.size());
        for (File file : files) uris.add(SaveShareProvider.uri(this, file));
        Uri first = uris.get(0);
        ClipData clips = ClipData.newUri(getContentResolver(), files.get(0).getName(), first);
        for (int i = 1; i < uris.size(); i++) clips.addItem(new ClipData.Item(uris.get(i)));
        Intent send = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE)
                .setType(uris.size() == 1 ? SaveShareProvider.type(files.get(0).getName()) : "application/octet-stream")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(clips);
        if (uris.size() == 1) send.putExtra(Intent.EXTRA_STREAM, first);
        else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        try {
            startActivity(Intent.createChooser(send, "分享存档"));
        } catch (ActivityNotFoundException e) {
            for (File file : files) discard(file);
            message("系统分享不可用。");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != IMPORT || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        boolean lineup = lineupImport;
        ui.setBusy(true, "正在读取文件…");
        imports.execute(() -> {
            File file = null;
            try {
                String name = "";
                try (android.database.Cursor cursor = getContentResolver().query(uri,
                        new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
                }
                file = File.createTempFile("pvz-import-", ".tmp", getCacheDir());
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    if (input == null) throw new IOException("无法打开所选文件。");
                    copyBounded(input, file);
                }
                File source = file;
                String displayName = name;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        source.delete();
                        return;
                    }
                    synchronized (bridge) {
                        if (imported != null) imported.delete();
                        imported = source;
                        importName = displayName;
                    }
                    ui.setBusy(false, "");
                    ui.importReady(lineup, importName);
                });
            } catch (Exception error) {
                if (file != null) file.delete();
                runOnUiThread(() -> ui.setBusy(false, error.getMessage()));
            }
        });
    }

    private static void copyBounded(InputStream input, File file) throws IOException {
        try (FileOutputStream output = new FileOutputStream(file)) {
            byte[] buffer = new byte[AndroidSaveFiles.CHUNK];
            int total = 0;
            for (int count; (count = input.read(buffer)) != -1;) {
                total += count;
                if (total > AndroidSaveFiles.LIMIT) throw new IOException("文件超过 32 MiB。");
                output.write(buffer, 0, count);
            }
            if (total == 0) throw new IOException("文件为空。");
        }
    }

    private static void discard(File file) {
        file.delete();
        file.getParentFile().delete();
    }

    private void message(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void closeSaves() {
        if (saves == null) return;
        try { saves.close(); } catch (IOException ignored) {}
        saves = null;
    }

    @Override
    protected void onDestroy() {
        imports.shutdownNow();
        if (ui != null) ui.view().removeCallbacks(timeout);
        if (web != null) {
            web.removeJavascriptInterface("ArkSave");
            web.destroy();
        }
        if (bridge != null) {
            synchronized (bridge) {
                if (bridge.draft != null) discard(bridge.draft);
                if (imported != null) imported.delete();
                closeSaves();
            }
        } else {
            closeSaves();
        }
        super.onDestroy();
    }
}

