/*
 * Forked from https://github.com/SysAdminDoc/HushThreads at b141524 (GPL-3.0),
 * modified for HushTelegram (Telegram), 2026.
 *
 * Forked from https://github.com/SysAdminDoc/Hushfacebook at c15d4f79 (GPL-3.0),
 * modified for HushThreads (Threads), 2026.
 *
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 */
package app.hushtelegram.extension.telegram.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.TwoStatePreference;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.widget.RelativeLayout;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import app.hushtelegram.extension.shared.settings.preference.ImmediateAction;
import app.hushtelegram.extension.shared.ui.ShimmerTitle;

/**
 * The colours and measures of the wbydc patches screen, its rows and its dialogs, taken from
 * Telegram's own settings (T-010): the theme's colors, read from Telegram each time the screen
 * opens, with this screen's own dark ones for any it can't read, and the sizes of Telegram's
 * settings cells. A theme color whose text would read under WCAG 2.2 AA on what it's drawn on is
 * moved toward black or white just far enough to read, which ScreenColorsTest works out.
 */
final class ScreenColors {
    /** WCAG 2.2 AA for text, and for the parts of a control that show its state. */
    static final double TEXT = 4.5;
    static final double NON_TEXT = 3.0;

    /** The page between groups of rows (windowBackgroundGray), and the window behind the bar. */
    final int background;
    /** A row's fill, a section title's too (windowBackgroundWhite). */
    final int card;
    /** A dialog's surface. */
    final int dialog;
    /** Row and dialog titles, and a dialog's message. */
    final int title;
    /** Row summaries and secondary text. */
    final int summary;
    /** Section titles. */
    final int heading;
    /** A row's icon. */
    final int icon;
    /** A switch that's on, a choice's radio and a field in focus. */
    final int accent;
    /** A switch that's off. */
    final int switchOff;
    /** The dot inside a switch's knob. */
    final int thumb;
    /** The thin line between rows. */
    final int outline;
    /** Text on a primary action's fill. */
    final int onAccent;
    /**
     * A primary action's fill: the accent, darkened or lightened as far as its text needs. Telegram's
     * own switch blue holds white text at only 3:1.
     */
    final int actionFill;
    /** A dialog's text buttons. */
    final int buttonText;
    final int fieldBorder;
    final int error;
    /** Text out of reach, which still says why. */
    final int disabled;
    final int ripple;
    /** The title bar, its title, its back arrow and Pause. */
    final int actionBar;
    final int actionBarTitle;
    final int actionBarIcon;
    /** Whether the rows are dark, so the framework theme behind what this doesn't paint is too. */
    final boolean dark;
    /** The framework theme rows and dialogs are built with, so what this class doesn't paint still reads. */
    final int theme;

    /** Telegram's text start in a settings cell, from the screen's side. */
    static final int ROW_SIDE = 21;
    /** A cell's height with one line, and with a line under its title. */
    static final int ROW_HEIGHT = 50;
    static final int ROW_HEIGHT_SUMMARY = 64;
    /** The gray band between groups of cells (ShadowSectionCell). */
    static final int SECTION_GAP = 12;
    /** A row icon, and the column it sits in with the gap before the text: text starts at 71 dp. */
    static final int ICON_SIZE = 24;
    static final int ICON_COLUMN = 50;
    static final int BUTTON_RADIUS = 8;
    static final int FIELD_RADIUS = 8;
    static final int DIALOG_RADIUS = 12;

    /**
     * This screen's own colors under the key names Telegram's theme files use: a black page with
     * dark rows in Telegram blue, for a key Telegram can't answer.
     */
    private static final Map<String, Integer> OWN = new HashMap<>();

