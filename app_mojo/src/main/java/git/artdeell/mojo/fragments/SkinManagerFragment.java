package git.artdeell.mojo.fragments;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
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

import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;

public class SkinManagerFragment extends Fragment {
    public static final String TAG = "SkinManagerFragment";

    private ImageView mPreviewImage;
    private TextView mStatusText;
    private Button mRemoveButton;
    private File mSkinFile;

    private final ActivityResultLauncher<String> mPickSkinLauncher = registerForActivityResult(
            new ActivityResultContracts.GetContent(),
            this::saveSelectedSkin
    );

    public SkinManagerFragment() {
        super(R.layout.fragment_skin_manager);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mPreviewImage = view.findViewById(R.id.skin_preview_image);
        mStatusText = view.findViewById(R.id.skin_status_text);
        Button selectButton = view.findViewById(R.id.skin_select_button);
        mRemoveButton = view.findViewById(R.id.skin_remove_button);

        File skinsDir = new File(Tools.DIR_GAME_HOME, "skins");
        if (!skinsDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            skinsDir.mkdirs();
        }
        mSkinFile = new File(skinsDir, "custom_skin.png");

        selectButton.setOnClickListener(v -> mPickSkinLauncher.launch("image/png"));
        mRemoveButton.setOnClickListener(v -> removeSkin());

        refreshPreview();
    }

    private void saveSelectedSkin(@Nullable Uri uri) {
        if (uri == null || getContext() == null) return;
        Context context = getContext();
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(mSkinFile)) {
            if (in == null) return;
            IOUtils.copy(in, out);
            out.flush();
            Toast.makeText(context, "Skin saved", Toast.LENGTH_SHORT).show();
            refreshPreview();
        } catch (IOException e) {
            Toast.makeText(context, "Failed to save skin", Toast.LENGTH_SHORT).show();
        }
    }

    private void removeSkin() {
        if (mSkinFile != null && mSkinFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            mSkinFile.delete();
        }
        refreshPreview();
    }

    private void refreshPreview() {
        if (mSkinFile != null && mSkinFile.exists()) {
            Bitmap bitmap = BitmapFactory.decodeFile(mSkinFile.getAbsolutePath());
            if (bitmap != null) {
                mPreviewImage.setImageBitmap(bitmap);
                mStatusText.setText("Custom skin active");
                mRemoveButton.setEnabled(true);
                return;
            }
        }
        mPreviewImage.setImageDrawable(null);
        mStatusText.setText("No custom skin selected");
        mRemoveButton.setEnabled(false);
    }
}
