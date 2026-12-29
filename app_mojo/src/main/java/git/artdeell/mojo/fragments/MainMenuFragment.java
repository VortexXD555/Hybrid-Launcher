package git.artdeell.mojo.fragments;

import static git.artdeell.mojo.Tools.openPath;
import static git.artdeell.mojo.Tools.shareLog;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Point;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.kdt.mcgui.ProgressLayout;
import com.kdt.mcgui.mcVersionSpinner;

import git.artdeell.mojo.CustomControlsActivity;
import git.artdeell.mojo.R;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.authenticator.accounts.Accounts;

import git.artdeell.mojo.Tools;
import git.artdeell.mojo.input.LayoutConverter;
import git.artdeell.mojo.prefs.LauncherPreferences;
import git.artdeell.mojo.contracts.OpenDocumentWithExtension;
import git.artdeell.mojo.extra.ExtraConstants;
import git.artdeell.mojo.extra.ExtraCore;
import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.instances.Instances;
import git.artdeell.mojo.input.gamepad.GamepadMapStore;
import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.utils.FileUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

public class MainMenuFragment extends Fragment {
    public static final String TAG = "MainMenuFragment";

    private mcVersionSpinner mVersionSpinner;
    private TextView mInstanceNameText;
    private TextView mInstanceVersionText;