    static {
        OWN.put("windowBackgroundGray", Color.BLACK);
        OWN.put("windowBackgroundWhite", 0xFF0A111C);
        OWN.put("dialogBackground", 0xFF0A111C);
        OWN.put("windowBackgroundWhiteBlackText", 0xFFEEF6FC);
        OWN.put("windowBackgroundWhiteGrayText2", 0xFFA5B7C7);
        OWN.put("windowBackgroundWhiteBlueHeader", 0xFF2AABEE);
        OWN.put("windowBackgroundWhiteGrayIcon", 0xFFA5B7C7);
        OWN.put("switchTrackChecked", 0xFF2AABEE);
        OWN.put("switchTrack", 0xFF60758A);
        OWN.put("divider", 0xFF223044);
        OWN.put("featuredStickers_buttonText", 0xFF03141F);
        OWN.put("dialogButton", 0xFF2AABEE);
        OWN.put("windowBackgroundWhiteInputField", 0xFF607C92);
        OWN.put("text_RedRegular", 0xFFFFB4A8);
        OWN.put("listSelectorSDK21", 0x332AABEE);
        OWN.put("actionBarDefault", Color.BLACK);
        OWN.put("actionBarDefaultTitle", 0xFFEEF6FC);
        OWN.put("actionBarDefaultIcon", 0xFFEEF6FC);
    }

    /** The palette the screen draws in now, read from Telegram's theme when it last opened. */
    private static volatile ScreenColors current;

    /** The palette from [theme], which answers a theme file key with its color or null. */
    ScreenColors(Function<String, Integer> theme) {
        background = opaque(read(theme, "windowBackgroundGray"), Color.BLACK);
        card = opaque(read(theme, "windowBackgroundWhite"), background);
        dialog = opaque(read(theme, "dialogBackground"), card);
        title = readable(opaque(read(theme, "windowBackgroundWhiteBlackText"), card), TEXT, card, dialog);
        summary = readable(opaque(read(theme, "windowBackgroundWhiteGrayText2"), card), TEXT, card, dialog);
        heading = readable(opaque(read(theme, "windowBackgroundWhiteBlueHeader"), card), TEXT, card, background, dialog);
        icon = readable(opaque(read(theme, "windowBackgroundWhiteGrayIcon"), card), NON_TEXT, card);
        accent = readable(opaque(read(theme, "switchTrackChecked"), card), NON_TEXT, card, dialog);
        switchOff = readable(opaque(read(theme, "switchTrack"), card), NON_TEXT, card);
        thumb = readable(card, NON_TEXT, switchOff);
        outline = opaque(read(theme, "divider"), card);
        int onFill = opaque(read(theme, "featuredStickers_buttonText"), accent);
        actionFill = readable(accent, TEXT, onFill);
        onAccent = readable(onFill, TEXT, actionFill);
        buttonText = readable(opaque(read(theme, "dialogButton"), dialog), TEXT, dialog, card, background);
        fieldBorder = readable(opaque(read(theme, "windowBackgroundWhiteInputField"), dialog), NON_TEXT, dialog);
        error = readable(opaque(read(theme, "text_RedRegular"), dialog), TEXT, dialog);
        disabled = readable(mix(title, card, 0.45), TEXT, card, dialog);
        int selector = read(theme, "listSelectorSDK21");
        ripple = Color.alpha(selector) == 0 ? (title & 0x00FFFFFF) | 0x1F000000 : selector;
        actionBar = opaque(read(theme, "actionBarDefault"), background);
        actionBarTitle = readable(opaque(read(theme, "actionBarDefaultTitle"), actionBar), TEXT, actionBar);
        actionBarIcon = readable(opaque(read(theme, "actionBarDefaultIcon"), actionBar), NON_TEXT, actionBar);
        dark = luminance(card) < 0.5;
        this.theme = dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar;
    }

    /** The palette the screen draws in, read from Telegram's theme the first time it's asked for. */
    static ScreenColors current() {
        ScreenColors palette = current;

        return palette != null ? palette : refresh();
    }

    /** Reads Telegram's theme again, for a screen opening now. */
    static ScreenColors refresh() {
        ScreenColors palette = new ScreenColors(TelegramTheme::color);
        current = palette;

        return palette;
    }

    private static int read(Function<String, Integer> theme, String key) {
        Integer found = null;
        try {
            found = theme.apply(key);
        } catch (Throwable unreadable) {
            // The screen's own color answers.
        }
        Integer own = OWN.get(key);

        return found != null ? found : own != null ? own : Color.MAGENTA;
    }

    /** [color] laid over [under], the way a translucent theme color shows on what it's drawn on. */
    static int opaque(int color, int under) {
        double alpha = Color.alpha(color) / 255.0;

        return Color.rgb(blend(Color.red(color), Color.red(under), alpha), blend(Color.green(color), Color.green(under), alpha),
                blend(Color.blue(color), Color.blue(under), alpha));
    }

