package io.github.howard20181.hyperos.fcmlive.hyperos4;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerExemptionManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import java.util.List;

import io.github.libxposed.api.XposedModule;

@SuppressLint("PrivateApi")
public class Hooker extends XposedModule {
    private static final String TAG = "HyperGreeze4";
    private static final String VERSION_TAG = "v" + BuildConfig.VERSION_NAME;

    private static final List<String> CN_DEFER_BROADCAST = Arrays.asList(
            "com.google.android.intent.action.GCM_RECONNECT",
            "com.google.android.gcm.DISCONNECTED",
            "com.google.android.gcm.CONNECTED",
            "com.google.android.gms.gcm.HEARTBEAT_ALARM"
    );
    private static final String ACTION_REMOTE_INTENT = "com.google.android.c2dm.intent.RECEIVE";

    private static final String GMS_PACKAGE_NAME = "com.google.android.gms";
    private static final String GMS_PERSISTENT_PROCESS_NAME = "com.google.android.gms.persistent";

    // UserHandle constants for multi-user / dual-app (User 999) safe appId extraction
    private static final int PER_USER_RANGE = 100000;
    private static final int FIRST_APPLICATION_UID = 10000;
    private static final int LAST_APPLICATION_UID = 19999;

    // Disabled by default on HyperOS 4 (OS4.0.5.0 scan found 0 direct callers; deep-sleep network cutoff
    // is handled by AppStandbyController). Keep compatibility code ready in case future OTA activates it.
    private static final boolean ENABLE_NETD_DNS_BLOCKER_HOOK = false;

    private static final long VERIFIED_BROADCAST_WINDOW_NS = 50_000_000L; // 50ms same-thread correlation

    private volatile FcmPolicy policy = FcmPolicy.defaults();
    private final FcmPolicy.Hits hits = new FcmPolicy.Hits();
    private SharedPreferences remotePrefs;
    private boolean retryQueued;
    private int retrySeconds = 2;
    private void hit(String name) {
        if (!policy.diagnostics()) return;
        int count = hits.increment(name);
        if ((count & (count - 1)) == 0)
            log(Log.INFO, TAG, "[HIT] " + name + "=" + count);
    }

    // Weak reference for synchronizing live policy changes
    private volatile WeakReference<Object> aurogonInstanceRef = new WeakReference<>(null);
    private volatile int cachedGmsAppId = -1;

    private record VerifiedFcmBroadcast(String calleePkg, String action, long timeNanos) {
    }

    private static final ThreadLocal<VerifiedFcmBroadcast> VERIFIED_FCM_BROADCAST = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> AUROGON_SYNC_GUARD = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (prefs, key) -> refreshPreferences(prefs);

    private synchronized void refreshPreferences(SharedPreferences source) {
        if (source != remotePrefs) return;
        try {
            policy = readPolicy(source);
            logPolicy();
        } catch (Throwable ex) {
            try { source.unregisterOnSharedPreferenceChangeListener(prefListener); } catch (Throwable ignored) {}
            remotePrefs = null;
            retryPreferences(ex);
        }
    }

    private FcmPolicy readPolicy(SharedPreferences prefs) {
        return new FcmPolicy(prefs.getInt(Utils.KEY_WAKEUP_MODE, Utils.MODE_WHITELIST),
                prefs.getStringSet(Utils.KEY_ALLOW_LIST, Utils.DEFAULT_ALLOW_LIST),
                prefs.getBoolean(Utils.KEY_DIAGNOSTICS, false));
    }

    private void logPolicy() {
        FcmPolicy p = policy;
        log(Log.INFO, TAG, "[CONFIG] mode=" + modeName(p.mode()) + " allowList=" + p.packages().size()
                + " diagnostics=" + p.diagnostics());
        if (p.diagnostics()) hit("config");
    }

    private void retryPreferences(Throwable ex) {
        if (retryQueued) return;
        log(Log.WARN, TAG, "[CONFIG] Keeping last policy, retry in " + retrySeconds + "s", ex);
        retryQueued = new Handler(Looper.getMainLooper()).postDelayed(this::initRemotePreferences, retrySeconds * 1000L);
        retrySeconds = Math.min(300, retrySeconds * 2);
    }

    private static String modeName(int mode) {
        return switch (mode) {
            case Utils.MODE_WHITELIST -> "WHITELIST";
            case Utils.MODE_GLOBAL -> "GLOBAL";
            case Utils.MODE_GMS_ONLY -> "GMS_ONLY";
            default -> "UNKNOWN(" + mode + ")";
        };
    }

    private void setHookId(HookBuilder builder, String id) {
        if (getApiVersion() >= 102) {
            builder.setId(id);

        }
    }

    private synchronized void initRemotePreferences() {
        retryQueued = false;
        if (remotePrefs != null) return;
        SharedPreferences candidate = null;
        try {
            candidate = getRemotePreferences(Utils.PREFS_GROUP);
            candidate.registerOnSharedPreferenceChangeListener(prefListener);
            policy = readPolicy(candidate);
            remotePrefs = candidate;
            retrySeconds = 2;
            logPolicy();
        } catch (Throwable ex) {
            remotePrefs = null;
            if (candidate != null) {
                try { candidate.unregisterOnSharedPreferenceChangeListener(prefListener); } catch (Throwable ignored) {}
            }
            retryPreferences(ex);
        }
    }

    private boolean isPackageAllowed(String pkg) {
        return policy.allows(pkg);
    }

    private static String resolveTargetPackage(Intent intent) {
        if (intent == null) return null;
        if (intent.getComponent() != null) {
            return intent.getComponent().getPackageName();
        }
        return intent.getPackage();
    }

    private static boolean isGmsName(String name) {
        return GMS_PACKAGE_NAME.equals(name) || GMS_PERSISTENT_PROCESS_NAME.equals(name);
    }

    private static Object getFieldValue(Field field, Object instance) throws IllegalAccessException {
        return Modifier.isStatic(field.getModifiers()) ? field.get(null) : field.get(instance);
    }

    private static Field findFirstField(Class<?> cls, String... names) throws NoSuchFieldException {
        for (String name : names) {
            Class<?> cur = cls;
            while (cur != null && cur != Object.class) {
                try {
                    Field f = cur.getDeclaredField(name);
                    f.setAccessible(true);
                    return f;
                } catch (NoSuchFieldException ignored) {
                    cur = cur.getSuperclass();
                }
            }
        }
        throw new NoSuchFieldException("None of fields " + Arrays.toString(names) + " found in " + cls.getName());
    }

    /**
     * Dynamically resolves GMS appId (0..99999) without hardcoding UIDs.
     * Supports User 0 (10125), secondary users (1010125), and Dual-App User 999 (99910125),
     * while explicitly excluding system UIDs (<10000) and isolated process UIDs (>=90000).
     */
    private boolean isGmsAppUid(int uid, Object holder, Field contextField) {
        if (uid < FIRST_APPLICATION_UID) {
            return false;
        }
        int appId = uid % PER_USER_RANGE;
        if (appId < FIRST_APPLICATION_UID || appId > LAST_APPLICATION_UID) {
            return false;
        }
        int gmsAppId = resolveGmsAppId(holder, contextField);
        return gmsAppId >= FIRST_APPLICATION_UID && appId == gmsAppId;
    }

