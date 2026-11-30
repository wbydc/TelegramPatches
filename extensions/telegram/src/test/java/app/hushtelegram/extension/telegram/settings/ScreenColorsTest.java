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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.app.Fragment;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.hushtelegram.extension.shared.SettingsContextRule;
import app.hushtelegram.extension.shared.ui.ShimmerTitle;

/**
 * WCAG 2.2 AA and Telegram's measures for what wbydc patches draws itself: the settings screen, its
 * dialogs and its switches, in Telegram's own themes and in the screen's dark colors for a theme it
 * can't read. Text needs 4.5:1 against what it sits on, a switch 3:1 (success criteria 1.4.3 and 1.4.11).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class ScreenColorsTest {
    static final double TEXT = ScreenColors.TEXT;
    static final double NON_TEXT = ScreenColors.NON_TEXT;

    /** Telegram 13.3.1's assets/night.attheme, the keys the screen reads. */
    static final Map<String, Integer> NIGHT = theme(
            "windowBackgroundWhite", 0xFF181819, "windowBackgroundGray", 0xFF000000,
            "windowBackgroundWhiteBlackText", 0xFFFFFFFF, "windowBackgroundWhiteGrayText2", 0x6EFDFDFF,
            "windowBackgroundWhiteBlueHeader", 0xFF6CB6F8, "switchTrack", 0xFF606060, "switchTrackChecked", 0xFF459CE3,
            "divider", 0xFF000000, "actionBarDefault", 0xFF232326, "actionBarDefaultTitle", 0xFFFFFFFF,
            "actionBarDefaultIcon", 0xFFFFFFFF, "dialogBackground", 0xFF1E1E1E, "dialogButton", 0xFF64B5EF,
            "windowBackgroundWhiteInputField", 0xFF505050, "text_RedRegular", 0xFFEE686F,
            "listSelectorSDK21", 0x0DFFFFFF, "windowBackgroundWhiteGrayIcon", 0xFF7D7D7D);

    /** Telegram 13.3.1's assets/darkblue.attheme. */
    static final Map<String, Integer> DARK_BLUE = theme(
            "windowBackgroundWhite", 0xFF1D2733, "windowBackgroundGray", 0xFF151E27,
            "windowBackgroundWhiteBlackText", 0xFFFFFFFF, "windowBackgroundWhiteGrayText2", 0x6FF1FDFF,
            "windowBackgroundWhiteBlueHeader", 0xFF79C4FC, "switchTrack", 0xFF5D7484, "switchTrackChecked", 0xFF61A3D7,
            "divider", 0x95000000, "actionBarDefault", 0xFF242D39, "actionBarDefaultTitle", 0xFFFFFFFF,
            "actionBarDefaultIcon", 0xFFFFFFFF, "dialogBackground", 0xFF212D3B, "dialogButton", 0xFF64B5EF,
            "windowBackgroundWhiteInputField", 0xFF485B6F, "text_RedRegular", 0xFFEE686F,
            "listSelectorSDK21", 0x14E6F7FF, "windowBackgroundWhiteGrayIcon", 0xFF7D8B99);

    /**
     * Telegram 13.3.1's assets/day.attheme, with white rows, a light gray page and gray summaries
     * where the file leaves a key to Telegram's built-in defaults, which live in code.
     */
    static final Map<String, Integer> DAY = theme(
            "windowBackgroundWhite", 0xFFFFFFFF, "windowBackgroundGray", 0xFFF0F0F0,
            "windowBackgroundWhiteBlackText", 0xFF333333, "windowBackgroundWhiteGrayText2", 0xFF8A8A8A,
            "windowBackgroundWhiteBlueHeader", 0xFF298ACF, "switchTrack", 0xFFB0B5BA, "switchTrackChecked", 0xFF229AF0,
            "divider", 0xFFE6E6E6, "actionBarDefault", 0xFFFFFFFF, "actionBarDefaultTitle", 0xFF333333,
            "actionBarDefaultIcon", 0xFF404E56, "dialogBackground", 0xFFFFFFFF, "dialogButton", 0xFF2A90EC,
            "featuredStickers_buttonText", 0xFFFFFFFF, "windowBackgroundWhiteInputField", 0xFFDBDBDB,
            "text_RedRegular", 0xFFCF3030, "listSelectorSDK21", 0x0F000000, "windowBackgroundWhiteGrayIcon", 0xFF1A1D21);

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void restore() {
        PatchFamily.inBuildForTests = null;
    }

    private static Map<String, Integer> theme(Object... pairs) {
        Map<String, Integer> colors = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) colors.put((String) pairs[i], (Integer) pairs[i + 1]);

        return colors;
    }

    static ScreenColors palette(Map<String, Integer> theme) {
        return new ScreenColors(theme::get);
    }

    static double contrast(int one, int two) {
        return ScreenColors.contrast(one, two);
    }

    /** The color [text] takes on a disabled row. */
    private static int resting(android.content.res.ColorStateList text) {
        return text.getColorForState(new int[0], 0);
    }

    /** Every pair on the screen and in its dialogs, by where it's drawn. */
    static Map<String, int[]> pairs(ScreenColors c) {
        Map<String, int[]> text = new LinkedHashMap<>();
        text.put("row title on its row", new int[]{c.title, c.card});
        text.put("row summary on its row", new int[]{c.summary, c.card});
        text.put("section title on its row", new int[]{c.heading, c.card});
        text.put("the open tab's name on the page", new int[]{c.title, c.background});
        text.put("another tab's name, and a note, on the page", new int[]{c.pageText, c.background});
        text.put("search hint and a row's ? mark on the row", new int[]{c.hint, c.card});
        text.put("field hint on the dialog", new int[]{c.hint, c.dialog});
        text.put("the red ! and its line on the row", new int[]{c.danger, c.card});
        text.put("support link on the page", new int[]{c.heading, c.background});
        text.put("title bar's title on the bar", new int[]{c.actionBarTitle, c.actionBar});
        text.put("dialog title and message on the dialog", new int[]{c.title, c.dialog});
        text.put("dialog detail on the dialog", new int[]{c.summary, c.dialog});
        text.put("primary action text on its fill", new int[]{c.onAccent, c.actionFill});
        text.put("dialog button on the dialog", new int[]{c.secondaryActionText(), c.dialog});
        text.put("secondary recovery action on the page", new int[]{c.secondaryActionText(), c.background});
        text.put("a refused field's reason on the dialog", new int[]{c.error, c.dialog});
        // WCAG lets disabled text off, but a row out of reach during a run says why, so it's read.
        text.put("a resting row's title on its row", new int[]{resting(c.titleWhenDisabled()), c.card});
        text.put("a resting row's line on its row", new int[]{resting(c.summaryWhenDisabled()), c.card});
        text.put("a button out of reach, on the dialog", new int[]{c.disabled, c.dialog});
        return text;
    }

    static Map<String, int[]> controls(ScreenColors c) {
        Map<String, int[]> parts = new LinkedHashMap<>();
        parts.put("switch on, against its row", new int[]{c.accent, c.card});
        parts.put("switch off, against its row", new int[]{c.switchOff, c.card});
        // The knob's dot shows where the switch is, so it needs 3:1 against the track ringing it.
        parts.put("switch's dot, against its track", new int[]{c.offThumb(), c.switchOff});
        parts.put("row icon, against its row", new int[]{c.icon, c.card});
        parts.put("back arrow, against the bar", new int[]{c.actionBarIcon, c.actionBar});
        parts.put("chevron of a row a tap opens something from, against its row", new int[]{c.summary, c.card});
        parts.put("text field's line, against the dialog", new int[]{c.fieldBorder, c.dialog});
        parts.put("a refused field's line, against the dialog", new int[]{c.error, c.dialog});
        parts.put("checked choice's radio, against the dialog", new int[]{c.accent, c.dialog});
        return parts;
    }

    /** Fails naming the pair when a ratio is under what it needs. */
    static void assertMeets(String palette, Map<String, int[]> pairs, double needed) {
        for (Map.Entry<String, int[]> pair : pairs.entrySet()) {
            double ratio = contrast(pair.getValue()[0], pair.getValue()[1]);
            if (ratio < needed) {
                fail(String.format(java.util.Locale.ROOT, "%s: %s is %.2f:1, under %.1f:1 (#%08X on #%08X)",
                        palette, pair.getKey(), ratio, needed, pair.getValue()[0], pair.getValue()[1]));
            }
        }
    }

    /** Telegram's Day, Night and Dark Blue themes, and the screen's own colors, all read at AA. */
    @Test
    public void everyThemeMeetsAa() {
        Map<String, ScreenColors> palettes = new LinkedHashMap<>();
        palettes.put("Day", palette(DAY));
        palettes.put("Night", palette(NIGHT));
        palettes.put("Dark Blue", palette(DARK_BLUE));
        palettes.put("own colors", palette(new LinkedHashMap<>()));

        for (Map.Entry<String, ScreenColors> palette : palettes.entrySet()) {
            assertMeets(palette.getKey(), pairs(palette.getValue()), TEXT);
            assertMeets(palette.getKey(), controls(palette.getValue()), NON_TEXT);
        }
    }

    /** Telegram's Day theme gives a light screen on the light framework theme, Night a dark one on the dark. */
    @Test
    public void aLightThemeGivesALightScreenAndADarkOneADarkScreen() {
        ScreenColors day = palette(DAY);
        ScreenColors night = palette(NIGHT);

        assertEquals(Arrays.asList(false, android.R.style.Theme_Material_Light_NoActionBar, Color.WHITE, 0xFFF0F0F0, Color.WHITE),
                Arrays.asList(day.dark, day.theme, day.card, day.background, day.actionBar));
        assertEquals(Arrays.asList(true, android.R.style.Theme_Material_NoActionBar, 0xFF181819, Color.BLACK, 0xFF232326),
                Arrays.asList(night.dark, night.theme, night.card, night.background, night.actionBar));
    }

    /** A theme's colors go on as they are where they read: Night's header blue, switch and title. */
    @Test
    public void aThemeColorThatReadsIsKeptAsItIs() {
        ScreenColors night = palette(NIGHT);

        assertEquals(Arrays.asList(0xFF6CB6F8, 0xFF459CE3, Color.WHITE, Color.WHITE),
                Arrays.asList(night.heading, night.accent, night.title, night.actionBarTitle));
    }

    /** Dark Blue's divider is translucent black: it goes on laid over the row it's drawn on, as Telegram shows it. */
    @Test
    public void aTranslucentThemeColorIsLaidOverWhatItsDrawnOn() {
        int blueDivider = palette(DARK_BLUE).outline;

        assertEquals(ScreenColors.opaque(0x95000000, 0xFF1D2733), blueDivider);
        assertEquals(255, Color.alpha(blueDivider));
    }

    /**
     * Day's summary gray, #8A8A8A, reads at 3.45:1 on white. It's moved toward black just far
     * enough to make 4.5:1, so it stays a gray rather than becoming the title's near black.
     */
    @Test
    public void aThemeColorTooFaintIsMovedJustFarEnoughToRead() {
        int moved = palette(DAY).summary;

        assertTrue(contrast(0xFF8A8A8A, Color.WHITE) < TEXT);
        assertTrue(contrast(moved, Color.WHITE) >= TEXT);
        assertTrue("it went too far: " + Integer.toHexString(moved), contrast(moved, Color.WHITE) < 5.0);
        assertTrue("it's still a gray", Color.red(moved) == Color.green(moved) && Color.green(moved) == Color.blue(moved));
    }

    /** A theme Telegram can't answer, or one that throws, leaves the screen its own dark colors. */
    @Test
    public void anUnreadableThemeLeavesTheScreenItsOwnColors() {
        ScreenColors missing = palette(new LinkedHashMap<>());
        ScreenColors throwing = new ScreenColors(key -> { throw new IllegalStateException(key); });

        for (ScreenColors own : new ScreenColors[]{missing, throwing}) {
            assertEquals(Arrays.asList(Color.BLACK, 0xFF0A111C, 0xFFEEF6FC, 0xFF2AABEE, true),
                    Arrays.asList(own.background, own.card, own.title, own.accent, own.dark));
        }
        assertEquals("unpatched, the stubs answer nothing and the screen keeps its own colors",
                Color.BLACK, ScreenColors.refresh().background);
    }

    /**
     * The negative control: a low-contrast pair has to fail the same check. Grey 40% on grey 50%
     * is legible to nobody.
     */
    @Test
    public void aLowContrastPairFails() {
        Map<String, int[]> weak = new LinkedHashMap<>();
        weak.put("#666666 on #808080", new int[]{0xFF666666, 0xFF808080});
        try {
            assertMeets("control", weak, TEXT);
        } catch (AssertionError expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("#666666 on #808080"));
            // A pair that clears 3:1 and not 4.5:1 passes as a control and fails as text.
            Map<String, int[]> between = new LinkedHashMap<>();
            between.put("#808080 on white", new int[]{0xFF808080, Color.WHITE});
            assertMeets("control", between, NON_TEXT);
            try {
                assertMeets("control", between, TEXT);
            } catch (AssertionError alsoExpected) {
                return;
            }
            fail("#808080 on white passed as text at " + contrast(0xFF808080, Color.WHITE));
        }
        fail("a pair at " + contrast(0xFF666666, 0xFF808080) + ":1 passed");
    }

    /**
     * Unpatched, the screen is drawn in its own colors on the dark Material theme: the page behind
     * the rows, titles and summaries that read on the rows, and switches in the accent.
     */
    @Test
    public void theScreenAndEveryRowTakeThePalettesColours() {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        ScreenColors colors = ScreenColors.refresh();
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            SettingsDialog dialog = show(controller.get());
            int page = ((ColorDrawable) dialog.getView().getBackground()).getColor();

            int titles = 0;
            int switches = 0;
            for (View row : rows(dialog)) {
                TextView title = row.findViewById(android.R.id.title);
                if (title == null) continue;
                int drawn = title.getCurrentTextColor();
                assertTrue("\"" + title.getText() + "\" is " + Integer.toHexString(drawn),
                        drawn == colors.title || drawn == colors.heading || drawn == colors.summary
                                || drawn == resting(colors.titleWhenDisabled()));
                titles++;
                TextView summary = row.findViewById(android.R.id.summary);
                if (summary != null && summary.getVisibility() == View.VISIBLE) {
                    assertEquals(summary.isEnabled() ? colors.summary : resting(colors.summaryWhenDisabled()), summary.getCurrentTextColor());
                }
                View widget = row.findViewById(android.R.id.switch_widget);
                if (widget instanceof Switch) {
                    assertEquals(colors.accent, trackColor((Switch) widget, android.R.attr.state_enabled, android.R.attr.state_checked));
                    assertEquals(colors.switchOff, trackColor((Switch) widget, android.R.attr.state_enabled));
                    switches++;
                }
            }

            assertEquals(android.R.style.Theme_Material_NoActionBar, colors.theme);
            assertEquals(colors.background, page);
            assertTrue("only " + titles + " row titles were painted", titles > 10);
            // Hide ads, the two privacy switches, the release check, Pause and Debug logging.
            assertTrue("only " + switches + " switches were painted", switches >= 6);
        }
    }

    /** The color a switch's track takes in [state]. */
    private static int trackColor(Switch toggle, int... state) {
        android.graphics.drawable.InsetDrawable inset = (android.graphics.drawable.InsetDrawable) toggle.getTrackDrawable();
        android.graphics.drawable.GradientDrawable bar = (android.graphics.drawable.GradientDrawable) inset.getDrawable();

        return bar.getColor().getColorForState(state, 0);
    }

    /**
     * The filled primary action keeps the framework button's own insets, 4dp at the sides and 6dp
     * above and below, like every Material button. The fill used to take the button's whole
     * bounds, which left it about 3dp from the dialog's bottom edge against 11dp at the side.
     */
    @Test
    public void theFilledDialogActionKeepsItsInsets() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(controller.get())
                    .setTitle("Import settings").setPositiveButton("Import", null).setNegativeButton("Cancel", null).create();
            dialog.show();
            try {
                ScreenColors.current().paint(dialog);
                for (int which : new int[]{android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEGATIVE}) {
                    Button button = dialog.getButton(which);
                    RippleDrawable background = (RippleDrawable) button.getBackground();
                    float density = button.getResources().getDisplayMetrics().density;
                    assertEquals(Math.round(4 * density), background.getLayerInsetStart(0));
                    assertEquals(Math.round(6 * density), background.getLayerInsetTop(0));
                    assertEquals(Math.round(4 * density), background.getLayerInsetEnd(0));
                    assertEquals(Math.round(6 * density), background.getLayerInsetBottom(0));
                }
            } finally {
                dialog.dismiss();
            }
        }
    }

    /**
     * A painted dialog's panel keeps its corners and fill with no outline, as the settings template
     * draws every dialog and as HushTelegram's own dialogs already were. The device pass found a
     * 1dp outline round the add-service and assistant dialogs that no other dialog had.
     */
    @Test
    public void aPaintedDialogsPanelHasNoOutline() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(controller.get())
                    .setTitle("Add a service").setPositiveButton("Save", null).setNegativeButton("Cancel", null).create();
            dialog.show();
            try {
                ScreenColors.current().paint(dialog);
                android.graphics.drawable.GradientDrawable panel =
                        (android.graphics.drawable.GradientDrawable) org.robolectric.Shadows.shadowOf(dialog.getWindow())
                                .getBackgroundDrawable();
                assertEquals(ScreenColors.current().dialog, panel.getColor().getDefaultColor());
                float density = controller.get().getResources().getDisplayMetrics().density;
                assertEquals(ScreenColors.DIALOG_RADIUS * density, panel.getCornerRadius(), 1f);
                assertEquals("the panel draws an outline", 0,
                        org.robolectric.Shadows.shadowOf(panel).getStrokeWidth());
            } finally {
                dialog.dismiss();
            }
        }
    }

    /**
     * The recovery page's title and message are centred, and so is the space they're centred in.
     * Wrapping its own text, the message sat at the start while the title, wide enough to fill the
     * row, looked centred.
     */
    @Test
    public void theRecoveryMessageIsCentredAcrossTheRow() {
        android.widget.RelativeLayout row = new android.widget.RelativeLayout(RuntimeEnvironment.getApplication());
        TextView title = new TextView(row.getContext());
        title.setId(android.R.id.title);
        TextView summary = new TextView(row.getContext());
        summary.setId(android.R.id.summary);
        row.addView(title, new android.widget.RelativeLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(summary, new android.widget.RelativeLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        ScreenColors.recoveryMessage(row);
        for (TextView text : new TextView[]{title, summary}) {
            assertEquals(android.view.ViewGroup.LayoutParams.MATCH_PARENT, text.getLayoutParams().width);
            assertEquals(android.view.Gravity.CENTER, text.getGravity() & android.view.Gravity.CENTER);
        }
        assertTrue("the recovery title wears Telegram's blues", ShimmerTitle.wears(title));
        assertTrue("the message keeps its own colour", !ShimmerTitle.wears(summary));
    }

    /** A painted dialog's title is plain, in the theme's title color, as Telegram's dialogs are. */
    @Test
    public void aDialogsTitleTakesTheThemesTitleColor() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(controller.get())
                    .setTitle("Reset all settings?").setPositiveButton("Reset", null).create();
            dialog.show();
            try {
                ScreenColors.current().paint(dialog);
                int titleId = dialog.getContext().getResources().getIdentifier("alertTitle", "id", "android");
                TextView title = dialog.findViewById(titleId);
                assertNotNull(title);
                assertEquals(Arrays.asList(false, ScreenColors.current().title),
                        Arrays.asList(ShimmerTitle.wears(title), title.getCurrentTextColor()));
            } finally {
                dialog.dismiss();
            }
        }
    }

    /**
     * From 2x text Samsung builds a switch row from tw_preference_switch_large, which puts a 16dp
     * end padding on the icon itself and leaves out the -4dp start margin preference_material gives
     * the icon's frame, which it nests in a line of its own. On an S25 the padding squeezed the
     * glyph to a third of its box and the text started 11px right of its neighbors'. Painted, both
     * shapes draw Telegram's full 24dp glyph and start their text at the same place.
     */
    @Test
    public void samsungsLargeTextSwitchRowKeepsItsIconAndTextEdge() {
        android.content.Context context = RuntimeEnvironment.getApplication();
        android.preference.Preference preference = new android.preference.Preference(context);
        preference.setTitle("Hide ads");
        preference.setIcon(new ColorDrawable(Color.WHITE));
        int dp = Math.round(context.getResources().getDisplayMetrics().density);
        int[] textStart = new int[2];
        for (int shape = 0; shape < 2; shape++) {
            boolean samsungLarge = shape == 1;
            android.widget.LinearLayout row = new android.widget.LinearLayout(context);
            row.setOrientation(samsungLarge ? android.widget.LinearLayout.VERTICAL : android.widget.LinearLayout.HORIZONTAL);
            android.widget.LinearLayout line = samsungLarge ? new android.widget.LinearLayout(context) : row;
            android.widget.LinearLayout frame = new android.widget.LinearLayout(context);
            frame.setId(android.R.id.icon_frame);
            android.widget.ImageView icon = new android.widget.ImageView(context);
            icon.setId(android.R.id.icon);
            icon.setImageDrawable(preference.getIcon());
            android.widget.LinearLayout.LayoutParams frameSize = new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            if (samsungLarge) {
                icon.setPaddingRelative(0, 0, 16 * dp, 0);
            } else {
                frameSize.setMarginStart(-4 * dp);
                frame.setMinimumWidth(60 * dp);
                frame.setPaddingRelative(0, 4 * dp, 12 * dp, 4 * dp);
            }
            frame.addView(icon);
            line.addView(frame, frameSize);
            android.widget.RelativeLayout text = new android.widget.RelativeLayout(context);
            TextView title = new TextView(context);
            title.setId(android.R.id.title);
            title.setText(preference.getTitle());
            text.addView(title);
            line.addView(text, new android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (samsungLarge) {
                row.addView(line);
                Switch toggle = new Switch(context);
                toggle.setId(android.R.id.switch_widget);
                row.addView(toggle);
            }

            ScreenColors.current().paintRow(row, preference);
            row.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            row.layout(0, 0, 1080, row.getMeasuredHeight());

            String which = samsungLarge ? "the large-text row" : "the standard row";
            assertEquals(which + " pads its icon", 0, icon.getPaddingStart() + icon.getPaddingEnd()
                    + icon.getPaddingTop() + icon.getPaddingBottom());
            assertEquals(which + "'s glyph", 24 * dp, icon.getWidth());
            assertTrue(which + " moves its icon past the edge of the line that clips it", frame.getLeft() >= 0);
            int x = 0;
            for (View at = title; at != row; at = (View) at.getParent()) x += at.getLeft();
            textStart[shape] = x;
        }
        assertEquals("the large-text row's text starts somewhere else", textStart[0], textStart[1]);
    }

    /**
     * Rows are Telegram's cells: text 21 dp from the edge, a thin line under a row from where its
     * text starts (past the icon's 50 dp column when it has one), no line under a group's last row
     * but the page's 12 dp gray band, and 50 dp, or 64 dp with a summary, to tap at the least.
     */
    @Test
    public void rowsAreDrawnAsTelegramsSettingsCells() {
        android.content.Context context = RuntimeEnvironment.getApplication();
        int dp = Math.round(context.getResources().getDisplayMetrics().density);
        android.preference.Preference preference = new android.preference.Preference(context);
        preference.setTitle("Hide ads");
        preference.setSummary("Removes sponsored messages.");
        View row = new android.widget.LinearLayout(context);
        ScreenColors colors = ScreenColors.current();

        colors.paintSurface(row, preference, true, false);
        ScreenColors.Divider inside = divider(row);
        inside.setBounds(0, 0, 1080, 200);
        int insideStart = row.getPaddingStart();
        int insideHeight = row.getMinimumHeight();
        preference.setIcon(new ColorDrawable(Color.WHITE));
        colors.paintSurface(row, preference, false, false);
        int iconedStart = divider(row).start;
        colors.paintSurface(row, preference, false, true);
        ScreenColors.Divider underLast = divider(row);
        int lastBottom = row.getPaddingBottom();

        assertEquals(colors.outline, inside.color);
        assertEquals(new android.graphics.Rect(21 * dp, 200 - 1, 1080, 200), inside.line());
        assertEquals(21 * dp, insideStart);
        assertEquals(64 * dp, insideHeight);
        assertEquals("the line starts at the text past the icon", 71 * dp, iconedStart);
        assertNull("a group's last row has a line under it", underLast);
        assertEquals("the gray band under a group", 12 * dp + 12 * dp, lastBottom);
    }

    /** A section title is Telegram's header: the header color on the row, 15 sp, at the rows' 21 dp. */
    @Test
    public void aSectionTitleIsTelegramsHeader() {
        android.content.Context context = RuntimeEnvironment.getApplication();
        int dp = Math.round(context.getResources().getDisplayMetrics().density);
        android.widget.LinearLayout heading = new android.widget.LinearLayout(context);
        TextView title = new TextView(context);
        title.setId(android.R.id.title);
        heading.addView(title);
        ScreenColors colors = ScreenColors.current();

        colors.paintHeading(heading);

        assertEquals(Arrays.asList(colors.heading, colors.card, 21 * dp),
                Arrays.asList(title.getCurrentTextColor(), ((ColorDrawable) heading.getBackground()).getColor(), heading.getPaddingStart()));
    }

    /** A dialog's choices are plain rows with Telegram's ripple, no card behind them. */
    @Test
    public void aDialogsChoicesArePlainRows() {
        android.content.Context context = RuntimeEnvironment.getApplication();
        int dp = Math.round(context.getResources().getDisplayMetrics().density);
        ScreenColors colors = ScreenColors.current();
        ChoiceCards choices = new ChoiceCards(colors, new CharSequence[]{"Quiet", "Privacy"}, new CharSequence[]{"a", "b"});

        View first = choices.getView(0, null, new android.widget.ListView(context));

        RippleDrawable background = (RippleDrawable) first.getBackground();
        assertEquals(Arrays.asList(0, 24 * dp), Arrays.asList(background.getNumberOfLayers() - 1, first.getPaddingStart()));
    }

    /** The line under a row, or null when its background has none. */
    private static ScreenColors.Divider divider(View row) {
        android.graphics.drawable.Drawable background = row.getBackground();
        if (background instanceof RippleDrawable) background = ((RippleDrawable) background).getDrawable(0);
        if (!(background instanceof android.graphics.drawable.LayerDrawable)) return null;
        android.graphics.drawable.Drawable line = ((android.graphics.drawable.LayerDrawable) background).getDrawable(1);
        return line instanceof ScreenColors.Divider ? (ScreenColors.Divider) line : null;
    }

    private static SettingsDialog show(Activity activity) {
        SettingsDialog dialog = new SettingsDialog();
        dialog.show(activity.getFragmentManager(), "hushtelegram_settings");
        activity.getFragmentManager().executePendingTransactions();
        ShadowLooper.idleMainLooper();
        Fragment page = dialog.getChildFragmentManager().findFragmentById(SettingsDialog.CONTAINER_ID);
        assertTrue("no preference page", page instanceof HushTelegramPreferenceFragment);
        return dialog;
    }

    /** Every row the list draws, laid out tall enough that none is left off. */
    private static List<View> rows(SettingsDialog dialog) {
        ListView list = dialog.getView().findViewById(android.R.id.list);
        assertNotNull("no list in the dialog", list);
        HushTelegramPreferenceFragment page = (HushTelegramPreferenceFragment) dialog.getChildFragmentManager()
                .findFragmentById(SettingsDialog.CONTAINER_ID);
        // Verify every preference row independently of the category shell.
        list.setAdapter(page.getPreferenceScreen().getRootAdapter());
        list.setOnItemClickListener(page.getPreferenceScreen());
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(40000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 40000);
        List<View> rows = new ArrayList<>();
        for (int index = 0; index < list.getChildCount(); index++) rows.add(list.getChildAt(index));
        return rows;
    }

    /**
     * A dialog's text field takes the accent for its cursor and handles where Android lets code set
     * them, from Android 10 on. Android 9 has no such call, so painting a field there must not
     * reach for one.
     */
    @Test
    @Config(sdk = 28)
    public void aTextFieldIsPaintedOnAndroid9WithoutTheCursorCalls() {
        android.widget.EditText field = new android.widget.EditText(org.robolectric.RuntimeEnvironment.getApplication());
        ScreenColors.current().paintField(field);
        assertEquals(ScreenColors.current().title, field.getCurrentTextColor());
    }
}
