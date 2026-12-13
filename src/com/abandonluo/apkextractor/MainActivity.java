package com.abandonluo.apkextractor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Locale;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class MainActivity extends Activity {

    static class AppItem {
        String name, pkg, version;
        Drawable icon;
        long baseSize, splitSize;
        boolean system;
        String sourceDir;
        String[] splitDirs;
    }

    private final List<AppItem> userApps = new ArrayList<>();
    private final List<AppItem> systemApps = new ArrayList<>();
    private List<AppItem> shown = new ArrayList<>();
    private boolean showSystem = false;
    private String query = "";
    private AppAdapter adapter;
    private Button btnUser, btnSystem;
    private ProgressBar progress;
    private TextView title;

    // root state: -1 unknown, 0 unavailable/denied, 1 granted. Checked at most
    // once per install (persisted), never repeatedly prompts.
    private int rootState = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences sp = getSharedPreferences("state", MODE_PRIVATE);
        rootState = sp.getInt("rootState", -1);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#121212"));

        title = new TextView(this);
        title.setText("已安装应用");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setPadding(dp(16), dp(14), dp(16), dp(8));
        root.addView(title);

        EditText search = new EditText(this);
        search.setHint("搜索应用名或包名");
        search.setHintTextColor(Color.parseColor("#888888"));
        search.setTextColor(Color.WHITE);
        search.setSingleLine(true);
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        search.setBackgroundColor(Color.parseColor("#1E1E1E"));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(dp(12), dp(4), dp(12), dp(8));
        root.addView(search, slp);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                refresh();
            }
            public void afterTextChanged(Editable s) {}
        });

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        btnUser = tabButton("用户应用", true);
        btnSystem = tabButton("系统应用", false);
        btnUser.setOnClickListener(v -> { showSystem = false; updateTabs(); refresh(); });
        btnSystem.setOnClickListener(v -> { showSystem = true; updateTabs(); refresh(); });
        tabs.addView(btnUser, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        tabs.addView(btnSystem, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(tabs);

        progress = new ProgressBar(this);
        root.addView(progress);

        ListView list = new ListView(this);
        list.setDividerHeight(0);
        list.setPadding(dp(8), dp(4), dp(8), dp(8));
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> showMenu(shown.get(pos)));
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        setContentView(root);
        updateTabs();
        loadApps();
    }

    private Button tabButton(String text, boolean active) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        return b;
    }

    private void updateTabs() {
        btnUser.setTextColor(showSystem ? Color.parseColor("#888888") : Color.WHITE);
        btnSystem.setTextColor(showSystem ? Color.WHITE : Color.parseColor("#888888"));
        btnUser.setBackgroundColor(showSystem ? Color.TRANSPARENT : Color.parseColor("#1E1E1E"));
        btnSystem.setBackgroundColor(showSystem ? Color.parseColor("#1E1E1E") : Color.TRANSPARENT);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private void loadApps() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            List<PackageInfo> pkgs = pm.getInstalledPackages(0);
            for (PackageInfo pi : pkgs) {
                ApplicationInfo ai = pi.applicationInfo;
                if (ai == null || ai.sourceDir == null) continue;
                AppItem it = new AppItem();
                it.pkg = pi.packageName;
                it.name = String.valueOf(ai.loadLabel(pm));
                it.version = pi.versionName != null ? pi.versionName : "";
                it.icon = ai.loadIcon(pm);
                it.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                        || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                it.sourceDir = ai.sourceDir;
                it.splitDirs = ai.splitSourceDirs;
                it.baseSize = new File(ai.sourceDir).length();
                long sp = 0;
                if (ai.splitSourceDirs != null)
                    for (String s : ai.splitSourceDirs) sp += new File(s).length();
                it.splitSize = sp;
                (it.system ? systemApps : userApps).add(it);
            }
            Collections.sort(userApps, (a, b) -> a.name.compareToIgnoreCase(b.name));
            Collections.sort(systemApps, (a, b) -> a.name.compareToIgnoreCase(b.name));
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                btnUser.setText("用户应用 (" + userApps.size() + ")");
                btnSystem.setText("系统应用 (" + systemApps.size() + ")");
                refresh();
            });
        }).start();
    }

    private void refresh() {
        List<AppItem> src = showSystem ? systemApps : userApps;
        shown = new ArrayList<>();
        for (AppItem it : src) {
            if (query.isEmpty()
                    || it.name.toLowerCase(Locale.ROOT).contains(query)
                    || it.pkg.toLowerCase(Locale.ROOT).contains(query))
                shown.add(it);
        }
        adapter.notifyDataSetChanged();
    }

    private String fmtSize(long bytes) {
        if (bytes < 1024) return bytes + "B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1fK", bytes / 1024.0);
        return String.format(Locale.US, "%.2fM", bytes / 1048576.0);
    }

    class AppAdapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int p) { return shown.get(p); }
        public long getItemId(int p) { return p; }

        public View getView(int pos, View convert, ViewGroup parent) {
            AppItem it = shown.get(pos);
            LinearLayout row;
            ImageView icon; TextView name, sub, pkg;
            if (convert instanceof LinearLayout) {
                row = (LinearLayout) convert;
                icon = (ImageView) row.getChildAt(0);
                LinearLayout texts = (LinearLayout) row.getChildAt(1);
                name = (TextView) texts.getChildAt(0);
                sub = (TextView) texts.getChildAt(1);
                pkg = (TextView) texts.getChildAt(2);
            } else {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                row.setBackgroundColor(Color.parseColor("#1E1E1E"));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.setMargins(0, dp(3), 0, dp(3));
                row.setLayoutParams(new ListView.LayoutParams(rlp));

                icon = new ImageView(MainActivity.this);
                row.addView(icon, new LinearLayout.LayoutParams(dp(44), dp(44)));

                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(dp(12), 0, 0, 0);
                name = new TextView(MainActivity.this);
                name.setTextColor(Color.WHITE); name.setTextSize(16);
                sub = new TextView(MainActivity.this);
                sub.setTextColor(Color.parseColor("#B0B0B0")); sub.setTextSize(13);
                pkg = new TextView(MainActivity.this);
                pkg.setTextColor(Color.parseColor("#888888")); pkg.setTextSize(12);
                texts.addView(name); texts.addView(sub); texts.addView(pkg);
                row.addView(texts);
            }
            icon.setImageDrawable(it.icon);
            name.setText(it.name);
            String s = it.version + "  " + fmtSize(it.baseSize);
            if (it.splitSize > 0) s += "  SPLIT+" + fmtSize(it.splitSize);
            sub.setText(s);
            pkg.setText(it.pkg);
            return row;
        }
    }

    private void showMenu(AppItem it) {
        boolean split = it.splitDirs != null && it.splitDirs.length > 0;
        String[] items = split
                ? new String[]{"分享安装包", "分享完整包（含全部split）", "提取到下载文件夹"}
                : new String[]{"分享安装包", "提取到下载文件夹"};
        new AlertDialog.Builder(this)
                .setTitle(it.name)
                .setItems(items, (d, which) -> {
                    if (which == 0) share(it, false);
                    else if (split && which == 1) share(it, true);
                    else extract(it);
                })
                .show();
    }

    private String outName(AppItem it, boolean full) {
        String safe = it.name.replaceAll("[\\\\/:*?\"<>|]", "_");
        boolean split = it.splitDirs != null && it.splitDirs.length > 0;
        return safe + "_" + it.version + (full && split ? "_full" : "")
                + (split ? ".apks" : ".apk");
    }

    // ---- split filtering ----
    // Config splits look like split_config.<token>.apk where token is an ABI
    // (arm64_v8a), a language (zh, en, zh_rCN) or a density (xxhdpi).
    // Smart mode keeps base + splits matching this device and drops the rest;
    // that is most of the size difference vs. a full bundle. Feature splits
    // and anything unrecognised are always kept.
    private static final Set<String> ABI_TOKENS = new HashSet<>(Arrays.asList(
            "arm64_v8a", "armeabi_v7a", "armeabi", "x86", "x86_64", "mips", "mips64"));
    private static final Set<String> DPI_TOKENS = new HashSet<>(Arrays.asList(
            "ldpi", "mdpi", "tvdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"));

    private String deviceAbiToken() {
        String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "";
        return abi.replace('-', '_');
    }

    private String deviceDpiToken() {
        int dpi = getResources().getDisplayMetrics().densityDpi;
        int[] buckets = {120, 160, 213, 240, 320, 480, 640};
        String[] names = {"ldpi", "mdpi", "tvdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
        int best = 0;
        for (int i = 1; i < buckets.length; i++)
            if (Math.abs(buckets[i] - dpi) < Math.abs(buckets[best] - dpi)) best = i;
        return names[best];
    }

    private boolean isMatchingSplit(String fileName) {
        String n = fileName.toLowerCase(Locale.ROOT);
        if (!n.startsWith("split_config.") || !n.endsWith(".apk")) return true;
        String token = n.substring("split_config.".length(), n.length() - 4);
        if (ABI_TOKENS.contains(token)) return token.equals(deviceAbiToken());
        if (DPI_TOKENS.contains(token)) return token.equals(deviceDpiToken());
        if (token.equals("nodpi") || token.equals("anydpi")) return true;
        // language token: "zh", "en", "zh_rcn", "pt_rbr" ...
        String lang = token.split("_")[0];
        if (lang.length() >= 2 && lang.length() <= 3
                && Arrays.asList(Locale.getISOLanguages()).contains(lang)) {
            String dev = Locale.getDefault().getLanguage();
            // legacy codes Android may use in split names
            if (dev.equals("he")) dev = "iw";
            if (dev.equals("id")) dev = "in";
            if (dev.equals("yi")) dev = "ji";
            return lang.equals(dev);
        }
        return true; // unknown config token: keep, safer than breaking install
    }

    /** Files to pack: base first, then (filtered) splits. */
    private List<File> selectFiles(AppItem it, boolean full) {
        List<File> files = new ArrayList<>();
        files.add(new File(it.sourceDir));
        if (it.splitDirs != null) {
            for (String s : it.splitDirs) {
                File f = new File(s);
                if (full || isMatchingSplit(f.getName())) files.add(f);
            }
        }
        return files;
    }

    interface ProgressListener { void onProgress(long done, long total); }

    /**
     * Stream-pack directly into out in one pass (read -> zip -> write),
     * no intermediate copy. Single-APK apps are streamed as-is.
     */
    private void buildTo(AppItem it, boolean full, OutputStream rawOut,
                         ProgressListener pl) throws IOException {
        List<File> files = selectFiles(it, full);
        long total = 0;
        for (File f : files) total += f.length();
        long[] done = {0};
        BufferedOutputStream out = new BufferedOutputStream(rawOut, 1024 * 1024);
        boolean split = it.splitDirs != null && it.splitDirs.length > 0;
        if (!split) {
            streamFile(files.get(0), out, done, total, pl);
            out.flush();
            return;
        }
        ZipOutputStream zos = new ZipOutputStream(out);
        // APK internals are largely pre-compressed; level 3 squeezes the
        // stored entries (arsc/.so) well without the level-6 time cost.
        zos.setLevel(3);
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            zos.putNextEntry(new ZipEntry(i == 0 ? "base.apk" : f.getName()));
            streamFile(f, zos, done, total, pl);
            zos.closeEntry();
        }
        zos.finish();
        out.flush();
    }

    private void streamFile(File src, OutputStream out, long[] done, long total,
                            ProgressListener pl) throws IOException {
        File tmp = null;
        File readable = src;
        if (!src.canRead()) {
            tmp = File.createTempFile("split", ".apk", getCacheDir());
            copyWithFallback(src, tmp);
            readable = tmp;
        }
        try (InputStream in = new java.io.BufferedInputStream(
                new FileInputStream(readable), 256 * 1024)) {
            byte[] buf = new byte[256 * 1024];
            int n;
            long lastReport = 0;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done[0] += n;
                if (pl != null && done[0] - lastReport >= 4 * 1024 * 1024) {
                    lastReport = done[0];
                    pl.onProgress(done[0], total);
                }
            }
        } finally {
            if (tmp != null) tmp.delete();
        }
        if (pl != null) pl.onProgress(done[0], total);
    }

    /** Build the shareable file in cache; returns it. */
    private File buildFile(AppItem it, boolean full, ProgressListener pl) throws IOException {
        File dir = new File(getCacheDir(), "share");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, outName(it, full));
        try (OutputStream os = new FileOutputStream(out)) {
            buildTo(it, full, os, pl);
        }
        return out;
    }

    /** Progress dialog shown while packing; update from any thread. */
    private class PackProgress {
        private final AlertDialog dialog;
        private final ProgressBar bar;
        private final TextView label;
        PackProgress(String title) {
            LinearLayout box = new LinearLayout(MainActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(24), dp(16), dp(24), dp(8));
            bar = new ProgressBar(MainActivity.this, null,
                    android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            label = new TextView(MainActivity.this);
            label.setText("准备中…");
            box.addView(bar);
            box.addView(label);
            dialog = new AlertDialog.Builder(MainActivity.this)
                    .setTitle(title).setView(box).setCancelable(false).create();
            dialog.show();
        }
        void update(long done, long total) {
            runOnUiThread(() -> {
                if (total > 0) bar.setProgress((int) (done * 1000 / total));
                label.setText(fmtSize(done) + " / " + fmtSize(total)
                        + (total > 0 ? "  (" + (done * 100 / total) + "%)" : ""));
            });
        }
        void dismiss() { runOnUiThread(dialog::dismiss); }
    }

    private void copyWithFallback(File src, File dst) throws IOException {
        try {
            copy(src, dst);
        } catch (IOException e) {
            // Normal read failed (e.g. protected system app): try root once.
            if (!copyAsRoot(src, dst)) throw e;
        }
    }

    private void copy(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[256 * 1024]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    /**
     * Root copy. If the user pre-granted root in KernelSU this succeeds
     * silently with no prompt. We attempt su at most once ever for the
     * availability check result and persist it, so a denial is not
     * re-prompted on every use.
     */
    private boolean copyAsRoot(File src, File dst) {
        if (rootState == 0) return false;
        try {
            String cmd = "cp '" + src.getAbsolutePath() + "' '" + dst.getAbsolutePath()
                    + "' && chmod 644 '" + dst.getAbsolutePath() + "'";
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            int code = p.waitFor();
            boolean ok = code == 0 && dst.exists() && dst.length() > 0;
            if (rootState == -1) {
                rootState = ok ? 1 : 0;
                getSharedPreferences("state", MODE_PRIVATE).edit()
                        .putInt("rootState", rootState).apply();
            }
            return ok;
        } catch (Exception e) {
            if (rootState == -1) {
                rootState = 0;
                getSharedPreferences("state", MODE_PRIVATE).edit()
                        .putInt("rootState", 0).apply();
            }
            return false;
        }
    }

    private void share(AppItem it, boolean full) {
        PackProgress pp = new PackProgress("正在打包 " + it.name);
        new Thread(() -> {
            try {
                File f = buildFile(it, full, pp::update);
                Uri uri = Uri.parse("content://com.abandonluo.apkextractor.share/" + Uri.encode(f.getName()));
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType(f.getName().endsWith(".apks")
                        ? "application/octet-stream"
                        : "application/vnd.android.package-archive");
                intent.putExtra(Intent.EXTRA_STREAM, uri);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                pp.dismiss();
                runOnUiThread(() -> startActivity(Intent.createChooser(intent, "分享 " + it.name)));
            } catch (Exception e) {
                pp.dismiss();
                runOnUiThread(() -> Toast.makeText(this,
                        "分享失败：" + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void extract(AppItem it) {
        PackProgress pp = new PackProgress("正在提取 " + it.name);
        new Thread(() -> {
            try {
                String name = outName(it, false);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    cv.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
                    cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = getContentResolver().insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri == null) throw new IOException("无法写入下载文件夹");
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new IOException("无法写入下载文件夹");
                        buildTo(it, false, out, pp::update);
                    }
                } else {
                    File dst = new File(
                            Environment.getExternalStoragePublicDirectory(
                                    Environment.DIRECTORY_DOWNLOADS), name);
                    try (OutputStream out = new FileOutputStream(dst)) {
                        buildTo(it, false, out, pp::update);
                    }
                }
                pp.dismiss();
                runOnUiThread(() -> Toast.makeText(this,
                        "已提取到下载文件夹：" + name, Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                pp.dismiss();
                runOnUiThread(() -> Toast.makeText(this,
                        "提取失败：" + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }
}