    private int resolveGmsAppId(Object holder, Field contextField) {
        int cached = cachedGmsAppId;
        if (cached >= FIRST_APPLICATION_UID) {
            return cached;
        }
        Context ctx = null;
        if (holder != null && contextField != null) {
            try {
                if (contextField.get(holder) instanceof Context c) {
                    ctx = c;
                }
            } catch (Throwable ignored) {
            }
        }
        if (ctx == null) {
            try {
                Class<?> atClass = Class.forName("android.app.ActivityThread");
                Object app = atClass.getMethod("currentApplication").invoke(null);
                if (app instanceof Context c) {
                    ctx = c;
                }
            } catch (Throwable ignored) {
            }
        }
        if (ctx != null) {
            try {
                int uid = ctx.getPackageManager().getApplicationInfo(GMS_PACKAGE_NAME, 0).uid;
                int appId = uid % PER_USER_RANGE;
                if (appId >= FIRST_APPLICATION_UID && appId <= LAST_APPLICATION_UID) {
                    cachedGmsAppId = appId;
                    log(Log.INFO, TAG, "[CONFIG] Resolved GMS appId=" + appId);
                    return appId;
                }
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    @Override
    public void onSystemServerStarting(@NonNull SystemServerStartingParam param) {
        var classLoader = param.getClassLoader();

        log(Log.INFO, TAG, "onSystemServerStarting " + VERSION_TAG + " api=" + getApiVersion() + " sdk=" + Build.VERSION.SDK_INT);
        initRemotePreferences();
        try {
            hookSystemServer(classLoader);
        } catch (Throwable tr) {
            log(Log.ERROR, TAG, "[FAIL] Unexpected error in hookSystemServer", tr);
        }
    }

    private void hookSystemServer(ClassLoader classLoader) {
        runSafely("GreezeManagerService", () -> hookGreezeManagerService(classLoader));
        runSafely("AurogonImmobulusMode", () -> hookAurogonImmobulusMode(classLoader));
        runSafely("DomesticPolicyManager", () -> hookDomesticPolicyManager(classLoader));
        runSafely("ListAppsManager", () -> hookListAppsManager(classLoader));
        runSafely("ProcessPolicy", () -> hookProcessPolicy(classLoader));
        runSafely("AwareResourceControl", () -> hookAwareResourceControl(classLoader));
        runSafely("BroadcastQueueModernStubImpl", () -> hookBroadcastQueueModernStubImpl(classLoader));
        runSafely("AutoStartManagerServiceStubImpl", () -> hookAutoStartManagerServiceStubImpl(classLoader));

        runSafely("ActivityManagerService", () -> hookActivityManagerService(classLoader));
    }

    @Override
    public void onPackageReady(@NonNull PackageReadyParam param) {
        if (!param.isFirstPackage()) return;
        var packageName = param.getPackageName();
        var classLoader = param.getClassLoader();

        log(Log.INFO, TAG, "onPackageReady " + VERSION_TAG + " pkg=" + packageName + " api=" + getApiVersion());
        initRemotePreferences();
        try {
            hookPackage(packageName, classLoader);
        } catch (Throwable tr) {
            log(Log.ERROR, TAG, "[FAIL] Unexpected error in hookPackage(" + packageName + ")", tr);
        }
    }

    private void hookPackage(String packageName, ClassLoader classLoader) {
        if ("com.miui.powerkeeper".equals(packageName)) {
            runSafely("PowerKeeper.AppStandbyController", () -> hookAppStandbyController(classLoader));
            runSafely("PowerKeeper.NetdExecutor", () -> hookNetdExecutor(classLoader));
            runSafely("PowerKeeper.GmsObserver", () -> hookGmsObserver(classLoader));
            runSafely("PowerKeeper.GlobalFeatureConfigureHelper", () -> hookGlobalFeatureConfigureHelper(classLoader));
        }
    }


    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Throwable;
    }

    private void runSafely(String name, ThrowingRunnable task) {
        try {
            task.run();
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "[FAIL] " + name, t);
        }
    }

    // ---------------- system_server: GreezeManagerService ----------------

    private void hookGreezeManagerService(ClassLoader classLoader) throws ClassNotFoundException {
        var greezeClass = classLoader.loadClass("com.miui.server.greeze.GreezeManagerService");

        // Observe the ROM result only. Never cause, repeat or suppress a thaw.
        runSafely("GreezeManagerService#thawUid", () -> {
            var thaw = greezeClass.getDeclaredMethod("thawUid", int.class, int.class, String.class);
            if (thaw.getReturnType() != boolean.class) throw new NoSuchMethodException("thawUid return");
            Utils.evaluate(hook(thaw), b -> setHookId(b, "GreezeManagerService#thawUid"))
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (policy.diagnostics() && "broadcast".equals(chain.getArg(2))) {
                            hit(Boolean.TRUE.equals(result) ? "thawOk" : "thawFalse");
                        }
                        return result;
                    });
            log(Log.INFO,TAG,"[OK] Hooked GreezeManagerService#thawUid");
        });

        Field gmsLimitField = null;
        try {
            gmsLimitField = greezeClass.getDeclaredField("mGmsLimitEnabled");
            gmsLimitField.setAccessible(true);
        } catch (NoSuchFieldException e) {
            log(Log.WARN, TAG, "[WARN] GreezeManagerService.mGmsLimitEnabled not found");
        }
        Field gmsNetStatusField = null;
        try {
            gmsNetStatusField = greezeClass.getDeclaredField("mGmsNetStatus");
            gmsNetStatusField.setAccessible(true);
        } catch (NoSuchFieldException ignored) {
        }
        final Field finalGmsLimitField = gmsLimitField;
        final Field finalGmsNetStatusField = gmsNetStatusField;

        // 1a. Constructor: ensure mGmsLimitEnabled=false and mGmsNetStatus=false from boot
        runSafely("GreezeManagerService#<init>", () -> {
            var constructors = greezeClass.getDeclaredConstructors();
            for (var ctor : constructors) {
                Utils.evaluate(hook(ctor), h -> setHookId(h, "GreezeManagerService#<init>#" + ctor.getParameterCount()))
                        .intercept(chain -> {
                            try {
                                return chain.proceed();
                            } finally {
                                clearGmsLimitFlags(chain.getThisObject(), finalGmsLimitField, finalGmsNetStatusField);
                            }
                        });
                deoptimize(ctor);
            }
            log(Log.INFO, TAG, "[OK] Hooked GreezeManagerService#<init> (" + constructors.length + ")");
        });