    /** [share] of [color] with the rest [other], opaque. */
    static int mix(int color, int other, double share) {
        return Color.rgb(blend(Color.red(color), Color.red(other), share), blend(Color.green(color), Color.green(other), share),
                blend(Color.blue(color), Color.blue(other), share));
    }

    private static int blend(int top, int under, double share) {
        return (int) Math.round(top * share + under * (1 - share));
    }

    /**
     * [color], or the nearest step from it toward black or white, whichever reads better on the
     * first surface, that meets [ratio] on every one of [surfaces].
     */
    static int readable(int color, double ratio, int... surfaces) {
        int pole = luminance(surfaces[0]) < 0.5 ? Color.WHITE : Color.BLACK;
        for (int step = 0; step <= 20; step++) {
            int tried = mix(pole, color, step / 20.0);
            if (meets(tried, ratio, surfaces)) return tried;
        }

        return pole;
    }

    private static boolean meets(int color, double ratio, int... surfaces) {
        for (int surface : surfaces) if (contrast(color, surface) < ratio) return false;

        return true;
    }

    /** WCAG's relative luminance of an opaque sRGB colour, 0 for black to 1 for white. */
    static double luminance(int color) {
        double[] channels = {Color.red(color), Color.green(color), Color.blue(color)};
        for (int i = 0; i < 3; i++) {
            double value = channels[i] / 255.0;
            channels[i] = value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
        }

        return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2];
    }

    /** The WCAG contrast ratio of two opaque colours, 1 to 21. */
    static double contrast(int one, int two) {
        double a = luminance(one) + 0.05;
        double b = luminance(two) + 0.05;

        return Math.max(a, b) / Math.min(a, b);
    }

    /** The knob of an off switch: the row's color, ringed in the track's, as Telegram draws it. */
    int offThumb() {
        return thumb;
    }

    /** Text out of reach stays readable while the unavailable control and its status explain why. */
    static ColorStateList dimmedWhenDisabled(int color) {
        return new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{current().disabled, color});
    }

    /** A dialog's text buttons, Cancel among them, and the outlined recovery action. */
    int secondaryActionText() {
        return buttonText;
    }

    /** A row's title and summary, its switch if it has one, and its chevron if a tap opens something. */
    void paintRow(View row, Preference preference) {
        TextView title = row.findViewById(android.R.id.title);
        if (title != null) {
            title.setTextColor(dimmedWhenDisabled(this.title));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            title.setTypeface(Typeface.DEFAULT);
            if (title.getParent() instanceof View) {
                View text = (View) title.getParent();
                text.setPadding(0, 0, 0, 0);
                text.setMinimumHeight(0);
            }
        }
        TextView summary = row.findViewById(android.R.id.summary);
        if (summary != null) {
            summary.setTextColor(dimmedWhenDisabled(this.summary));
            summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            summary.setLineSpacing(dp(row, 2), 1);
        }
        View widget = row.findViewById(android.R.id.switch_widget);
        if (widget instanceof Switch) paintSwitch((Switch) widget);
        paintChevron(row, preference);
        ImageView icon = row.findViewById(android.R.id.icon);
        if (icon != null && preference.getIcon() != null) {
            ViewGroup.LayoutParams imageSize = icon.getLayoutParams();
            // Replace the platform's icon padding and margins, including Samsung's large-text
            // template, with Telegram's 24 dp glyph in a 50 dp column.
            icon.setColorFilter(this.icon);
            icon.setBackground(null);
            icon.setPadding(0, 0, 0, 0);
            imageSize.width = dp(row, ICON_SIZE);
            imageSize.height = dp(row, ICON_SIZE);
            icon.setLayoutParams(imageSize);
            if (icon.getParent() instanceof ViewGroup) {
                ViewGroup frame = (ViewGroup) icon.getParent();
                frame.setPaddingRelative(0, 0, dp(row, ICON_COLUMN - ICON_SIZE), 0);
                ViewGroup.LayoutParams size = frame.getLayoutParams();
                size.width = dp(row, ICON_COLUMN);
                if (!(preference instanceof android.preference.SwitchPreference)
                        && size instanceof LinearLayout.LayoutParams) {
                    ((LinearLayout.LayoutParams) size).gravity = Gravity.TOP;
                }
                frame.setLayoutParams(size);
                // A nested Samsung frame must not move its glyph past its clipping parent.
                View line = frame;
                while (line.getParent() instanceof View && line.getParent() != row) line = (View) line.getParent();
                if (line.getParent() == row) {
                    startMargin(frame, 0);
                    startMargin(line, 0);
                }
            }
        }
        PreferenceGroup parent = preference.getParent();
        boolean grouped = parent instanceof PreferenceCategory;
        boolean first = !grouped || parent.getPreference(0) == preference;
        boolean last = !grouped || parent.getPreference(parent.getPreferenceCount() - 1) == preference;
        paintSurface(row, preference, first, last);
    }

    /**
     * Telegram's switch: a 14 dp track and a 20 dp knob ringed in the track's color around a dot
     * in the row's. Framework SwitchPreference still binds and persists it by its usual id.
     */
    void paintSwitch(Switch toggle) {
        int[][] states = {{-android.R.attr.state_enabled, android.R.attr.state_checked},
                {-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}};
        ColorStateList tracks = new ColorStateList(states, new int[]{half(accent), half(switchOff), accent, switchOff});
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setSize(dp(toggle, 20), dp(toggle, 20));
        ring.setColor(tracks);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(thumb);
        LayerDrawable knob = new LayerDrawable(new Drawable[]{ring, dot});
        knob.setLayerInset(1, dp(toggle, 3), dp(toggle, 3), dp(toggle, 3), dp(toggle, 3));
        GradientDrawable bar = new GradientDrawable();
        bar.setCornerRadius(dp(toggle, 7));
        bar.setColor(tracks);
        toggle.setThumbDrawable(knob);
        toggle.setTrackDrawable(new InsetDrawable(bar, 0, dp(toggle, 3), 0, dp(toggle, 3)));
        toggle.setThumbTintList(null);
        toggle.setTrackTintList(null);
        toggle.setSwitchMinWidth(dp(toggle, 36));
    }

    /** Group boundaries follow the visible rows, including a filtered search result. */
    void paintSurface(View row, Preference preference, boolean first, boolean last) {
        paintSurface(row, preference, first, last, false);
    }

    /**
     * A cell in Telegram's settings: the row's color edge to edge, a thin line under it from where
     * its text starts unless it ends its group, and the page's gray band under the group's last
     * row. A [transparent] row draws on the page. It keeps a ring for a keyboard, a ripple and a
     * 48 dp target.
     */
    void paintSurface(View row, Preference preference, boolean first, boolean last, boolean transparent) {
        int side = rowSide(row);
        int gap = last ? dp(row, SECTION_GAP) : 0;
        boolean iconed = preference.getIcon() != null;
        Drawable fill = new InsetDrawable(new ColorDrawable(transparent ? Color.TRANSPARENT : card), 0, 0, 0, gap);
        Drawable line = last ? new ColorDrawable(Color.TRANSPARENT)
                : new Divider(outline, 1, side + (iconed ? dp(row, ICON_COLUMN) : 0));
        GradientDrawable ring = new GradientDrawable();
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(dp(row, 2), accent);
        StateListDrawable keyboard = new StateListDrawable();
        keyboard.addState(new int[]{android.R.attr.state_focused}, new InsetDrawable(ring, 0, 0, 0, gap));
        keyboard.addState(new int[]{android.R.attr.state_selected}, new InsetDrawable(ring, 0, 0, 0, gap));
        LayerDrawable layers = new LayerDrawable(new Drawable[]{fill, line, keyboard});
        layers.setPaddingMode(LayerDrawable.PADDING_MODE_STACK);
        row.setBackground(preference.isSelectable()
                ? new RippleDrawable(ColorStateList.valueOf(ripple), layers, new InsetDrawable(new ColorDrawable(Color.WHITE), 0, 0, 0, gap))
                : layers);
        boolean twoLines = preference.getSummary() != null;
        int vertical = dp(row, twoLines ? 12 : 14);
        // Set after the background, so its insets can't move the text.
        row.setPaddingRelative(side, vertical, side, vertical + gap);
        row.setMinimumHeight(dp(row, twoLines ? ROW_HEIGHT_SUMMARY : ROW_HEIGHT) + gap);
    }

    /** How far a row's text sits in from the screen's sides. */
    int rowSide(View row) {
        return dp(row, ROW_SIDE);
    }

    /** The line along a row's bottom edge, starting a given distance in from the side the row reads from. */
    static final class Divider extends Drawable {
        final int color;
        final int start;
        private final int thickness;
        private final Paint paint = new Paint();

        Divider(int color, int thickness, int start) {
            this.color = color;
            this.thickness = thickness;
            this.start = start;
            paint.setColor(color);
        }

        /** Left, top, right and bottom of the line inside the bounds. */
        Rect line() {
            Rect bounds = getBounds();
            boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;

            return new Rect(rtl ? bounds.left : bounds.left + start, bounds.bottom - thickness,
                    rtl ? bounds.right - start : bounds.right, bounds.bottom);
        }

        @Override
        public void draw(Canvas canvas) {
            canvas.drawRect(line(), paint);
        }

        @Override
        public boolean onLayoutDirectionChanged(int layoutDirection) {
            invalidateSelf();

            return true;
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** A section title, as Telegram's HeaderCell draws it: 15 sp medium in the header blue, on the row's color. */
    void paintHeading(View row) {
        TextView title = row.findViewById(android.R.id.title);
        if (title != null) {
            title.setTextColor(heading);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            title.setLetterSpacing(0);
            title.setAllCaps(false);
        }
        row.setBackground(new ColorDrawable(card));
        int side = dp(row, ROW_SIDE);
        row.setPaddingRelative(side, dp(row, 15), side, dp(row, 4));
    }

    static GradientDrawable rounded(int color, float radius) {
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(color);
        surface.setCornerRadius(radius);

        return surface;
    }

    /** Stateful controls retain a visible outline with a keyboard, D-pad or mouse. */
    RippleDrawable control(View view, int fill, int radius, boolean bordered) {
        int focus = fill == actionFill ? onAccent : accent;
        StateListDrawable states = new StateListDrawable();
        for (int state : new int[]{android.R.attr.state_focused, android.R.attr.state_selected, android.R.attr.state_hovered}) {
            GradientDrawable active = rounded(fill, dp(view, radius));
            active.setStroke(dp(view, 2), focus);
            states.addState(new int[]{state}, active);
        }
        GradientDrawable resting = rounded(fill, dp(view, radius));
        if (bordered) resting.setStroke(dp(view, 1), outline);
        states.addState(new int[]{}, resting);

        return new RippleDrawable(ColorStateList.valueOf(fill == actionFill ? half(onAccent) : ripple),
                states, rounded(Color.WHITE, dp(view, radius)));
    }

    /**
     * The switch shares a line with the title, leaving the explanation the full width below.
     * Framework SwitchPreference still binds and persists the real switch using its usual ids.
     * Owning this small layout also keeps Samsung's large-font preference template from changing
     * the available text width or placing its switch over a description.
     */
    static View switchRow(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout iconFrame = new FrameLayout(context);
        ImageView icon = new ImageView(context);
        icon.setId(android.R.id.icon);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        iconFrame.addView(icon, new FrameLayout.LayoutParams(dp(row, ICON_SIZE), dp(row, ICON_SIZE)));
        header.addView(iconFrame);
        TextView title = new TextView(context);
        title.setId(android.R.id.title);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout widget = new LinearLayout(context);
        widget.setId(android.R.id.widget_frame);
        widget.setGravity(Gravity.CENTER_VERTICAL);
        widget.setPaddingRelative(dp(row, 12), 0, 0, 0);
        Switch toggle = new Switch(context);
        toggle.setId(android.R.id.switch_widget);
        toggle.setFocusable(false);
        toggle.setClickable(false);
        toggle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        widget.addView(toggle);
        header.addView(widget);
        row.addView(header);
        RelativeLayout detail = new RelativeLayout(context);
        detail.setPadding(0, dp(row, 4), 0, 0);
        TextView summary = new TextView(context);
        summary.setId(android.R.id.summary);
        detail.addView(summary, new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(detail);
        return row;
    }

    /** Marks the chevron a row was given, so a recycled row's can be found and taken off. */
    static final String CHEVRON = "hushtelegram_chevron";

    /**
     * Whether a tap on [preference] opens something: a dialog, a file picker, the browser. A
     * switch says what a tap does with its switch, and a row that acts the moment it's tapped
     * goes without a chevron, as the shared ImmediateAction asks, so the chevron keeps one meaning.
     */
    static boolean opensSomething(Preference preference) {
        return preference.isSelectable() && !(preference instanceof TwoStatePreference)
                && !(preference instanceof ImmediateAction && ((ImmediateAction) preference).actsOnTap());
    }

    /**
     * The chevron at the end of every row a tap opens something from. Only its title's colour set
     * such a row apart before, which is how "Licenses" and "Version" looked alike (WCAG 1.4.1). It
     * sits in the row's widget frame, where a switch row keeps its switch. Rows are recycled, and
     * one Row class draws plain lines too, so a row that shouldn't have one has it taken off.
     */
    private void paintChevron(View row, Preference preference) {
        View found = row.findViewById(android.R.id.widget_frame);
        if (!(found instanceof ViewGroup)) return;
        ViewGroup frame = (ViewGroup) found;
        View chevron = frame.findViewWithTag(CHEVRON);
        if (!opensSomething(preference)) {
            if (chevron != null) {
                frame.removeView(chevron);
                // Preference hides an empty frame only when it builds the row, which a recycled row
                // skips, and an empty frame still takes its padding's width from the text.
                if (frame.getChildCount() == 0) frame.setVisibility(View.GONE);
            }
            return;
        }
        ImageView image;
        if (chevron instanceof ImageView) {
            image = (ImageView) chevron;
        } else {
            image = new ImageView(row.getContext());
            image.setTag(CHEVRON);
            // The row already tells a screen reader it's a button; the shape adds nothing to hear.
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            frame.addView(image, new LinearLayout.LayoutParams(dp(row, 16), dp(row, 24)));
        }
        Drawable drawn = image.getDrawable();
        if (!(drawn instanceof Chevron) || ((Chevron) drawn).color != summary) {
            image.setImageDrawable(new Chevron(summary, dp(row, 2)));
        }
        image.setEnabled(preference.isEnabled());
        frame.setVisibility(View.VISIBLE);
    }

    /**
     * A chevron drawn in code, since Telegram's APK has no resource for one. It points the way
     * the row reads, so it mirrors in a right-to-left layout, and it dims with its row.
     */
    static final class Chevron extends Drawable {
        /** The colour it's drawn in on a row that can be tapped now. */
        final int color;
        private final ColorStateList colors;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Chevron(int color, float stroke) {
            this.color = color;
            colors = dimmedWhenDisabled(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        /**
         * One arm's end, the tip and the other arm's end, as x and y pairs. The tip is at the end
         * the row reads towards: the right, or the left in a right-to-left layout. Material's own
         * chevron is 4.6 dp wide and 9.2 dp tall in a 24 dp icon, and this keeps that shape.
         */
        float[] points() {
            Rect bounds = getBounds();
            float half = bounds.height() * 0.19f;
            float reach = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -half / 2 : half / 2;
            float x = bounds.exactCenterX();
            float y = bounds.exactCenterY();
            return new float[]{x - reach, y - half, x + reach, y, x - reach, y + half};
        }

        /** The colour it draws in now, which follows its row's state. */
        int currentColor() {
            return paint.getColor();
        }

        @Override
        public void draw(Canvas canvas) {
            float[] at = points();
            path.rewind();
            path.moveTo(at[0], at[1]);
            path.lineTo(at[2], at[3]);
            path.lineTo(at[4], at[5]);
            canvas.drawPath(path, paint);
        }

        @Override
        public boolean isAutoMirrored() {
            return true;
        }

        @Override
        public boolean onLayoutDirectionChanged(int layoutDirection) {
            invalidateSelf();
            return true;
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            int now = colors.getColorForState(state, color);
            if (now == paint.getColor()) return false;
            paint.setColor(now);
            invalidateSelf();
            return true;
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {
            paint.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Recovery is a choice, not another pair of settings rows. */
    private void paintRecoveryAction(View row, boolean primary) {
        TextView title = row.findViewById(android.R.id.title);
        if (title != null) {
            title.setTextColor(primary ? onAccent : secondaryActionText());
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setGravity(android.view.Gravity.CENTER);
            ViewGroup.LayoutParams size = title.getLayoutParams();
            size.width = ViewGroup.LayoutParams.MATCH_PARENT;
            title.setLayoutParams(size);
        }
        row.setBackground(new InsetDrawable(control(row, primary ? actionFill : background, BUTTON_RADIUS, !primary),
                dp(row, 16), dp(row, 4), dp(row, 16), dp(row, 4)));
        row.setMinimumHeight(dp(row, 56));
        row.setPadding(dp(row, 32), dp(row, 8), dp(row, 32), dp(row, 8));
    }

    static void recoveryMessage(View row) {
        ScreenColors palette = current();
        HushTelegramPreferenceFragment.showAllText(row);
        TextView title = row.findViewById(android.R.id.title);
        TextView summary = row.findViewById(android.R.id.summary);
        // Centred across the row: text wrapped to its own width has nothing to centre in.
        if (title != null) {
            fillWidth(title);
            title.setGravity(android.view.Gravity.CENTER);
            title.setTextSize(22);
            // The gradient follows the lines as laid out, so they're placed by the gravity above.
            title.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
            ShimmerTitle.wear(title);
            title.setTypeface(Typeface.create("sans-serif-medium", 0));
            Drawable icon = SettingsIcons.icon(row.getContext(), SettingsIcons.ABOUT, palette.heading);
            icon.setBounds(0, 0, dp(row, 56), dp(row, 56));
            title.setCompoundDrawablesRelative(null, icon, null, null);
            title.setCompoundDrawablePadding(dp(row, 24));
        }
        if (summary != null) {
            fillWidth(summary);
            summary.setGravity(android.view.Gravity.CENTER);
            summary.setTextColor(palette.summary);
            summary.setTextSize(16);
            summary.setPadding(0, dp(row, 12), 0, 0);
        }
        row.setPadding(dp(row, 32), dp(row, 100), dp(row, 32), dp(row, 56));
    }

    private static void fillWidth(View text) {
        ViewGroup.LayoutParams size = text.getLayoutParams();
        if (size == null) return;
        size.width = ViewGroup.LayoutParams.MATCH_PARENT;
        text.setLayoutParams(size);
    }

    /**
     * A dialog on show: its surface, title, message, buttons and text field. A list's rows keep the
     * theme's colours.
     */
    void paint(@Nullable AlertDialog dialog) {
        if (dialog == null) return;
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(rounded(this.dialog, dp(window.getDecorView(), DIALOG_RADIUS)));
            int width = Math.min(dialog.getContext().getResources().getDisplayMetrics().widthPixels
                    - dp(window.getDecorView(), 32), dp(window.getDecorView(), 560));
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        @SuppressWarnings("DiscouragedApi")
        int titleId = dialog.getContext().getResources().getIdentifier("alertTitle", "id", "android");
        TextView title = titleId == 0 ? null : dialog.findViewById(titleId);
        if (title != null) {
            title.setTextColor(this.title);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            title.setSingleLine(false);
            title.setMaxLines(Integer.MAX_VALUE);
        }
        // AlertDialog's own message, and the one a preference's dialog layout brings, which is the
        // one on show there: AlertDialog's own sits GONE above it, and findViewById finds that first.
        if (window != null) paintMessages(window.getDecorView());
        android.widget.ListView choices = dialog.getListView();
        if (choices != null && choices.getChoiceMode() == android.widget.ListView.CHOICE_MODE_SINGLE
                && choices.getAdapter() != null && !(choices.getAdapter() instanceof DialogChoices)) {
            int selected = choices.getCheckedItemPosition();
            choices.setAdapter(new DialogChoices(choices.getAdapter(), this));
            if (selected >= 0) choices.setItemChecked(selected, true);
            choices.setDivider(null);
        }
        for (int which : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            Button button = dialog.getButton(which);
            if (button == null) continue;
            // Telegram's dialogs have text buttons. The framework button's own insets keep the
            // 48dp touch height with a 36dp ripple, clear of the dialog's edge.
            RippleDrawable background = control(button, this.dialog, BUTTON_RADIUS, false);
            background.setLayerInsetRelative(0, dp(button, 4), dp(button, 6), dp(button, 4), dp(button, 6));
            button.setBackground(background);
            button.setTextColor(dimmedWhenDisabled(buttonText));
            button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            button.setAllCaps(false);
            button.setSingleLine(false);
            button.setMaxLines(Integer.MAX_VALUE);
            button.setEllipsize(null);
            button.setMinHeight(dp(button, 48));
            button.setPaddingRelative(dp(button, 16), dp(button, 6), dp(button, 16), dp(button, 6));
        }
        // AlertDialog otherwise reserves only one button's height for a stacked action panel.
        // Keep every action outside the form's scroll area, including at the largest font size.
        @SuppressWarnings("DiscouragedApi")
        int actionsId = dialog.getContext().getResources().getIdentifier("buttonPanel", "id", "android");
        View actions = actionsId == 0 ? null : dialog.findViewById(actionsId);
        if (actions != null) {
            int width = window == null ? dialog.getContext().getResources().getDisplayMetrics().widthPixels
                    - dp(actions, 32) : window.getAttributes().width;
            width = Math.max(1, width);
            actions.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            actions.setMinimumHeight(actions.getMeasuredHeight());
        }
        if (window != null) paintFields(window.getDecorView());
    }

    private void paintFields(View view) {
        if (view instanceof EditText) paintField((EditText) view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) paintFields(group.getChildAt(i));
        }
    }

    /**
     * A dialog's text field, underlined as Telegram's are: a thin line at rest, a thicker one in
     * the accent in focus, and the error color on a refused value. The framework theme draws its
     * cursor and selection in its own teal, so they take the accent too.
     */
    void paintField(EditText field) {
        field.setHintTextColor(summary);
        boolean invalid = field.getError() != null || EditorForm.INVALID.equals(field.getTag());
        StateListDrawable border = new StateListDrawable();
        border.addState(new int[]{android.R.attr.state_focused}, underline(invalid ? error : accent, dp(field, 2)));
        border.addState(new int[]{}, underline(invalid ? error : fieldBorder, dp(field, 1)));
        field.setBackgroundTintList(null);
        field.setBackground(border);
        field.setMinimumHeight(dp(field, 48));
        field.setPaddingRelative(0, dp(field, 10), 0, dp(field, 10));
        field.setTextColor(title);
        paintSelection(field);
    }

    /** A line [thickness] tall along the bottom of whatever it's drawn behind. */
    static LayerDrawable underline(int color, int thickness) {
        LayerDrawable line = new LayerDrawable(new Drawable[]{new ColorDrawable(color)});
        line.setLayerGravity(0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
        line.setLayerHeight(0, thickness);

        return line;
    }

    void paintSelection(EditText field) {
        field.setHighlightColor(half(accent));
        // Android 9 has no way to set the cursor or the handles from code, so they keep the teal.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) paintCursorAndHandles(field);
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private void paintCursorAndHandles(EditText field) {
        Drawable cursor = field.getTextCursorDrawable();
        if (cursor != null) {
            cursor = cursor.mutate();
            cursor.setTint(accent);
            field.setTextCursorDrawable(cursor);
        }
        Drawable handle = field.getTextSelectHandle();
        if (handle != null) {
            handle = handle.mutate();
            handle.setTint(accent);
            field.setTextSelectHandle(handle);
        }
        Drawable left = field.getTextSelectHandleLeft();
        if (left != null) {
            left = left.mutate();
            left.setTint(accent);
            field.setTextSelectHandleLeft(left);
        }
        Drawable right = field.getTextSelectHandleRight();
        if (right != null) {
            right = right.mutate();
            right.setTint(accent);
            field.setTextSelectHandleRight(right);
        }
    }

    private void paintMessages(View view) {
        if (view instanceof TextView && view.getId() == android.R.id.message) ((TextView) view).setTextColor(title);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) paintMessages(group.getChildAt(index));
        }
    }

    /** Paints a row in the screen's colours. */
    static void row(View row, Preference preference) {
        current().paintRow(row, preference);
    }

    /** Paints a section title in the screen's colours. */
    static void heading(View row) {
        current().paintHeading(row);
    }

    /** Paints both recovery actions even if the ordinary settings page failed to initialize. */
    static void recoveryAction(View row, boolean primary) {
        current().paintRecoveryAction(row, primary);
    }

    /** Paints a dialog in the screen's colours. */
    static void dialog(@Nullable AlertDialog dialog) {
        current().paint(dialog);
    }

    private static void startMargin(View view, int margin) {
        if (view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams size = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
            size.setMarginStart(margin);
            view.setLayoutParams(size);
        }
    }

    private static int dp(View view, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                view.getResources().getDisplayMetrics()));
    }

    /** A switch's track: the thumb's colour at half strength, as Material's own switch draws it. */
    static int half(int color) {
        return (color & 0x00FFFFFF) | 0x80000000;
    }
}
