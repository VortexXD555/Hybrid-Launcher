package git.vortex.hybridlauncher.utils;

import android.app.Activity;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import git.vortex.hybridlauncher.HybridApplication;
import git.vortex.hybridlauncher.Tools;
import git.vortex.hybridlauncher.utils.jre.GameRunner;

/**
 * Small helper dialogs grouped under the launcher "Tools" button:
 * crash-log helper, world backup/restore and a simple mod manager.
 */
public final class HybridTools {
    private HybridTools() {}

    public static boolean isGameRunning() {
        return GameRunner.sGameRunning;
    }

    public static void show(Activity activity, File gameDir, File logFile) {
        if (activity == null || gameDir == null) return;
        CharSequence[] items = {
                "Crash log helper",
                "Backup a world",
                "Restore a world backup",
                "Mod manager"
        };
        new AlertDialog.Builder(activity)
                .setTitle("Hybrid Tools")
                .setItems(items, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            showCrashHelper(activity, logFile);
                            break;
                        case 1:
                            backupWorld(activity, gameDir);
                            break;
                        case 2:
                            restoreWorld(activity, gameDir);
                            break;
                        case 3:
                            showModManager(activity, gameDir);
                            break;
                        default:
                            break;
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---------- crash helper ----------

    private static void showCrashHelper(Activity activity, File logFile) {
        if (logFile == null || !logFile.exists()) {
            Toast.makeText(activity, "No log file found yet. Launch the game once first.", Toast.LENGTH_LONG).show();
            return;
        }
        runBackground(activity, "Reading log...", () -> {
            String tail = readTail(logFile, 150);
            Tools.runOnUiThread(() -> {
                if (activity.isFinishing()) return;
                TextView text = new TextView(activity);
                text.setText(tail);
                text.setTextSize(11f);
                text.setTextIsSelectable(true);
                text.setPadding(24, 16, 24, 16);
                ScrollView scroll = new ScrollView(activity);
                scroll.addView(text);
                new AlertDialog.Builder(activity)
                        .setTitle("Latest log (tail)")
                        .setView(scroll)
                        .setPositiveButton("Share full log", (dialog, which) -> {
                            try {
                                Tools.shareLog(activity);
                            } catch (Throwable e) {
                                Toast.makeText(activity, "Could not share log: " + e.getMessage(), Toast.LENGTH_LONG).show();
                            }
                        })
                        .setNegativeButton("Close", null)
                        .show();
            });
        }, null);
    }

    private static String readTail(File file, int maxLines) throws IOException {
        LinkedList<String> lines = new LinkedList<>();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(new FileInputStream(file), "UTF-8"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.addLast(line);
                while (lines.size() > maxLines) lines.removeFirst();
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append('\n');
        return sb.length() == 0 ? "(log is empty)" : sb.toString();
    }

    // ---------- world backup / restore ----------

    private static boolean blockIfGameRunning(Activity activity, String action) {
        if (isGameRunning()) {
            Toast.makeText(activity, "Close the game first: " + action + " is blocked while Minecraft is running.", Toast.LENGTH_LONG).show();
            return true;
        }
        return false;
    }

    private static void backupWorld(Activity activity, File gameDir) {
        if (blockIfGameRunning(activity, "world backup")) return;
        File savesDir = new File(gameDir, "saves");
        List<File> worlds = listSubDirs(savesDir);
        if (worlds.isEmpty()) {
            Toast.makeText(activity, "No worlds found in saves/", Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[worlds.size()];
        for (int i = 0; i < worlds.size(); i++) names[i] = worlds.get(i).getName();
        new AlertDialog.Builder(activity)
                .setTitle("Back up which world?")
                .setItems(names, (dialog, which) -> {
                    File world = worlds.get(which);
                    String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                    File backupsDir = new File(gameDir, "hybrid_backups");
                    File zipFile = new File(backupsDir, world.getName() + "_" + stamp + ".zip");
                    runBackground(activity, "Backing up " + world.getName() + "...", () -> {
                        zipDirectory(world, zipFile);
                    }, "World backed up to hybrid_backups/" + zipFile.getName());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void restoreWorld(Activity activity, File gameDir) {
        if (blockIfGameRunning(activity, "world restore")) return;
        File backupsDir = new File(gameDir, "hybrid_backups");
        List<File> backups = new ArrayList<>();
        File[] files = backupsDir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) backups.add(f);
            }
        }
        backups.sort((a, b) -> a.getName().compareTo(b.getName()));
        if (backups.isEmpty()) {
            Toast.makeText(activity, "No backups found. Back up a world first.", Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[backups.size()];
        for (int i = 0; i < backups.size(); i++) names[i] = backups.get(i).getName();
        new AlertDialog.Builder(activity)
                .setTitle("Restore which backup?")
                .setItems(names, (dialog, which) -> {
                    File backup = backups.get(which);
                    String worldName = worldNameFromBackup(backup);
                    new AlertDialog.Builder(activity)
                            .setTitle("Restore " + worldName + "?")
                            .setMessage("An existing world with this name in saves/ will be replaced by the backup.")
                            .setPositiveButton("Restore", (d2, w2) -> {
                                File worldDir = new File(new File(gameDir, "saves"), worldName);
                                runBackground(activity, "Restoring " + worldName + "...", () -> {
                                    if (worldDir.exists()) FileUtils.deleteDirectory(worldDir);
                                    unzipTo(backup, worldDir);
                                }, "World restored: " + worldName);
                            })
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String worldNameFromBackup(File backup) {
        String base = backup.getName();
        if (base.toLowerCase(Locale.ROOT).endsWith(".zip")) base = base.substring(0, base.length() - 4);
        int idx = base.lastIndexOf('_');
        if (idx > 0) {
            String stamp = base.substring(idx + 1);
            if (stamp.length() == 15 && stamp.chars().allMatch(ch -> (ch >= '0' && ch <= '9') || ch == '_')) {
                return base.substring(0, idx);
            }
        }
        return base;
    }

    private static List<File> listSubDirs(File dir) {
        List<File> result = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) if (f.isDirectory()) result.add(f);
        }
        result.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return result;
    }

    private static void zipDirectory(File srcDir, File zipFile) throws IOException {
        File parent = zipFile.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            zipRecurse(srcDir, srcDir, zos);
        }
    }

    private static void zipRecurse(File root, File dir, ZipOutputStream zos) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) return;
        String rootPath = root.getAbsolutePath();
        for (File f : files) {
            if (f.isDirectory()) {
                zipRecurse(root, f, zos);
            } else {
                String rel = f.getAbsolutePath().substring(rootPath.length() + 1).replace(File.separatorChar, '/');
                zos.putNextEntry(new ZipEntry(rel));
                try (InputStream in = new FileInputStream(f)) {
                    copyFully(in, zos);
                }
                zos.closeEntry();
            }
        }
    }

    private static void unzipTo(File zipFile, File destDir) throws IOException {
        if (!destDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            destDir.mkdirs();
        }
        String destPath = destDir.getCanonicalPath();
        try (ZipFile zip = new ZipFile(zipFile)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                File out = new File(destDir, entry.getName());
                String outPath = out.getCanonicalPath();
                if (!outPath.equals(destPath) && !outPath.startsWith(destPath + File.separator)) {
                    throw new IOException("Bad zip entry: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }
                try (InputStream in = zip.getInputStream(entry);
                     OutputStream outStream = new FileOutputStream(out)) {
                    copyFully(in, outStream);
                }
            }
        }
    }

    private static void copyFully(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) >= 0) {
            out.write(buffer, 0, read);
        }
    }

    // ---------- mod manager ----------

    private static void showModManager(Activity activity, File gameDir) {
        File modsDir = new File(gameDir, "mods");
        List<File> mods = listMods(modsDir);
        if (mods.isEmpty()) {
            Toast.makeText(activity, "No mods found in mods/", Toast.LENGTH_LONG).show();
            return;
        }
        List<String> labels = new ArrayList<>();
        for (File mod : mods) {
            boolean enabled = isModEnabled(mod);
            labels.add((enabled ? "[ON]  " : "[OFF] ") + mod.getName().replace(".jar.disabled", ".jar"));
        }
        ListView list = new ListView(activity);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, labels);
        list.setAdapter(adapter);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Mods (tap to toggle, long-press to delete)")
                .setView(list)
                .setNegativeButton("Close", null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            File mod = mods.get(position);
            File renamed = toggledModFile(mod);
            if (mod.renameTo(renamed)) {
                Toast.makeText(activity, (isModEnabled(renamed) ? "Enabled: " : "Disabled: ") + renamed.getName(), Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(activity, "Could not toggle " + mod.getName(), Toast.LENGTH_LONG).show();
            }
            dialog.dismiss();
            showModManager(activity, gameDir);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            File mod = mods.get(position);
            new AlertDialog.Builder(activity)
                    .setTitle("Delete mod?")
                    .setMessage(mod.getName())
                    .setPositiveButton("Delete", (d2, w2) -> {
                        if (mod.delete()) {
                            Toast.makeText(activity, "Deleted " + mod.getName(), Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(activity, "Could not delete " + mod.getName(), Toast.LENGTH_LONG).show();
                        }
                        dialog.dismiss();
                        showModManager(activity, gameDir);
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return true;
        });
        dialog.show();
    }

    private static List<File> listMods(File modsDir) {
        List<File> result = new ArrayList<>();
        File[] files = modsDir.listFiles();
        if (files != null) {
            for (File f : files) {
                String name = f.getName().toLowerCase(Locale.ROOT);
                if (f.isFile() && (name.endsWith(".jar") || name.endsWith(".jar.disabled"))) result.add(f);
            }
        }
        result.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return result;
    }

    private static boolean isModEnabled(File mod) {
        return !mod.getName().toLowerCase(Locale.ROOT).endsWith(".disabled");
    }

    private static File toggledModFile(File mod) {
        String name = mod.getName();
        String lower = name.toLowerCase(Locale.ROOT);
        File dir = mod.getParentFile();
        if (lower.endsWith(".jar.disabled")) {
            return new File(dir, name.substring(0, name.length() - ".disabled".length()));
        }
        return new File(dir, name + ".disabled");
    }

    // ---------- threading ----------

    private interface Task {
        void run() throws Exception;
    }

    private static void runBackground(Activity activity, String startToast, Task task, String doneToast) {
        if (startToast != null) {
            Toast.makeText(activity, startToast, Toast.LENGTH_SHORT).show();
        }
        HybridApplication.sExecutorService.execute(() -> {
            Exception error = null;
            try {
                task.run();
            } catch (Exception e) {
                error = e;
            }
            final Exception failure = error;
            Tools.runOnUiThread(() -> {
                if (activity.isFinishing()) return;
                if (failure != null) {
                    Toast.makeText(activity, "Failed: " + failure.getMessage(), Toast.LENGTH_LONG).show();
                } else if (doneToast != null) {
                    Toast.makeText(activity, doneToast, Toast.LENGTH_LONG).show();
                }
            });
        });
    }
}
