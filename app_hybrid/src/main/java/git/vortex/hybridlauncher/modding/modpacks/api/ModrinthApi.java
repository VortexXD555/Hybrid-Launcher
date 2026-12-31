package git.vortex.hybridlauncher.modding.modpacks.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.kdt.mcgui.ProgressLayout;

import git.vortex.hybridlauncher.R;
import git.vortex.hybridlauncher.Tools;
import git.vortex.hybridlauncher.downloader.Downloader;
import git.vortex.hybridlauncher.downloader.TaskMetadata;
import git.vortex.hybridlauncher.tasks.mojson.mirrors.DownloadMirror;
import git.vortex.hybridlauncher.modding.fabric.FabriclikeUtils;
import git.vortex.hybridlauncher.modding.forge.ForgelikeUtils;
import git.vortex.hybridlauncher.modding.lwjgl3ify.Lwjgl3ifyUtils;
import git.vortex.hybridlauncher.modding.modpacks.api.modloader.FabriclikeLoaderInstaller;
import git.vortex.hybridlauncher.modding.modpacks.api.modloader.ForgelikeLoaderInstaller;
import git.vortex.hybridlauncher.modding.modpacks.api.modloader.LoaderInstaller;
import git.vortex.hybridlauncher.modding.modpacks.api.modloader.Lwjgl3ifyLoaderInstaller;
import git.vortex.hybridlauncher.modding.modpacks.models.Constants;
import git.vortex.hybridlauncher.modding.modpacks.models.ModDetail;
import git.vortex.hybridlauncher.modding.modpacks.models.ModItem;
import git.vortex.hybridlauncher.modding.modpacks.models.ModrinthIndex;
import git.vortex.hybridlauncher.modding.modpacks.models.SearchFilters;
import git.vortex.hybridlauncher.modding.modpacks.models.SearchResult;
import git.vortex.hybridlauncher.utils.FileUtils;
import git.vortex.hybridlauncher.utils.ZipUtils;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import git.vortex.hybridlauncher.instances.Instance;
import git.vortex.hybridlauncher.instances.Instances;

public class ModrinthApi implements ModpackApi{
    private final ApiHandler mApiHandler;
    public ModrinthApi(){
        mApiHandler = new ApiHandler("https://api.modrinth.com/v2");
    }

    @Override
    public SearchResult searchMod(SearchFilters searchFilters, SearchResult previousPageResult) {
        ModrinthSearchResult modrinthSearchResult = (ModrinthSearchResult) previousPageResult;

        // Fixes an issue where the offset being equal or greater than total_hits is ignored
        if (modrinthSearchResult != null && modrinthSearchResult.previousOffset >= modrinthSearchResult.totalResultCount) {
            ModrinthSearchResult emptyResult = new ModrinthSearchResult();
            emptyResult.results = new ModItem[0];
            emptyResult.totalResultCount = modrinthSearchResult.totalResultCount;
            emptyResult.previousOffset = modrinthSearchResult.previousOffset;
            return emptyResult;
        }


        // Build the facets filters
        HashMap<String, Object> params = new HashMap<>();
        StringBuilder facetString = new StringBuilder();
        facetString.append("[");
        String projectType = (searchFilters.projectType != null && !searchFilters.projectType.isEmpty())
                ? searchFilters.projectType
                : (searchFilters.isModpack ? "modpack" : "mod");
        facetString.append(String.format("[\"project_type:%s\"]", projectType));
        String mcVersion = searchFilters.mcVersion;
        if(mcVersion == null || mcVersion.isEmpty()) {
            // Default to the selected instance's Minecraft version so downloads
            // actually load in the game the user is about to play.
            mcVersion = deriveSelectedMcVersion();
        }
        if(mcVersion != null && !mcVersion.isEmpty())
            facetString.append(String.format(",[\"versions:%s\"]", mcVersion));
        String loader = searchFilters.loader;
        if((loader == null || loader.isEmpty())
                && ("mod".equals(projectType) || "modpack".equals(projectType))) {
            loader = deriveSelectedLoader();
        }
        if(loader != null && !loader.isEmpty())
            facetString.append(String.format(",[\"categories:%s\"]", loader));
        facetString.append("]");
        params.put("facets", facetString.toString());
        params.put("query", searchFilters.name);
        params.put("limit", 50);
        params.put("index", "relevance");
        if(modrinthSearchResult != null)
            params.put("offset", modrinthSearchResult.previousOffset);

        JsonObject response = mApiHandler.get("search", params, JsonObject.class);
        if(response == null) return null;
        JsonArray responseHits = response.getAsJsonArray("hits");
        if(responseHits == null) return null;

        ModItem[] items = new ModItem[responseHits.size()];
        for(int i=0; i<responseHits.size(); ++i){
            JsonObject hit = responseHits.get(i).getAsJsonObject();
            items[i] = new ModItem(
                    Constants.SOURCE_MODRINTH,
                    hit.get("project_type").getAsString().equals("modpack"),
                    hit.get("project_id").getAsString(),
                    hit.get("title").getAsString(),
                    hit.get("description").getAsString(),
                    hit.get("icon_url").getAsString()
            );
        }
        if(modrinthSearchResult == null) modrinthSearchResult = new ModrinthSearchResult();
        modrinthSearchResult.previousOffset += responseHits.size();
        modrinthSearchResult.results = items;
        modrinthSearchResult.totalResultCount = response.get("total_hits").getAsInt();
        return modrinthSearchResult;
    }

