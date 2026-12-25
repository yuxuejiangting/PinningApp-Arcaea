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
package com.hchen.pinningapp.system;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.Toast;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * R14: system_server side auto pinning for Arcaea packages + long press VOLUME_DOWN (2s) to unpin.
 * Reuses the plugin's own chain: Settings.Global "key_lock_app" = taskId  -> SyLockApp observer ->
 * ActivityTaskManagerService.startSystemLockTaskMode(taskId); "-1" -> stopSystemLockTaskMode().
 */
public final class AutoPin {
    static final String TAG = "PinAuto";
    static final String KEY = "key_lock_app";
    static final long LONG_PRESS_MS = 2000L;
    static final int FLAG_INTERACTIVE = 0x20000000;

    static volatile Object sAtms;
    static volatile Context sCtx;
    static volatile Handler sH;
    static volatile boolean sLocked;          // cached: key_lock_app != -1 || lockTaskModeState != NONE

    // foreground / suppression state (handler thread only)
    static String sFgPkg;
    static String sSuppressPkg;               // unpinned by volume key while still in foreground
    static long sLastLockWrite;

    // key state (guarded by KLOCK)
    static final Object KLOCK = new Object();
    static boolean sTracking;
    static boolean sFired;
    static int sToken;
    static KeyEvent sDown;

    static boolean isTarget(String p) {
        return "moe.low.arc".equals(p) || "moe.low.arc.offline".equals(p);
    }

    static void log(String s) {
        Log.i(TAG, s);
        try { XposedBridge.log("[HChen][AutoPin]: I: " + s); } catch (Throwable ignored) {}
    }

