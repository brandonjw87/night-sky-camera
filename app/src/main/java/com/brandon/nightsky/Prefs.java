package com.brandon.nightsky;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.brandon.nightsky.processing.Preset;
import com.brandon.nightsky.processing.SettingsFile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Saved choices and what the app has learned about this phone's camera. They carry a version (E6): the first time
 * an updated app reads them, settings from an older version are brought up to date ({@link SettingsFile#migrate}),
 * never reset. Every key is either in {@link SettingsFile}'s lists (and so in the settings file) or there as kept
 * on the phone only.
 */
final class Prefs {
    static final int[] DURATIONS_MIN = {1, 2, 3, 5, 10, 20, 30};
    /**
     * A time lapse's lengths (2.5): it needs at least {@code TimeLapse.MIN_UNITS} frames (10 minutes gives 37 even at the
     * longest frames, 16 s), and longer nights make longer films.
     */
    static final int[] LAPSE_DURATIONS_MIN = {10, 15, 20, 30, 45, 60, 90};
    /** The length a time lapse starts at when the one set isn't one of its own. */
    static final int LAPSE_DEFAULT_MIN = 30;

    /** The lengths offered in a mode. */
    static int[] durations(boolean timelapse) {
        return timelapse ? LAPSE_DURATIONS_MIN : DURATIONS_MIN;
    }

    private final SharedPreferences sp;
    /** Whether this process has checked the settings' version. */
    private static boolean checked;

    Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("nightsky", Context.MODE_PRIVATE);
        synchronized (Prefs.class) {
            if (!checked) {
                checked = true;
                migrate();
            }
        }
    }

    /**
     * Settings from an older version (1.1 and before had no version; nothing stored at all is a new install) are
     * brought up to {@link SettingsFile#VERSION}. A newer version's settings (after going back to an older app)
     * are left as they are.
     */
    private void migrate() {
        int v = sp.getInt(SettingsFile.VERSION_KEY, 0);
        if (v >= SettingsFile.VERSION) return;
        Map<String, ?> all = sp.getAll();
        int from = v > 0 ? v : all.isEmpty() ? SettingsFile.VERSION : 1;
        Map<String, Object> m = new HashMap<String, Object>(all);
        List<String> notes = SettingsFile.migrate(m, from);
        SharedPreferences.Editor e = sp.edit();
        for (Map.Entry<String, Object> x : m.entrySet()) {
            Object old = all.get(x.getKey());
            if (old == null || !old.equals(x.getValue())) put(e, x.getKey(), x.getValue());
        }
        e.putInt(SettingsFile.VERSION_KEY, SettingsFile.VERSION);
        e.putString("settingsMigrated", from == SettingsFile.VERSION ? "" : "from version " + from + " on "
                + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(new java.util.Date())
                + (notes.isEmpty() ? "" : ": " + android.text.TextUtils.join("; ", notes)));
        // at once, before anything reads the new settings
        e.commit();
        if (from != SettingsFile.VERSION) android.util.Log.i("NightSky", "settings brought up from version " + from + ": " + notes);
    }

    /** Stores a value with its own type. */
    static void put(SharedPreferences.Editor e, String k, Object v) {
        if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
        else if (v instanceof Integer) e.putInt(k, (Integer) v);
        else if (v instanceof Long) e.putLong(k, (Long) v);
        else if (v instanceof Float) e.putFloat(k, (Float) v);
        else if (v instanceof String) e.putString(k, (String) v);
    }

    /** Everything stored, for the settings file. */
    Map<String, ?> all() {
        return sp.getAll();
    }

    SharedPreferences.Editor edit() {
        return sp.edit();
    }

    /** What the last update did to the settings ("" if nothing), for the next session's log. */
    String settingsMigrated() {
        return sp.getString("settingsMigrated", "");
    }

    void clearSettingsMigrated() {
        sp.edit().putString("settingsMigrated", "").apply();
    }

    boolean trails() {
        return sp.getBoolean("trails", false);
    }

    void setTrails(boolean v) {
        sp.edit().putBoolean("trails", v).apply();
    }

    /** The Earth's turn mode (2.2): a deep photo and its looping clip of the Earth turning. Never with trails. */
    boolean earth() {
        return sp.getBoolean("earth", false) && !trails();
    }

    /** The time lapse mode (2.5): a deep photo and the whole night as a video. Never with trails or the Earth's turn. */
    boolean timelapse() {
        return sp.getBoolean("timelapse", false) && !trails() && !earth();
    }

    /** The mode at once: star trails, the Earth's turn, the time lapse, or (all false) deep sky. */
    void setMode(boolean trails, boolean earth, boolean timelapse) {
        sp.edit().putBoolean("trails", trails).putBoolean("earth", earth && !trails)
                .putBoolean("timelapse", timelapse && !trails && !earth).apply();
    }

    /** How the time lapse looks (2.5): "sky", "trails" or "comet" ({@code TimeLapse.Style}). */
    String lapseStyle() {
        return sp.getString("lapseStyle", "sky");
    }

    void setLapseStyle(String v) {
        sp.edit().putString("lapseStyle", v).apply();
    }

    /** Bright-star brackets (2.2): a short frame after every few long ones, for the brightest stars' real colour. */
    boolean brackets() {
        return sp.getBoolean("brackets", true);
    }

    void setBrackets(boolean v) {
        sp.edit().putBoolean("brackets", v).apply();
    }

    int durationMin() {
        return sp.getInt("durationMin", 5);
    }

    void setDurationMin(int v) {
        sp.edit().putInt("durationMin", v).apply();
    }

    /** Picture brightness, 0..1 (0.5 = natural dark sky). */
    float brightness() {
        return sp.getFloat("brightness", 0.5f);
    }

    void setBrightness(float v) {
        sp.edit().putFloat("brightness", v).apply();
    }

    boolean sounds() {
        return sp.getBoolean("sounds", true);
    }

    void setSounds(boolean v) {
        sp.edit().putBoolean("sounds", v).apply();
    }

    boolean saveDng() {
        return sp.getBoolean("saveDng", true);
    }

    void setSaveDng(boolean v) {
        sp.edit().putBoolean("saveDng", v).apply();
    }

    /** Serve the remote viewer during sessions (local network only, with a secret link). */
    boolean remoteViewer() {
        return sp.getBoolean("remoteViewer", true);
    }

    void setRemoteViewer(boolean v) {
        sp.edit().putBoolean("remoteViewer", v).apply();
    }

    // ---- Mission Control (2.3) ----

    /** The stars named by you (NamedStars' JSON; "" for none). */
    String namedStars() {
        return sp.getString("namedStars", "");
    }

    void setNamedStars(String json) {
        sp.edit().putString("namedStars", json == null ? "" : json).apply();
    }

    /** The mission patches earned and the missions flown (Patches' JSON; "" for none yet). */
    String missionPatches() {
        return sp.getString("missionPatches", "");
    }

    void setMissionPatches(String json) {
        sp.edit().putString("missionPatches", json == null ? "" : json).apply();
    }

    /** How the stack removes satellites, planes and other outliers: a Rejection.Method name, AUTO to choose. */
    String rejection() {
        return sp.getString("rejection", "AUTO");
    }

    void setRejection(String v) {
        sp.edit().putString("rejection", v).apply();
    }

    /** Whether the home screen shows its advanced settings. */
    boolean advancedOpen() {
        return sp.getBoolean("advancedOpen", false);
    }

    void setAdvancedOpen(boolean v) {
        sp.edit().putBoolean("advancedOpen", v).apply();
    }

    int countdownSec() {
        return sp.getInt("countdownSec", 5);
    }

    // ---- presets and sites (E6) ----

    /** The preset whose settings are in place ("" when they were set by hand and match none). */
    String preset() {
        return sp.getString("preset", "");
    }

    void setPreset(String id) {
        sp.edit().putString("preset", id).apply();
    }

    /** When a setting was last changed by hand (Unix ms): a saved site's preset doesn't replace it for an hour. */
    long handPickedMs() {
        return sp.getLong("handPickedMs", 0L);
    }

    void setHandPicked(long ms) {
        sp.edit().putLong("handPickedMs", ms).apply();
    }

    /** At a saved site, use its preset by itself (and say so). */
    boolean autoSite() {
        return sp.getBoolean("autoSite", true);
    }

    void setAutoSite(boolean v) {
        sp.edit().putBoolean("autoSite", v).apply();
    }

    /** Keep capturing until the session's length of clear sky is in, for up to three times as long (A3). */
    boolean collectClear() {
        return sp.getBoolean("collectClear", false);
    }

    void setCollectClear(boolean v) {
        sp.edit().putBoolean("collectClear", v).apply();
    }

    /** Also save the cloud-blur version: the plain average, where drifting clouds turn into soft streaks (C7). */
    boolean blend() {
        return sp.getBoolean("blend", false);
    }

    void setBlend(boolean v) {
        sp.edit().putBoolean("blend", v).apply();
    }

    /**
     * Save each photo with its video (1.8): the frames adding up, or the trails drawing, ending on the photo, inside it
     * as a Motion Photo that Google Photos plays.
     */
    boolean photoVideo() {
        return sp.getBoolean("photoVideo", true);
    }

    void setPhotoVideo(boolean v) {
        sp.edit().putBoolean("photoVideo", v).apply();
    }

    /**
     * Save photos as HDR photos (2.0): a screen with the headroom (this phone's) shows their stars brighter than white;
     * everything else shows them as before. The result screen shows them that way too.
     */
    boolean hdrPhotos() {
        return sp.getBoolean("hdrPhotos", true);
    }

    void setHdrPhotos(boolean v) {
        sp.edit().putBoolean("hdrPhotos", v).apply();
    }

    /**
     * The opening film (2.0) when the app is opened from its icon: {@link IntroView#COLOUR}, {@link IntroView#RED}
     * (the app's night red, for dark-adapted eyes) or {@link IntroView#OFF}.
     */
    int intro() {
        int v = sp.getInt("intro", IntroView.COLOUR);
        return v == IntroView.RED || v == IntroView.OFF ? v : IntroView.COLOUR;
    }

    void setIntro(int v) {
        sp.edit().putInt("intro", v).apply();
    }

    /** Quick developing: one stacking pass and a half-size photo (the Quick look preset). */
    boolean quick() {
        return sp.getBoolean("quick", false);
    }

    void setQuick(boolean v) {
        sp.edit().putBoolean("quick", v).apply();
    }

    /** The settings a preset holds, as they are now; its id is {@link #preset()}. */
    Preset currentPreset() {
        Preset p = new Preset();
        p.id = preset();
        p.trails = trails();
        p.durationMin = durationMin();
        p.brightness = brightness();
        p.saveDng = saveDng();
        p.rejection = rejection();
        p.keepSatellites = keepSatellites();
        p.keepMeteors = keepMeteors();
        p.collectClear = collectClear();
        p.blend = blend();
        p.quick = quick();
        p.earth = earth();
        p.timelapse = timelapse();
        return p;
    }

    /** Puts a preset's settings in place, all at once. */
    void applyPreset(Preset p) {
        sp.edit().putBoolean("trails", p.trails).putInt("durationMin", p.durationMin).putFloat("brightness", p.brightness)
                .putBoolean("saveDng", p.saveDng).putString("rejection", p.rejection).putBoolean("keepSatellites", p.keepSatellites)
                .putBoolean("keepMeteors", p.keepMeteors).putBoolean("collectClear", p.collectClear).putBoolean("blend", p.blend).putBoolean("quick", p.quick)
                .putBoolean("earth", p.earth && !p.trails).putBoolean("timelapse", p.timelapse && !p.trails && !p.earth)
                .putString("preset", p.id).apply();
    }

    /** Brandon's own presets and the saved sites, as JSON lists ("" for none). */
    String userPresetsJson() {
        return sp.getString(SettingsFile.PRESETS_KEY, "");
    }

    String sitesJson() {
        return sp.getString(SettingsFile.SITES_KEY, "");
    }

    void setUserPresetsJson(String json) {
        sp.edit().putString(SettingsFile.PRESETS_KEY, json).apply();
    }

    /** Saved at once: sites are written from the session thread and the screen (see Sites). */
    void setSitesJson(String json) {
        sp.edit().putString(SettingsFile.SITES_KEY, json).commit();
    }

    /** Key for facts about one camera under the current system build (a system update can change limits). */
    static String cameraKey(String cameraId) {
        return cameraId + "|" + Build.FINGERPRINT;
    }

    /** Longest exposure the camera has been seen to deliver in full, or 0 if never checked. */
    long verifiedExposureNs(String cameraId) {
        return sp.getLong("verifiedExp|" + cameraKey(cameraId), 0L);
    }

    /** Longest exposure the camera has been seen to cut short (it delivers less than this), or 0. */
    long clampedExposureNs(String cameraId) {
        return sp.getLong("clampedExp|" + cameraKey(cameraId), 0L);
    }

    void noteExposureDelivered(String cameraId, long requestedNs) {
        String k = "verifiedExp|" + cameraKey(cameraId);
        if (requestedNs > sp.getLong(k, 0L)) sp.edit().putLong(k, requestedNs).apply();
    }

    void noteExposureClamped(String cameraId, long requestedNs, long deliveredNs) {
        sp.edit().putLong("clampedExp|" + cameraKey(cameraId), requestedNs)
                .putLong("clampDelivered|" + cameraKey(cameraId), deliveredNs).apply();
    }

    long clampDeliveredNs(String cameraId) {
        return sp.getLong("clampDelivered|" + cameraKey(cameraId), 0L);
    }

    /**
     * Frames to take in one capture session before renewing it, learned from the camera stopping after so many in a
     * row (by the camera check, or a session's watchdog); 0 if it never has.
     */
    int renewAfter(String cameraId) {
        return sp.getInt("renewAfter|" + cameraKey(cameraId), 0);
    }

    /** What renews it: "session" (a fresh capture session) or "reopen" (closing and opening the camera). */
    String renewHow(String cameraId) {
        return sp.getString("renewHow|" + cameraKey(cameraId), "session");
    }

    /** {@code after} 0 forgets it. */
    void noteRenew(String cameraId, int after, String how) {
        SharedPreferences.Editor e = sp.edit();
        if (after <= 0) {
            e.remove("renewAfter|" + cameraKey(cameraId)).remove("renewHow|" + cameraKey(cameraId));
        } else {
            e.putInt("renewAfter|" + cameraKey(cameraId), after).putString("renewHow|" + cameraKey(cameraId),
                    "reopen".equals(how) ? "reopen" : "session");
        }
        e.apply();
    }

    /** The last camera check's findings ({@link com.brandon.nightsky.processing.CameraFacts#encode}), "" if none. */
    String cameraFacts(String cameraId) {
        return sp.getString("cameraFacts|" + cameraKey(cameraId), "");
    }

    void setCameraFacts(String cameraId, String facts) {
        sp.edit().putString("cameraFacts|" + cameraKey(cameraId), facts).apply();
    }

    /** The home screen has offered the camera check (it does once, until it's done or put off). */
    boolean checkOffered() {
        return sp.getBoolean("checkOffered", false);
    }

    void setCheckOffered() {
        sp.edit().putBoolean("checkOffered", true).apply();
    }

    /** The home screen has offered a rehearsal (2.1; it does once, until one is done or put off). */
    boolean rehearsalOffered() {
        return sp.getBoolean("rehearsalOffered", false);
    }

    void setRehearsalOffered() {
        sp.edit().putBoolean("rehearsalOffered", true).apply();
    }

    /** When the last rehearsal's check was made (Unix ms; 0 if none) and its headline ("" if none). */
    long lastRehearsalMs() {
        return sp.getLong("lastRehearsalMs", 0L);
    }

    String lastRehearsal() {
        return sp.getString("lastRehearsal", "");
    }

    void setLastRehearsal(long ms, String headline) {
        sp.edit().putLong("lastRehearsalMs", ms).putString("lastRehearsal", headline).putBoolean("rehearsalOffered", true).apply();
    }

    /** Focus on the stars before each session (A5): a few frames, about 30 seconds the first time. */
    boolean focusAssist() {
        return sp.getBoolean("focusAssist", true);
    }

    void setFocusAssist(boolean v) {
        sp.edit().putBoolean("focusAssist", v).apply();
    }

    /**
     * The camera's focus calibrations (F7: daylight sweeps and the focus found on the stars, as
     * {@link com.brandon.nightsky.processing.FocusModel#encode}), "" if none. Kept per camera and phone model but
     * not per system build: the lens is the same after an update.
     */
    String focusModel(String cameraId) {
        return sp.getString("focusModel|" + cameraId + "|" + Build.MODEL, "");
    }

    void setFocusModel(String cameraId, String encoded) {
        sp.edit().putString("focusModel|" + cameraId + "|" + Build.MODEL, encoded).apply();
    }

    /** Run the pre-flight check (a test frame read for smudges, obstructions, clouds, the Moon) before starting. */
    boolean preflight() {
        return sp.getBoolean("preflight", true);
    }

    void setPreflight(boolean v) {
        sp.edit().putBoolean("preflight", v).apply();
    }

    /** Download satellites' orbits from CelesTrak (to name streaks and warn of passes); nothing is sent but the request. */
    boolean satelliteData() {
        return sp.getBoolean("satelliteData", true);
    }

    void setSatelliteData(boolean v) {
        sp.edit().putBoolean("satelliteData", v).apply();
    }

    /** Keep satellite streaks (and meteors) in the picture instead of taking them out; bright passes are counted down. */
    boolean keepSatellites() {
        return sp.getBoolean("keepSatellites", false);
    }

    void setKeepSatellites(boolean v) {
        sp.edit().putBoolean("keepSatellites", v).apply();
    }

    /** Keep meteors in the picture (satellites and planes still taken out); {@link #keepSatellites} keeps them too. */
    boolean keepMeteors() {
        return sp.getBoolean("keepMeteors", false);
    }

    void setKeepMeteors(boolean v) {
        sp.edit().putBoolean("keepMeteors", v).apply();
    }

    /** Choices for {@link #keepFramesGb} (0: off). */
    static final int[] KEEP_FRAMES_GB = {0, 5, 10, 20, 50, 100};

    /**
     * Gigabytes of developed sessions' frames kept so they can be edited and merged later (G1, G3); the oldest go
     * first. 0 deletes a session's frames once its photo is saved, as before.
     */
    int keepFramesGb() {
        return Math.max(0, sp.getInt("keepFramesGb", 20));
    }

    void setKeepFramesGb(int v) {
        sp.edit().putInt("keepFramesGb", v).apply();
    }

    long keepFramesBytes() {
        return keepFramesGb() * (1L << 30);
    }

    /** While capturing, the volume-up key (or a Bluetooth remote's button) adds 5 minutes (G1). */
    boolean remoteKey() {
        return sp.getBoolean("remoteKey", true);
    }

    void setRemoteKey(boolean v) {
        sp.edit().putBoolean("remoteKey", v).apply();
    }

    /** On the result: dashed satellite tracks, and names of stars, planets and constellations. */
    boolean showTracks() {
        return sp.getBoolean("showTracks", true);
    }

    void setShowTracks(boolean v) {
        sp.edit().putBoolean("showTracks", v).apply();
    }

    boolean showLabels() {
        return sp.getBoolean("showLabels", false);
    }

    void setShowLabels(boolean v) {
        sp.edit().putBoolean("showLabels", v).apply();
    }

    /** Tonight's cloud forecast from Open-Meteo (the place rounded to about 10 km is sent with the request). */
    boolean forecast() {
        return sp.getBoolean("forecast", true);
    }

    /** Space station alerts (3.6): a buzz a few minutes before each bright pass. */
    boolean stationAlerts() {
        return sp.getBoolean("stationAlerts", true);
    }

    void setStationAlerts(boolean v) {
        sp.edit().putBoolean("stationAlerts", v).apply();
    }

    /** The pass last alerted ({@link com.brandon.nightsky.processing.PassAlert#key}), so it isn't alerted twice. */
    String alertedPass() {
        return sp.getString("alertedPass", "");
    }

    void setAlertedPass(String key) {
        sp.edit().putString("alertedPass", key).apply();
    }

    /** The pass the next alert is for: its station and when it starts (0 if none is set). */
    int nextAlertNorad() {
        return sp.getInt("nextAlertNorad", 0);
    }

    long nextAlertMs() {
        return sp.getLong("nextAlertMs", 0);
    }

    void setNextAlert(int norad, long startMs) {
        sp.edit().putInt("nextAlertNorad", norad).putLong("nextAlertMs", startMs).apply();
    }

    /** The meteor shower night's reminder (3.6): "GEM@2026-12-13" ("" if none), and when it goes off (Unix ms). */
    String showerReminder() {
        return sp.getString("showerReminder", "");
    }

    long showerReminderAt() {
        return sp.getLong("showerReminderAt", 0);
    }

    void setShowerReminder(String key, long atMs) {
        sp.edit().putString("showerReminder", key).putLong("showerReminderAt", atMs).apply();
    }

    /** The sunspot diary (3.7): {@link com.brandon.nightsky.processing.SunDiary}'s JSON ("" if none yet). */
    String sunDiary() {
        return sp.getString("sunDiary", "");
    }

    void setSunDiary(String json) {
        sp.edit().putString("sunDiary", json == null ? "" : json).apply();
    }

    /** How many times the Sunshot's safety rules have been read and agreed to (3.7: the long version the first three times). */
    int sunSafetyAgreed() {
        return sp.getInt("sunSafetyAgreed", 0);
    }

    void agreeSunSafety() {
        sp.edit().putInt("sunSafetyAgreed", sunSafetyAgreed() + 1).apply();
    }

    /**
     * (3.10, the Plane Transit Hunter) How much earlier than their positions as they came said the planes crossed, the
     * last few catches, by the network that gave them ("0.8,1.1"): their lag, learned.
     */
    String transitLags(String network) {
        return sp.getString("transitLag." + network, "");
    }

    void setTransitLags(String network, String v) {
        sp.edit().putString("transitLag." + network, v == null ? "" : v).apply();
    }

    /** How many times the Sunset Lab's safety rules have been read and agreed to (3.9: the long version the first three times). */
    int sunsetAgreed() {
        return sp.getInt("sunsetAgreed", 0);
    }

    void agreeSunset() {
        sp.edit().putInt("sunsetAgreed", sunsetAgreed() + 1).apply();
    }

    /** The Sunset Lab's diary (3.9): a JSON array of {ms, kind, what}, newest first ("" if none yet). */
    String sunsetLog() {
        return sp.getString("sunsetLog", "");
    }

    void setSunsetLog(String json) {
        sp.edit().putString("sunsetLog", json == null ? "" : json).apply();
    }

    /** Sky Hunt's sounds (3.6): a chime for each catch, a fanfare for a new rank or badge. */
    boolean huntSounds() {
        return sp.getBoolean("huntSounds", true);
    }

    void setHuntSounds(boolean v) {
        sp.edit().putBoolean("huntSounds", v).apply();
    }

    void setForecast(boolean v) {
        sp.edit().putBoolean("forecast", v).apply();
    }

    /** Beeps and voice during scheduled sessions, for new plans (off: someone may be asleep nearby). */
    boolean planSounds() {
        return sp.getBoolean("planSounds", false);
    }

    void setPlanSounds(boolean v) {
        sp.edit().putBoolean("planSounds", v).apply();
    }

    /** Scheduled sessions stop, and don't start, below this battery level (%), for new plans. */
    int planMinBattery() {
        return sp.getInt("planMinBattery", 20);
    }

    void setPlanMinBattery(int v) {
        sp.edit().putInt("planMinBattery", v).apply();
    }

    /** Whether the app has asked once to be left out of battery optimisation (for night plans). */
    boolean askedBatteryExemption() {
        return sp.getBoolean("askedBatteryExemption", false);
    }

    void setAskedBatteryExemption() {
        sp.edit().putBoolean("askedBatteryExemption", true).apply();
    }

    /** Whether the app has asked for the (approximate) location once already. */
    boolean askedLocation() {
        return sp.getBoolean("askedLocation", false);
    }

    void setAskedLocation() {
        sp.edit().putBoolean("askedLocation", true).apply();
    }

    // ---- what the app learns from good sessions ----

    /** Halo ratios this camera's lens gave in good sessions (newest last), at most this many kept. */
    private static final int HALO_KEEP = 12, ZP_KEEP = 20;

    /**
     * This camera's clean-lens halo ratio: the median of the good sessions' readings, so the odd session with a
     * slightly smudged lens doesn't move it (a clean lens can read a little below zero: a test frame's reading
     * wanders by a few hundredths). NaN until there is one.
     */
    double haloBaseline(String cameraId) {
        double[] v = list("halo|" + cameraKey(cameraId));
        if (v.length == 0) return Double.NaN;
        java.util.Arrays.sort(v);
        return v.length % 2 == 1 ? v[v.length / 2] : 0.5 * (v[v.length / 2 - 1] + v[v.length / 2]);
    }

    /**
     * How far this camera's clean-lens readings wander from session to session (a robust standard deviation), so
     * the check's limit sits clear of them; NaN until there are four.
     */
    double haloSpread(String cameraId) {
        double[] v = list("halo|" + cameraKey(cameraId));
        if (v.length < 4) return Double.NaN;
        double m = haloBaseline(cameraId);
        double[] d = new double[v.length];
        for (int i = 0; i < v.length; i++) d[i] = Math.abs(v[i] - m);
        java.util.Arrays.sort(d);
        double mad = d.length % 2 == 1 ? d[d.length / 2] : 0.5 * (d[d.length / 2 - 1] + d[d.length / 2]);
        return 1.4826 * mad;
    }

    void learnHalo(String cameraId, double ratio) {
        if (Double.isNaN(ratio) || ratio < -0.5) return;
        append("halo|" + cameraKey(cameraId), ratio, HALO_KEEP);
    }

    /**
     * This camera's zero point on a clear night (per second at ISO 100): the clearest of the sessions measured,
     * the second clearest once there are three, so one odd reading can't make every night look hazy. NaN until
     * there is one.
     */
    double clearZeroPoint(String cameraId) {
        double[] v = list("zp|" + cameraKey(cameraId));
        if (v.length == 0) return Double.NaN;
        java.util.Arrays.sort(v);
        return v[v.length >= 3 ? v.length - 2 : v.length - 1];
    }

    /** Every session's zero point measured with this camera (per second at ISO 100, oldest first), for ClearSky.choose. */
    double[] zeroPoints(String cameraId) {
        return list("zp|" + cameraKey(cameraId));
    }

    void learnZeroPoint(String cameraId, double zp) {
        if (Double.isNaN(zp)) return;
        append("zp|" + cameraKey(cameraId), zp, ZP_KEEP);
    }

    /** Battery used per hour of capture (%), learned from sessions; NaN until measured. */
    double drainPctPerHour() {
        float v = sp.getFloat("drainPctPerHour", Float.NaN);
        return v;
    }

    void learnDrain(double pctPerHour, double weight) {
        if (Double.isNaN(pctPerHour) || pctPerHour <= 0 || pctPerHour > 200) return;
        double old = drainPctPerHour();
        double w = Math.max(0.05, Math.min(1, weight));
        double v = Double.isNaN(old) ? pctPerHour : old + w * (pctPerHour - old);
        sp.edit().putFloat("drainPctPerHour", (float) v).apply();
    }

    private double[] list(String key) {
        String s = sp.getString(key, "");
        if (s.isEmpty()) return new double[0];
        String[] p = s.split(",");
        double[] v = new double[p.length];
        int n = 0;
        for (String x : p) {
            try {
                v[n++] = Double.parseDouble(x);
            } catch (NumberFormatException ignored) {
            }
        }
        return java.util.Arrays.copyOf(v, n);
    }

    private void append(String key, double value, int keep) {
        double[] v = list(key);
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, v.length - keep + 1); i < v.length; i++) sb.append(v[i]).append(',');
        sb.append(String.format(java.util.Locale.US, "%.5f", value));
        sp.edit().putString(key, sb.toString()).apply();
    }

    // ---- the last place known (for nights without a signal) ----

    Locator.Place savedPlace() {
        if (!sp.contains("placeLat")) return null;
        Locator.Place p = new Locator.Place();
        p.latDeg = sp.getFloat("placeLat", 0f);
        p.lonDeg = sp.getFloat("placeLon", 0f);
        p.altM = sp.getFloat("placeAlt", Float.NaN);
        p.accuracyM = sp.getFloat("placeAccuracy", Float.NaN);
        p.timeMs = sp.getLong("placeTime", 0L);
        p.source = "saved";
        return p;
    }

    void savePlace(Locator.Place p) {
        if (p == null) return;
        sp.edit().putFloat("placeLat", (float) p.latDeg).putFloat("placeLon", (float) p.lonDeg)
                .putFloat("placeAlt", (float) p.altM).putFloat("placeAccuracy", (float) p.accuracyM).putLong("placeTime", p.timeMs).apply();
    }

    /** Last session that was developed, for the home screen. */
    String lastResultUri() {
        return sp.getString("lastResult", null);
    }

    void setLastResultUri(String uri) {
        sp.edit().putString("lastResult", uri).apply();
    }

    /** The last photo's small picture (a file in the thumbnails folder, "" if none) and when it was taken (Unix ms). */
    String lastThumb() {
        return sp.getString("lastThumb", "");
    }

    long lastResultMs() {
        return sp.getLong("lastResultMs", 0L);
    }

    void setLastThumb(String name, long takenMs) {
        sp.edit().putString("lastThumb", name).putLong("lastResultMs", takenMs).apply();
    }

    /**
     * Added to sky readings: a real meter's (SQM-L) reading minus this app's for the same sky, from a check against
     * one (0: never checked).
     */
    double sqmOffset() {
        return sp.getFloat("sqmOffset", 0f);
    }

    void setSqmOffset(double v) {
        sp.edit().putFloat("sqmOffset", (float) v).apply();
    }

    /** The Quick Settings tile asks to unlock the phone first, instead of opening over the lock screen. */
    boolean tileUnlocks() {
        return sp.getBoolean("tileUnlocks", false);
    }

    void setTileUnlocks(boolean v) {
        sp.edit().putBoolean("tileUnlocks", v).apply();
    }

    // ---- the watch (2.5) ----

    /** The paired watch's link key (Base64; "" if none is paired). Only this app can read it. */
    String watchKey() {
        return sp.getString("watch.key", "");
    }

    /** The paired watch's name, as it gave it ("" if none). */
    String watchName() {
        return sp.getString("watch.name", "");
    }

    void setWatch(String key, String name) {
        sp.edit().putString("watch.key", key).putString("watch.name", name == null ? "" : name)
                .putLong("watch.pairedMs", System.currentTimeMillis()).apply();
    }

    void clearWatch() {
        sp.edit().remove("watch.key").remove("watch.name").remove("watch.pairedMs").apply();
    }

    /** The relay the watch link uses over the internet (a public ntfy server). */
    String watchRelay() {
        return sp.getString("watch.relay", com.brandon.nightsky.link.Relay.DEFAULT);
    }
}