        // 1b. isAllowBroadcast(callerUid, callerPkgName, calleeUid, calleePkgName, action)
        // Verifies both sender identity (GMS) and callee package (multi-user via getPackageNameFromUid),
        // and sets same-thread correlation token for checkImmobulusModeRestrict -> thawUidAsync.
        runSafely("GreezeManagerService#isAllowBroadcast", () -> {
            var isAllowBroadcastMethod = greezeClass.getDeclaredMethod(
                    "isAllowBroadcast", int.class, String.class, int.class, String.class, String.class);
            var getPackageNameFromUidMethod = greezeClass.getDeclaredMethod("getPackageNameFromUid", int.class);
            getPackageNameFromUidMethod.setAccessible(true);
            Utils.evaluate(hook(isAllowBroadcastMethod), h -> setHookId(h, "GreezeManagerService#isAllowBroadcast"))
                    .intercept(chain -> {
                        if (chain.getArg(4) instanceof String action) {
                            boolean isDefer = CN_DEFER_BROADCAST.contains(action);
                            boolean isRemote = ACTION_REMOTE_INTENT.equals(action);
                            if (isDefer || isRemote) {
                                String calleePkgName = chain.getArg(3) instanceof String s ? s : null;
                                try {
                                    if (chain.getArg(2) instanceof Integer calleeUid
                                            && getInvoker(getPackageNameFromUidMethod).invoke(chain.getThisObject(), calleeUid) instanceof String resolved) {
                                        calleePkgName = resolved;
                                    }
                                } catch (Throwable e) {
                                    log(Log.ERROR, TAG, "Failed to resolve callee package name", e);
                                }

                                // Always allow GMS FCM heartbeat/reconnect broadcasts in all 3 modes
                                if (isDefer && isGmsName(calleePkgName)) {
                                    hit("reconnect");
                                    VERIFIED_FCM_BROADCAST.set(new VerifiedFcmBroadcast(calleePkgName, action, System.nanoTime()));
                                    return true;
                                }

                                // Allow GMS-originated c2dm broadcast only when mode & allowlist permit callee
                                if (isRemote && isPackageAllowed(calleePkgName)) {
                                    String callerPkgName = chain.getArg(1) instanceof String s ? s : null;
                                    if (!GMS_PACKAGE_NAME.equals(callerPkgName) && chain.getArg(0) instanceof Integer callerUid) {
                                        try {
                                            if (getInvoker(getPackageNameFromUidMethod).invoke(chain.getThisObject(), callerUid) instanceof String resolvedCaller) {
                                                callerPkgName = resolvedCaller;
                                            }
                                        } catch (Throwable ignored) {
                                        }
                                    }
                                    if (GMS_PACKAGE_NAME.equals(callerPkgName)) {
                                        hit("greezeBroadcast");
                                        VERIFIED_FCM_BROADCAST.set(new VerifiedFcmBroadcast(calleePkgName, action, System.nanoTime()));
                                        return true;
                                    }
                                }
                            }
                        }
                        return chain.proceed();
                    });
            deoptimize(isAllowBroadcastMethod);
            log(Log.INFO, TAG, "[OK] Hooked GreezeManagerService#isAllowBroadcast");
        });

        // 1c. checkImmobulusModeRestrict(targetPkgName, action)
        // Verified bytecode: called immediately after isAllowBroadcast in isRestrictReceiver on same thread.
        // Returning false lets GreezeManagerService execute native thawUidAsync(calleeUid, 1000, "broadcast").
        // Strictly requires same-thread verified GMS token so arbitrary apps cannot spoof action strings.
        runSafely("GreezeManagerService#checkImmobulusModeRestrict", () -> {
            Method checkImmobulusMethod;
            try {
                checkImmobulusMethod = greezeClass.getDeclaredMethod("checkImmobulusModeRestrict", String.class, String.class);
            } catch (NoSuchMethodException e) {
                log(Log.INFO, TAG, "[SKIP] GreezeManagerService#checkImmobulusModeRestrict not present");
                return;
            }
            Utils.evaluate(hook(checkImmobulusMethod), h -> setHookId(h, "GreezeManagerService#checkImmobulusModeRestrict"))
                    .intercept(chain -> {
                        VerifiedFcmBroadcast token = VERIFIED_FCM_BROADCAST.get();
                        if (token == null && policy.diagnostics() && ACTION_REMOTE_INTENT.equals(chain.getArg(1))
                                && chain.getArg(0) instanceof String target && isPackageAllowed(target)) hit("thawMissing");
                        if (token != null) {
                            VERIFIED_FCM_BROADCAST.remove();
                            long ageNs = System.nanoTime() - token.timeNanos();
                            if (policy.diagnostics() && ACTION_REMOTE_INTENT.equals(chain.getArg(1))) {
                            if (ageNs < 0 || ageNs > VERIFIED_BROADCAST_WINDOW_NS) hit("thawExpired");
                            else if (!token.calleePkg().equals(chain.getArg(0)) || !token.action().equals(chain.getArg(1))) hit("thawMismatch");
                        }
                        if (ageNs >= 0 && ageNs <= VERIFIED_BROADCAST_WINDOW_NS
                                    && chain.getArg(0) instanceof String targetPkg
                                    && chain.getArg(1) instanceof String action
                                    && token.action().equals(action)
                                    && token.calleePkg().equals(targetPkg)) {
                                // Double-check current mode & allowlist (or GMS defer broadcast)
                                if ((CN_DEFER_BROADCAST.contains(action) && isGmsName(targetPkg))
                                        || (ACTION_REMOTE_INTENT.equals(action) && isPackageAllowed(targetPkg))) {
                                    if (ACTION_REMOTE_INTENT.equals(action)) hit("thawEligible");
                                    return false;
                                }
                            }
                        }
                        return chain.proceed();
                    });
            deoptimize(checkImmobulusMethod);
            log(Log.INFO, TAG, "[OK] Hooked GreezeManagerService#checkImmobulusModeRestrict(String, String)");
        });

        // 1d. deferBroadcastForMiui(String)
        runSafely("GreezeManagerService#deferBroadcastForMiui", () -> {
            var deferMethod = greezeClass.getDeclaredMethod("deferBroadcastForMiui", String.class);
            Utils.evaluate(hook(deferMethod), h -> setHookId(h, "GreezeManagerService#deferBroadcastForMiui"))
                    .intercept(chain -> {
                        if (chain.getArg(0) instanceof String action && CN_DEFER_BROADCAST.contains(action)) {
                            return false;
                        }
                        return chain.proceed();
                    });
            deoptimize(deferMethod);
            log(Log.INFO, TAG, "[OK] Hooked GreezeManagerService#deferBroadcastForMiui");
        });

        // 1e. triggerGMSLimitAction() / triggerGMSLimitAction(boolean)
        runSafely("GreezeManagerService#triggerGMSLimitAction", () -> {
            Method triggerMethod;
            boolean hasBoolParam = false;
            try {
                triggerMethod = greezeClass.getDeclaredMethod("triggerGMSLimitAction", boolean.class);
                hasBoolParam = true;
            } catch (NoSuchMethodException ignored) {
                triggerMethod = greezeClass.getDeclaredMethod("triggerGMSLimitAction");
            }
            final boolean finalHasBoolParam = hasBoolParam;
            Utils.evaluate(hook(triggerMethod), h -> setHookId(h, "GreezeManagerService#triggerGMSLimitAction"))
                    .intercept(chain -> {
                        clearGmsLimitFlags(chain.getThisObject(), finalGmsLimitField, finalGmsNetStatusField);
                        if (finalHasBoolParam && !chain.getArgs().isEmpty()) {
                            var args = chain.getArgs().toArray();
                            args[0] = false;
                            return chain.proceed(args);
                        }
                        return null;
                    });
            deoptimize(triggerMethod);
            log(Log.INFO, TAG, "[OK] Hooked GreezeManagerService#triggerGMSLimitAction(hasBoolParam=" + hasBoolParam + ")");
        });

