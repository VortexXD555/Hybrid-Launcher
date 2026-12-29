package git.vortex.hybridlauncher.fragments;

import static git.vortex.hybridlauncher.Tools.openPath;
import static git.vortex.hybridlauncher.Tools.shareLog;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.kdt.mcgui.ProgressLayout;
import com.kdt.mcgui.mcVersionSpinner;

import git.vortex.hybridlauncher.CustomControlsActivity;
import git.vortex.hybridlauncher.R;
import git.vortex.hybridlauncher.authenticator.accounts.Account;
import git.vortex.hybridlauncher.authenticator.accounts.Accounts;

import git.vortex.hybridlauncher.Tools;
import git.vortex.hybridlauncher.contracts.OpenDocumentWithExtension;
import git.vortex.hybridlauncher.extra.ExtraConstants;
import git.vortex.hybridlauncher.extra.ExtraCore;
import git.vortex.hybridlauncher.instances.Instance;
import git.vortex.hybridlauncher.instances.Instances;
import git.vortex.hybridlauncher.utils.FileUtils;

import java.io.File;

public class MainMenuFragment extends Fragment {
    public static final String TAG = "MainMenuFragment";

    private mcVersionSpinner mVersionSpinner;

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
        Button mPlayTileButton = view.findViewById(R.id.play_tile_button);

        ImageButton mEditProfileButton = view.findViewById(R.id.edit_profile_button);
        Button mPlayButton = view.findViewById(R.id.play_button);
        mVersionSpinner = view.findViewById(R.id.mc_version_spinner);

        mNewsButton.setOnClickListener(v -> Tools.openURL(requireActivity(), Tools.URL_HOME));
        mDiscordButton.setOnClickListener(v -> Tools.openURL(requireActivity(), getString(R.string.social_media_invite)));
        mCustomControlButton.setOnClickListener(v -> startActivity(new Intent(requireContext(), CustomControlsActivity.class)));
        mInstallJarButton.setOnClickListener(v -> runInstallerWithConfirmation());
        mEditProfileButton.setOnClickListener(v -> mVersionSpinner.openProfileEditor(requireActivity()));

        mPlayButton.setOnClickListener(v -> ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true));
        if (mPlayButton != null) {
            mPlayButton.setBackgroundResource(R.drawable.bg_home_play);
            mPlayButton.setTextColor(Color.WHITE);
            mPlayButton.setTextSize(18f);
        }

        mShareLogsButton.setOnClickListener((v) -> shareLog(requireContext()));

        mOpenDirectoryButton.setOnClickListener((v)-> openGameDirectory(v.getContext()));
        if (mModrinthButton != null) {
            mModrinthButton.setOnClickListener(v -> Tools.swapFragment(requireActivity(), SearchModFragment.class, SearchModFragment.TAG, null));
        }
        if (mSkinManagerButton != null) {
            mSkinManagerButton.setOnClickListener(v -> Tools.swapFragment(requireActivity(), SkinManagerFragment.class, SkinManagerFragment.TAG, null));
        }
        if (mPlayTileButton != null) {
            mPlayTileButton.setOnClickListener(v -> ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true));
            mPlayTileButton.setBackgroundResource(R.drawable.bg_home_play);
            mPlayTileButton.setTextColor(Color.WHITE);
        }
        if (mToolsButton != null) {
            mToolsButton.setOnClickListener(v -> {
                Instance instance = Instances.loadSelectedInstance();
                if (instance == null) {
                    Toast.makeText(requireContext(), R.string.no_instance, Toast.LENGTH_LONG).show();
                    return;
                }
                File logFile = new File(Tools.DIR_GAME_HOME, "latestlog.txt");
                git.vortex.hybridlauncher.utils.HybridTools.show(requireActivity(), instance.getGameDirectory(), logFile);
            });
        }
        View mainMenuSkinPreview = view.findViewById(R.id.main_menu_skin_preview);
        if (mainMenuSkinPreview instanceof git.vortex.hybridlauncher.utils.HybridUI.SkinView3D) {
            git.vortex.hybridlauncher.utils.HybridUI.SkinView3D skin3d = (git.vortex.hybridlauncher.utils.HybridUI.SkinView3D) mainMenuSkinPreview;
            File skinFile = new File(git.vortex.hybridlauncher.Tools.DIR_GAME_HOME, "skins/custom_skin.png");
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
            File skinFile = new File(git.vortex.hybridlauncher.Tools.DIR_GAME_HOME, "skins/custom_skin.png");
            if (skinFile.exists()) {
                Bitmap skinBitmap = BitmapFactory.decodeFile(skinFile.getAbsolutePath());
                if (skinBitmap != null) {
                    iv.setImageBitmap(git.vortex.hybridlauncher.utils.SkinPreviewHelper.renderFrontBody(skinBitmap));
                }
            }
            iv.setOnClickListener(v -> Tools.swapFragment(requireActivity(), SkinManagerFragment.class, SkinManagerFragment.TAG, null));
        }


        mNewsButton.setOnLongClickListener((v)->{
            Tools.swapFragment(requireActivity(), GamepadMapperFragment.class, GamepadMapperFragment.TAG, null);
            return true;
        });

        View model3dView = view.findViewById(R.id.skin_model_3d);
        if (model3dView != null) {
            model3dView.setOnClickListener(v -> Tools.swapFragment(requireActivity(), SkinManagerFragment.class, SkinManagerFragment.TAG, null));
        }

        updateSkinPanelLabels();
    }

    private void updateSkinPanelLabels() {
        View root = getView();
        if (root == null) return;
        TextView usernameText = root.findViewById(R.id.skin_username_text);
        if (usernameText != null) {
            String name = "Player";
            try {
                Account account = Accounts.getCurrent();
                if (account != null && account.username != null && !account.username.isEmpty()) {
                    name = account.username;
                }
            } catch (Exception ignored) {
            }
            usernameText.setText(name);
        }
        git.vortex.hybridlauncher.utils.HybridUI.SkinView3D model3d = root.findViewById(R.id.skin_model_3d);
        if (model3d != null) {
            Bitmap skinBitmap = null;
            try {
                File skinFile = new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png");
                if (skinFile.exists()) {
                    skinBitmap = BitmapFactory.decodeFile(skinFile.getAbsolutePath());
                }
            } catch (Exception ignored) {
            }
            // null falls back to the built-in default model, so the view is never empty
            model3d.setSkin(skinBitmap);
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
        updateSkinPanelLabels();
    }

    private void runInstallerWithConfirmation() {
        if(!ProgressLayout.ensureNoOngoingTasks(requireContext())) return;
        mModInstallerLauncher.launch(null);
    }
}