    @Override
    public ModDetail getModDetails(ModItem item) {

        JsonArray response = mApiHandler.get(String.format("project/%s/version", item.id), JsonArray.class);
        if(response == null) return null;
        System.out.println(response);
        String[] names = new String[response.size()];
        String[] mcNames = new String[response.size()];
        String[] urls = new String[response.size()];
        String[] hashes = new String[response.size()];

        for (int i=0; i<response.size(); ++i) {
            JsonObject version = response.get(i).getAsJsonObject();
            names[i] = version.get("name").getAsString();
            mcNames[i] = version.get("game_versions").getAsJsonArray().get(0).getAsString();
            // Prefer the primary file (some versions ship an extra source file first)
            JsonArray files = version.getAsJsonArray("files");
            JsonObject file = files != null && files.size() > 0 ? files.get(0).getAsJsonObject() : null;
            if (files != null) {
                for (int f = 0; f < files.size(); f++) {
                    JsonObject candidate = files.get(f).getAsJsonObject();
                    if (candidate.has("primary") && candidate.get("primary").getAsBoolean()) {
                        file = candidate;
                        break;
                    }
                }
            }
            urls[i] = file != null && file.has("url") ? file.get("url").getAsString() : "";
            // Assume there may not be hashes, in case the API changes
            JsonObject hashesMap = (file != null && file.has("hashes")) ? file.getAsJsonObject("hashes") : null;
            if(hashesMap == null || hashesMap.get("sha1") == null){
                hashes[i] = null;
                continue;
            }

            hashes[i] = hashesMap.get("sha1").getAsString();
        }

        // Put versions for the selected instance's Minecraft version first.
        String wantedVersion = deriveSelectedMcVersion();
        if (wantedVersion != null) {
            String[] names2 = new String[names.length];
            String[] mcNames2 = new String[mcNames.length];
            String[] urls2 = new String[urls.length];
            String[] hashes2 = new String[hashes.length];
            int idx = 0;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < names.length; i++) {
                    boolean match = wantedVersion.equals(mcNames[i]);
                    if ((pass == 0) == match) {
                        names2[idx] = names[i];
                        mcNames2[idx] = mcNames[i];
                        urls2[idx] = urls[i];
                        hashes2[idx] = hashes[i];
                        idx++;
                    }
                }
            }
            names = names2;
            mcNames = mcNames2;
            urls = urls2;
            hashes = hashes2;
        }

        return new ModDetail(item, names, mcNames, urls, hashes);
    }

    @Override
    public LoaderInstaller installModpack(ModDetail modDetail, int selectedVersion) throws IOException{
        //TODO considering only modpacks for now
        return ModpackInstaller.downloadModpack(modDetail, selectedVersion, this::installMrpack);
    }

    public LoaderInstaller installLocalModpack(String modpackName, File modpackFile, String icon) throws IOException {
        return ModpackInstaller.installModpack(modpackName, modpackName, modpackFile, icon, this::installMrpack);
    }

    private static LoaderInstaller createInfo(ModrinthIndex modrinthIndex, File installDestination) throws IOException {
        if(modrinthIndex == null) return null;
        Map<String, String> dependencies = modrinthIndex.dependencies;
        String mcVersion = dependencies.get("minecraft");
        if(mcVersion == null) return null;
        String modLoaderVersion;
        if((modLoaderVersion = dependencies.get("forge")) != null) {
            return new ForgelikeLoaderInstaller(ForgelikeUtils.FORGE_UTILS, mcVersion, modLoaderVersion);
        } else if((modLoaderVersion = dependencies.get("fabric-loader")) != null) {
            return new FabriclikeLoaderInstaller(FabriclikeUtils.FABRIC_UTILS, mcVersion, modLoaderVersion);
        } else if((modLoaderVersion = dependencies.get("quilt-loader")) != null) {
            return new FabriclikeLoaderInstaller(FabriclikeUtils.QUILT_UTILS, mcVersion, modLoaderVersion);
        } else if((modLoaderVersion = dependencies.get("neoforge")) != null) {
            return new ForgelikeLoaderInstaller(ForgelikeUtils.NEOFORGE_UTILS, mcVersion, modLoaderVersion);
        } else if(dependencies.size() == 1) {
            // "Vanilla" pack. Possibly GT:NH, let's try to detect lwjgl3ify
            File lwjgl3ifyJar = Lwjgl3ifyUtils.detectLwjgl3ifyJar(installDestination);
            if(lwjgl3ifyJar != null) return new Lwjgl3ifyLoaderInstaller(lwjgl3ifyJar);
        }

        return null;
    }

    private static String deriveSelectedMcVersion() {
        try {
            Instance instance = Instances.loadSelectedInstance();
            if (instance == null || instance.versionId == null) return null;
            String v = instance.versionId.trim();
            if (v.equals("latest_release") || v.equals("latest_snapshot")) return null;
            if (v.matches("\\d+\\.\\d+(\\.\\d+)?.*")) {
                return v.split("[^0-9.]")[0];
            }
            int idx = v.lastIndexOf('-');
            if (idx >= 0) {
                String tail = v.substring(idx + 1);
                if (tail.matches("\\d+\\.\\d+(\\.\\d+)?")) return tail;
            }
            return null;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String deriveSelectedLoader() {
        try {
            Instance instance = Instances.loadSelectedInstance();
            if (instance == null || instance.versionId == null) return null;
            String v = instance.versionId.toLowerCase(Locale.ROOT);
            if (v.contains("neoforge")) return "neoforge";
            if (v.contains("fabric")) return "fabric";
            if (v.contains("quilt")) return "quilt";
            if (v.contains("forge")) return "forge";
            return null;
        } catch (Throwable e) {
            return null;
        }
    }

    private LoaderInstaller installMrpack(File mrpackFile, File instanceDestination) throws IOException {
        try (ZipFile modpackZipFile = new ZipFile(mrpackFile)){
            if (modpackZipFile.getEntry("modrinth.index.json") == null) {
                // Single-file content (mod / resource pack / shader): scan the zip to
                // classify it, then install with the extension Minecraft actually loads
                // (.jar for mods, .zip for packs/shaders -- never a temp extension).
                boolean hasPackMcmeta = false;
                boolean hasShaders = false;
                boolean isModJar = false;
                boolean isWorld = false;
                String worldPrefix = null;
                Enumeration<? extends ZipEntry> entries = modpackZipFile.entries();
                while (entries.hasMoreElements()) {
                    String entryName = entries.nextElement().getName();
                    if (entryName.equals("level.dat")) {
                        isWorld = true;
                        worldPrefix = "";
                    } else if (entryName.endsWith("/level.dat")) {
                        isWorld = true;
                        worldPrefix = entryName.substring(0, entryName.indexOf('/') + 1);
                    }
                    if (entryName.equals("pack.mcmeta")) {
                        hasPackMcmeta = true;
                    } else if (entryName.startsWith("shaders/")) {
                        hasShaders = true;
                    } else if (entryName.equals("fabric.mod.json")
                            || entryName.equals("quilt.mod.json")
                            || entryName.equals("META-INF/mods.toml")
                            || entryName.equals("mcmod.info")) {
                        isModJar = true;
                    }
                }
                if (isWorld) {
                    File savesDir = new File(instanceDestination, "saves");
                    if (!savesDir.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        savesDir.mkdirs();
                    }
                    String worldName;
                    if (worldPrefix == null || worldPrefix.isEmpty()) {
                        String base = mrpackFile.getName();
                        int dot = base.lastIndexOf('.');
                        if (dot > 0) base = base.substring(0, dot);
                        worldName = FileUtils.escapeFileName(base);
                        if (worldName.isEmpty()) worldName = "world";
                    } else {
                        worldName = worldPrefix.substring(0, worldPrefix.length() - 1);
                    }
                    File worldDir = new File(savesDir, worldName);
                    ZipUtils.zipExtract(modpackZipFile, worldPrefix != null ? worldPrefix : "", worldDir);
                    return null;
                }
                String lowerName = mrpackFile.getName().toLowerCase(Locale.ROOT);
                File targetDir;
                String ext;
                if (hasShaders) {
                    targetDir = new File(instanceDestination, "shaderpacks");
                    ext = "zip";
                } else if (hasPackMcmeta) {
                    targetDir = new File(instanceDestination, "resourcepacks");
                    ext = "zip";
                } else if (isModJar || lowerName.endsWith(".jar")) {
                    targetDir = new File(instanceDestination, "mods");
                    ext = "jar";
                } else {
                    targetDir = new File(instanceDestination, "resourcepacks");
                    ext = "zip";
                }
                if (!targetDir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    targetDir.mkdirs();
                }
                String baseName = mrpackFile.getName();
                int dot = baseName.lastIndexOf('.');
                if (dot > 0) baseName = baseName.substring(0, dot);
                File targetFile = new File(targetDir, baseName + "." + ext);
                org.apache.commons.io.FileUtils.copyFile(mrpackFile, targetFile);
                return null;
            }
            ModrinthIndex modrinthIndex = Tools.GLOBAL_GSON.fromJson(
                    Tools.read(ZipUtils.getEntryStream(modpackZipFile, "modrinth.index.json")),
                    ModrinthIndex.class);
            try {
                new ModrinthDownloader().startDownloads(modrinthIndex.files, instanceDestination);
            }catch (InterruptedException e) {
                throw new IOException("NIY: InterruptedException", e);
            }
            ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.modpack_download_applying_overrides, 1, 2);
            ZipUtils.zipExtract(modpackZipFile, "overrides/", instanceDestination);
            ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 50, R.string.modpack_download_applying_overrides, 2, 2);
            ZipUtils.zipExtract(modpackZipFile, "client-overrides/", instanceDestination);
            return createInfo(modrinthIndex, instanceDestination);
        }
    }

    class ModrinthSearchResult extends SearchResult {
        int previousOffset;
    }

    static class ModrinthDownloader extends Downloader {
        public ModrinthDownloader() {
            super(ProgressLayout.INSTALL_MODPACK);
        }

        protected void startDownloads(ModrinthIndex.ModrinthIndexFile[] indexFiles, File instanceDestination) throws IOException, InterruptedException {
            String absoluteInstancePath = instanceDestination.getAbsolutePath();
            ArrayList<TaskMetadata> taskMetadatas = new ArrayList<>(indexFiles.length);
            for(ModrinthIndex.ModrinthIndexFile file : indexFiles) {
                File targetPath = new File(instanceDestination, file.path);
                if(!targetPath.getAbsolutePath().startsWith(absoluteInstancePath)) throw new IOException("Bad path!");
                FileUtils.ensureParentDirectory(targetPath);
                taskMetadatas.add(new TaskMetadata(
                        targetPath, new URL(file.downloads[0]), // TODO source selection
                        file.fileSize, file.hashes.sha1,
                        DownloadMirror.DOWNLOAD_CLASS_NONE
                ));
            }
            runDownloads(taskMetadatas);
        }
    }
}
