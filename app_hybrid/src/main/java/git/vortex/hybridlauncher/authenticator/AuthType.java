package git.vortex.hybridlauncher.authenticator;

import com.google.gson.annotations.SerializedName;

import git.vortex.hybridlauncher.authenticator.impl.ElyByBackgroundLogin;
import git.vortex.hybridlauncher.authenticator.impl.MicrosoftBackgroundLogin;

import git.vortex.hybridlauncher.R;

public enum AuthType {
    @SerializedName("microsoft")
    MICROSOFT(
            MicrosoftBackgroundLogin.CREATOR,
            R.drawable.ic_auth_ms,
            null,
            "https://mineskin.eu/skin/%s" // Switched from mc-heads.net cause blocked in Russia
    ),
    @SerializedName("elyby")
    ELY_BY(
            ElyByBackgroundLogin.CREATOR,
            R.drawable.ic_auth_elyby,
            "https://authserver.ely.by/api/authlib-injector",
            "http://skinsystem.ely.by/skins/%s.png"
    ),
    @SerializedName("local")
    LOCAL(null, 0, null, null);

    private final BackgroundLogin.Creator mCreator;
    public final int iconResource;
    public final String injectorUrl;
    public final String skinUrl;

    AuthType(BackgroundLogin.Creator creator, int iconResource, String injectorUrl, String skinUrl) {
        this.mCreator = creator;
        this.iconResource = iconResource;
        this.injectorUrl = injectorUrl;
        this.skinUrl = skinUrl;
    }

    public boolean requiresLogin() {
        return mCreator != null;
    }

    public BackgroundLogin createAuth() {
        if(mCreator == null) throw new RuntimeException("This account does not support login");
        return mCreator.create();
    }
}
