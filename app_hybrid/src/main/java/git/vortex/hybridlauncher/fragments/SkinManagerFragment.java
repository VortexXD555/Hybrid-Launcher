package git.vortex.hybridlauncher.fragments;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import git.vortex.hybridlauncher.HybridApplication;
import git.vortex.hybridlauncher.R;
import git.vortex.hybridlauncher.Tools;

public class SkinManagerFragment extends Fragment {
    public static final String TAG = "SkinManagerFragment";

    private git.vortex.hybridlauncher.utils.HybridUI.SkinView3D mSkin3DPreview;
    private ImageView mCapePreviewImage;
    private TextView mStatusText;
    private EditText mUsernameInput;
    private Button mRemoveButton;
    private Button mRemoveCapeButton;
    private Button mFetchButton;
    private File mSkinFile;
    private File mCapeFile;

    private final ActivityResultLauncher<String> mPickSkinLauncher = registerForActivityResult(
            new ActivityResultContracts.GetContent(),
            uri -> saveSelectedFile(uri, mSkinFile, "Skin")
    );

    private final ActivityResultLauncher<String> mPickCapeLauncher = registerForActivityResult(
            new ActivityResultContracts.GetContent(),
            uri -> saveSelectedFile(uri, mCapeFile, "Cape")
    );

    public SkinManagerFragment() {
        super(R.layout.fragment_skin_manager);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mSkin3DPreview = view.findViewById(R.id.skin_3d_preview);
        mCapePreviewImage = view.findViewById(R.id.cape_preview_image);
        mStatusText = view.findViewById(R.id.skin_status_text);
        mUsernameInput = view.findViewById(R.id.skin_username_input);
        mFetchButton = view.findViewById(R.id.skin_fetch_button);
        Button selectButton = view.findViewById(R.id.skin_select_button);
        mRemoveButton = view.findViewById(R.id.skin_remove_button);
        Button selectCapeButton = view.findViewById(R.id.cape_select_button);
        mRemoveCapeButton = view.findViewById(R.id.cape_remove_button);

        File skinsDir = new File(Tools.DIR_GAME_HOME, "skins");
        if (!skinsDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            skinsDir.mkdirs();
        }
        mSkinFile = new File(skinsDir, "custom_skin.png");
        mCapeFile = new File(skinsDir, "custom_cape.png");

        mFetchButton.setOnClickListener(v -> fetchSkinByUsername());
        selectButton.setOnClickListener(v -> mPickSkinLauncher.launch("image/png"));
        mRemoveButton.setOnClickListener(v -> removeFile(mSkinFile));
        selectCapeButton.setOnClickListener(v -> mPickCapeLauncher.launch("image/png"));
        mRemoveCapeButton.setOnClickListener(v -> removeFile(mCapeFile));

        refreshPreview();
    }

    private void fetchSkinByUsername() {
        String username = mUsernameInput.getText().toString().trim();
        if (TextUtils.isEmpty(username)) {
            Toast.makeText(requireContext(), "Enter a username", Toast.LENGTH_SHORT).show();
            return;
        }
        mFetchButton.setEnabled(false);
        mStatusText.setText("Fetching skin for " + username + "...");
        HybridApplication.sExecutorService.execute(() -> {
            boolean success = downloadToFile("https://mineskin.eu/skin/" + username, mSkinFile);
            Tools.runOnUiThread(() -> {
                if (!isAdded()) return;
                mFetchButton.setEnabled(true);
                if (success) {
                    syncSkinResourcePack();
                    Toast.makeText(requireContext(), "Skin downloaded for " + username, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(requireContext(), "Could not fetch skin for " + username, Toast.LENGTH_SHORT).show();
                }
                refreshPreview();
            });
        });
    }

    private boolean downloadToFile(String urlString, File targetFile) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return false;
            try (InputStream in = conn.getInputStream();
                 OutputStream out = new FileOutputStream(targetFile)) {
                IOUtils.copy(in, out);
                out.flush();
                return true;
            }
        } catch (IOException e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void saveSelectedFile(@Nullable Uri uri, File targetFile, String label) {
        if (uri == null || getContext() == null) return;
        Context context = getContext();
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(targetFile)) {
            if (in == null) return;
            IOUtils.copy(in, out);
            out.flush();
            if (targetFile == mSkinFile) {
                syncSkinResourcePack();
            }
            Toast.makeText(context, label + " saved", Toast.LENGTH_SHORT).show();
            refreshPreview();
        } catch (IOException e) {
            Toast.makeText(context, "Failed to save " + label.toLowerCase(), Toast.LENGTH_SHORT).show();
        }
    }

    private void syncSkinResourcePack() {
        try {
            git.vortex.hybridlauncher.instances.Instance instance = git.vortex.hybridlauncher.instances.Instances.loadSelectedInstance();
            if (instance != null && instance.getGameDirectory() != null) {
                // Generate the pack AND auto-enable it in options.txt so the skin
                // applies in-game on Play without manual resource-pack enabling.
                git.vortex.hybridlauncher.utils.SkinPreviewHelper.installSkinResourcePack(
                        mSkinFile, instance.getGameDirectory(), instance.versionId);
            }
        } catch (Exception ignored) {
        }
    }

    private void removeFile(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
        if (file == mSkinFile) {
            try {
                git.vortex.hybridlauncher.instances.Instance instance = git.vortex.hybridlauncher.instances.Instances.loadSelectedInstance();
                if (instance != null && instance.getGameDirectory() != null) {
                    git.vortex.hybridlauncher.utils.SkinPreviewHelper.removeSkinResourcePack(instance.getGameDirectory());
                }
            } catch (Exception ignored) {
            }
        }
        refreshPreview();
    }

    private void refreshPreview() {
        boolean hasSkin = false;
        if (mSkinFile != null && mSkinFile.exists()) {
            Bitmap bitmap = BitmapFactory.decodeFile(mSkinFile.getAbsolutePath());
            if (bitmap != null) {
                if (mSkin3DPreview != null) {
                    mSkin3DPreview.setSkin(bitmap);
                }
                hasSkin = true;
            }
        }
        if (!hasSkin && mSkin3DPreview != null) {
            mSkin3DPreview.setSkin(null);
        }
        mRemoveButton.setEnabled(hasSkin);

        boolean hasCape = false;
        if (mCapeFile != null && mCapeFile.exists()) {
            Bitmap capeBitmap = BitmapFactory.decodeFile(mCapeFile.getAbsolutePath());
            if (capeBitmap != null) {
                mCapePreviewImage.setImageBitmap(capeBitmap);
                hasCape = true;
            }
        }
        if (!hasCape) {
            mCapePreviewImage.setImageDrawable(null);
        }
        mRemoveCapeButton.setEnabled(hasCape);

        if (hasSkin && hasCape) {
            mStatusText.setText("Custom skin & cape active — applies in game on Play");
        } else if (hasSkin) {
            mStatusText.setText("Custom skin active — applies in game on Play");
        } else if (hasCape) {
            mStatusText.setText("Custom cape active");
        } else {
            mStatusText.setText("No custom skin or cape selected");
        }
    }
}
