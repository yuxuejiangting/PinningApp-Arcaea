/*
 * This file is part of PinningApp.

 * PinningApp is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.

 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2024 PinningApp Contributions
 *
 * Arcaea mod additions (2026): this file is part of the "PinningApp-Arcaea" fork and is
 * distributed under the same GPL-3.0 license. Original project: https://github.com/HChenX/PinningApp
 */
package com.hchen.pinningapp.systemui;

import android.content.res.Resources;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * R15 (com.android.systemui): globally hide the HyperOS size-compat hint
 * "重启获得最佳显示" (Restart for best display) and its restart buttons.
 *
 * WM Shell CompatUIWindowManager.updateVisibilityOfViews() shows them via
 * CompatUILayout.setViewVisibility(id, true) depending on TaskInfo.topActivityInSizeCompat /
 * topActivityInMiuiSizeCompat. We only flip the "show" argument to false for the size-compat
 * hint/restart views; camera-compat controls, eligibleToShowLayout(), the flags themselves and
 * the window lifecycle are left untouched (the compat window just has no visible children).
 * R16: see init() - a window with no visible children is no longer created / never touchable.
 */
public final class CompatHint {
    static final String TAG = "PinCompat";
    static final String PKG = "com.android.systemui";
    static final String LAYOUT = "com.android.wm.shell.compatui.CompatUILayout";
    static final String WM = "com.android.wm.shell.compatui.CompatUIWindowManager";
    static final String ABS = "com.android.wm.shell.compatui.CompatUIWindowManagerAbstract";

    /** id names to keep hidden; fallbacks = MiuiSystemUI 84ce91ea… values. */
    static final String[] NAMES = {
            "miui_size_compat_hint",            // bubble container (contains miui_compat_mode_hint_text)
            "miui_compat_restart_button",       // small restart icon (AOSP size compat on MIUI)
            "miui_size_compat_restart_button",  // round restart button (MIUI size compat)
            "size_compat_hint",                 // AOSP variants (not used by this ROM's code, harmless)
            "size_compat_restart_button",
    };
    static final int[] FALLBACK = {0x7f0a05d3, 0x7f0a05c7, 0x7f0a05d4, 0, 0};

    static volatile int[] sIds;

    static void log(String s) {
        Log.i(TAG, s);
        try { XposedBridge.log("[HChen][CompatHint]: I: " + s); } catch (Throwable ignored) {}
    }

    static int[] ids(View v) {
        int[] r = sIds;
        if (r != null) return r;
        r = new int[NAMES.length];
        Resources res = null;
        try { res = v.getResources(); } catch (Throwable ignored) {}
        StringBuilder sb = new StringBuilder("ids:");
        for (int i = 0; i < NAMES.length; i++) {
            int id = 0;
            try { if (res != null) id = res.getIdentifier(NAMES[i], "id", PKG); } catch (Throwable ignored) {}
            if (id == 0) id = FALLBACK[i];
            r[i] = id;
            sb.append(' ').append(NAMES[i]).append("=0x").append(Integer.toHexString(id));
        }
        sIds = r;
        log(sb.toString());
        return r;
    }

    static int indexOf(View layout, int id) {
        if (id == 0) return -1;
        int[] r = ids(layout);
        for (int i = 0; i < r.length; i++) if (r[i] == id) return i;
        return -1;
    }

    static String pkgOf(Object layout) {
        try {
            Object wm = XposedHelpers.getObjectField(layout, "mWindowManager");
            if (wm != null) return String.valueOf(XposedHelpers.getObjectField(wm, "mPackageName"));
        } catch (Throwable ignored) {}
        return "?";
    }

    /** Log at most once per (layout instance, view) -> no per-frame spam. */
    static final Map<Object, Integer> sMask = new WeakHashMap<Object, Integer>();

    static void noteSuppressed(Object layout, int idx, String via) {
        synchronized (sMask) {
            Integer m = sMask.get(layout);
            int bits = m == null ? 0 : m;
            if ((bits & (1 << idx)) != 0) return;
            sMask.put(layout, bits | (1 << idx));
        }
        log("CompatHint suppressed: " + NAMES[idx] + " pkg=" + pkgOf(layout) + " via=" + via);
    }

