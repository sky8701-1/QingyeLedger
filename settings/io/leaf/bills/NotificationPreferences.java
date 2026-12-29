package io.leaf.bills;

import android.content.SharedPreferences;
import java.util.Collections;
import java.util.HashSet;

/** Shared by notification capture, simulation and the settings screen. */
final class NotificationPreferences {
    private NotificationPreferences(){}

    static boolean captureEnabled(SharedPreferences p){
        return p.getBoolean("capture",true);
    }

    static void setCaptureEnabled(SharedPreferences p,boolean enabled){
        p.edit().putBoolean("capture",enabled).apply();
    }

    static Rules.Config rules(SharedPreferences p){
        Rules.Config r=new Rules.Config();
        r.loose=p.getBoolean("loose",true);
        r.useWords=p.getBoolean("wordSwitch",true);
        r.words.clear();
        r.words.addAll(p.getStringSet("filterWords",Rules.DEFAULTS));
        r.disabled.addAll(p.getStringSet("inactiveWords",Collections.emptySet()));
        r.banks.addAll(p.getStringSet("enabledBanks",Collections.emptySet()));
        return r;
    }

    static void saveRules(SharedPreferences p,Rules.Config r){
        p.edit().putBoolean("loose",r.loose).putBoolean("wordSwitch",r.useWords)
            .putStringSet("filterWords",new HashSet<>(r.words))
            .putStringSet("inactiveWords",new HashSet<>(r.disabled))
            .putStringSet("enabledBanks",new HashSet<>(r.banks)).apply();
    }
}
