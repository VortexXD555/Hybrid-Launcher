package git.vortex.hybridlauncher.modding.modpacks.api.modloader;

import git.vortex.hybridlauncher.instances.InstanceInstaller;

import java.io.IOException;

public interface LoaderInstaller {
    boolean requiresGuiInstallation();
    InstanceInstaller createInstaller() throws IOException;
    String installHeadlessly() throws IOException;
}
