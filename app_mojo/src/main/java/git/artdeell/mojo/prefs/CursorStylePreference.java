package git.artdeell.mojo.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;

import git.artdeell.mojo.R;

/**
 * Cursor style preference with a frosted preview picker: every style is shown
 * with its real cursor image so the user can see how it will look in game.
 */
public class CursorStylePreference extends Preference {

    public CursorStylePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @SuppressWarnings("unused")
    public CursorStylePreference(Context context) {
        this(context, null);
    }

    @Override
    public CharSequence getSummary() {
        String label = currentLabel();
        CharSequence desc = super.getSummary();
        if (desc == null || desc.length() == 0) return label;
        return label + " — " + desc;
    }

    private String currentValue() {
        SharedPreferences sp = getPreferenceManager().getSharedPreferences();
        if (sp == null) return "pointer";
        return sp.getString(getKey(), "pointer");
    }

    private String currentLabel() {
        String[] values = getContext().getResources().getStringArray(R.array.cursor_style_values);
        String[] names = getContext().getResources().getStringArray(R.array.cursor_style_names);
        String cur = currentValue();
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(cur)) return names[i];
        }
        return cur;
    }

    private static int drawableFor(String value) {
        if ("crosshair".equals(value)) return R.drawable.ic_cursor_crosshair;
        if ("dot".equals(value)) return R.drawable.ic_cursor_dot;
        if ("swords".equals(value)) return R.drawable.ic_cursor_swords;
        return R.drawable.ic_mouse_pointer;
    }

    @Override
    protected void onClick() {
        showStylePicker();
    }

    private void showStylePicker() {
        Context ctx = getContext();
        String[] names = ctx.getResources().getStringArray(R.array.cursor_style_names);
        String[] values = ctx.getResources().getStringArray(R.array.cursor_style_values);
        String current = currentValue();

        int pad = dp(ctx, 12);
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(ctx);
        title.setText(getTitle());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        title.setTextColor(0xFFF4F6FB);
        int titlePad = pad + pad / 2;
        title.setPadding(titlePad, titlePad, titlePad, pad / 2);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout grid = new LinearLayout(ctx);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gridLp.setMargins(pad, 0, pad, pad);
        root.addView(grid, gridLp);

        final AlertDialog[] dialogHolder = new AlertDialog[1];

        for (int i = 0; i < values.length; i += 2) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.setMargins(0, pad / 2, 0, 0);
            for (int j = i; j < Math.min(i + 2, values.length); j++) {
                final String value = values[j];
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                cellLp.setMargins(dp(ctx, 4), 0, dp(ctx, 4), 0);
                row.addView(makeCell(ctx, names[j], drawableFor(value), value.equals(current), () -> {
                    if (callChangeListener(value)) {
                        persistString(value);
                        notifyChanged();
                    }
                    if (dialogHolder[0] != null) dialogHolder[0].dismiss();
                }), cellLp);
            }
            grid.addView(row, rowLp);
        }

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setView(scroll)
                .create();
        dialogHolder[0] = dialog;
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(dialogBackground(ctx));
            dialog.show();
            dialog.getWindow().setLayout(dp(ctx, 340), ViewGroup.LayoutParams.WRAP_CONTENT);
        } else {
            dialog.show();
        }
    }

    private View makeCell(Context ctx, String label, int drawableRes, boolean selected, Runnable onSelect) {
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        int pad = dp(ctx, 12);
        cell.setPadding(pad, pad, pad, pad);

        ImageView image = new ImageView(ctx);
        image.setImageResource(drawableRes);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cell.addView(image, new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 60)));

        TextView text = new TextView(ctx);
        text.setText(label);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        text.setTextColor(selected ? 0xFFA18CFF : 0xFFF4F6FB);
        text.setPadding(0, dp(ctx, 8), 0, 0);
        if (selected) text.setTypeface(text.getTypeface(), Typeface.BOLD);
        cell.addView(text, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 16));
        bg.setColor(0x14FFFFFF);
        if (selected) {
            bg.setStroke(dp(ctx, 2), 0xFF7C5CFF);
        } else {
            bg.setStroke(dp(ctx, 1), 0xFF252B3D);
        }
        cell.setBackground(bg);
        cell.setOnClickListener(v -> onSelect.run());
        return cell;
    }

    private GradientDrawable dialogBackground(Context ctx) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 22));
        bg.setColor(0xF2151926);
        bg.setStroke(dp(ctx, 1), 0xFF252B3D);
        return bg;
    }

    private int dp(Context ctx, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }
}