    static void deopt(ClassLoader cl, String cls, String name) {
        try {
            Method d = XposedBridge.class.getDeclaredMethod("deoptimizeMethod", java.lang.reflect.Member.class);
            Class<?> c = XposedHelpers.findClass(cls, cl);
            int n = 0;
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && !java.lang.reflect.Modifier.isAbstract(m.getModifiers())) { d.invoke(null, m); n++; }
            }
            log("deoptimize " + cls.substring(cls.lastIndexOf('.') + 1) + "." + name + " x" + n);
        } catch (Throwable t) {
            log("deoptimize " + name + " skipped: " + t);
        }
    }

    public static void init(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(LAYOUT, cl, "setViewVisibility", int.class, boolean.class,
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                if (!Boolean.TRUE.equals(p.args[1])) return;
                                int idx = indexOf((View) p.thisObject, (Integer) p.args[0]);
                                if (idx < 0) return;
                                p.args[1] = Boolean.FALSE;
                                noteSuppressed(p.thisObject, idx, "setViewVisibility");
                            } catch (Throwable t) { log("setViewVisibility E: " + t); }
                        }
                    });
            log("hook CompatUILayout.setViewVisibility ok");
        } catch (Throwable t) { log("hook setViewVisibility E: " + t); }

        // Safety net in case ART inlined setViewVisibility into its callers.
        try {
            XposedHelpers.findAndHookMethod(WM, cl, "updateVisibilityOfViews", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object layout = XposedHelpers.getObjectField(p.thisObject, "mLayout");
                        if (!(layout instanceof View)) return;
                        View lv = (View) layout;
                        int[] r = ids(lv);
                        for (int i = 0; i < r.length; i++) {
                            if (r[i] == 0) continue;
                            View v = lv.findViewById(r[i]);
                            if (v != null && v.getVisibility() != View.GONE) {
                                v.setVisibility(View.GONE);
                                noteSuppressed(layout, i, "updateVisibilityOfViews");
                            }
                        }
                    } catch (Throwable t) { log("updateVisibilityOfViews E: " + t); }
                }
            });
            log("hook CompatUIWindowManager.updateVisibilityOfViews ok");
        } catch (Throwable t) { log("hook updateVisibilityOfViews E: " + t); }

        // R16 fix: with every size-compat view hidden, the CompatUI window measured 0x0; an empty
        // window crop is "no crop" in SurfaceFlinger, so the embedded window got an unbounded
        // touchable region on top of the task and swallowed every touch while pinned.
        // Layer 1: don't create the window at all when only size-compat UI (which we hide) would show.
        try {
            XposedHelpers.findAndHookMethod(WM, cl, "eligibleToShowLayout", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (!Boolean.TRUE.equals(p.getResult())) return;
                        if (Boolean.TRUE.equals(XposedHelpers.callMethod(p.thisObject, "shouldShowCameraControl"))) return;
                        p.setResult(Boolean.FALSE);
                        noteNoWindow(p.thisObject);
                    } catch (Throwable t) { log("eligibleToShowLayout E: " + t); }
                }
            });
            log("hook CompatUIWindowManager.eligibleToShowLayout ok");
        } catch (Throwable t) { log("hook eligibleToShowLayout E: " + t); }

        // Layer 2 (safety net): a zero-sized CompatUI window must never take touches.
        try {
            XposedHelpers.findAndHookMethod(ABS, cl, "getWindowLayoutParams", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (!p.thisObject.getClass().getName().equals(WM)) return;
                        Object r = p.getResult();
                        if (!(r instanceof WindowManager.LayoutParams)) return;
                        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) r;
                        if ((lp.width <= 0 || lp.height <= 0) && (lp.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) == 0) {
                            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                            noteNotTouchable(p.thisObject, lp.width, lp.height);
                        }
                    } catch (Throwable t) { log("getWindowLayoutParams E: " + t); }
                }
            });
            log("hook CompatUIWindowManagerAbstract.getWindowLayoutParams ok");
        } catch (Throwable t) { log("hook getWindowLayoutParams E: " + t); }

        deopt(cl, WM, "updateVisibilityOfViews");
        deopt(cl, WM, "createLayout");
        deopt(cl, WM, "updateCompatInfo");
        deopt(cl, ABS, "createLayout");
        deopt(cl, ABS, "updateCompatInfo");
        deopt(cl, ABS, "updateVisibility");
        deopt(cl, LAYOUT, "onLayout");
    }

    static final Map<Object, Boolean> sNoWin = new WeakHashMap<Object, Boolean>();

    static String wmPkg(Object wm) {
        try { return String.valueOf(XposedHelpers.getObjectField(wm, "mPackageName")); } catch (Throwable t) { return "?"; }
    }

    static void noteNoWindow(Object wm) {
        synchronized (sNoWin) { if (sNoWin.put(wm, Boolean.TRUE) != null) return; }
        log("CompatHint no-window: size-compat only pkg=" + wmPkg(wm));
    }

    static void noteNotTouchable(Object wm, int w, int h) {
        log("CompatHint not-touchable: " + w + "x" + h + " pkg=" + wmPkg(wm));
    }
}
