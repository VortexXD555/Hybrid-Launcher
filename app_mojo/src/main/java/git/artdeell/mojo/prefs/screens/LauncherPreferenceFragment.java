package git.artdeell.mojo.prefs.screens;


import android.content.SharedPreferences;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceGroupAdapter;
import androidx.preference.PreferenceScreen;
import androidx.preference.PreferenceViewHolder;
import androidx.recyclerview.widget.RecyclerView;

import git.artdeell.mojo.LauncherActivity;
import git.artdeell.mojo.R;
import git.artdeell.mojo.prefs.LauncherPreferences;

/**
 * Preference for the main screen, any sub-screen should inherit this class for consistent behavior,
 * overriding only onCreatePreferences
 */
public class LauncherPreferenceFragment extends PreferenceFragmentCompat implements SharedPreferences.OnSharedPreferenceChangeListener {
    protected Runnable mVisibilityUpdater = () -> {};

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        android.graphics.drawable.Drawable frosted = git.artdeell.mojo.utils.WallpaperHelper.getFrostedBackground(getContext());
        if (frosted != null) {
            view.setBackground(frosted);
        } else {
            view.setBackgroundColor(getResources().getColor(R.color.background_app));
        }
        super.onViewCreated(view, savedInstanceState);
        RecyclerView list = getListView();
        while (list.getItemDecorationCount() > 0) list.removeItemDecorationAt(0);
        int side = dp(getContext(), 12);
        list.setPadding(side, dp(getContext(), 6), side, dp(getContext(), 28));
        list.setClipToPadding(false);
    }

    @Override
    protected RecyclerView.Adapter onCreateAdapter(PreferenceScreen preferenceScreen) {
        return new HybridCardAdapter(preferenceScreen);
    }

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        mVisibilityUpdater = this::updateVisibility;
        addPreferencesFromResource(R.xml.pref_main);
    }

    private void updateVisibility(){
    }

    @Override
    public void onResume() {
        super.onResume();
        SharedPreferences sharedPreferences = getPreferenceManager().getSharedPreferences();
        if(sharedPreferences != null) sharedPreferences.registerOnSharedPreferenceChangeListener(this);
        mVisibilityUpdater.run();
    }

    @Override
    public void onPause() {
        SharedPreferences sharedPreferences = getPreferenceManager().getSharedPreferences();
        if(sharedPreferences != null) sharedPreferences.unregisterOnSharedPreferenceChangeListener(this);
        super.onPause();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String s) {
        LauncherPreferences.loadPreferences(getContext());
        if ("launcherFullscreen".equals(s) && getActivity() instanceof git.artdeell.mojo.LauncherActivity) {
            ((git.artdeell.mojo.LauncherActivity) getActivity()).applyImmersiveMode();
        }
        if (("musicEnabled".equals(s) || "musicVolume".equals(s)) && getActivity() instanceof git.artdeell.mojo.LauncherActivity) {
            ((git.artdeell.mojo.LauncherActivity) getActivity()).applyMusicSettings();
        }
    }

    protected Preference requirePreference(CharSequence key) {
        Preference preference = findPreference(key);
        if(preference != null) return preference;
        throw new IllegalStateException("Preference "+key+" is null");
    }
    @SuppressWarnings("unchecked")
    protected <T extends Preference> T requirePreference(CharSequence key, Class<T> preferenceClass) {
        Preference preference = requirePreference(key);
        if(preferenceClass.isInstance(preference)) return (T)preference;
        throw new IllegalStateException("Preference "+key+" is not an instance of "+preferenceClass.getSimpleName());
    }
    protected LauncherActivity getLauncherActivity(){
        return ((LauncherActivity) getActivity());
    }

    static int dp(Context ctx, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics());
    }

    static int themeColor(Context ctx, int attr, int fallback) {
        TypedArray ta = ctx.obtainStyledAttributes(new int[]{attr});
        try {
            return ta.getColor(0, fallback);
        } finally {
            ta.recycle();
        }
    }

    /**
     * Frosted card used for every preference row: rounded, translucent, hairline accent border
     */
    static android.graphics.drawable.Drawable prefCardBackground(Context ctx) {
        int accent = themeColor(ctx, R.attr.hlAccent, 0xFF7C5CFF);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 18));
        bg.setColor(0x14FFFFFF);
        bg.setStroke(Math.max(1, dp(ctx, 1)), (accent & 0x00FFFFFF) | 0x40000000);
        return new RippleDrawable(android.content.res.ColorStateList.valueOf((accent & 0x00FFFFFF) | 0x2E000000), bg, bg);
    }

    /**
     * Rounded chip behind a preference icon
     */
    static android.graphics.drawable.Drawable prefIconChip(Context ctx) {
        int accent = themeColor(ctx, R.attr.hlAccent, 0xFF7C5CFF);
        GradientDrawable chip = new GradientDrawable();
        chip.setCornerRadius(dp(ctx, 10));
        chip.setColor((accent & 0x00FFFFFF) | 0x22000000);
        return chip;
    }

    /**
     * Wraps the default preference adapter and decorates rows with the frosted card look.
     */
    static final class HybridCardAdapter extends PreferenceGroupAdapter {
        HybridCardAdapter(PreferenceGroup screen) { super(screen); }

        @Override
        public void onBindViewHolder(@NonNull PreferenceViewHolder holder, int position) {
            super.onBindViewHolder(holder, position);
            Preference pref = getItem(position);
            if (pref == null) return;
            Context ctx = holder.itemView.getContext();
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) holder.itemView.getLayoutParams();
            if (pref instanceof PreferenceCategory) {
                holder.itemView.setBackground(new ColorDrawable(Color.TRANSPARENT));
                if (lp != null) lp.setMargins(dp(ctx, 6), dp(ctx, 14), dp(ctx, 6), dp(ctx, 2));
                return;
            }
            holder.itemView.setBackground(prefCardBackground(ctx));
            if (lp != null) lp.setMargins(dp(ctx, 2), dp(ctx, 4), dp(ctx, 2), dp(ctx, 4));
            View icon = holder.itemView.findViewById(android.R.id.icon);
            if (icon instanceof ImageView && ((ImageView) icon).getDrawable() != null) {
                icon.setBackground(prefIconChip(ctx));
                icon.setPadding(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6));
                ((ImageView) icon).setMaxWidth(dp(ctx, 24));
                ((ImageView) icon).setMaxHeight(dp(ctx, 24));
            }
        }
    }
}
