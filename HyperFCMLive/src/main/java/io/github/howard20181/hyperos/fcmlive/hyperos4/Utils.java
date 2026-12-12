package io.github.howard20181.hyperos.fcmlive.hyperos4;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

public final class Utils {
    public static final String PREFS_GROUP = "hyperos4_fcm_settings";
    public static final String KEY_WAKEUP_MODE = "wakeup_mode";
    public static final String KEY_DIAGNOSTICS = "hit_diagnostics";
    public static final String KEY_ALLOW_LIST = "fcm_allow_list";

    public static final int MODE_WHITELIST = 0;
    public static final int MODE_GLOBAL = 1;
    public static final int MODE_GMS_ONLY = 2;

    // Used only on first setup or when the user explicitly restores the preset.
    public static final Set<String> DEFAULT_ALLOW_LIST = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "ai.x.grok",
            "anonymous.sns.community.gravity",
            "com.abilvcha.main",
            "com.absinthe.libchecker",
            "com.alibaba.android.rimet",
            "com.android.imsserviceentitlement",
            "com.android.vending",
            "com.apple.android.music",
            "com.clover.daysmatter",
            "com.discord",
            "com.duolingo",
            "com.fortress.sim",
            "com.fruit.goodgood",
            "com.google.android.apps.googlevoice",
            "com.google.android.apps.maps",
            "com.google.android.gm",
            "com.google.android.gms",
            "com.google.android.youtube",
            "com.google.ar.core",
            "com.jiaohua_browser",
            "com.microsoft.copilot",
            "com.microsoft.office.outlook",
            "com.microsoft.skydrive",
            "com.openai.sora",
            "com.rise.automatic.autoclicker.clicker",
            "com.shazam.android",
            "com.spotify.music",
            "com.tencent.mm",
            "com.twitter.android",
            "com.warpengine.viggle",
            "com.whatsapp",
            "com.xiaomi.finddevice",
            "com.zhiliaoapp.musically",
            "io.github.mobodev.heartbeatfixerforgcm",
            "io.heckel.ntfy",
            "jp.naver.line.android",
            "jp.pxv.android",
            "mark.via.gp",
            "org.moegirl.moegirlview",
            "org.telegram.group",
            "org.telegram.messenger",
            "org.thunderdog.challegram",
            "org.wikipedia",
            "org.zwanoo.android.speedtest",
            "visaindex.app.visaindex_app"
    )));

    private Utils() {
    }

    public static <T> T evaluate(T target, Consumer<T> action) {
        action.accept(target);
        return target;
    }
}
