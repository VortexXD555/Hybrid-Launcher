package git.vortex.hybridlauncher.fragments;

import git.vortex.hybridlauncher.modding.fabric.FabriclikeUtils;
import git.vortex.hybridlauncher.modding.ModloaderListenerProxy;

public class QuiltInstallFragment extends FabriclikeInstallFragment {

    public static final String TAG = "QuiltInstallFragment";
    private static ModloaderListenerProxy sTaskProxy;

    public QuiltInstallFragment() {
        super(FabriclikeUtils.QUILT_UTILS, TAG);
    }
}
