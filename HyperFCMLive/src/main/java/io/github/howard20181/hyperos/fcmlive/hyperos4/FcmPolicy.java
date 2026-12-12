package io.github.howard20181.hyperos.fcmlive.hyperos4;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

record FcmPolicy(int mode, Set<String> packages, boolean diagnostics) {
    FcmPolicy {
        packages = Collections.unmodifiableSet(new HashSet<>(packages));
    }

    static FcmPolicy defaults() {
        return new FcmPolicy(Utils.MODE_WHITELIST, Utils.DEFAULT_ALLOW_LIST, false);
    }

    boolean allows(String pkg) {
        return pkg != null && !pkg.isEmpty() && (mode == Utils.MODE_GLOBAL
                || (mode == Utils.MODE_WHITELIST && packages.contains(pkg)));
    }

    boolean allowsService(String action, String target) {
        return "com.google.firebase.MESSAGING_EVENT".equals(action) && allows(target);
    }

    static List<Object> withGms(List<?> original) {
        List<Object> copy = new ArrayList<>(original);
        for (String pkg : new String[]{"com.google.android.gms", "com.google.android.gms.persistent"})
            if (!copy.contains(pkg)) copy.add(pkg);
        return copy;
    }

    static final class Hits {
        private final ConcurrentHashMap<String, AtomicInteger> counts = new ConcurrentHashMap<>();
        int increment(String event) {
            return counts.computeIfAbsent(event, ignored -> new AtomicInteger()).incrementAndGet();
        }
    }
}
