package io.github.rhythmcache.sblyrics;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Resources;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Injects a marquee TextView into the status bar start side and keeps it in sync with the clock.
 *
 * <p>Hook targets:</p>
 * <ul>
 *   <li>{@code HomeStatusBarViewBinderImpl#bind(PhoneStatusBarView, HomeStatusBarViewModel,
 *       Function1, Function1)} - injection point.</li>
 *   <li>{@code HomeStatusBarViewBinderImpl#access$adjustVisibility(HomeStatusBarViewBinderImpl,
 *       View, VisibilityModel)} - lets the lyrics mirror the clock's visibility state.</li>
 *   <li>{@code com.android.systemui.statusbar.policy.Clock#onDarkChanged(ArrayList, float, int)}
 *       - copies the clock tint onto the lyrics.</li>
 * </ul>
 */
public final class StatusBarHooks {

    private static final String LOG = "SBLyrics: ";
    private static final String SYSTEMUI_PKG = "com.android.systemui";

    private static final String BINDER_CLASS =
            "com.android.systemui.statusbar.pipeline.shared.ui.binder.HomeStatusBarViewBinderImpl";
    private static final String BINDER_METHOD = "bind";
    private static final String ADJUST_METHOD = "access$adjustVisibility";
    private static final String BAR_CLASS = "com.android.systemui.statusbar.phone.PhoneStatusBarView";
    private static final String VM_CLASS =
            "com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.HomeStatusBarViewModel";
    private static final String FUNCTION1_CLASS = "kotlin.jvm.functions.Function1";

    private static final String CLOCK_POLICY_CLASS = "com.android.systemui.statusbar.policy.Clock";
    private static final String ON_DARK_CHANGED = "onDarkChanged";

    private static final String ACTION_SET = "io.github.rhythmcache.sblyrics.SET";

    private static final String ID_CLOCK = "clock";
    private static final String ID_START_SIDE_EXCEPT_HEADS_UP = "status_bar_start_side_except_heads_up";
    private static final String ID_START_SIDE_CONTAINER = "status_bar_start_side_container";
    private static final String ID_START_SIDE_CONTENT = "status_bar_start_side_content";
    private static final String ID_CONTENTS = "status_bar_contents";
    private static final String ID_CUTOUT_SPACE = "cutout_space_view";
    private static final String ID_NOTIF_ICON_AREA = "notification_icon_area";

    /** Set the status_bar_contents start padding 6dp tighter. Off by default. */
    private static final boolean TRIM_BAR_PADDING = false;
    private static final int TRIM_DP = 6;

    private static final Set<View> trimmedPaddingViews =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
    private static final WeakHashMap<View, WidthUpdater> widthUpdaters = new WeakHashMap<>();

    private static final String INJECT_TAG = "SBLyrics.injectedView";
    private static final String ICON_TAG = "SBLyrics.iconView";
    private static final String TEXT_TAG = "SBLyrics.textView";
    private static final String TEST_TEXT = "SBLyrics test: this is a deliberately very long lyric line "
            + "meant to scroll across the status bar so we can verify marquee behaviour "
            + "1 2 3 4 5 6 7 8 9 10";

    private static volatile boolean tintHookActive = false;
    private static volatile boolean receiverRegistered = false;
    private static BroadcastReceiver testReceiver;

    private StatusBarHooks() {
    }

    public static void install(ClassLoader cl) {
        log("install(): sdk=" + Build.VERSION.SDK_INT + ", classLoader=" + cl
                + ", hideNotifIcons=" + LyricsState.getSettings().hideNotifIcons);

        Class<?> binder;
        try {
            binder = XposedHelpers.findClass(BINDER_CLASS, cl);
        } catch (Throwable t) {
            log("target class NOT FOUND: " + BINDER_CLASS + " (" + t + ")");
            log("check the class name against the SystemUI build you are running");
            return;
        }
        log("target class found: " + binder.getName());

        installBindHook(binder);
        installVisibilityHook(binder);
        installTintHook(cl);
    }

    // ------------------------------------------------------------------ H1: bind / injection

    private static void installBindHook(Class<?> binder) {
        try {
            XposedHelpers.findAndHookMethod(
                    binder,
                    BINDER_METHOD,
                    BAR_CLASS,
                    VM_CLASS,
                    FUNCTION1_CLASS,
                    FUNCTION1_CLASS,
                    new BindHook());
            log("hooked " + BINDER_CLASS + "#" + BINDER_METHOD
                    + "(PhoneStatusBarView, HomeStatusBarViewModel, Function1, Function1)");
            return;
        } catch (Throwable t) {
            log("exact hook FAILED: " + t);
            log("missing member: " + BINDER_CLASS + "#" + BINDER_METHOD
                    + " with the expected 4 parameters");
            dumpMethodsOfInterest(binder);
        }

        // Fallback: hook every method called "bind" and let the hook verify the arguments.
        try {
            int count = XposedBridge.hookAllMethods(binder, BINDER_METHOD, new BindHook()).size();
            log("fallback: hookAllMethods(bind) installed on " + count + " method(s)");
        } catch (Throwable t) {
            log("fallback hookAllMethods(bind) failed: " + t);
        }
    }

    private static void dumpMethodsOfInterest(Class<?> clazz) {
        try {
            Method[] methods = clazz.getDeclaredMethods();
            log("declared methods on " + clazz.getName() + ": " + methods.length);
            int names = 0;
            for (Method m : methods) {
                String name = m.getName();
                if (name.toLowerCase().contains("bind")) {
                    names++;
                    log("  candidate: " + signatureOf(m));
                }
            }
            if (names == 0) {
                log("  no method name contains \"bind\"; listing all declared method names:");
                for (Method m : methods) {
                    log("  " + m.getName());
                }
            }
        } catch (Throwable t) {
            log("dumpMethodsOfInterest failed: " + t);
        }
    }

    private static void dumpDeclaredMethods(Class<?> clazz) {
        try {
            Method[] methods = clazz.getDeclaredMethods();
            log("declared methods on " + clazz.getName() + ": " + methods.length);
            for (Method m : methods) {
                log("  " + signatureOf(m));
            }
        } catch (Throwable t) {
            log("dumpDeclaredMethods failed: " + t);
        }
    }

    private static String signatureOf(Method m) {
        StringBuilder sb = new StringBuilder();
        sb.append(m.getName()).append('(');
        Class<?>[] params = m.getParameterTypes();
        for (int i = 0; i < params.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(params[i].getName());
        }
        sb.append(") : ").append(m.getReturnType().getName());
        return sb.toString();
    }

    private static final class BindHook extends XC_MethodHook {
        @Override
        protected void afterHookedMethod(MethodHookParam param) {
            try {
                Object[] args = param.args;
                if (args == null || args.length != 4) {
                    log("bind: unexpected argument count " + (args == null ? -1 : args.length));
                    return;
                }
                Object arg0 = args[0];
                if (!(arg0 instanceof View)) {
                    log("bind: arg0 is not a View: " + typeOf(arg0));
                    return;
                }
                View bar = (View) arg0;
                log("bind: bar=" + bar.getClass().getName());
                inject(bar);
            } catch (Throwable t) {
                log("bind afterHookedMethod failed: " + t);
                log(t);
            }
        }
    }

    private static void inject(View bar) {
        Context context = bar.getContext();
        if (context == null) {
            log("inject: bar has no context");
            return;
        }
        Resources res = context.getResources();

        int clockId = res.getIdentifier(ID_CLOCK, "id", SYSTEMUI_PKG);
        int startSideId = res.getIdentifier(ID_START_SIDE_EXCEPT_HEADS_UP, "id", SYSTEMUI_PKG);
        int containerId = res.getIdentifier(ID_START_SIDE_CONTAINER, "id", SYSTEMUI_PKG);
        log("ids: clock=" + hex(clockId) + ", except_heads_up=" + hex(startSideId)
                + ", start_side_container=" + hex(containerId)
                + ", sdk=" + Build.VERSION.SDK_INT);
        if (clockId == 0 || startSideId == 0) {
            log("inject: id lookup failed, aborting");
            return;
        }

        // Look the clock up inside the bar, never globally.
        View clock = bar.findViewById(clockId);
        log("clock found: " + (clock != null)
                + (clock == null ? "" : " (" + clock.getClass().getName() + ")"));
        if (clock == null) {
            log("inject: clock not found below " + bar.getClass().getName() + ", aborting");
            return;
        }
        LyricsState.registerBar(bar);

        Context clockContext = clock.getContext() != null ? clock.getContext() : context;
        Context appCtx = clockContext.getApplicationContext();
        Context safeCtx = appCtx != null ? appCtx : clockContext;
        registerTestReceiver(safeCtx);
        SettingsClient.init(safeCtx);
        MediaHooks.checkActiveSessions(safeCtx);

        View startSideView = bar.findViewById(startSideId);
        if (!(startSideView instanceof ViewGroup)) {
            log("inject: start side is " + typeOf(startSideView) + ", aborting");
            return;
        }
        ViewGroup startSide = (ViewGroup) startSideView;
        log("start side: " + startSide.getClass().getName());

        View notifArea = null;
        int notifId = res.getIdentifier(ID_NOTIF_ICON_AREA, "id", SYSTEMUI_PKG);
        if (notifId != 0) {
            notifArea = bar.findViewById(notifId);
        }

        View container = containerId == 0 ? null : bar.findViewById(containerId);

        View existing = startSide.findViewWithTag(INJECT_TAG);
        if (existing == null) existing = bar.findViewWithTag(INJECT_TAG);
        if (existing != null) {
            TextView existingText = existing instanceof TextView
                    ? (TextView) existing
                    : (TextView) existing.findViewWithTag(TEXT_TAG);
            ImageView existingIcon = existing.findViewWithTag(ICON_TAG);
            if (existingText != null
                    && (LyricsState.getLyrics() != existingText || LyricsState.getClock() != clock)) {
                Runnable refresh = installWidthTracking(
                        container, clock, existing, existingIcon, existingText);
                LyricsState.register(existing, existingIcon, existingText, clock, notifArea, refresh);
                LyricsState.reapplyCurrent();
                log("already injected (tag=" + INJECT_TAG + "), refreshed references");
            } else {
                log("already injected (tag=" + INJECT_TAG + "), skipping view creation");
            }
            return;
        }

        int childrenBefore = startSide.getChildCount();

        LinearLayout lyricsGroup = new LinearLayout(context);
        lyricsGroup.setOrientation(LinearLayout.HORIZONTAL);
        lyricsGroup.setGravity(Gravity.CENTER_VERTICAL);
        lyricsGroup.setClickable(false);
        lyricsGroup.setFocusable(false);
        lyricsGroup.setVisibility(View.GONE);
        lyricsGroup.setTag(INJECT_TAG);

        int iconSizePx = dp(context, 14);
        int iconGapPx = dp(context, 3);
        ImageView iconView = new ImageView(context);
        iconView.setImageDrawable(new MusicNoteDrawable(iconSizePx));
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconView.setClickable(false);
        iconView.setFocusable(false);
        iconView.setTag(ICON_TAG);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSizePx, iconSizePx);
        iconLp.setMarginEnd(iconGapPx);
        lyricsGroup.addView(iconView, iconLp);

        TextView view = new TextView(context);
        view.setText("");
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        view.setMarqueeRepeatLimit(-1);
        view.setSelected(true);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setClickable(false);
        view.setFocusable(false);
        view.setTag(TEXT_TAG);

        // No padding; the marquee should use the full available width.
        view.setPadding(0, 0, 0, 0);
        // View fading edges are symmetric and driven by scrollX, which the marquee does not
        // change (it translates the canvas), so they would never show. Disabled per design.
        view.setHorizontalFadingEdgeEnabled(false);

        if (clock instanceof TextView) {
            view.setTextColor(((TextView) clock).getCurrentTextColor());
        } else {
            log("clock is not a TextView, leaving default text color");
        }

        lyricsGroup.addView(view, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int index = startSide.indexOfChild(clock);
        if (index < 0) {
            log("clock is not a direct child of the start side, appending instead");
            index = childrenBefore - 1;
        }

        ViewGroup.LayoutParams lp;
        if (startSide instanceof LinearLayout) {
            lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        } else {
            lp = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }

        startSide.addView(lyricsGroup, index + 1, lp);

        log("notification_icon_area: " + (notifId == 0 ? "id not found"
                : (notifArea == null ? "view not found" : notifArea.getClass().getName())));

        if (!tintHookActive) {
            installPreDrawColorFallback(clock);
        }

        log("start side container: " + (containerId == 0 ? "id not found"
                : (container == null ? "view not found" : container.getClass().getName())));
        Runnable widthRefresh = installWidthTracking(container, clock, lyricsGroup, iconView, view);
        LyricsState.register(lyricsGroup, iconView, view, clock, notifArea, widthRefresh);

        if (TRIM_BAR_PADDING) {
            trimBarPadding(bar, res, context);
        }

        log("injected at index " + (index + 1) + ", children " + childrenBefore
                + " -> " + startSide.getChildCount()
                + ", padding=0dp, fadingEdge=off, maxWidth=tracked from "
                + ID_START_SIDE_CONTAINER);
        log("marquee: singleLine=true, ellipsize=MARQUEE, repeat=-1, selected=true, textLength="
                + TEST_TEXT.length());

        if (LyricsState.hasInitialized()) {
            LyricsState.reapplyCurrent();
            log("re-injected after bar inflation; reapplied current state");
        } else {
            log("initial state: waiting for media or " + ACTION_SET + " broadcast");
        }
    }

    // ------------------------------------------------------------------ width tracking

    private static Runnable installWidthTracking(
            View container, View clock, View lyricsGroup, ImageView icon, TextView lyrics) {
        if (container == null) {
            LyricsSettings s = LyricsState.getSettings();
            float pct = s.isPercentWidth() ? (s.widthPercent / 100f) : 0.45f;
            int fallback = Math.max(1, Math.round(lyrics.getResources().getDisplayMetrics().widthPixels * pct));
            lyrics.setMaxWidth(fallback);
            log("width: " + ID_START_SIDE_CONTAINER + " not found, fallback maxWidth="
                    + fallback + "px (" + Math.round(pct * 100) + "% of screen)");
            return null;
        }
        WidthUpdater prev = widthUpdaters.get(container);
        if (prev != null) {
            container.removeOnLayoutChangeListener(prev);
        }
        final WidthUpdater updater = new WidthUpdater(container, clock, lyricsGroup, icon, lyrics);
        widthUpdaters.put(container, updater);
        container.addOnLayoutChangeListener(updater);
        lyrics.post(new Runnable() {
            @Override
            public void run() {
                try {
                    updater.apply("post-injection");
                } catch (Throwable t) {
                    log("width: initial pass failed: " + t);
                }
            }
        });
        return new Runnable() {
            @Override
            public void run() {
                updater.apply("settings");
            }
        };
    }

    private static final class WidthUpdater implements View.OnLayoutChangeListener {
        private final WeakReference<View> containerRef;
        private final WeakReference<View> clockRef;
        private final WeakReference<View> groupRef;
        private final WeakReference<ImageView> iconRef;
        private final WeakReference<TextView> lyricsRef;
        private int lastApplied = -1;

        WidthUpdater(View container, View clock, View group, ImageView icon, TextView lyrics) {
            this.containerRef = new WeakReference<>(container);
            this.clockRef = new WeakReference<>(clock);
            this.groupRef = new WeakReference<>(group);
            this.iconRef = new WeakReference<>(icon);
            this.lyricsRef = new WeakReference<>(lyrics);
        }

        @Override
        public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                   int oldLeft, int oldTop, int oldRight, int oldBottom) {
            try {
                apply("layout change");
            } catch (Throwable t) {
                log("width: layout-change pass failed: " + t);
            }
        }

        void apply(String reason) {
            TextView lyrics = lyricsRef.get();
            View container = containerRef.get();
            View clock = clockRef.get();
            View group = groupRef.get();
            ImageView icon = iconRef.get();
            if (lyrics == null || container == null || lyrics.getParent() == null) return;

            int screenWidth = lyrics.getResources().getDisplayMetrics().widthPixels;
            LyricsSettings s = LyricsState.getSettings();
            int available;
            String detail;

            int iconReserved = 0;
            if (icon != null && icon.getVisibility() != View.GONE) {
                int iw = icon.getWidth() > 0 ? icon.getWidth() : dp(lyrics.getContext(), 14);
                iconReserved = iw + dp(lyrics.getContext(), 3);
            }

            if (s.isPercentWidth()) {
                available = Math.max(1,
                        Math.round(screenWidth * (s.widthPercent / 100f)) - iconReserved);
                detail = "percent=" + s.widthPercent + "% - icon=" + iconReserved;
            } else {
                int containerWidth = container.getWidth();
                if (containerWidth <= 0 || containerWidth > screenWidth) {
                    available = Math.max(1, Math.round(screenWidth * 0.45f) - iconReserved);
                    detail = ID_START_SIDE_CONTAINER + " width " + containerWidth
                            + " looks wrong -> fallback 45% of screen";
                } else {
                    int clockWidth = 0;
                    if (clock != null && clock.getVisibility() != View.GONE) {
                        clockWidth = clock.getWidth();
                    }
                    int chips = chipWidth(container, clock, group, lyrics);
                    available = containerWidth - clockWidth - chips - iconReserved;
                    if (available <= 0) {
                        available = Math.max(1, Math.round(screenWidth * 0.45f) - iconReserved);
                        detail = ID_START_SIDE_CONTAINER + "=" + containerWidth
                                + " - clock=" + clockWidth + " - chips=" + chips
                                + " - icon=" + iconReserved
                                + " <= 0 -> fallback 45% of screen";
                    } else {
                        detail = ID_START_SIDE_CONTAINER + "=" + containerWidth
                                + " - clock=" + clockWidth + " - chips=" + chips
                                + " - icon=" + iconReserved;
                    }
                }
            }

            if (available == lastApplied) return;
            lastApplied = available;
            lyrics.setMaxWidth(available);
            log("width[" + reason + "]: maxWidth=" + available + "px (" + detail
                    + ", screen=" + screenWidth + "px)");
        }
    }

    /** Sums visible chip ComposeView widths inside the container (outermost ones only). */
    private static int chipWidth(View root, View... exclude) {
        if (!(root instanceof ViewGroup)) return 0;
        int total = 0;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null || child.getVisibility() == View.GONE || isExcluded(child, exclude)) {
                continue;
            }
            if (isComposeView(child)) {
                total += child.getWidth();
            } else if (child instanceof ViewGroup) {
                total += chipWidth(child, exclude);
            }
        }
        return total;
    }

    private static boolean isExcluded(View view, View... exclude) {
        for (View e : exclude) {
            if (view == e) return true;
        }
        return false;
    }

    private static boolean isComposeView(View view) {
        Class<?> clazz = view.getClass();
        while (clazz != null) {
            if (clazz.getName().contains("ComposeView")) return true;
            clazz = clazz.getSuperclass();
        }
        return false;
    }

    private static void trimBarPadding(View bar, Resources res, Context context) {
        try {
            int id = res.getIdentifier(ID_CONTENTS, "id", SYSTEMUI_PKG);
            View contents = id == 0 ? null : bar.findViewById(id);
            if (contents == null) {
                log("TRIM_BAR_PADDING: " + ID_CONTENTS + " not found");
                return;
            }
            if (!trimmedPaddingViews.add(contents)) {
                log("TRIM_BAR_PADDING: already applied to " + ID_CONTENTS);
                return;
            }
            int before = contents.getPaddingStart();
            int after = Math.max(0, before - dp(context, TRIM_DP));
            contents.setPaddingRelative(after, contents.getPaddingTop(),
                    contents.getPaddingEnd(), contents.getPaddingBottom());
            log("TRIM_BAR_PADDING: " + ID_CONTENTS + " paddingStart " + before
                    + " -> " + after + " (end untouched)");
        } catch (Throwable t) {
            log("TRIM_BAR_PADDING failed: " + t);
        }
    }

    // ------------------------------------------------------------------ diagnostics

    private static void logLayoutDiagnostics() {
        View bar = LyricsState.getBar();
        if (bar == null) {
            log("layout diagnostics: no PhoneStatusBarView reference");
            return;
        }
        Context context = bar.getContext();
        if (context == null) {
            log("layout diagnostics: bar has no context");
            return;
        }
        Resources res = context.getResources();
        log("layout diagnostics: PhoneStatusBarView " + describe(bar)
                + ", paddingStart=" + bar.getPaddingStart()
                + ", paddingEnd=" + bar.getPaddingEnd());

        View contents = findById(bar, res, ID_CONTENTS);
        log("  " + ID_CONTENTS + " " + describe(contents)
                + (contents == null ? "" : ", paddingStart=" + contents.getPaddingStart()
                        + ", paddingEnd=" + contents.getPaddingEnd()));
        log("  " + ID_START_SIDE_CONTAINER + " "
                + describe(findById(bar, res, ID_START_SIDE_CONTAINER)));
        log("  " + ID_START_SIDE_CONTENT + " "
                + describe(findById(bar, res, ID_START_SIDE_CONTENT)));
        log("  " + ID_START_SIDE_EXCEPT_HEADS_UP + " "
                + describe(findById(bar, res, ID_START_SIDE_EXCEPT_HEADS_UP)));
        log("  " + ID_CUTOUT_SPACE + " "
                + describe(findById(bar, res, ID_CUTOUT_SPACE)));

        TextView lyrics = LyricsState.getLyrics();
        log("  lyrics " + describe(lyrics)
                + (lyrics == null ? "" : ", maxWidth=" + lyrics.getMaxWidth() + "px"));
    }

    private static View findById(View root, Resources res, String name) {
        int id = res.getIdentifier(name, "id", SYSTEMUI_PKG);
        return id == 0 ? null : root.findViewById(id);
    }

    private static String describe(View v) {
        if (v == null) return "not found";
        return "l=" + v.getLeft() + " r=" + v.getRight() + " w=" + v.getWidth()
                + " h=" + v.getHeight()
                + " vis=" + LyricsState.visibilityName(v.getVisibility())
                + " (" + v.getClass().getSimpleName() + ")";
    }

    // ------------------------------------------- clock visibility interception

    private static void installVisibilityHook(Class<?> binder) {
        try {
            Method target = null;
            for (Method m : binder.getDeclaredMethods()) {
                if (!ADJUST_METHOD.equals(m.getName())) continue;
                Class<?>[] params = m.getParameterTypes();
                if (params.length == 3
                        && params[0].isAssignableFrom(binder)
                        && View.class.isAssignableFrom(params[1])) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                log("visibility hook: " + ADJUST_METHOD
                        + "(HomeStatusBarViewBinderImpl, View, VisibilityModel) NOT FOUND on "
                        + binder.getName());
                dumpDeclaredMethods(binder);
                installSetVisibilityFallback();
                return;
            }
            XposedBridge.hookMethod(target, new AdjustVisibilityHook());
            log("hooked static method " + signatureOf(target) + " [clock visibility interception]");
        } catch (Throwable t) {
            log("visibility hook FAILED: " + t);
            log(t);
            installSetVisibilityFallback();
        }
    }

    private static final class AdjustVisibilityHook extends XC_MethodHook {
        @Override
        protected void beforeHookedMethod(MethodHookParam param) {
            try {
                View clock = LyricsState.getClock();
                if (clock == null) return;
                Object[] args = param.args;
                if (args == null || args.length < 3) return;
                if (args[1] != clock) return;

                int visibility = LyricsState.readVisibility(args[2]);
                boolean animate = LyricsState.readAnimate(args[2]);
                LyricsState.setLastClockState(visibility, animate);

                if (!LyricsState.isEffectiveActive()) {
                    LyricsState.applyLyricsVisibility(View.GONE);
                    return;
                }

                LyricsState.applyLyricsVisibility(visibility);
                if (LyricsState.getSettings().hideClock) {
                    param.setResult(null);
                    LyricsState.forceClockGone(clock);
                    log("adjustVisibility: clock wanted " + LyricsState.visibilityName(visibility)
                            + " (animate=" + animate + ") -> clock kept GONE, lyrics set to "
                            + LyricsState.visibilityName(visibility));
                }
            } catch (Throwable t) {
                log("adjustVisibility hook failed: " + t);
                log(t);
            }
        }
    }

    private static void installSetVisibilityFallback() {
        try {
            XposedHelpers.findAndHookMethod(View.class, "setVisibility", int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (LyricsState.isInternalClockVisChange()) return;
                                View clock = LyricsState.getClock();
                                if (clock == null || param.thisObject != clock) return;
                                int wanted = (Integer) param.args[0];
                                LyricsState.setLastClockState(wanted, false);

                                if (LyricsState.isEffectiveActive()) {
                                    LyricsState.applyLyricsVisibility(wanted);
                                    if (LyricsState.getSettings().hideClock && wanted != View.GONE) {
                                        param.args[0] = View.GONE;
                                        log("setVisibility fallback: clock wanted "
                                                + LyricsState.visibilityName(wanted)
                                                + " -> forced GONE, lyrics set to "
                                                + LyricsState.visibilityName(wanted));
                                    }
                                } else {
                                    LyricsState.applyLyricsVisibility(View.GONE);
                                }
                            } catch (Throwable t) {
                                log("setVisibility fallback failed: " + t);
                            }
                        }
                    });
            log("fallback installed: hooked android.view.View#setVisibility for the clock instance");
        } catch (Throwable t) {
            log("fallback hook View#setVisibility FAILED: " + t);
            log(t);
        }
    }

    // ------------------------------------------------------------------ tint

    private static void installTintHook(ClassLoader cl) {
        Class<?> clockClass = null;
        try {
            clockClass = XposedHelpers.findClass(CLOCK_POLICY_CLASS, cl);
        } catch (Throwable t) {
            log("tint: class NOT FOUND " + CLOCK_POLICY_CLASS + " (" + t + ")");
        }

        if (clockClass != null) {
            try {
                XposedHelpers.findAndHookMethod(clockClass, ON_DARK_CHANGED,
                        ArrayList.class, float.class, int.class, new TintHook());
                tintHookActive = true;
                log("hooked " + CLOCK_POLICY_CLASS + "#" + ON_DARK_CHANGED
                        + "(ArrayList, float, int)");
                return;
            } catch (Throwable t) {
                log("tint: " + ON_DARK_CHANGED + " hook FAILED: " + t);
                dumpDeclaredMethods(clockClass);
            }
        }

        log("tint: will use the ViewTreeObserver preDraw fallback once the clock is known");
    }

    private static final class TintHook extends XC_MethodHook {
        @Override
        protected void afterHookedMethod(MethodHookParam param) {
            try {
                View clock = LyricsState.getClock();
                if (clock == null || param.thisObject != clock) return;
                if (!(clock instanceof TextView)) return;
                LyricsState.syncTextColorFromClock();
                log("tint updated from clock#onDarkChanged: color=0x"
                        + Integer.toHexString(((TextView) clock).getCurrentTextColor()));
            } catch (Throwable t) {
                log("tint hook failed: " + t);
                log(t);
            }
        }
    }

    private static void installPreDrawColorFallback(final View clock) {
        if (!(clock instanceof TextView)) {
            log("tint fallback skipped: clock is " + typeOf(clock) + ", not a TextView");
            return;
        }
        try {
            clock.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                private int lastColor = Integer.MIN_VALUE;

                @Override
                public boolean onPreDraw() {
                    try {
                        int color = ((TextView) clock).getCurrentTextColor();
                        if (color != lastColor) {
                            lastColor = color;
                            LyricsState.syncTextColorFromClock();
                        }
                    } catch (Throwable t) {
                        log("tint preDraw listener failed: " + t);
                    }
                    return true;
                }
            });
            log("tint fallback installed: ViewTreeObserver preDraw on "
                    + clock.getClass().getName());
        } catch (Throwable t) {
            log("tint fallback FAILED: " + t);
        }
    }

    // ------------------------------------------------------------------ test trigger

    private static void registerTestReceiver(Context context) {
        if (receiverRegistered) return;
        try {
            testReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    try {
                        logLayoutDiagnostics();
                        if (MediaTracker.isMediaDriving()) {
                            log("broadcast ignored while real media is driving the view");
                            return;
                        }
                        String text = intent == null ? null : intent.getStringExtra("text");
                        boolean hasText = text != null && !text.isEmpty();
                        log("broadcast received: action="
                                + (intent == null ? "null" : intent.getAction())
                                + ", text=" + (text == null ? "null" : "\"" + text + "\"")
                                + " (" + (text == null ? 0 : text.length()) + " chars) -> "
                                + (hasText ? "activate" : "deactivate"));
                        LyricsState.setActive(hasText, hasText ? text : "");
                    } catch (Throwable t) {
                        log("broadcast handling failed: " + t);
                        log(t);
                    }
                }
            };

            IntentFilter filter = new IntentFilter(ACTION_SET);
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(testReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                //noinspection UnspecifiedRegisterReceiverFlag
                context.registerReceiver(testReceiver, filter);
            }
            receiverRegistered = true;
            log("test receiver registered for " + ACTION_SET
                    + " (exported=" + (Build.VERSION.SDK_INT >= 33) + ")");
        } catch (Throwable t) {
            log("test receiver registration FAILED: " + t);
            log(t);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static int dp(Context context, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }

    private static String typeOf(Object o) {
        return o == null ? "null" : o.getClass().getName();
    }

    private static String hex(int value) {
        return "0x" + Integer.toHexString(value);
    }

    private static void log(String message) {
        XposedBridge.log(LOG + message);
    }

    private static void log(Throwable t) {
        XposedBridge.log(t);
    }
}