    private final ActivityResultLauncher<String[]> mImportControlsLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            uri -> {
                if (uri == null || getContext() == null) return;
                final Context importContext = getContext();
                MojoApplication.sExecutorService.execute(() -> {
                    String message;
                    try {
                        message = importControlsFrom(importContext, uri);
                    } catch (Exception e) {
                        message = "Import failed: " + (e.getMessage() != null ? e.getMessage() : e.toString());
                    }
                    final String resultMessage = message;
                    Tools.runOnUiThread(() -> Toast.makeText(importContext, resultMessage, Toast.LENGTH_LONG).show());
                });
            });

    /**
     * Imports a control file picked by the user. Two formats exist and are
     * auto-detected: touch layouts (plain JSON or a .zip holding layout.json
     * + bitmaps, installed into the control-map folder and set as the
     * default controls for every instance) and gamepad maps
     * (gamepad_map.json, installed into the data folder).
     */
    private String importControlsFrom(Context context, android.net.Uri uri) throws Exception {
        File tempFile = new File(Tools.DIR_DATA, "imported_controls.tmp");
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(tempFile)) {
            if (in == null) throw new IOException("Could not open selected file");
            copyStream(in, out);
        }
        if (tempFile.length() == 0) throw new IOException("The selected file is empty");

        // Touch layouts exported by the controls editor are ZIP archives.
        boolean isZip = false;
        try (FileInputStream fis = new FileInputStream(tempFile)) {
            int b1 = fis.read(), b2 = fis.read();
            isZip = (b1 == 'P' && b2 == 'K');
        }

        String message;
        if (isZip || looksLikeTouchLayout(tempFile)) {
            installTouchLayout(tempFile, isZip);
            message = "Touch controls imported";
        } else if (GamepadMapStore.validateJson(Tools.read(tempFile.getAbsolutePath()))) {
            File storeFile = new File(Tools.DIR_DATA, "gamepad_map.json");
            File backup = new File(Tools.DIR_DATA, "gamepad_map.json.bak");
            if (storeFile.exists()) {
                try (InputStream in = new FileInputStream(storeFile);
                     FileOutputStream out = new FileOutputStream(backup)) {
                    copyStream(in, out);
                }
            }
            try (InputStream in = new FileInputStream(tempFile);
                 FileOutputStream out = new FileOutputStream(storeFile)) {
                copyStream(in, out);
            }
            GamepadMapStore.load();
            message = "Gamepad controls imported";
        } else {
            try { tempFile.delete(); } catch (Throwable ignored) {}
            throw new IOException("Unrecognized control file. Choose a touch layout exported from Hybrid Launcher controls, or a gamepad map.");
        }
        try { tempFile.delete(); } catch (Throwable ignored) {}
        return message;
    }

    private boolean looksLikeTouchLayout(File file) {
        try {
            String content = Tools.read(file.getAbsolutePath());
            if (content == null) return false;
            String trimmed = content.trim();
            if (!trimmed.startsWith("{")) return false;
            return trimmed.contains("\"version\"") || trimmed.contains("\"buttons\"")
                    || trimmed.contains("\"joystick\"") || trimmed.contains("\"dpad\"");
        } catch (Exception e) {
            return false;
        }
    }

    private void installTouchLayout(File tempFile, boolean isZip) throws Exception {
        File controlsDir = new File(Tools.CTRLMAP_PATH);
        if (!controlsDir.exists() && !controlsDir.mkdirs()) {
            throw new IOException("Could not create the controls folder");
        }
        // Validate with the same loader the game uses, before installing.
        Point size = new Point(1280, 720);
        LayoutConverter.loadAndConvertIfNecessary(size, tempFile.getAbsolutePath());

        new File(controlsDir, "imported_layout.json").delete();
        new File(controlsDir, "imported_layout.zip").delete();
        File installed = new File(controlsDir, isZip ? "imported_layout.zip" : "imported_layout.json");
        try (InputStream in = new FileInputStream(tempFile);
             FileOutputStream out = new FileOutputStream(installed)) {
            copyStream(in, out);
        }

        // Make it the default controls layout for all instances.
        try {
            LauncherPreferences.DEFAULT_PREF.edit()
                    .putString("defaultCtrl", installed.getAbsolutePath())
                    .apply();
            LauncherPreferences.PREF_DEFAULTCTRL_PATH = installed.getAbsolutePath();
        } catch (Throwable ignored) {}
    }

    private static void copyStream(InputStream in, FileOutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
    }

    private final ActivityResultLauncher<Object> mModInstallerLauncher =
            registerForActivityResult(new OpenDocumentWithExtension("jar"), (data)->{
                if(data != null) Tools.launchModInstaller(requireContext(), data);
            });

    public MainMenuFragment(){
        super(R.layout.fragment_launcher);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        View mNewsButton = view.findViewById(R.id.news_button);
        View mDiscordButton = view.findViewById(R.id.social_media_button);
        View mCustomControlButton = view.findViewById(R.id.custom_control_button);
        View mInstallJarButton = view.findViewById(R.id.install_jar_button);
        View mShareLogsButton = view.findViewById(R.id.share_logs_button);
        View mOpenDirectoryButton = view.findViewById(R.id.open_files_button);
        View mModrinthButton = view.findViewById(R.id.modrinth_button);
        View mSkinManagerButton = view.findViewById(R.id.skin_manager_button);
        View mToolsButton = view.findViewById(R.id.tools_button);
        View mChangeSkinButton = view.findViewById(R.id.change_skin_button);

        ImageButton mEditProfileButton = view.findViewById(R.id.edit_profile_button);
        Button mPlayButton = view.findViewById(R.id.play_button);
        mVersionSpinner = view.findViewById(R.id.mc_version_spinner);
        mInstanceNameText = view.findViewById(R.id.instance_name_text);
        mInstanceVersionText = view.findViewById(R.id.instance_version_text);
        if (mInstanceNameText != null) {
            mInstanceNameText.setOnClickListener(v -> mVersionSpinner.showProfilePopup(mInstanceNameText));
        }
        mVersionSpinner.setOnProfileSelectedListener(this::updateInstanceCardTexts);

        mNewsButton.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Wiki"); Tools.openURL(requireActivity(), Tools.URL_HOME); });
        mDiscordButton.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Community"); Tools.openURL(requireActivity(), getString(R.string.social_media_invite)); });
        mCustomControlButton.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Controls"); startActivity(new Intent(requireContext(), CustomControlsActivity.class)); });
        mInstallJarButton.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Install JAR"); runInstallerWithConfirmation(); });
        mEditProfileButton.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Edit instance"); mVersionSpinner.openProfileEditor(requireActivity()); });

        mPlayButton.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Play"); ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true); });
        if (mPlayButton != null) {
            mPlayButton.setBackgroundResource(R.drawable.bg_glass_play);
            mPlayButton.setTextColor(Color.WHITE);
            mPlayButton.setTextSize(20f);
        }
        View accountSpinner = view.findViewById(R.id.account_spinner);
        if (accountSpinner != null) {
            // The spinner paints its own brown bar by default; in the skin panel
            // it should sit transparently on the panel background.
            accountSpinner.setBackgroundColor(Color.TRANSPARENT);
        }

        mShareLogsButton.setOnClickListener((v) -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Share logs"); shareLog(requireContext()); });

        mOpenDirectoryButton.setOnClickListener((v) -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Files"); openGameDirectory(v.getContext()); });
        if (mModrinthButton != null) {
            mModrinthButton.setOnClickListener(v -> Tools.swapFragment(requireActivity(), SearchModFragment.class, SearchModFragment.TAG, null));
        }
        if (mSkinManagerButton != null) {
            mSkinManagerButton.setOnClickListener(v -> Tools.swapFragment(requireActivity(), SkinManagerFragment.class, SkinManagerFragment.TAG, null));
        }
        if (mChangeSkinButton != null) {
            mChangeSkinButton.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Change skin"); Tools.swapFragment(requireActivity(), SkinManagerFragment.class, SkinManagerFragment.TAG, null); });
        }
        if (mToolsButton != null) {
            mToolsButton.setOnClickListener(v -> {
                Instance instance = Instances.loadSelectedInstance();
                if (instance == null) {
                    Toast.makeText(requireContext(), R.string.no_instance, Toast.LENGTH_LONG).show();
                    return;
                }
                File logFile = new File(Tools.DIR_GAME_HOME, "latestlog.txt");
                git.artdeell.mojo.utils.HybridTools.show(requireActivity(), instance.getGameDirectory(), logFile);
            });
        }
        View mainMenuSkinPreview = view.findViewById(R.id.main_menu_skin_preview);
        if (mainMenuSkinPreview instanceof git.artdeell.mojo.utils.HybridUI.SkinView3D) {
            git.artdeell.mojo.utils.HybridUI.SkinView3D skin3d = (git.artdeell.mojo.utils.HybridUI.SkinView3D) mainMenuSkinPreview;
            File skinFile = new File(git.artdeell.mojo.Tools.DIR_GAME_HOME, "skins/custom_skin.png");
            if (skinFile.exists()) {
                Bitmap skinBitmap = BitmapFactory.decodeFile(skinFile.getAbsolutePath());
                if (skinBitmap != null) {
                    skin3d.setSkin(skinBitmap);
                }
            }
            // Drag rotates the model; a quick tap (no drag) opens the Skin Manager.
            skin3d.setOnClickListener(v -> Tools.swapFragment(requireActivity(), SkinManagerFragment.class, SkinManagerFragment.TAG, null));
        } else if (mainMenuSkinPreview instanceof ImageView) {
            ImageView iv = (ImageView) mainMenuSkinPreview;
            File skinFile = new File(git.artdeell.mojo.Tools.DIR_GAME_HOME, "skins/custom_skin.png");
            if (skinFile.exists()) {
                Bitmap skinBitmap = BitmapFactory.decodeFile(skinFile.getAbsolutePath());
                if (skinBitmap != null) {
                    iv.setImageBitmap(git.artdeell.mojo.utils.SkinPreviewHelper.renderFrontBody(skinBitmap));
                }
            }
            iv.setOnClickListener(v -> Tools.swapFragment(requireActivity(), SkinManagerFragment.class, SkinManagerFragment.TAG, null));
        }


        mNewsButton.setOnLongClickListener((v)->{
            Tools.swapFragment(requireActivity(), GamepadMapperFragment.class, GamepadMapperFragment.TAG, null);
            return true;
        });

        // Premium nav rail: Home (current), Instances, Mods, Skins, Tools, Settings
        View navInstances = view.findViewById(R.id.nav_instances);
        if (navInstances != null) {
            navInstances.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Instances"); Tools.swapFragment(requireActivity(), InstanceEditorFragment.class, InstanceEditorFragment.TAG, null); });
        }
        View navMods = view.findViewById(R.id.nav_mods);
        if (navMods != null) {
            navMods.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Mods"); Tools.swapFragment(requireActivity(), SearchModFragment.class, SearchModFragment.TAG, null); });
        }
        View navSkins = view.findViewById(R.id.nav_skins);
        if (navSkins != null) {
            navSkins.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Skins"); Tools.swapFragment(requireActivity(), SkinManagerFragment.class, SkinManagerFragment.TAG, null); });
        }
        View navSettings = view.findViewById(R.id.nav_settings);
        if (navSettings != null) {
            navSettings.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Settings"); Tools.swapFragment(requireActivity(), git.artdeell.mojo.prefs.screens.LauncherPreferenceFragment.class, "SETTINGS_FRAGMENT", null); });
        }

        // Frosted glass backdrop (no-op on the portrait layout, which has no such view)
        git.artdeell.mojo.utils.WallpaperHelper.applyTo(view.findViewById(R.id.wallpaper_bg));
        applyReduceTransparency(view);

        // Account chip at the bottom of the rail: skin head + current account name
        View accountChip = view.findViewById(R.id.account_chip);
        if (accountChip != null) {
            try {
                Account currentAccount = Accounts.getCurrent();
                TextView chipName = view.findViewById(R.id.account_chip_name);
                if (chipName != null && currentAccount != null && currentAccount.username != null) {
                    chipName.setText(currentAccount.username);
                }
                ImageView chipHead = view.findViewById(R.id.account_chip_head);
                if (chipHead != null) {
                    File chipSkinFile = new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png");
                    if (chipSkinFile.exists()) {
                        Bitmap chipSkinBitmap = BitmapFactory.decodeFile(chipSkinFile.getAbsolutePath());
                        if (chipSkinBitmap != null) {
                            chipHead.setImageBitmap(git.artdeell.mojo.utils.SkinPreviewHelper.renderHead(chipSkinBitmap));
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            accountChip.setOnClickListener(v -> Tools.swapFragment(
                    requireActivity(), SelectAuthFragment.class, SelectAuthFragment.TAG, null));
        }

        // Browse shortcuts: preset the category before opening the browser
        View worldsButton = view.findViewById(R.id.worlds_button);
        if (worldsButton != null) {
            worldsButton.setOnClickListener(v -> {
                git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Worlds");
                ExtraCore.setValue("browse_preset_type", "world");
                Tools.swapFragment(requireActivity(), SearchModFragment.class, SearchModFragment.TAG, null);
            });
        }
        View packsButton = view.findViewById(R.id.packs_button);
        if (packsButton != null) {
            packsButton.setOnClickListener(v -> {
                git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Packs");
                ExtraCore.setValue("browse_preset_type", "resourcepack");
                Tools.swapFragment(requireActivity(), SearchModFragment.class, SearchModFragment.TAG, null);
            });
        }
        View importControlsButton = view.findViewById(R.id.import_controls_button);
        if (importControlsButton != null) {
            importControlsButton.setOnClickListener(v -> { git.artdeell.mojo.utils.VoiceGuide.speak(requireContext(), "Import controls"); mImportControlsLauncher.launch(new String[]{"application/json", "text/plain", "*/*"}); });
        }

    }
    /** "Reduce transparency" preference (Settings > Appearance): hide the wallpaper,
     *  make the scrim solid and swap frosted panels for solid surfaces. */
    private void applyReduceTransparency(View root) {
        boolean reduce = false;
        try {
            reduce = git.artdeell.mojo.prefs.LauncherPreferences.DEFAULT_PREF != null
                    && git.artdeell.mojo.prefs.LauncherPreferences.DEFAULT_PREF.getBoolean("reduceTransparency", false);
        } catch (Throwable ignored) {
        }
        if (!reduce) return;
        View wallpaperBg = root.findViewById(R.id.wallpaper_bg);
        if (wallpaperBg != null) wallpaperBg.setVisibility(View.GONE);
        View scrim = root.findViewById(R.id.wallpaper_scrim);
        if (scrim != null) scrim.setBackgroundColor(0xFF0B0D14);
        int[] glassIds = {
                R.id.nav_rail, R.id.skin_panel, R.id.account_chip, R.id.instance_card,
                R.id.news_button, R.id.custom_control_button, R.id.install_jar_button,
                R.id.open_files_button, R.id.share_logs_button, R.id.social_media_button,
                R.id.tools_button, R.id.worlds_button, R.id.packs_button, R.id.import_controls_button
        };
        for (int glassId : glassIds) {
            View glassView = root.findViewById(glassId);
            if (glassView != null) glassView.setBackgroundResource(R.drawable.bg_glass_solid);
        }
    }

    private void openGameDirectory(Context context) {
        Instance instance = Instances.loadSelectedInstance();
        if(instance == null) {
            Toast.makeText(context, R.string.no_instance, Toast.LENGTH_LONG).show();
            return;
        }
        File gameDirectory = instance.getGameDirectory();
        if(FileUtils.ensureDirectorySilently(gameDirectory)) {
            openPath(context, gameDirectory, false);
        }else {
            Toast.makeText(context, R.string.gamedir_open_failed, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        ExtraCore.setValue(ExtraConstants.REFRESH_ACCOUNT_SPINNER, true);
        updateInstanceCardTexts();
    }

    private void updateInstanceCardTexts() {
        if (mInstanceNameText == null || mInstanceVersionText == null) return;
        try {
            git.artdeell.mojo.instances.Instance instance = git.artdeell.mojo.instances.Instances.loadSelectedInstance();
            if (instance == null) return;
            String profileName = Tools.validOrNullString(instance.name);
            String versionName = Tools.validOrNullString(instance.versionId);
            if (git.artdeell.mojo.instances.Instance.VERSION_LATEST_RELEASE.equalsIgnoreCase(versionName)) {
                versionName = getString(R.string.profiles_latest_release);
            } else if (git.artdeell.mojo.instances.Instance.VERSION_LATEST_SNAPSHOT.equalsIgnoreCase(versionName)) {
                versionName = getString(R.string.profiles_latest_snapshot);
            }
            mInstanceNameText.setText(profileName != null ? profileName : (versionName != null ? versionName : ""));
            android.graphics.drawable.Drawable icon = git.artdeell.mojo.instances.InstanceIconProvider.fetchIcon(getResources(), instance);
            mInstanceNameText.setCompoundDrawablesRelative(icon, null, mInstanceNameText.getCompoundDrawables()[2], null);
            mInstanceVersionText.setText(versionName != null ? versionName : "");
        } catch (Exception ignored) {
        }
    }

    private void runInstallerWithConfirmation() {
        if(!ProgressLayout.ensureNoOngoingTasks(requireContext())) return;
        mModInstallerLauncher.launch(null);
    }
}