    public static void init(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("com.android.server.wm.ActivityTaskManagerService", cl,
                    "onSystemReady", new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try { onSystemReady(p.thisObject); } catch (Throwable t) { log("onSystemReady E: " + t); }
                        }
                    });
            log("hook onSystemReady ok");
        } catch (Throwable t) { log("hook onSystemReady E: " + t); }
        try {
            Class<?> ar = XposedHelpers.findClass("com.android.server.wm.ActivityRecord", cl);
            XposedHelpers.findAndHookMethod("com.android.server.wm.ActivityTaskManagerService", cl,
                    "setLastResumedActivityUncheckLocked", ar, String.class, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try { onResumedHook(p.args[0]); } catch (Throwable t) { log("resumed E: " + t); }
                        }
                    });
            log("hook setLastResumedActivityUncheckLocked ok");
        } catch (Throwable t) { log("hook resumed E: " + t); }
        try {
            XposedHelpers.findAndHookMethod("com.android.server.input.InputManagerService", cl,
                    "interceptKeyBeforeQueueing", KeyEvent.class, int.class, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                if (onKey((KeyEvent) p.args[0], (Integer) p.args[1])) p.setResult(0);
                            } catch (Throwable t) { log("key E: " + t); }
                        }
                    });
            log("hook interceptKeyBeforeQueueing ok");
        } catch (Throwable t) { log("hook key E: " + t); }
    }

    // ---------------- system ready ----------------
    static void onSystemReady(Object atms) {
        if (sH != null) return;
        Context ctx = (Context) XposedHelpers.getObjectField(atms, "mContext");
        if (ctx == null) { log("ctx null"); return; }
        sAtms = atms;
        sCtx = ctx;
        HandlerThread ht = new HandlerThread("PinAuto");
        ht.start();
        final Handler h = new Handler(ht.getLooper());
        sH = h;
        ctx.getContentResolver().registerContentObserver(Settings.Global.getUriFor(KEY), false,
                new ContentObserver(h) {
                    @Override public void onChange(boolean self) { refreshLocked("observer"); }
                });
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (sSuppressPkg != null) log("screen off -> clear suppress " + sSuppressPkg);
                sSuppressPkg = null;
            }
        }, f, null, h);
        // stale key from previous boot: no lock task can be active at boot.
        h.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    int st = lockState();
                    int k = getKey();
                    if (st == 0 && k != -1) {
                        putKey(-1);
                        log("boot: reset stale key " + k);
                    }
                    refreshLocked("boot");
                } catch (Throwable t) { log("boot E: " + t); }
            }
        }, 3000);
        log("ready");
    }

    static int getKey() {
        return Settings.Global.getInt(sCtx.getContentResolver(), KEY, -1);
    }

    static void putKey(int v) {
        Settings.Global.putInt(sCtx.getContentResolver(), KEY, v);
    }

    static int lockState() {
        try { return (Integer) XposedHelpers.callMethod(sAtms, "getLockTaskModeState"); }
        catch (Throwable t) { return -1; }
    }

    static void refreshLocked(String why) {
        boolean l = getKey() != -1 || lockState() > 0;
        if (l != sLocked) log("locked=" + l + " (" + why + ")");
        sLocked = l;
    }

    // ---------------- foreground ----------------
    static void onResumedHook(Object r) {
        Handler h = sH;
        if (h == null || r == null) return;
        final String pkg = (String) XposedHelpers.getObjectField(r, "packageName");
        Object task = XposedHelpers.callMethod(r, "getTask");
        final int taskId = task == null ? -1 : XposedHelpers.getIntField(task, "mTaskId");
        int wm = 0;
        try { wm = (Integer) XposedHelpers.callMethod(task, "getWindowingMode"); } catch (Throwable ignored) {}
        final int mode = wm;
        h.post(new Runnable() {
            @Override public void run() {
                try { onResumed(pkg, taskId, mode); } catch (Throwable t) { log("onResumed E: " + t); }
            }
        });
    }

    static void onResumed(String pkg, int taskId, int mode) {
        String prev = sFgPkg;
        sFgPkg = pkg;
        int st = lockState();
        int k = getKey();
        // lock task ended by other means (task removed / crash): clear stale key
        if (st == 0 && k != -1 && SystemClock.uptimeMillis() - sLastLockWrite > 3000) {
            putKey(-1);
            k = -1;
            log("clear stale key (lock ended elsewhere)");
        }
        sLocked = k != -1 || st > 0;
        if (!isTarget(pkg)) {
            if (sSuppressPkg != null) log("left foreground -> clear suppress " + sSuppressPkg);
            sSuppressPkg = null;
            return;
        }
        if (!pkg.equals(prev)) log("foreground " + pkg + " task=" + taskId + " mode=" + mode + " lockState=" + st + " key=" + k);
        if (pkg.equals(sSuppressPkg)) return;             // unpinned by user, still in foreground
        if (mode != 1 && mode != 0) { log("skip: windowing mode " + mode); return; }
        if (taskId < 0) return;
        if (st != 0 || k != -1) return;                   // already locked / in progress (idempotent)
        sLastLockWrite = SystemClock.uptimeMillis();
        putKey(taskId);
        sLocked = true;
        log("auto pin " + pkg + " task=" + taskId);
    }

    // ---------------- volume key ----------------
    /** @return true to consume (return 0 from interceptKeyBeforeQueueing). Runs on input thread. */
    static boolean onKey(KeyEvent ev, int flags) {
        if (ev.getKeyCode() != KeyEvent.KEYCODE_VOLUME_DOWN) return false;
        final Handler h = sH;
        if (h == null) return false;
        int action = ev.getAction();
        final String desc = "key VOLUME_DOWN action=" + action + " rep=" + ev.getRepeatCount() + " dev=" + ev.getDeviceId()
                + " src=0x" + Integer.toHexString(ev.getSource()) + " flags=0x" + Integer.toHexString(ev.getFlags())
                + " pf=0x" + Integer.toHexString(flags) + " locked=" + sLocked;
        if (ev.getRepeatCount() == 0) h.post(new Runnable() { @Override public void run() { log(desc); } });
        synchronized (KLOCK) {
            if (action == KeyEvent.ACTION_DOWN) {
                if (ev.getRepeatCount() > 0) return sTracking;
                if (!sLocked || (flags & FLAG_INTERACTIVE) == 0) { sTracking = false; return false; }
                sTracking = true;
                sFired = false;
                sDown = new KeyEvent(ev);
                final int token = ++sToken;
                h.postDelayed(new Runnable() {
                    @Override public void run() { onLongPress(token); }
                }, LONG_PRESS_MS);
                return true;
            } else if (action == KeyEvent.ACTION_UP) {
                if (!sTracking) return false;
                sTracking = false;
                sToken++;                                  // invalidate pending long press
                boolean shortPress = !sFired && (ev.getFlags() & KeyEvent.FLAG_CANCELED) == 0;
                if (shortPress) {
                    final KeyEvent down = sDown, up = new KeyEvent(ev);
                    h.post(new Runnable() {
                        @Override public void run() { volumeStep(down, up); }
                    });
                }
                return true;
            }
        }
        return false;
    }

    static void onLongPress(int token) {
        synchronized (KLOCK) {
            if (!sTracking || token != sToken) return;
            sFired = true;
        }
        try { unlock(); } catch (Throwable t) { log("unlock E: " + t); }
    }

    /** Replays the swallowed short press through the same path PhoneFallbackEventHandler uses. */
    static void volumeStep(KeyEvent down, KeyEvent up) {
        try {
            Object msm = sCtx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            XposedHelpers.callMethod(msm, "dispatchVolumeKeyEventAsSystemService", down, AudioManager.USE_DEFAULT_STREAM_TYPE);
            XposedHelpers.callMethod(msm, "dispatchVolumeKeyEventAsSystemService", up, AudioManager.USE_DEFAULT_STREAM_TYPE);
            log("short press -> volume down (media session dispatch)");
            return;
        } catch (Throwable t) { log("msm dispatch E: " + t); }
        try {
            AudioManager am = (AudioManager) sCtx.getSystemService(Context.AUDIO_SERVICE);
            am.adjustSuggestedStreamVolume(AudioManager.ADJUST_LOWER, AudioManager.STREAM_MUSIC, AudioManager.FLAG_SHOW_UI);
            log("short press -> volume down (audio fallback)");
        } catch (Throwable t) { log("volume E: " + t); }
    }

    static void unlock() {
        String fg = sFgPkg;
        if (isTarget(fg)) sSuppressPkg = fg;
        int k = getKey();
        int st = lockState();
        if (k != -1) putKey(-1);
        else if (st != 0) XposedHelpers.callMethod(sAtms, "stopSystemLockTaskMode");
        sLocked = false;
        log("long press VOLUME_DOWN -> unpin (key=" + k + " lockState=" + st + " suppress=" + sSuppressPkg + ")");
        try {
            Vibrator v = (Vibrator) sCtx.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK));
        } catch (Throwable ignored) {}
        try {
            Toast.makeText(sCtx, "已解除固定", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) { log("toast E: " + t); }
    }
}