        // 1f. HyperOS 4: updateGmsNetStatus(boolean status)
        // Verified bytecode: status==true means "enable GMS limit" -> force false.
        runSafely("GreezeManagerService#updateGmsNetStatus", () -> {
            Method updateMethod;
            try {
                updateMethod = greezeClass.getDeclaredMethod("updateGmsNetStatus", boolean.class);
            } catch (NoSuchMethodException e) {
                log(Log.INFO, TAG, "[SKIP] GreezeManagerService#updateGmsNetStatus not present (HyperOS 3)");
                return;
            }
            Utils.evaluate(hook(updateMethod), h -> setHookId(h, "GreezeManagerService#updateGmsNetStatus"))
                    .intercept(chain -> {
                        clearGmsLimitFlags(chain.getThisObject(), finalGmsLimitField, finalGmsNetStatusField);
                        var args = chain.getArgs().toArray();
                        args[0] = false;
                        return chain.proceed(args);
                    });
            deoptimize(updateMethod);
            log(Log.INFO, TAG, "[OK] Hooked GreezeManagerService#updateGmsNetStatus(boolean)");
        });
    }

    private void clearGmsLimitFlags(Object instance, Field gmsLimitField, Field gmsNetStatusField) {
        if (instance == null) return;
        try {
            if (gmsLimitField != null) gmsLimitField.setBoolean(instance, false);
        } catch (Throwable e) {
            log(Log.ERROR, TAG, "Failed to clear mGmsLimitEnabled", e);
        }
        try {
            if (gmsNetStatusField != null) gmsNetStatusField.setBoolean(instance, false);
        } catch (Throwable e) {
            log(Log.ERROR, TAG, "Failed to clear mGmsNetStatus", e);
        }
    }

    // ---------------- system_server: AurogonImmobulusMode ----------------

    private void hookAurogonImmobulusMode(ClassLoader classLoader) throws ClassNotFoundException {
        var aurogonClass = classLoader.loadClass("com.miui.server.greeze.AurogonImmobulusMode");

        Field mAllowListField = null;
        try {
            mAllowListField = findFirstField(aurogonClass, "mAllowList");
        } catch (NoSuchFieldException e) {
            log(Log.WARN, TAG, "[WARN] AurogonImmobulusMode.mAllowList not found");
        }
        Field mLocalAllowListField = null;
        try {
            mLocalAllowListField = findFirstField(aurogonClass, "mLocalAllowList");
        } catch (NoSuchFieldException ignored) {
        }
        Field mNoRestrictAppSetField = null;
        try {
            mNoRestrictAppSetField = findFirstField(aurogonClass, "mNoRestrictAppSet");
        } catch (NoSuchFieldException e) {
            log(Log.WARN, TAG, "[WARN] AurogonImmobulusMode.mNoRestrictAppSet not found");
        }
        Field mPmField = null;
        try {
            mPmField = findFirstField(aurogonClass, "mPm");
        } catch (NoSuchFieldException ignored) {
        }
        Method transferMethod = null;
        try {
            transferMethod = aurogonClass.getDeclaredMethod("TransfermLocalAllowList", List.class);
            transferMethod.setAccessible(true);
        } catch (NoSuchMethodException e) {
            log(Log.WARN, TAG, "[WARN] AurogonImmobulusMode.TransfermLocalAllowList not found");
        }

        final Field finalAllowListField = mAllowListField;
        final Field finalLocalAllowListField = mLocalAllowListField;
        final Field finalNoRestrictField = mNoRestrictAppSetField;
        final Field finalPmField = mPmField;
        final Method finalTransferMethod = transferMethod;

        // If hot-reloading, immediately protect any already-existing AurogonImmobulusMode instance
        Object existingInstance = aurogonInstanceRef.get();
        if (existingInstance != null) {
            ensureGmsInAurogonLists(existingInstance, finalAllowListField, finalLocalAllowListField,
                    finalNoRestrictField, finalPmField, finalTransferMethod, "hotReload");
        }

        Hooker protectAfterHook = chain -> {
            Object result = chain.proceed();
            Object target = chain.getThisObject();
            if (target != null) {
                aurogonInstanceRef = new WeakReference<>(target);
                ensureGmsInAurogonLists(target, finalAllowListField, finalLocalAllowListField,
                        finalNoRestrictField, finalPmField, finalTransferMethod, chain.getExecutable().getName());
            }
            return result;
        };

        // 2a. Constructors
        runSafely("AurogonImmobulusMode#<init>", () -> {
            var ctors = aurogonClass.getDeclaredConstructors();
            for (var ctor : ctors) {
                Utils.evaluate(hook(ctor), h -> setHookId(h, "AurogonImmobulusMode#<init>#" + ctor.getParameterCount()))
                        .intercept(protectAfterHook);
                deoptimize(ctor);
            }
            log(Log.INFO, TAG, "[OK] Hooked AurogonImmobulusMode#<init> (" + ctors.length + ")");
        });

        // 2b. updateCloudAllowList()
        runSafely("AurogonImmobulusMode#updateCloudAllowList", () -> {
            var method = aurogonClass.getDeclaredMethod("updateCloudAllowList");
            Utils.evaluate(hook(method), h -> setHookId(h, "AurogonImmobulusMode#updateCloudAllowList"))
                    .intercept(protectAfterHook);
            deoptimize(method);
            log(Log.INFO, TAG, "[OK] Hooked AurogonImmobulusMode#updateCloudAllowList");
        });

        // 2c. getNoRestrictApps() (rebuilds mNoRestrictAppSet when MILLET_NO_RESTRICT_APP changes)
        runSafely("AurogonImmobulusMode#getNoRestrictApps", () -> {
            var method = aurogonClass.getDeclaredMethod("getNoRestrictApps");
            Utils.evaluate(hook(method), h -> setHookId(h, "AurogonImmobulusMode#getNoRestrictApps"))
                    .intercept(protectAfterHook);
            deoptimize(method);
            log(Log.INFO, TAG, "[OK] Hooked AurogonImmobulusMode#getNoRestrictApps");
        });
    }

    @SuppressWarnings("unchecked")
    private void ensureGmsInAurogonLists(Object target, Field mAllowListField, Field mLocalAllowListField,
                                         Field mNoRestrictField, Field mPmField, Method transferMethod,
                                         String source) {
        if (Boolean.TRUE.equals(AUROGON_SYNC_GUARD.get())) {
            return;
        }
        AUROGON_SYNC_GUARD.set(Boolean.TRUE);
        try {
            // 1) mAllowList (and mLocalAllowList) synchronized on mAllowList per updateCloudAllowList bytecode
            if (mAllowListField != null) {
                try {
                    if (mAllowListField.get(target) instanceof List<?> rawAllowList) {
                        boolean added = false;
                        synchronized (rawAllowList) {
                            List<String> allowList = (List<String>) rawAllowList;
                            if (!allowList.contains(GMS_PACKAGE_NAME)) {
                                allowList.add(GMS_PACKAGE_NAME);
                                added = true;
                            }
                            if (mLocalAllowListField != null
                                    && mLocalAllowListField.get(target) instanceof List<?> rawLocal) {
                                List<String> localList = (List<String>) rawLocal;
                                if (!localList.contains(GMS_PACKAGE_NAME)) {
                                    localList.add(GMS_PACKAGE_NAME);
                                }
                            }
                            // Only sync via TransfermLocalAllowList when PackageManager (mPm) is initialized
                            if (added && transferMethod != null) {
                                Object pm = mPmField != null ? mPmField.get(target) : Boolean.TRUE;
                                if (pm != null) {
                                    getInvoker(transferMethod).invoke(target, allowList);
                                    log(Log.INFO, TAG, "[OK] AurogonImmobulusMode(" + source + "): mAllowList + GMS & synced");
                                } else {
                                    log(Log.INFO, TAG, "[OK] AurogonImmobulusMode(" + source + "): mAllowList + GMS (mPm not ready yet)");
                                }
                            }
                        }
                    }
                } catch (Throwable e) {
                    log(Log.ERROR, TAG, "Failed to update AurogonImmobulusMode.mAllowList", e);
                }
            }

            // 2) mNoRestrictAppSet (QuickFreeze exemption set)
            if (mNoRestrictField != null) {
                try {
                    if (mNoRestrictField.get(target) instanceof Set<?> rawSet) {
                        synchronized (rawSet) {
                            Set<String> noRestrictSet = (Set<String>) rawSet;
                            if (!noRestrictSet.contains(GMS_PACKAGE_NAME)) {
                                noRestrictSet.add(GMS_PACKAGE_NAME);
                                log(Log.INFO, TAG, "[OK] AurogonImmobulusMode(" + source + "): mNoRestrictAppSet + GMS");
                            }
                        }
                    }
                } catch (Throwable e) {
                    log(Log.ERROR, TAG, "Failed to update AurogonImmobulusMode.mNoRestrictAppSet", e);
                }
            }
        } finally {
            AUROGON_SYNC_GUARD.set(Boolean.FALSE);
        }
    }

    // ---------------- system_server: DomesticPolicyManager ----------------

    private void hookDomesticPolicyManager(ClassLoader classLoader) throws ClassNotFoundException, NoSuchMethodException {
        var domesticClass = classLoader.loadClass("com.miui.server.greeze.DomesticPolicyManager");
        var deferBroadcastMethod = domesticClass.getDeclaredMethod("deferBroadcast", String.class);
        Utils.evaluate(hook(deferBroadcastMethod), h -> setHookId(h, "DomesticPolicyManager#deferBroadcast"))
                .intercept(chain -> {
                    // Minimal modification: only exempt FCM heartbeat/reconnect broadcasts
                    if (chain.getArg(0) instanceof String action && CN_DEFER_BROADCAST.contains(action)) {
                        return false;
                    }
                    return chain.proceed();
                });
        deoptimize(deferBroadcastMethod);
        log(Log.INFO, TAG, "[OK] Hooked DomesticPolicyManager#deferBroadcast");
    }

    // ---------------- system_server: ListAppsManager ----------------

    private void hookListAppsManager(ClassLoader classLoader) throws ClassNotFoundException {
        var listAppsClass = classLoader.loadClass("com.miui.server.greeze.power.ListAppsManager");

        Field blackListField = null;
        try {
            blackListField = findFirstField(listAppsClass, "SYSTEM_BLACK_LIST", "mSystemBlackList");
        } catch (NoSuchFieldException e) {
            log(Log.ERROR, TAG, "[FAIL] ListAppsManager blacklist field not found", e);
        }
        Field whiteListField = null;
        try {
            whiteListField = findFirstField(listAppsClass, "USE_DATA_WHITE_LIST", "mUseDataWhiteList");
        } catch (NoSuchFieldException e) {
            log(Log.ERROR, TAG, "[FAIL] ListAppsManager whitelist field not found", e);
        }
        Field noRestrictWhiteListField = null;
        try {
            noRestrictWhiteListField = findFirstField(listAppsClass, "NO_RESTRICT_CTRL_WHITE_LIST");
        } catch (NoSuchFieldException ignored) {
        }

        final Field finalBlackListField = blackListField;
        final Field finalWhiteListField = whiteListField;
        final Field finalNoRestrictField = noRestrictWhiteListField;

        patchListAppsFields(null, finalBlackListField, finalWhiteListField, finalNoRestrictField);

        runSafely("ListAppsManager#<init>", () -> {
            var constructors = listAppsClass.getDeclaredConstructors();
            for (var ctor : constructors) {
                Utils.evaluate(hook(ctor), h -> setHookId(h, "ListAppsManager#<init>#" + ctor.getParameterCount()))
                        .intercept(chain -> {
                            try {
                                return chain.proceed();
                            } finally {
                                patchListAppsFields(chain.getThisObject(), finalBlackListField, finalWhiteListField, finalNoRestrictField);
                            }
                        });
                deoptimize(ctor);
            }
            log(Log.INFO, TAG, "[OK] Hooked ListAppsManager#<init> (black="
                    + (finalBlackListField != null ? finalBlackListField.getName() : "none")
                    + ", white=" + (finalWhiteListField != null ? finalWhiteListField.getName() : "none")
                    + ", noRestrict=" + (finalNoRestrictField != null ? finalNoRestrictField.getName() : "none") + ")");
        });

        runSafely("ListAppsManager#isInWhiteList", () -> {
            var isInWhiteListMethod = listAppsClass.getDeclaredMethod("isInWhiteList", String.class);
            Utils.evaluate(hook(isInWhiteListMethod), h -> setHookId(h, "ListAppsManager#isInWhiteList"))
                    .intercept(chain -> {
                        if (chain.getArg(0) instanceof String pkg && GMS_PACKAGE_NAME.equals(pkg)) {
                            patchListAppsFields(chain.getThisObject(), finalBlackListField, finalWhiteListField, finalNoRestrictField);
                            return true;
                        }
                        return chain.proceed();
                    });
            deoptimize(isInWhiteListMethod);
            log(Log.INFO, TAG, "[OK] Hooked ListAppsManager#isInWhiteList");
        });

        runSafely("ListAppsManager#isIncludeSystemBlack", () -> {
            Method isIncludeBlackMethod;
            try {
                isIncludeBlackMethod = listAppsClass.getDeclaredMethod("isIncludeSystemBlack", int.class);
            } catch (NoSuchMethodException e) {
                log(Log.INFO, TAG, "[SKIP] ListAppsManager#isIncludeSystemBlack not present");
                return;
            }
            Field mModeField = listAppsClass.getDeclaredField("mMode");
            mModeField.setAccessible(true);
            Utils.evaluate(hook(isIncludeBlackMethod), h -> setHookId(h, "ListAppsManager#isIncludeSystemBlack"))
                    .intercept(chain -> {
                        if (finalBlackListField != null) {
                            try {
                                if (getFieldValue(finalBlackListField, chain.getThisObject()) instanceof List<?> list) {
                                    list.remove(GMS_PACKAGE_NAME);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                        try {
                            if (chain.getArg(0) instanceof Integer uid) {
                                Object mode = mModeField.get(chain.getThisObject());
                                if (mode != null) {
                                    Object service = mode.getClass().getMethod("getService").invoke(mode);
                                    if (service != null) {
                                        Method getPkgs = service.getClass().getMethod("getPackageNamesFromUid", int.class);
                                        if (getPkgs.invoke(service, uid) instanceof String[] pkgs) {
                                            for (String p : pkgs) {
                                                if (GMS_PACKAGE_NAME.equals(p)) {
                                                    return false;
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                        return chain.proceed();
                    });
            deoptimize(isIncludeBlackMethod);
            log(Log.INFO, TAG, "[OK] Hooked ListAppsManager#isIncludeSystemBlack(int)");
        });
    }

    @SuppressWarnings("unchecked")
    private void patchListAppsFields(Object instance, Field blackListField, Field whiteListField, Field noRestrictField) {
        if (blackListField != null && (instance != null || Modifier.isStatic(blackListField.getModifiers()))) {
            try {
                if (getFieldValue(blackListField, instance) instanceof List<?> list) {
                    list.remove(GMS_PACKAGE_NAME);
                }
            } catch (Throwable e) {
                log(Log.ERROR, TAG, "Failed to remove GMS from " + blackListField.getName(), e);
            }
        }
        if (whiteListField != null && (instance != null || Modifier.isStatic(whiteListField.getModifiers()))) {
            try {
                if (getFieldValue(whiteListField, instance) instanceof Set<?> set) {
                    ((Set<String>) set).add(GMS_PACKAGE_NAME);
                }
            } catch (Throwable e) {
                log(Log.ERROR, TAG, "Failed to add GMS to " + whiteListField.getName(), e);
            }
        }
        if (noRestrictField != null && (instance != null || Modifier.isStatic(noRestrictField.getModifiers()))) {
            try {
                if (getFieldValue(noRestrictField, instance) instanceof List<?> list) {
                    List<String> strList = (List<String>) list;
                    if (!strList.contains(GMS_PACKAGE_NAME)) {
                        strList.add(GMS_PACKAGE_NAME);
                    }
                }
            } catch (Throwable e) {
                log(Log.ERROR, TAG, "Failed to add GMS to " + noRestrictField.getName(), e);
            }
        }
    }

    // ---------------- system_server: ProcessPolicy & AwareResourceControl ----------------

    @SuppressWarnings("unchecked")
    private void hookProcessPolicy(ClassLoader classLoader) throws ClassNotFoundException, NoSuchMethodException {
        var processPolicyClass = classLoader.loadClass("com.android.server.am.ProcessPolicy");
        var getWhiteListMethod = processPolicyClass.getDeclaredMethod("getWhiteList", int.class);
        Utils.evaluate(hook(getWhiteListMethod), h -> setHookId(h, "ProcessPolicy#getWhiteList"))
                .intercept(chain -> {
                    var result = chain.proceed();
                    if (chain.getArg(0) instanceof Integer flags && (flags & 1) != 0) {
                        if (result instanceof List<?> list
                                && getWhiteListMethod.getReturnType().isAssignableFrom(java.util.ArrayList.class)) {
                            hit("processPolicy");
                            return FcmPolicy.withGms(list);
                        }
                    }
                    return result;
                });
        log(Log.INFO, TAG, "[OK] Hooked ProcessPolicy#getWhiteList");
    }

    private void hookAwareResourceControl(ClassLoader classLoader) throws ClassNotFoundException {
        var awareClass = classLoader.loadClass("com.miui.server.greeze.power.AwareResourceControl");

        runSafely("AwareResourceControl#<init>", () -> {
            var noNetField = awareClass.getDeclaredField("mNoNetworkBlackUids");
            noNetField.setAccessible(true);
            var constructors = awareClass.getDeclaredConstructors();
            for (var ctor : constructors) {
                Utils.evaluate(hook(ctor), h -> setHookId(h, "AwareResourceControl#<init>#" + ctor.getParameterCount()))
                        .intercept(chain -> {
                            try {
                                return chain.proceed();
                            } finally {
                                try {
                                    if (noNetField.get(chain.getThisObject()) instanceof List<?> list) {
                                        list.remove(GMS_PACKAGE_NAME);
                                    }
                                } catch (Throwable e) {
                                    log(Log.ERROR, TAG, "Failed to modify AwareResourceControl.mNoNetworkBlackUids", e);
                                }
                            }
                        });
                deoptimize(ctor);
            }
            log(Log.INFO, TAG, "[OK] Hooked AwareResourceControl#<init>");
        });

        runSafely("AwareResourceControl#isNetworkDisableAble", () -> {
            Method method;
            try {
                method = awareClass.getDeclaredMethod("isNetworkDisableAble", String.class);
            } catch (NoSuchMethodException e) {
                log(Log.INFO, TAG, "[SKIP] AwareResourceControl#isNetworkDisableAble not present");
                return;
            }
            Utils.evaluate(hook(method), h -> setHookId(h, "AwareResourceControl#isNetworkDisableAble"))
                    .intercept(chain -> {
                        if (chain.getArg(0) instanceof String name && GMS_PACKAGE_NAME.equals(name)) {
                            return false;
                        }
                        return chain.proceed();
                    });
            deoptimize(method);
            log(Log.INFO, TAG, "[OK] Hooked AwareResourceControl#isNetworkDisableAble");
        });
    }

    // ---------------- system_server: Broadcast / AutoStart / Notification / AMS ----------------

    private void hookBroadcastQueueModernStubImpl(ClassLoader classLoader)
            throws ClassNotFoundException, NoSuchFieldException {
        var stubClass = classLoader.loadClass("com.android.server.am.BroadcastQueueModernStubImpl");
        var queueClass = classLoader.loadClass("com.android.server.am.BroadcastQueue");
        var recordClass = classLoader.loadClass("com.android.server.am.BroadcastRecord");
        var callerPackageField = recordClass.getDeclaredField("callerPackage");
        callerPackageField.setAccessible(true);
        var intentField = recordClass.getDeclaredField("intent");
        intentField.setAccessible(true);

        // Intentionally DO NOT hook BroadcastQueueModernStubImpl#checkReceiverIfRestricted:
        // short-circuiting it to false skips GreezeManagerService#isRestrictReceiver -> thawUidAsync,
        // leaving frozen target apps frozen ("No response to broadcast"). Unfreezing is handled cleanly
        // via GreezeManagerService#isAllowBroadcast + #checkImmobulusModeRestrict instead.
        runSafely("BroadcastQueueModernStubImpl#checkApplicationAutoStart", () -> {
            var checkAutoStartMethod = stubClass.getDeclaredMethod(
                    "checkApplicationAutoStart", queueClass, recordClass, ResolveInfo.class);
            Utils.evaluate(hook(checkAutoStartMethod), h -> setHookId(h, "BroadcastQueueModernStubImpl#checkApplicationAutoStart"))
                    .intercept(chain -> {
                        if (policy.mode() != Utils.MODE_GMS_ONLY) {
                            try {
                                var broadcastRecord = chain.getArg(1);
                                if (callerPackageField.get(broadcastRecord) instanceof String callerPackage
                                        && GMS_PACKAGE_NAME.equals(callerPackage)
                                        && intentField.get(broadcastRecord) instanceof Intent intent
                                        && ACTION_REMOTE_INTENT.equals(intent.getAction())
                                        && isPackageAllowed(resolveTargetPackage(intent))) {
                                    hit("broadcastAutoStart");
                                    return true;
                                }
                            } catch (Throwable e) {
                                log(Log.ERROR, TAG, "Failed in BroadcastQueueModernStubImpl#checkApplicationAutoStart", e);
                            }
                        }
                        return chain.proceed();
                    });
            deoptimize(checkAutoStartMethod);
            log(Log.INFO, TAG, "[OK] Hooked BroadcastQueueModernStubImpl#checkApplicationAutoStart");
        });
    }

    private void hookAutoStartManagerServiceStubImpl(ClassLoader classLoader)
            throws ClassNotFoundException, NoSuchMethodException {
        var autoStartClass = classLoader.loadClass("com.android.server.am.AutoStartManagerServiceStubImpl");
        var isAllowMethod = autoStartClass.getDeclaredMethod(
                "isAllowStartService", Context.class, Intent.class, int.class, int.class);
        Utils.evaluate(hook(isAllowMethod), h -> setHookId(h, "AutoStartManagerServiceStubImpl#isAllowStartService"))
                .intercept(chain -> {
                    if (chain.getArg(1) instanceof Intent intent
                            && policy.allowsService(intent.getAction(), resolveTargetPackage(intent))) {
                        hit("firebaseService");
                        return true;
                    }
                    return chain.proceed();
                });
        deoptimize(isAllowMethod);
        log(Log.INFO, TAG, "[OK] Hooked AutoStartManagerServiceStubImpl#isAllowStartService(4-arg)");
    }


    private static PowerExemptionManager powerExemptionManager = null;

    @RequiresApi(Build.VERSION_CODES.S)
    private static PowerExemptionManager getPowerExemptionManager(Context context) {
        if (powerExemptionManager == null) {
            powerExemptionManager = new PowerExemptionManager(context);
        }
        return powerExemptionManager;
    }

    private void hookActivityManagerService(ClassLoader classLoader)
            throws ClassNotFoundException, NoSuchMethodException, NoSuchFieldException {
        var amsClass = classLoader.loadClass("com.android.server.am.ActivityManagerService");
        var mContextField = amsClass.getDeclaredField("mContext");
        mContextField.setAccessible(true);
        var iAppThreadClass = classLoader.loadClass("android.app.IApplicationThread");
        var iIntentReceiverClass = classLoader.loadClass("android.content.IIntentReceiver");
        var processRecordClass = classLoader.loadClass("com.android.server.am.ProcessRecord");
        var infoField = processRecordClass.getDeclaredField("info");
        infoField.setAccessible(true);
        Method getRecordMethod = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? amsClass.getDeclaredMethod("getRecordForAppLOSP", iAppThreadClass)
                : amsClass.getDeclaredMethod("getRecordForAppLocked", iAppThreadClass);
        Method broadcastMethod;
        int intentArgIndex;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intentArgIndex = 2;
            broadcastMethod = amsClass.getDeclaredMethod("broadcastIntentWithFeature",
                    iAppThreadClass, String.class,
                    Intent.class, String.class, iIntentReceiverClass,
                    int.class, String.class, Bundle.class,
                    String[].class, String[].class,
                    String[].class, int.class, Bundle.class,
                    boolean.class, boolean.class, int.class);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            intentArgIndex = 2;
            broadcastMethod = amsClass.getDeclaredMethod("broadcastIntentWithFeature",
                    iAppThreadClass, String.class,
                    Intent.class, String.class, iIntentReceiverClass,
                    int.class, String.class, Bundle.class,
                    String[].class, String[].class, int.class, Bundle.class,
                    boolean.class, boolean.class, int.class);
        } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.R) {
            intentArgIndex = 2;
            broadcastMethod = amsClass.getDeclaredMethod("broadcastIntentWithFeature",
                    iAppThreadClass, String.class,
                    Intent.class, String.class, iIntentReceiverClass,
                    int.class, String.class, Bundle.class,
                    String[].class, int.class, Bundle.class,
                    boolean.class, boolean.class, int.class);
        } else {
            intentArgIndex = 1;
            broadcastMethod = amsClass.getDeclaredMethod("broadcastIntent",
                    iAppThreadClass,
                    Intent.class, String.class, iIntentReceiverClass,
                    int.class, String.class, Bundle.class,
                    String[].class, int.class, Bundle.class,
                    boolean.class, boolean.class, int.class);
        }
        Utils.evaluate(hook(broadcastMethod), h -> setHookId(h, "ActivityManagerService#" + broadcastMethod.getName()))
                .intercept(chain -> {
                    if (policy.mode() != Utils.MODE_GMS_ONLY && chain.getArg(intentArgIndex) instanceof Intent intent) {
                        try {
                            if (ACTION_REMOTE_INTENT.equals(intent.getAction())
                                    && getInvoker(getRecordMethod).invoke(chain.getThisObject(), chain.getArg(0)) instanceof Object app
                                    && infoField.get(app) instanceof ApplicationInfo info
                                    && GMS_PACKAGE_NAME.equals(info.packageName)) {
                                String targetPkg = resolveTargetPackage(intent);
                                if (isPackageAllowed(targetPkg)) {
                                    // The broadcast flag must survive failure of the optional power exemption.
                                    intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
                                    hit("fcmBroadcast");
                                    try {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                                                && mContextField.get(chain.getThisObject()) instanceof Context context) {
                                            getPowerExemptionManager(context).addToTemporaryAllowList(
                                                    targetPkg, 102, "GOOGLE_C2DM", 2000);
                                            hit("temporaryAllow");
                                        }
                                    } catch (Throwable error) {
                                        hit("allowError");
                                        log(Log.WARN, TAG, "[WARN] Temporary allowlist unavailable", error);
                                    }
                                }
                            }
                        } catch (Throwable e) {
                            log(Log.ERROR, TAG, "Failed in ActivityManagerService#broadcastIntent", e);
                        }
                    }
                    return chain.proceed();
                });
        deoptimize(broadcastMethod);
        log(Log.INFO, TAG, "[OK] Hooked ActivityManagerService#" + broadcastMethod.getName()
                + " (mode=" + modeName(policy.mode()) + ", allowList=" + policy.packages().size() + ")");
    }

    // ---------------- com.miui.powerkeeper ----------------

    /**
     * Deep-sleep standby network exemption (non-obfuscated public/private methods in AppStandbyController).
     * Verified on Xiaomi 15 OS4.0.5.0:
     *   updateRuleForUidLocked(uid, rule=1) -> setUidState(uid, allow=false) -> DeviceIdlePolicyHelper.r(uid, true)
     * setUidState is the SOLE caller of DeviceIdlePolicyHelper.r(int, boolean) in PowerKeeper.apk,
     * so hooking updateRuleForUidLocked + setUidState covers the entire chain without relying on obfuscated names,
     * and checks UserHandle appId to cover User 0, secondary users, and Dual-App User 999.
     */
    private void hookAppStandbyController(ClassLoader classLoader) throws ClassNotFoundException {
        var standbyClass = classLoader.loadClass("com.miui.powerkeeper.controller.AppStandbyController");
        Field mContextField = null;
        try {
            mContextField = findFirstField(standbyClass, "mContext");
        } catch (NoSuchFieldException e) {
            log(Log.WARN, TAG, "[WARN] AppStandbyController.mContext not found (will use ActivityThread fallback)");
        }
        final Field finalContextField = mContextField;

        // 1) updateRuleForUidLocked(int uid, int rule): rule==1 means restrict standby network -> rewrite to 0
        runSafely("AppStandbyController#updateRuleForUidLocked", () -> {
            var method = standbyClass.getDeclaredMethod("updateRuleForUidLocked", int.class, int.class);
            Utils.evaluate(hook(method), h -> setHookId(h, "AppStandbyController#updateRuleForUidLocked"))
                    .intercept(chain -> {
                        if (chain.getArg(0) instanceof Integer uid
                                && chain.getArg(1) instanceof Integer rule
                                && rule == 1
                                && isGmsAppUid(uid, chain.getThisObject(), finalContextField)) {
                            hit("standbyRule");
                            log(Log.INFO, TAG, "[EXEMPT] AppStandbyController.updateRuleForUidLocked uid=" + uid + " rule 1->0");
                            var args = chain.getArgs().toArray();
                            args[1] = 0;
                            return chain.proceed(args);
                        }
                        return chain.proceed();
                    });
            deoptimize(method);
            log(Log.INFO, TAG, "[OK] Hooked AppStandbyController#updateRuleForUidLocked(int, int)");
        });

        // 2) setUidState(int uid, boolean allow): sole caller of DeviceIdlePolicyHelper.r(uid, !allow)
        runSafely("AppStandbyController#setUidState", () -> {
            var method = standbyClass.getDeclaredMethod("setUidState", int.class, boolean.class);
            Utils.evaluate(hook(method), h -> setHookId(h, "AppStandbyController#setUidState"))
                    .intercept(chain -> {
                        if (chain.getArg(0) instanceof Integer uid
                                && chain.getArg(1) instanceof Boolean allow
                                && !allow
                                && isGmsAppUid(uid, chain.getThisObject(), finalContextField)) {
                            hit("standbyUid");
                            log(Log.INFO, TAG, "[EXEMPT] AppStandbyController.setUidState uid=" + uid + " allow false->true");
                            var args = chain.getArgs().toArray();
                            args[1] = Boolean.TRUE;
                            return chain.proceed(args);
                        }
                        return chain.proceed();
                    });
            deoptimize(method);
            log(Log.INFO, TAG, "[OK] Hooked AppStandbyController#setUidState(int, boolean)");
        });
    }

    private void hookNetdExecutor(ClassLoader classLoader) throws ClassNotFoundException {
        var netdClass = classLoader.loadClass("com.miui.powerkeeper.utils.NetdExecutor");

        // HyperOS 4: setGmsDnsBlockerState(int, boolean) has 0 direct callers on OS4.0.5.0.
        // Disabled by default per minimal-modification principle; kept ready if future OTA activates it.
        if (ENABLE_NETD_DNS_BLOCKER_HOOK) {
            try {
                var setDnsBlockerMethod = netdClass.getDeclaredMethod("setGmsDnsBlockerState", int.class, boolean.class);
                Utils.evaluate(hook(setDnsBlockerMethod), h -> setHookId(h, "NetdExecutor#setGmsDnsBlockerState"))
                        .intercept(chain -> {
                            var args = chain.getArgs().toArray();
                            args[1] = false;
                            return chain.proceed(args);
                        });
                deoptimize(setDnsBlockerMethod);
                log(Log.INFO, TAG, "[OK] Hooked NetdExecutor#setGmsDnsBlockerState(int, boolean)");
                return;
            } catch (NoSuchMethodException ignored) {
            }
        } else {
            log(Log.INFO, TAG, "[SKIP] NetdExecutor#setGmsDnsBlockerState disabled by default on HyperOS 4");
        }

        // HyperOS 3 legacy fallback
        try {
            var initGmsChainMethod = netdClass.getDeclaredMethod("initGmsChain", String.class, int.class, String.class);
            Utils.evaluate(hook(initGmsChainMethod), h -> setHookId(h, "NetdExecutor#initGmsChain"))
                    .intercept(chain -> {
                        var args = chain.getArgs().toArray();
                        args[2] = "ACCEPT";
                        return chain.proceed(args);
                    });
            deoptimize(initGmsChainMethod);
            log(Log.INFO, TAG, "[OK] Hooked NetdExecutor#initGmsChain (legacy)");
        } catch (NoSuchMethodException ignored) {
        }
    }

    private void hookGmsObserver(ClassLoader classLoader) throws ClassNotFoundException {
        var observerClass = classLoader.loadClass("com.miui.powerkeeper.utils.GmsObserver");
        boolean hookedHyperOS4 = false;

        try {
            var reachMethod = observerClass.getDeclaredMethod("onGoogleReachabilityChanged", boolean.class);
            Utils.evaluate(hook(reachMethod), h -> setHookId(h, "GmsObserver#onGoogleReachabilityChanged"))
                    .intercept(chain -> {
                        var args = chain.getArgs().toArray();
                        args[0] = true;
                        return chain.proceed(args);
                    });
            deoptimize(reachMethod);
            hookedHyperOS4 = true;
            log(Log.INFO, TAG, "[OK] Hooked GmsObserver#onGoogleReachabilityChanged(boolean)");
        } catch (NoSuchMethodException ignored) {
        }

        try {
            var updateFwMethod = observerClass.getDeclaredMethod("updateFrameworkGmsNetStatus", boolean.class);
            Utils.evaluate(hook(updateFwMethod), h -> setHookId(h, "GmsObserver#updateFrameworkGmsNetStatus"))
                    .intercept(chain -> {
                        var args = chain.getArgs().toArray();
                        args[0] = false;
                        return chain.proceed(args);
                    });
            deoptimize(updateFwMethod);
            hookedHyperOS4 = true;
            log(Log.INFO, TAG, "[OK] Hooked GmsObserver#updateFrameworkGmsNetStatus(boolean)");
        } catch (NoSuchMethodException ignored) {
        }

        if (hookedHyperOS4) {
            return;
        }

        Hooker legacyHooker = chain -> {
            var args = chain.getArgs().toArray();
            args[0] = false;
            return chain.proceed(args);
        };
        int legacyCount = 0;
        for (String name : new String[]{"updateGmsAlarm", "updateGmsNetWork", "updateGoogleReletivesWakelock"}) {
            try {
                var m = observerClass.getDeclaredMethod(name, boolean.class);
                Utils.evaluate(hook(m), h -> setHookId(h, "GmsObserver#" + name)).intercept(legacyHooker);
                deoptimize(m);
                legacyCount++;
                log(Log.INFO, TAG, "[OK] Hooked GmsObserver#" + name + " (legacy)");
            } catch (NoSuchMethodException ignored) {
            }
        }
        if (legacyCount == 0) {
            log(Log.ERROR, TAG, "[FAIL] GmsObserver: no known HyperOS 4 or legacy methods found");
        }
    }

    @SuppressWarnings("unchecked")
    private void hookGlobalFeatureConfigureHelper(ClassLoader classLoader) throws ClassNotFoundException {
        var helperClass = classLoader.loadClass("com.miui.powerkeeper.provider.GlobalFeatureConfigureHelper");
        Hooker addGmsHooker = chain -> {
            var result = chain.proceed();
            if (result instanceof List<?>) {
                var whiteList = (List<String>) result;
                if (!whiteList.contains(GMS_PACKAGE_NAME)) {
                    whiteList.add(GMS_PACKAGE_NAME);
                }
            }
            return result;
        };

        int hookedCount = 0;
        try {
            var mBundle = helperClass.getDeclaredMethod("getDozeWhiteListApps", Bundle.class);
            Utils.evaluate(hook(mBundle), h -> setHookId(h, "GlobalFeatureConfigureHelper#getDozeWhiteListApps(Bundle)"))
                    .intercept(addGmsHooker);
            hookedCount++;
            log(Log.INFO, TAG, "[OK] Hooked GlobalFeatureConfigureHelper#getDozeWhiteListApps(Bundle)");
        } catch (NoSuchMethodException ignored) {
        }
        try {
            var mContext = helperClass.getDeclaredMethod("getDozeWhiteListApps", Context.class);
            Utils.evaluate(hook(mContext), h -> setHookId(h, "GlobalFeatureConfigureHelper#getDozeWhiteListApps(Context)"))
                    .intercept(addGmsHooker);
            hookedCount++;
            log(Log.INFO, TAG, "[OK] Hooked GlobalFeatureConfigureHelper#getDozeWhiteListApps(Context)");
        } catch (NoSuchMethodException ignored) {
        }
        if (hookedCount == 0) {
            log(Log.ERROR, TAG, "[FAIL] GlobalFeatureConfigureHelper#getDozeWhiteListApps not found");
        }
    }
}
