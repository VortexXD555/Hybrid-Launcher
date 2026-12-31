package git.vortex.hybridlauncher.game.renderer.impl;

import android.content.Context;
import android.util.Log;

import git.vortex.hybridlauncher.Tools;
import git.vortex.hybridlauncher.game.renderer.RenderSpec;
import git.vortex.hybridlauncher.game.renderer.def.Renderers;
import git.vortex.hybridlauncher.game.renderer.extra.GLESProvider;
import git.vortex.hybridlauncher.prefs.LauncherPreferences;
import git.vortex.hybridlauncher.utils.JREUtils;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import git.vortex.hybridlauncher.R;
import git.artdeell.mojoexec.MojoExec;

/**
 * Base GLES RenderSpec. Represents a desktop OpenGL wrapper running on-top of {@link GLESProvider}
 */
public abstract class GLESRenderSpec implements RenderSpec {
    private static final int NO_OVERRIDE = -1;
    private boolean nsBypass = false;
    protected abstract int glesVersion();
    public void setupEnvironment(Context context, Map<String, String> envMap) {
        GLESProvider provider = GLESProvider.getGlesProvider(context, LauncherPreferences.PREF_USE_ANGLE);
        Log.i("GLESRenderSpec", "Using GLESProvider: " + provider.type());
        provider.setEnvironment(envMap);
        this.nsBypass = provider.requiresNamespace();
        if (LauncherPreferences.PREF_DUMP_SHADERS)
            envMap.put("LIBGL_VGPU_DUMP", "1");
        envMap.put("force_glsl_extensions_warn", "true");
        envMap.put("allow_higher_compat_version", "true");
        envMap.put("allow_glsl_extension_directive_midshader", "true");
        // Prevent OptiFine (and other error-reporting stuff in Minecraft) from balooning the log
        envMap.put("LIBGL_NOERROR", "1");
    }
    public boolean setupRenderer() {
        int version = glesVersion();
        if(version == NO_OVERRIDE)
            return MojoExec.prepareEgl(library(), nsBypass, false, 0);
        else
            return MojoExec.prepareEgl(library(), nsBypass, true, version);
    }

    public static class LTWRenderSpec extends GLESRenderSpec {
        public boolean compatibleDevice(Context context) {
            return JREUtils.getDetectedVersion() >= 3 && new File(Tools.NATIVE_LIB_DIR, this.library()).exists();
        }
        public String name() {
            return "OpenLTW";
        }
        public int displayName() {
            return R.string.mcl_setting_renderer_ltw;
        }
        public String tag() {
            return Renderers.LTW_RENDERER;
        }
        public String library() {
            return "libltw.so";
        }
        protected int glesVersion() {
            return NO_OVERRIDE;
        }
    }

    public static class GL4ESRenderSpec extends GLESRenderSpec {
        public boolean compatibleDevice(Context context) {
            return true;
        }
        public String name() {
            return "GL4ES";
        }
        public int displayName() {
            return R.string.mcl_setting_renderer_gles2_4;
        }
        public String tag() {
            return Renderers.GL4ES_RENDERER;
        }
        public String library() {
            return "libgl4es_114.so";
        }
        protected int glesVersion() {
            return 2;
        }
    }

    public static class KryptonRenderSpec extends GLESRenderSpec {
        public boolean compatibleDevice(Context context) {
            return new File(Tools.NATIVE_LIB_DIR, this.library()).exists();
        }
        public String name() {
            return "Krypton Wrapper";
        }
        public int displayName() {
            return R.string.mcl_setting_renderer_krypton;
        }
        public String tag() {
            return Renderers.KRYPTON_RENDERER;
        }
        public String library() {
            return "libng_gl4es.so";
        }
        protected int glesVersion() {
            return NO_OVERRIDE;
        }
        public void setupEnvironment(Context context, Map<String, String> envMap) {
            super.setupEnvironment(context, envMap);
            envMap.put("LIBGL_USE_MC_COLOR", "1");
            envMap.put("LIBGL_GL", "31");
            envMap.put("LIBGL_ES", "3");
            envMap.put("LIBGL_NORMALIZE", "1");
        }
    }

    public static class MobileGluesRenderSpec extends GLESRenderSpec {
        public boolean compatibleDevice(Context context) {
            return JREUtils.getDetectedVersion() >= 3 && new File(Tools.NATIVE_LIB_DIR, this.library()).exists();
        }
        public String name() {
            return "MobileGlues";
        }
        public int displayName() {
            return R.string.mcl_setting_renderer_mobileglues;
        }
        public String tag() {
            return Renderers.MOBILEGLUES_RENDERER;
        }
        public String library() {
            return "libmobileglues.so";
        }
        protected int glesVersion() {
            return NO_OVERRIDE;
        }
        public void setupEnvironment(Context context, Map<String, String> envMap) {
            File mgDir = new File(context.getFilesDir(), "mobileglues");
            writeDefaultConfig(mgDir);
            envMap.put("MG_DIR_PATH", mgDir.getAbsolutePath());
            envMap.put("LIBGL_ES", "3");
            envMap.put("LIBGL_EGL", "libmobileglues.so");
        }
        private void writeDefaultConfig(File mgDir) {
            if (!mgDir.exists() && !mgDir.mkdirs()) {
                Log.w("GLESRenderSpec", "Could not create MobileGlues directory: " + mgDir);
                return;
            }
            File configFile = new File(mgDir, "config.json");
            if (configFile.isFile()) return;
            try {
                JSONObject config = new JSONObject();
                config.put("enableANGLE", 0);
                config.put("enableNoError", 0);
                config.put("enableExtTimerQuery", 1);
                config.put("enableExtComputeShader", 0);
                config.put("enableExtDirectStateAccess", 0);
                config.put("maxGlslCacheSize", 32);
                config.put("angleDepthClearFixMode", 0);
                config.put("customGLVersion", 0);
                config.put("fsr1Setting", 0);
                config.put("hideMGEnvLevel", 0);
                try (FileOutputStream output = new FileOutputStream(configFile)) {
                    output.write(config.toString(2).getBytes(StandardCharsets.UTF_8));
                    output.write('\n');
                }
            } catch (Exception e) {
                Log.e("GLESRenderSpec", "Failed to write MobileGlues config", e);
            }
        }
    }
}
