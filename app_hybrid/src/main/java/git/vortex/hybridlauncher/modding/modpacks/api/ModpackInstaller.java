package git.vortex.hybridlauncher.modding.modpacks.api;

import android.widget.Toast;

import com.kdt.mcgui.ProgressLayout;

import git.vortex.hybridlauncher.R;

import git.vortex.hybridlauncher.Tools;
import git.vortex.hybridlauncher.instances.InstanceInstaller;
import git.vortex.hybridlauncher.instances.Instances;
import git.vortex.hybridlauncher.instances.Instance;
import git.vortex.hybridlauncher.utils.lifecycle.ContextExecutor;
import git.vortex.hybridlauncher.modding.modpacks.api.modloader.LoaderInstaller;
import git.vortex.hybridlauncher.modding.modpacks.imagecache.ModIconCache;
import git.vortex.hybridlauncher.modding.modpacks.models.ModDetail;
import git.vortex.hybridlauncher.progresskeeper.DownloaderProgressWrapper;
import git.vortex.hybridlauncher.utils.DownloadUtils;
import git.vortex.hybridlauncher.utils.FileUtils;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

public class ModpackInstaller {

    public static LoaderInstaller installModpack(String modpackName, String title, File modpackFile, String icon, InstallFunction installFunction) throws IOException {
        // Build a new minecraft instance, folder first
        LoaderInstaller loaderInstaller;
        Instance previousInstance = Instances.loadSelectedInstance();
        Instance instance = Instances.createInstance(i-> i.name = title, modpackName.substring(0, Math.min(16,modpackName.length())));
        try {
            // Install the modpack
            loaderInstaller = installFunction.installModpack(modpackFile, instance.getGameDirectory());

            if(loaderInstaller == null) {
                File targetDir = (previousInstance != null && previousInstance.getGameDirectory() != null)
                        ? previousInstance.getGameDirectory()
                        : null;
                if (targetDir != null) {
                    copySubdirIfExists(new File(instance.getGameDirectory(), "resourcepacks"), new File(targetDir, "resourcepacks"));
                    copySubdirIfExists(new File(instance.getGameDirectory(), "shaderpacks"), new File(targetDir, "shaderpacks"));
                    copySubdirIfExists(new File(instance.getGameDirectory(), "mods"), new File(targetDir, "mods"));
                    copySubdirIfExists(new File(instance.getGameDirectory(), "saves"), new File(targetDir, "saves"));
                    // Remove the temporary instance completely (its folder doubles as its
                    // instance record, so no phantom instance is left in the spinner).
                    try {
                        Instances.removeInstance(instance);
                    } catch (IOException ignored) {
                    }
                    String targetName = previousInstance.name;
                    ContextExecutor.executeActivity(activity -> Toast.makeText(activity, "Installed into " + targetName, Toast.LENGTH_LONG).show());
                } else {
                    // No previously selected instance: keep the downloaded content in this
                    // instance instead of stranding it in a throwaway folder.
                    try {
                        instance.versionId = Instance.VERSION_LATEST_RELEASE;
                        instance.write();
                        Instances.setSelectedInstance(instance);
                    } catch (Exception ignored) {
                    }
                    ContextExecutor.executeActivity(activity -> Toast.makeText(activity, "Installed into " + instance.name, Toast.LENGTH_LONG).show());
                }
                return null;
            }

            if(loaderInstaller.requiresGuiInstallation()) {
                InstanceInstaller instanceInstaller = loaderInstaller.createInstaller();
                if(instanceInstaller == null) throw new IOException("Failed to prepare data for instance installation");
                instance.installer = instanceInstaller;
            } else {
                String versionId = loaderInstaller.installHeadlessly();
                if(versionId == null) throw new IOException("Unknown mod loader version");
                instance.versionId = versionId;
            }
            instance.write();
            ModIconCache.writeInstanceImage(instance, icon);

            Instances.setSelectedInstance(instance);
            if(loaderInstaller.requiresGuiInstallation()) {
                instance.installer.start();
            }
            else ContextExecutor.executeActivity(activity -> Toast.makeText(activity, R.string.modpack_install_toast_success, Toast.LENGTH_SHORT).show());
        } catch (IOException e) {
            Instances.removeInstance(instance);
            throw e;
        } finally {
            modpackFile.delete();
            ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
        }

        return loaderInstaller;
    }

    public static LoaderInstaller downloadModpack(ModDetail modDetail, int selectedVersion, InstallFunction installFunction) throws IOException {
        String versionUrl = modDetail.versionUrls[selectedVersion];
        String versionHash = modDetail.versionHashes[selectedVersion];
        String modpackName = FileUtils.escapeFileName(modDetail.title.toLowerCase(Locale.ROOT) + " " + modDetail.versionNames[selectedVersion]);
        String name = modDetail.title;
        String icon = modDetail.getIconCacheTag();

        if (versionHash != null) {
            modpackName += "_" + versionHash;
        }

        if (modpackName.length() > 255){
            modpackName = modpackName.substring(0,255);
        }

        // Keep the real extension (.jar/.zip/.mrpack) from the download URL: single
        // mods/packs/shaders are later copied into the game folder under this name, and
        // Minecraft/Fabric only loads .jar mods and .zip packs/shaders.
        File modpackFile = new File(Tools.DIR_CACHE, modpackName + "." + extensionFromUrl(versionUrl));

        byte[] downloadBuffer = new byte[8192];
        try {
            DownloadUtils.ensureSha1(modpackFile, versionHash, () -> {
                DownloadUtils.downloadFileMonitored(versionUrl, modpackFile, downloadBuffer,
                        new DownloaderProgressWrapper(R.string.modpack_download_downloading_metadata,
                                ProgressLayout.INSTALL_MODPACK
                        )
                );
            });
        } catch (IOException e) {
            modpackFile.delete();
            throw e;
        }

        return installModpack(modpackName, name, modpackFile, icon, installFunction);
    }

    private static void copySubdirIfExists(File srcDir, File dstDir) throws IOException {
        if (!srcDir.exists() || !srcDir.isDirectory()) return;
        File[] files = srcDir.listFiles();
        if (files == null || files.length == 0) return;
        if (!dstDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dstDir.mkdirs();
        }
        for (File f : files) {
            File dst = new File(dstDir, f.getName());
            if (f.isDirectory()) {
                org.apache.commons.io.FileUtils.copyDirectory(f, dst);
            } else {
                org.apache.commons.io.FileUtils.copyFile(f, dst);
            }
        }
    }

    private static String extensionFromUrl(String url) {
        if (url == null) return "zip";
        String u = url;
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        int h = u.indexOf('#');
        if (h >= 0) u = u.substring(0, h);
        int slash = u.lastIndexOf('/');
        String last = slash >= 0 ? u.substring(slash + 1) : u;
        int dot = last.lastIndexOf('.');
        if (dot < 0) return "zip";
        String ext = last.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (ext.equals("jar") || ext.equals("zip") || ext.equals("mrpack")) return ext;
        return "zip";
    }

    public interface InstallFunction {
        LoaderInstaller installModpack(File modpackFile, File instanceDestination) throws IOException;
    }
}
