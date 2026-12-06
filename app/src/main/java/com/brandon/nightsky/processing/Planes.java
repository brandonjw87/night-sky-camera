package com.brandon.nightsky.processing;

import com.brandon.nightsky.remote.JsonTree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The planes overhead (3.8, the Plane Spotter). Airliners (and most other planes) broadcast where they are twice a
 * second on 1090 MHz: ADS-B, "Automatic Dependent Surveillance-Broadcast", required in US controlled airspace since
 * January 2020. Thousands of volunteers' receivers pass what they hear to open networks, and those give anyone the
 * planes within a distance of a point, as the readsb software (and ADS-B Exchange's v2 API) lays them out:
 * <pre>
 * {"ac": [{"hex": "a1b2c3", "flight": "DAL1234 ", "r": "N123DL", "t": "B739", "desc": "BOEING 737-900",
 *   "alt_baro": 36000, "alt_geom": 36575, "gs": 452.1, "track": 41.3, "baro_rate": 0, "category": "A3",
 *   "lat": 40.61, "lon": -74.02, "seen_pos": 0.8, "dbFlags": 0, ...}], "now": 1764900000.123, ...}
 * </pre>
 * (feet, knots, degrees from north; {@code alt_baro} is "ground" for a plane on the ground; {@code alt_geom} is the GPS
 * height over the WGS84 ellipsoid; {@code seen_pos} is how many seconds old the position is; {@code dbFlags} bit 1 is
 * military). The OpenSky Network's state vectors (a list for each plane: icao24, callsign, country, time_position,
 * last_contact, longitude, latitude, baro_altitude in metres, on_ground, velocity in m/s, true_track, vertical_rate,
 * sensors, geo_altitude, squawk, spi, position_source, category) are read too.
 * <p>
 * Each plane is carried on from where it was heard along its track at its speed (dead reckoning, for a minute at
 * most), and placed in the sky from here: Earth-fixed coordinates of both on the WGS84 ellipsoid, the difference
 * turned into east, north and up. A plane at 36,000 feet 30 km away is 20° up; one overhead at 10 km moves across the
 * sky about 1.3° a second.
 * <p>
 * The callsign's first three letters are the airline's ICAO code (DAL is Delta), and the flight number follows; the type
 * code (B739) says what the plane is, from the tables here: the airliners, cargo, business and private planes, the
 * helicopters and the military types most often over the US.
 */
public final class Planes {
    private Planes() {}

    /** Metres in a foot, and metres a second in a knot. */
    public static final double FT = 0.3048, KT = 0.514444;
    /** How far a position is carried on before it's too old to show (s). */
    public static final double MAX_AGE_S = 60;

    /** A plane as heard. */
    public static final class Plane {
        /** Its 24-bit ICAO address (hex), callsign (trimmed), registration, type code and the type's long name. */
        public String hex = "", callsign = "", reg = "", type = "", desc = "", operator = "";
        /** ADS-B emitter category (A1 to C3, "" if not sent). */
        public String category = "";
        /** Where (degrees), how high (feet: barometric and GPS; NaN if not sent), how fast (knots), which way, climbing (ft/min). */
        public double lat = Double.NaN, lon = Double.NaN, altBaroFt = Double.NaN, altGeomFt = Double.NaN, gsKt = Double.NaN,
                trackDeg = Double.NaN, rateFpm = 0;
        public boolean onGround, military;
        /** When its position was true (ms, UTC). */
        public long atMs;
        /** The year it was built (0: unknown). */
        public int year;
        /**
         * (3.10, the Plane Transit Hunter) How good its own position and speed are, as it says (NACp, NACv: -1 not
         * sent), how its position was found ("adsb_icao", "mlat", ...: "" not sent), and how fast it's turning
         * (degrees a second, + to the right; NaN not sent).
         */
        public int nacP = -1, nacV = -1;
        public String posType = "";
        public double trackRate = Double.NaN;

        /** (3.10) Its position was worked out by the network from when its signal reached the receivers (multilateration). */
        public boolean mlat() {
            return posType.startsWith("mlat");
        }

        /** Its height (metres over the ellipsoid): the GPS height if sent, else the barometric one. */
        public double altM() {
            double ft = !Double.isNaN(altGeomFt) ? altGeomFt : altBaroFt;
            return Double.isNaN(ft) ? Double.NaN : ft * FT;
        }

        /** Its height in feet as pilots give it (the barometric one, else the GPS one). */
        public double feet() {
            return !Double.isNaN(altBaroFt) ? altBaroFt : altGeomFt;
        }

        /** Where it is at {@code ms}: {lat, lon (degrees), height (m)}, carried on along its track (a minute at most). */
        public double[] at(long ms) {
            double dt = Math.max(0, Math.min(MAX_AGE_S, (ms - atMs) / 1000.0));
            double h = altM();
            if (!Double.isNaN(h)) h += rateFpm / 60.0 * dt * FT;
            if (Double.isNaN(gsKt) || Double.isNaN(trackDeg) || onGround) return new double[]{lat, lon, h};
            double d = gsKt * KT * dt, t = Math.toRadians(trackDeg), r = 6371000;
            double la = lat + Math.toDegrees(d * Math.cos(t) / r);
            double lo = lon + Math.toDegrees(d * Math.sin(t) / (r * Math.cos(Math.toRadians(lat))));
            return new double[]{la, lo, h};
        }

        /** Too old to show at {@code ms}, or nowhere. */
        public boolean stale(long ms) {
            return Double.isNaN(lat) || Double.isNaN(lon) || (ms - atMs) / 1000.0 > MAX_AGE_S;
        }

        /** Its airline (null: not an airline's flight, or one not in the table). */
        public Airline airline() {
            return airlineOf(callsign);
        }

        /** What it is (null: not in the table). */
        public Type kind() {
            return TYPES.get(type.toUpperCase(Locale.US));
        }

        /** Its name as people say it: "Delta 1234", "N123AB", or the callsign; the address if nothing else. */
        public String name() {
            Airline a = airline();
            String num = flightNumber(callsign);
            if (a != null && num != null) return a.shortName + " " + num;
            if (!callsign.isEmpty()) return callsign;
            if (!reg.isEmpty()) return reg;
            return hex.toUpperCase(Locale.US);
        }

        /** Its flight number as on a ticket ("DL 1234"), or "" if it isn't an airline's flight. */
        public String ticket() {
            Airline a = airline();
            String num = flightNumber(callsign);
            return a != null && num != null && !a.iata.isEmpty() ? a.iata + " " + num : "";
        }

        /** What it is in a few words: the type's name, the type code's long name, or what its category says. */
        public String what() {
            Type k = kind();
            if (k != null) return k.name;
            if (!desc.isEmpty()) return title(desc);
            String c = categoryWords(category);
            return c.isEmpty() ? "a plane" : c;
        }

        /** A helicopter (by its type or category). */
        public boolean helicopter() {
            Type k = kind();
            return k != null ? k.kind == Kind.HELICOPTER : "A7".equals(category);
        }
    }

    /** An airline: its ICAO code (the callsign's start), IATA code (the ticket's), and its name. */
    public static final class Airline {
        public final String icao, iata, name, shortName, country;
        public final boolean cargo, military, business;

        Airline(String icao, String iata, String name, String shortName, String country, boolean cargo, boolean military, boolean business) {
            this.icao = icao;
            this.iata = iata;
            this.name = name;
            this.shortName = shortName;
            this.country = country;
            this.cargo = cargo;
            this.military = military;
            this.business = business;
        }
    }

    public enum Kind { AIRLINER, WIDEBODY, REGIONAL, TURBOPROP, BUSINESS, LIGHT, HELICOPTER, MILITARY, CARGO }

    /** A type of plane. */
    public static final class Type {
        public final String code, name;
        public final Kind kind;
        /** Seats in a usual layout (a range; 0 for none), wingspan and length (m), engines, cruise speed (mph). */
        public final int seatsLo, seatsHi, engines, cruiseMph;
        public final double spanM, lengthM;
        /** Something to know about it. */
        public final String fact;

        Type(String code, String name, Kind kind, int seatsLo, int seatsHi, double spanM, double lengthM, int engines, int cruiseMph, String fact) {
            this.code = code;
            this.name = name;
            this.kind = kind;
            this.seatsLo = seatsLo;
            this.seatsHi = seatsHi;
            this.spanM = spanM;
            this.lengthM = lengthM;
            this.engines = engines;
            this.cruiseMph = cruiseMph;
            this.fact = fact;
        }

        /** Two aisles: a wide-body. */
        public boolean wide() {
            return kind == Kind.WIDEBODY || "B744".equals(code) || "B748".equals(code) || "A388".equals(code);
        }

        /** A jumbo: the Boeing 747 or the Airbus A380, the two airliners with an upstairs. */
        public boolean jumbo() {
            return code.startsWith("B74") || "A388".equals(code);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // reading the networks' answers

    /** The planes in a readsb / ADS-B Exchange v2 answer ({"ac": [...]}) or an OpenSky one ({"states": [...]}). */
    public static List<Plane> parse(String json, long fetchedMs) {
        JsonTree.Obj o = JsonTree.object(json);
        List<Plane> out = new ArrayList<Plane>();
        // each position's age is given against the answer's own moment, which is (to a second) when it came: the phone's
        // clock, not the server's, so a phone a few seconds off doesn't put every plane a kilometre ahead or behind
        long now = fetchedMs;
        if (o.has("states")) {
            for (Object row : o.list("states")) {
                if (!(row instanceof List)) continue;
                Plane p = openSky((List<?>) row, fetchedMs);
                if (p != null) out.add(p);
            }
            return out;
        }
        List<JsonTree.Obj> ac = o.has("ac") ? o.objs("ac") : o.objs("aircraft");
        for (JsonTree.Obj a : ac) {
            Plane p = new Plane();
            p.hex = a.str("hex", "").replace("~", "").trim();
            p.callsign = a.str("flight", "").trim();
            p.reg = a.str("r", "").trim();
            p.type = a.str("t", "").trim();
            p.desc = a.str("desc", "").trim();
            p.operator = a.str("ownOp", "").trim();
            p.category = a.str("category", "").trim();
            p.lat = a.num("lat", Double.NaN);
            p.lon = a.num("lon", Double.NaN);
            Object ab = a.map.get("alt_baro");
            if ("ground".equals(ab)) p.onGround = true;
            else p.altBaroFt = a.num("alt_baro", Double.NaN);
            p.altGeomFt = a.num("alt_geom", Double.NaN);
            p.gsKt = a.num("gs", Double.NaN);
            p.trackDeg = a.num("track", a.num("true_heading", Double.NaN));
            p.rateFpm = a.num("baro_rate", a.num("geom_rate", 0));
            p.military = (a.integer("dbFlags", 0) & 1) != 0;
            p.year = a.integer("year", 0);
            // (3.10, the Plane Transit Hunter) how much to trust where it is
            p.nacP = a.integer("nac_p", -1);
            p.nacV = a.integer("nac_v", -1);
            p.posType = a.str("type", "").trim();
            p.trackRate = a.num("track_rate", Double.NaN);
            double seen = a.num("seen_pos", a.num("seen", 0));
            p.atMs = now - Math.round(seen * 1000);
            if (Double.isNaN(p.lat) || Double.isNaN(p.lon)) continue;
            out.add(p);
        }
        return out;
    }

    private static Plane openSky(List<?> r, long fetchedMs) {
        if (r.size() < 12) return null;
        Plane p = new Plane();
        p.hex = s(r.get(0));
        p.callsign = s(r.get(1)).trim();
        double tPos = n(r.get(3));
        p.lon = n(r.get(5));
        p.lat = n(r.get(6));
        double baroM = n(r.get(7));
        p.onGround = Boolean.TRUE.equals(r.get(8));
        double v = n(r.get(9));
        p.trackDeg = n(r.get(10));
        double vr = n(r.get(11));
        double geoM = r.size() > 13 ? n(r.get(13)) : Double.NaN;
        p.altBaroFt = Double.isNaN(baroM) ? Double.NaN : baroM / FT;
        p.altGeomFt = Double.isNaN(geoM) ? Double.NaN : geoM / FT;
        p.gsKt = Double.isNaN(v) ? Double.NaN : v / KT;
        p.rateFpm = Double.isNaN(vr) ? 0 : vr / FT * 60;
        if (r.size() > 17) {
            double c = n(r.get(17));
            if (!Double.isNaN(c)) p.category = openSkyCategory((int) c);
        }
        p.atMs = Double.isNaN(tPos) ? fetchedMs : Math.round(tPos * 1000);
        if (Double.isNaN(p.lat) || Double.isNaN(p.lon)) return null;
        return p;
    }

    /** OpenSky's category numbers as ADS-B's emitter categories. */
    static String openSkyCategory(int c) {
        switch (c) {
            case 2: return "A1";
            case 3: return "A2";
            case 4: return "A3";
            case 5: return "A4";
            case 6: return "A5";
            case 7: return "A6";
            case 8: return "A7";
            case 9: return "B1";
            case 10: return "B2";
            case 12: return "B4";
            case 14: return "B6";
            case 15: return "B7";
            default: return "";
        }
    }

    private static String s(Object o) {
        return o instanceof String ? (String) o : "";
    }

    private static double n(Object o) {
        return o instanceof Double ? (Double) o : Double.NaN;
    }

    // ------------------------------------------------------------------------------------------------
    // where in the sky

    /**
     * Where a plane is from here at {@code ms}: {east, north, up} unit vector and the distance (m) in [3], the ground
     * distance (m) in [4]; null if it has no height or position. The observer at geodetic {@code latDeg, lonDeg} and
     * {@code hM} over the ellipsoid.
     */
    public static double[] look(Plane p, double latDeg, double lonDeg, double hM, long ms) {
        if (p.stale(ms)) return null;
        double[] w = p.at(ms);
        if (Double.isNaN(w[2])) return null;
        double lat0 = Math.toRadians(latDeg), lon0 = Math.toRadians(lonDeg);
        double[] o = Astro.observerEcef(lat0, lon0, (Double.isNaN(hM) ? 0 : hM) / 1000);
        double[] q = Astro.observerEcef(Math.toRadians(w[0]), Math.toRadians(w[1]), w[2] / 1000);
        double[] d = {q[0] - o[0], q[1] - o[1], q[2] - o[2]};
        double[] e = new double[3];
        Rot.apply(Astro.ecefToEnu(lat0, lon0), d[0], d[1], d[2], e);
        double r = Math.sqrt(e[0] * e[0] + e[1] * e[1] + e[2] * e[2]);
        if (r < 1e-6) return null;
        return new double[]{e[0] / r, e[1] / r, e[2] / r, r * 1000, Math.hypot(e[0], e[1]) * 1000};
    }

    /**
     * When the plane comes nearest in the next {@code withinS} seconds (carried on in a straight line):
     * {ms, distance (m), height above the horizon (degrees)}, or null.
     */
    public static double[] nearest(Plane p, double latDeg, double lonDeg, double hM, long ms, double withinS) {
        double[] best = null;
        for (int k = 0; k <= 60; k++) {
            long t = ms + Math.round(k * withinS * 1000 / 60);
            // past the minute of dead reckoning, carry on by hand
            Plane q = p;
            if ((t - p.atMs) / 1000.0 > MAX_AGE_S) {
                q = copyAt(p, t);
            }
            double[] l = look(q, latDeg, lonDeg, hM, t);
            if (l == null) continue;
            if (best == null || l[3] < best[1]) best = new double[]{t, l[3], Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, l[2]))))};
        }
        return best;
    }

    /** The plane as if just heard at {@code ms} where it would be by then (for looking ahead past a minute). */
    static Plane copyAt(Plane p, long ms) {
        Plane q = new Plane();
        q.hex = p.hex;
        q.callsign = p.callsign;
        q.type = p.type;
        q.category = p.category;
        q.gsKt = p.gsKt;
        q.trackDeg = p.trackDeg;
        q.rateFpm = 0;
        q.onGround = p.onGround;
        double dt = (ms - p.atMs) / 1000.0;
        double d = Double.isNaN(p.gsKt) ? 0 : p.gsKt * KT * dt, t = Math.toRadians(Double.isNaN(p.trackDeg) ? 0 : p.trackDeg), r = 6371000;
        q.lat = p.lat + Math.toDegrees(d * Math.cos(t) / r);
        q.lon = p.lon + Math.toDegrees(d * Math.sin(t) / (r * Math.cos(Math.toRadians(p.lat))));
        q.altBaroFt = p.altBaroFt;
        q.altGeomFt = p.altGeomFt;
        q.atMs = ms;
        return q;
    }

    // ------------------------------------------------------------------------------------------------
    // words

    /** "36,000 ft", "on the ground". */
    public static String feetWords(Plane p) {
        if (p.onGround) return "on the ground";
        double f = p.feet();
        if (Double.isNaN(f)) return "height unknown";
        return String.format(Locale.US, "%,d ft", Math.round(f / 100.0) * 100);
    }

    /** How high, for a child: "36,000 ft up: almost 7 miles, more than four Mount Everests". */
    public static String heightStory(Plane p) {
        double f = p.feet();
        if (p.onGround || Double.isNaN(f)) return "";
        double miles = f / 5280, ev = f / 29032;
        String m = miles >= 1.5 ? String.format(Locale.US, "%.1f miles", miles) : String.format(Locale.US, "%,d m", Math.round(f * FT / 10) * 10);
        String e = ev >= 2 ? String.format(Locale.US, ", as high as %.1f Mount Everests on top of each other", ev)
                : ev >= 1.05 ? ", higher than Mount Everest" : ev >= 0.6 ? ", almost as high as Mount Everest"
                : f < 3000 ? ", low: probably landing or taking off" : "";
        return String.format(Locale.US, "%s up: %s%s", feetWords(p), m, e);
    }

    /** "520 mph" (ground speed). */
    public static String speedWords(Plane p) {
        if (Double.isNaN(p.gsKt)) return "";
        return String.format(Locale.US, "%d mph", Math.round(p.gsKt * 1.15078));
    }

    /** "north-east" (its track). */
    public static String headingWords(Plane p) {
        if (Double.isNaN(p.trackDeg)) return "";
        return DayGuide.way(p.trackDeg);
    }

    /** What the climb or descent says. */
    public static String climbWords(Plane p) {
        if (p.onGround) return "";
        if (p.rateFpm > 500) return "climbing";
        if (p.rateFpm < -500) return "coming down";
        return "";
    }

    /** "a light plane" ... from the emitter category. */
    public static String categoryWords(String c) {
        if (c == null) return "";
        switch (c) {
            case "A1": return "a light plane";
            case "A2": return "a small plane";
            case "A3": return "an airliner";
            case "A4": return "a big airliner";
            case "A5": return "a heavy jet";
            case "A6": return "a fast jet";
            case "A7": return "a helicopter";
            case "B1": return "a glider";
            case "B2": return "a balloon or an airship";
            case "B3": return "a parachutist";
            case "B4": return "an ultralight";
            case "B6": return "a drone";
            case "B7": return "a spacecraft";
            default: return "";
        }
    }

    /** "BOEING 737-900" as "Boeing 737-900". */
    static String title(String s) {
        StringBuilder b = new StringBuilder();
        boolean start = true;
        for (char c : s.toCharArray()) {
            if (Character.isLetter(c)) {
                b.append(start ? Character.toUpperCase(c) : Character.toLowerCase(c));
                start = false;
            } else {
                b.append(c);
                start = c == ' ' || c == '-' || c == '/' || c == '(';
            }
        }
        return b.toString();
    }

    /** The flight number in a callsign ("DAL1234" gives "1234"), or null if it isn't an airline's. */
    public static String flightNumber(String callsign) {
        if (callsign == null || callsign.length() < 4) return null;
        String c = callsign.trim().toUpperCase(Locale.US);
        if (c.length() < 4 || !Character.isLetter(c.charAt(0)) || !Character.isLetter(c.charAt(1)) || !Character.isLetter(c.charAt(2))) return null;
        String rest = c.substring(3);
        if (rest.isEmpty() || !Character.isDigit(rest.charAt(0))) return null;
        // leading zeros dropped, as tickets show them
        int i = 0;
        while (i < rest.length() - 1 && rest.charAt(i) == '0' && Character.isDigit(rest.charAt(i + 1))) i++;
        return rest.substring(i);
    }

    /** The airline whose ICAO code starts the callsign, or null. */
    public static Airline airlineOf(String callsign) {
        if (callsign == null || callsign.length() < 4 || flightNumber(callsign) == null) return null;
        return AIRLINES.get(callsign.trim().substring(0, 3).toUpperCase(Locale.US));
    }

    /** The plane's card: the lines under its name. */
    public static List<String> story(Plane p, double[] look, Route route, long ms, java.util.TimeZone tz) {
        List<String> out = new ArrayList<String>();
        Airline a = p.airline();
        Type k = p.kind();
        String who = a != null ? a.name : !p.operator.isEmpty() ? title(p.operator) : p.military ? "A military plane" : "";
        String what = p.what();
        String head = who.isEmpty() ? cap(what) : who + (k != null || !p.desc.isEmpty() ? ": " + what : "");
        if (!p.ticket().isEmpty()) head += " (flight " + p.ticket() + ")";
        out.add(head + ".");
        if (route != null && route.ok()) out.add("From " + route.from + " to " + route.to + ".");
        StringBuilder sb = new StringBuilder(heightStory(p));
        String sp = speedWords(p), hd = headingWords(p), cl = climbWords(p);
        if (!sp.isEmpty()) sb.append(sb.length() > 0 ? ", " : "").append("flying ").append(sp);
        if (!hd.isEmpty()) sb.append(" towards the ").append(hd);
        if (!cl.isEmpty()) sb.append(", ").append(cl);
        if (sb.length() > 0) out.add(cap(sb.toString()) + ".");
        if (look != null) {
            double km = look[3] / 1000;
            out.add(String.format(Locale.US, "%.0f miles (%.0f km) from you, %.0f° up.", km / 1.609344, km,
                    Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, look[2]))))));
        }
        if (k != null) {
            StringBuilder f = new StringBuilder();
            if (k.seatsHi > 0) f.append(k.seatsLo == k.seatsHi ? String.format(Locale.US, "About %d seats", k.seatsHi)
                    : String.format(Locale.US, "%d to %d seats", k.seatsLo, k.seatsHi));
            if (k.spanM > 0) f.append(f.length() > 0 ? "; " : "").append(String.format(Locale.US, "wings %.0f m (%.0f ft) across", k.spanM, k.spanM / FT));
            if (f.length() > 0) out.add(f + ".");
            if (!k.fact.isEmpty()) out.add(k.fact);
        }
        StringBuilder id = new StringBuilder();
        if (!p.reg.isEmpty()) id.append("Registration ").append(p.reg);
        if (p.year > 1900) id.append(id.length() > 0 ? ", built in " : "Built in ").append(p.year);
        if (id.length() > 0) out.add(id + ".");
        return out;
    }

    static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------------------------------------------
    // routes

    /** Where a flight is going: the towns (or airports) it flies from and to. */
    public static final class Route {
        public String callsign = "", from = "", to = "", fromCode = "", toCode = "";
        public boolean plausible = true;
        /** The two ends' places (degrees; NaN if not given), for "from another continent". */
        public double fromLat = Double.NaN, fromLon = Double.NaN, toLat = Double.NaN, toLon = Double.NaN;

        public boolean ok() {
            return plausible && !from.isEmpty() && !to.isEmpty();
        }

        /** The great-circle length (km), or NaN. */
        public double km() {
            if (Double.isNaN(fromLat) || Double.isNaN(toLat)) return Double.NaN;
            double a = Math.toRadians(fromLat), b = Math.toRadians(toLat), dl = Math.toRadians(toLon - fromLon);
            double c = Math.sin(a) * Math.sin(b) + Math.cos(a) * Math.cos(b) * Math.cos(dl);
            return 6371 * Math.acos(Math.max(-1, Math.min(1, c)));
        }
    }

    /**
     * Routes from adsb.lol's route service ({@code POST /api/0/routeset}, the open route list kept for tar1090): a list
     * of {"callsign", "airport_codes": "KATL-KBOS", "_airport_codes_iata": "ATL-BOS", "_airports": [{"name", "iata",
     * "icao", "location", "lat", "lon"}...], "plausible"}. Anything it can't read is left out.
     */
    public static Map<String, Route> parseRoutes(String json) {
        Map<String, Route> out = new HashMap<String, Route>();
        Object root;
        try {
            root = JsonTree.parse(json);
        } catch (RuntimeException e) {
            return out;
        }
        List<?> rows = root instanceof List ? (List<?>) root : Collections.emptyList();
        for (Object row : rows) {
            if (!(row instanceof Map)) continue;
            @SuppressWarnings("unchecked")
            JsonTree.Obj o = new JsonTree.Obj((Map<String, Object>) row);
            Route r = new Route();
            r.callsign = o.str("callsign", "").trim().toUpperCase(Locale.US);
            if (r.callsign.isEmpty()) continue;
            Object pl = o.map.get("plausible");
            if (pl instanceof Double) r.plausible = (Double) pl != 0;
            else if (pl instanceof Boolean) r.plausible = (Boolean) pl;
            List<JsonTree.Obj> ap = o.objs("_airports");
            if (ap.size() >= 2) {
                JsonTree.Obj f = ap.get(0), t = ap.get(ap.size() - 1);
                r.from = place(f);
                r.to = place(t);
                r.fromCode = f.str("iata", f.str("icao", ""));
                r.toCode = t.str("iata", t.str("icao", ""));
                r.fromLat = f.num("lat", Double.NaN);
                r.fromLon = f.num("lon", Double.NaN);
                r.toLat = t.num("lat", Double.NaN);
                r.toLon = t.num("lon", Double.NaN);
            } else {
                String codes = o.str("_airport_codes_iata", o.str("airport_codes", ""));
                String[] c = codes.split("-");
                if (c.length >= 2 && !c[0].trim().isEmpty() && !c[c.length - 1].trim().isEmpty() && !"unknown".equalsIgnoreCase(c[0].trim())) {
                    r.fromCode = c[0].trim();
                    r.toCode = c[c.length - 1].trim();
                    r.from = r.fromCode;
                    r.to = r.toCode;
                }
            }
            out.put(r.callsign, r);
        }
        return out;
    }

    private static String place(JsonTree.Obj a) {
        String loc = a.str("location", "").trim(), name = a.str("name", "").trim(), code = a.str("iata", a.str("icao", "")).trim();
        String s = !loc.isEmpty() ? loc : !name.isEmpty() ? name : code;
        return code.isEmpty() || s.equals(code) ? s : s + " (" + code + ")";
    }

    /** The routeset request for some planes: {"planes": [{"callsign", "lat", "lng"}]}. */
    public static String routeRequest(List<Plane> planes) {
        StringBuilder b = new StringBuilder("{\"planes\":[");
        int n = 0;
        for (Plane p : planes) {
            if (flightNumber(p.callsign) == null || Double.isNaN(p.lat)) continue;
            if (n++ > 0) b.append(',');
            b.append(String.format(Locale.US, "{\"callsign\":\"%s\",\"lat\":%.4f,\"lng\":%.4f}", p.callsign.replaceAll("[^A-Z0-9]", ""), p.lat, p.lon));
        }
        return b.append("]}").toString();
    }

    // ------------------------------------------------------------------------------------------------
    // the tables

    static final Map<String, Airline> AIRLINES = new HashMap<String, Airline>();
    static final Map<String, Type> TYPES = new HashMap<String, Type>();

    private static void al(String icao, String iata, String name, String shortName, String country) {
        AIRLINES.put(icao, new Airline(icao, iata, name, shortName, country, false, false, false));
    }

    private static void cargo(String icao, String iata, String name, String shortName, String country) {
        AIRLINES.put(icao, new Airline(icao, iata, name, shortName, country, true, false, false));
    }

    private static void mil(String icao, String name, String shortName) {
        AIRLINES.put(icao, new Airline(icao, "", name, shortName, "US", false, true, false));
    }

    private static void biz(String icao, String iata, String name, String shortName, String country) {
        AIRLINES.put(icao, new Airline(icao, iata, name, shortName, country, false, false, true));
    }

    static {
        // the US's airlines and their regional partners
        al("AAL", "AA", "American Airlines", "American", "US");
        al("DAL", "DL", "Delta Air Lines", "Delta", "US");
        al("UAL", "UA", "United Airlines", "United", "US");
        al("SWA", "WN", "Southwest Airlines", "Southwest", "US");
        al("JBU", "B6", "JetBlue", "JetBlue", "US");
        al("ASA", "AS", "Alaska Airlines", "Alaska", "US");
        al("NKS", "NK", "Spirit Airlines", "Spirit", "US");
        al("FFT", "F9", "Frontier Airlines", "Frontier", "US");
        al("AAY", "G4", "Allegiant Air", "Allegiant", "US");
        al("SCX", "SY", "Sun Country Airlines", "Sun Country", "US");
        al("HAL", "HA", "Hawaiian Airlines", "Hawaiian", "US");
        al("MXY", "MX", "Breeze Airways", "Breeze", "US");
        al("VXP", "XP", "Avelo Airlines", "Avelo", "US");
        al("SKW", "OO", "SkyWest Airlines (flying for a big airline)", "SkyWest", "US");
        al("RPA", "YX", "Republic Airways (flying for a big airline)", "Republic", "US");
        al("ENY", "MQ", "Envoy Air (American Eagle)", "American Eagle", "US");
        al("EDV", "9E", "Endeavor Air (Delta Connection)", "Delta Connection", "US");
        al("JIA", "OH", "PSA Airlines (American Eagle)", "American Eagle", "US");
        al("PDT", "PT", "Piedmont Airlines (American Eagle)", "American Eagle", "US");
        al("QXE", "QX", "Horizon Air (Alaska)", "Horizon", "US");
        al("GJS", "G7", "GoJet Airlines (United Express)", "United Express", "US");
        al("ASH", "YV", "Mesa Airlines (United Express)", "United Express", "US");
        al("CPZ", "C5", "CommutAir (United Express)", "United Express", "US");
        al("AWI", "ZW", "Air Wisconsin", "Air Wisconsin", "US");
        // cargo
        cargo("FDX", "FX", "FedEx", "FedEx", "US");
        cargo("UPS", "5X", "UPS Airlines", "UPS", "US");
        cargo("GTI", "5Y", "Atlas Air (cargo)", "Atlas Air", "US");
        cargo("ABX", "GB", "ABX Air (cargo, often for Amazon)", "ABX Air", "US");
        cargo("ATN", "8C", "Air Transport International (cargo)", "ATI", "US");
        cargo("CKS", "K4", "Kalitta Air (cargo)", "Kalitta", "US");
        cargo("PAC", "PO", "Polar Air Cargo", "Polar", "US");
        cargo("AJT", "M6", "Amerijet (cargo)", "Amerijet", "US");
        cargo("CLX", "CV", "Cargolux", "Cargolux", "Luxembourg");
        // Canada and Mexico, the Caribbean and Latin America
        al("ACA", "AC", "Air Canada", "Air Canada", "Canada");
        al("JZA", "QK", "Jazz (Air Canada Express)", "Air Canada Express", "Canada");
        al("ROU", "RV", "Air Canada Rouge", "Air Canada Rouge", "Canada");
        al("WJA", "WS", "WestJet", "WestJet", "Canada");
        al("TSC", "TS", "Air Transat", "Air Transat", "Canada");
        al("POE", "PD", "Porter Airlines", "Porter", "Canada");
        al("AMX", "AM", "Aeroméxico", "Aeroméxico", "Mexico");
        al("VOI", "Y4", "Volaris", "Volaris", "Mexico");
        al("VIV", "VB", "Viva Aerobus", "Viva", "Mexico");
        al("CMP", "CM", "Copa Airlines", "Copa", "Panama");
        al("AVA", "AV", "Avianca", "Avianca", "Colombia");
        al("LAN", "LA", "LATAM Airlines", "LATAM", "Chile");
        al("TAM", "JJ", "LATAM Brasil", "LATAM", "Brazil");
        al("GLO", "G3", "Gol", "Gol", "Brazil");
        al("AZU", "AD", "Azul", "Azul", "Brazil");
        al("ARG", "AR", "Aerolíneas Argentinas", "Aerolíneas Argentinas", "Argentina");
        al("BWA", "BW", "Caribbean Airlines", "Caribbean", "Trinidad and Tobago");
        // Europe
        al("BAW", "BA", "British Airways", "British Airways", "the UK");
        al("VIR", "VS", "Virgin Atlantic", "Virgin Atlantic", "the UK");
        al("AFR", "AF", "Air France", "Air France", "France");
        al("KLM", "KL", "KLM Royal Dutch Airlines", "KLM", "the Netherlands");
        al("DLH", "LH", "Lufthansa", "Lufthansa", "Germany");
        al("SWR", "LX", "Swiss", "Swiss", "Switzerland");
        al("AUA", "OS", "Austrian Airlines", "Austrian", "Austria");
        al("BEL", "SN", "Brussels Airlines", "Brussels Airlines", "Belgium");
        al("IBE", "IB", "Iberia", "Iberia", "Spain");
        al("EIN", "EI", "Aer Lingus", "Aer Lingus", "Ireland");
        al("ICE", "FI", "Icelandair", "Icelandair", "Iceland");
        al("SAS", "SK", "SAS Scandinavian Airlines", "SAS", "Scandinavia");
        al("FIN", "AY", "Finnair", "Finnair", "Finland");
        al("TAP", "TP", "TAP Air Portugal", "TAP", "Portugal");
        al("ITY", "AZ", "ITA Airways", "ITA", "Italy");
        al("THY", "TK", "Turkish Airlines", "Turkish", "Turkey");
        al("LOT", "LO", "LOT Polish Airlines", "LOT", "Poland");
        // the Middle East, Africa, Asia and the Pacific
        al("UAE", "EK", "Emirates", "Emirates", "the UAE");
        al("ETD", "EY", "Etihad Airways", "Etihad", "the UAE");
        al("QTR", "QR", "Qatar Airways", "Qatar", "Qatar");
        al("SVA", "SV", "Saudia", "Saudia", "Saudi Arabia");
        al("ELY", "LY", "El Al", "El Al", "Israel");
        al("RJA", "RJ", "Royal Jordanian", "Royal Jordanian", "Jordan");
        al("ETH", "ET", "Ethiopian Airlines", "Ethiopian", "Ethiopia");
        al("RAM", "AT", "Royal Air Maroc", "Royal Air Maroc", "Morocco");
        al("KQA", "KQ", "Kenya Airways", "Kenya Airways", "Kenya");
        al("JAL", "JL", "Japan Airlines", "Japan Airlines", "Japan");
        al("ANA", "NH", "All Nippon Airways", "ANA", "Japan");
        al("KAL", "KE", "Korean Air", "Korean Air", "South Korea");
        al("AAR", "OZ", "Asiana Airlines", "Asiana", "South Korea");
        al("CPA", "CX", "Cathay Pacific", "Cathay Pacific", "Hong Kong");
        al("SIA", "SQ", "Singapore Airlines", "Singapore", "Singapore");
        al("CCA", "CA", "Air China", "Air China", "China");
        al("CES", "MU", "China Eastern", "China Eastern", "China");
        al("CSN", "CZ", "China Southern", "China Southern", "China");
        al("EVA", "BR", "EVA Air", "EVA Air", "Taiwan");
        al("CAL", "CI", "China Airlines", "China Airlines", "Taiwan");
        al("QFA", "QF", "Qantas", "Qantas", "Australia");
        al("ANZ", "NZ", "Air New Zealand", "Air New Zealand", "New Zealand");
        al("AIC", "AI", "Air India", "Air India", "India");
        al("PAL", "PR", "Philippine Airlines", "Philippine", "the Philippines");
        // business jets flown for their owners, and the military's callsigns
        biz("EJA", "1I", "NetJets (a shared private jet)", "NetJets", "US");
        biz("LXJ", "", "Flexjet (a shared private jet)", "Flexjet", "US");
        biz("VJT", "", "VistaJet (a private jet)", "VistaJet", "Malta");
        mil("RCH", "the US Air Force's Air Mobility Command (\"Reach\")", "Reach");
        mil("SAM", "the US Air Force's Special Air Mission (VIPs)", "SAM");
        mil("CNV", "the US Navy (\"Convoy\")", "Convoy");
        mil("PAT", "the US Army (\"Pat\")", "Pat");

        Kind A = Kind.AIRLINER, W = Kind.WIDEBODY, R = Kind.REGIONAL, T = Kind.TURBOPROP, B = Kind.BUSINESS, L = Kind.LIGHT,
                H = Kind.HELICOPTER, M = Kind.MILITARY, C = Kind.CARGO;
        // narrow-bodies (one aisle)
        ty("A319", "Airbus A319", A, 124, 156, 35.8, 33.8, 2, 515, "The shortest of the A320 family: Airbus builds them in France, Germany, China and Alabama.");
        ty("A320", "Airbus A320", A, 150, 186, 35.8, 37.6, 2, 515, "The first airliner with all-digital fly-by-wire controls, steered with a side-stick instead of a control wheel (1987).");
        ty("A20N", "Airbus A320neo", A, 150, 194, 35.8, 37.6, 2, 515, "'neo' means new engine option: its giant fans burn about a sixth less fuel.");
        ty("A321", "Airbus A321", A, 185, 236, 35.8, 44.5, 2, 515, "The longest of the A320 family: 44.5 m, nearly as long as four school buses.");
        ty("A21N", "Airbus A321neo", A, 180, 244, 35.8, 44.5, 2, 515, "Today's best-selling airliner: one-aisle, yet long-range enough to cross the Atlantic.");
        ty("BCS1", "Airbus A220-100", A, 100, 135, 35.1, 35.0, 2, 515, "Designed in Canada as the Bombardier CSeries; Airbus took it over in 2018.");
        ty("BCS3", "Airbus A220-300", A, 120, 160, 35.1, 38.7, 2, 515, "Its windows are bigger than most airliners', and its seats wider.");
        ty("B737", "Boeing 737-700", A, 128, 149, 35.8, 33.6, 2, 515, "The 737 first flew in 1967 and is still built: over 11,000 of them so far.");
        ty("B738", "Boeing 737-800", A, 162, 189, 35.8, 39.5, 2, 515, "The most common 737: at any moment hundreds of them are flying.");
        ty("B739", "Boeing 737-900", A, 177, 220, 35.8, 42.1, 2, 515, "The longest of the older 737s.");
        ty("B37M", "Boeing 737 MAX 7", A, 138, 172, 35.9, 35.6, 2, 520, "The MAX's split-tip winglets save fuel.");
        ty("B38M", "Boeing 737 MAX 8", A, 162, 210, 35.9, 39.5, 2, 520, "The MAX's engines are so big they sit forward and up on the wing.");
        ty("B39M", "Boeing 737 MAX 9", A, 178, 220, 35.9, 42.2, 2, 520, "One of the newest 737s.");
        ty("B752", "Boeing 757-200", A, 160, 200, 38.1, 47.3, 2, 530, "Long, thin and powerful: it can take off from short runways and still cross the Atlantic.");
        ty("B753", "Boeing 757-300", A, 220, 243, 38.1, 54.4, 2, 530, "The longest single-aisle twin-engine airliner ever built.");
        ty("B712", "Boeing 717", A, 110, 117, 28.4, 37.8, 2, 505, "Its engines are at the back, by the tail.");
        ty("MD88", "McDonnell Douglas MD-88", A, 142, 172, 32.8, 45.1, 2, 505, "Rare now: engines at the back.");
        // regional jets and turboprops
        ty("E170", "Embraer E170", R, 66, 78, 26.0, 29.9, 2, 500, "Built by Embraer in Brazil, the world's third-biggest airliner maker.");
        ty("E75L", "Embraer E175", R, 76, 88, 26.0, 31.7, 2, 500, "The most common regional jet in the US: it flies for American, Delta, United and Alaska.");
        ty("E75S", "Embraer E175", R, 76, 88, 26.0, 31.7, 2, 500, "Built in Brazil, flown here for the big airlines.");
        ty("E190", "Embraer E190", R, 96, 114, 28.7, 36.2, 2, 500, "Four seats across, two either side: no middle seat.");
        ty("E195", "Embraer E195", R, 100, 124, 28.7, 38.7, 2, 500, "The longest of Embraer's first E-jets.");
        ty("E290", "Embraer E190-E2", R, 96, 114, 33.7, 36.2, 2, 515, "The E2's wings are longer and thinner for less fuel.");
        ty("E295", "Embraer E195-E2", R, 120, 146, 35.1, 41.5, 2, 515, "The biggest airliner Brazil has built.");
        ty("CRJ2", "Bombardier CRJ200", R, 50, 50, 21.2, 26.8, 2, 485, "A small regional jet: 50 seats, engines at the tail.");
        ty("CRJ7", "Bombardier CRJ700", R, 66, 78, 23.2, 32.5, 2, 500, "Built in Montreal.");
        ty("CRJ9", "Bombardier CRJ900", R, 76, 90, 24.9, 36.2, 2, 515, "A stretched CRJ: long and narrow.");
        ty("DH8D", "De Havilland Dash 8-400", T, 68, 90, 28.4, 32.8, 2, 410, "A turboprop: a jet engine turning each propeller, thriftier than a jet on short hops.");
        ty("AT72", "ATR 72", T, 68, 78, 27.1, 27.2, 2, 315, "Built in Toulouse, France, by Airbus and Leonardo together.");
        ty("AT76", "ATR 72-600", T, 68, 78, 27.1, 27.2, 2, 315, "The world's best-selling regional turboprop.");
        // wide-bodies (two aisles)
        ty("A332", "Airbus A330-200", W, 220, 260, 60.3, 58.8, 2, 540, "A wide-body: two aisles, often eight seats across.");
        ty("A333", "Airbus A330-300", W, 250, 300, 60.3, 63.7, 2, 540, "Flies across the Atlantic every day.");
        ty("A339", "Airbus A330-900neo", W, 260, 300, 64.0, 63.7, 2, 540, "Its wingtips curve up like a bird's.");
        ty("A359", "Airbus A350-900", W, 300, 325, 64.8, 66.8, 2, 560, "Half of it is carbon-fibre composite, not aluminium: light and strong.");
        ty("A35K", "Airbus A350-1000", W, 350, 410, 64.8, 73.8, 2, 560, "Airbus's longest twin-engine jet.");
        ty("A388", "Airbus A380", W, 480, 615, 79.8, 72.7, 4, 560, "The biggest airliner ever: two full decks, four engines, wings almost 80 m across. Spotting one is a treat!");
        ty("B744", "Boeing 747-400", W, 400, 416, 64.4, 70.7, 4, 565, "The Jumbo Jet, the Queen of the Skies: the hump at the front is an upstairs deck.");
        ty("B748", "Boeing 747-8", W, 410, 467, 68.4, 76.3, 4, 570, "76 m long. The very last 747 was rolled out in December 2022, 54 years after the first.");
        ty("B74F", "Boeing 747 Freighter", C, 0, 0, 64.4, 70.7, 4, 565, "On most 747 freighters the whole nose swings up so long cargo can slide straight in.");
        ty("B762", "Boeing 767-200", W, 180, 255, 47.6, 48.5, 2, 530, "A smaller wide-body: seven seats across.");
        ty("B763", "Boeing 767-300", W, 210, 269, 47.6, 54.9, 2, 530, "Many carry cargo now, for FedEx, UPS and Amazon.");
        ty("B764", "Boeing 767-400", W, 245, 304, 51.9, 61.4, 2, 530, "The longest 767.");
        ty("B772", "Boeing 777-200", W, 300, 320, 60.9, 63.7, 2, 560, "The 777's engines are among the most powerful jet engines ever made.");
        ty("B77L", "Boeing 777-200LR", W, 300, 320, 64.8, 63.7, 2, 560, "Long range: it once flew 21,600 km nonstop.");
        ty("B77W", "Boeing 777-300ER", W, 350, 396, 64.8, 73.9, 2, 560, "The world's favourite long-haul jet: its engines are nearly as wide as a 737's body.");
        ty("B778", "Boeing 777-8", W, 380, 395, 71.8, 70.9, 2, 560, "Its wingtips fold up on the ground to fit the gates.");
        ty("B779", "Boeing 777-9", W, 400, 426, 71.8, 76.7, 2, 560, "Its wingtips fold up on the ground to fit the gates.");
        ty("B788", "Boeing 787-8 Dreamliner", W, 240, 250, 60.1, 56.7, 2, 560, "The Dreamliner: its wings flex up several metres in flight, and its windows dim with a button instead of a blind.");
        ty("B789", "Boeing 787-9 Dreamliner", W, 280, 296, 60.1, 62.8, 2, 560, "Half carbon fibre; the cabin air is kept moister than in older jets.");
        ty("B78X", "Boeing 787-10 Dreamliner", W, 320, 336, 60.1, 68.3, 2, 560, "The longest Dreamliner.");
        // cargo specialists
        ty("MD11", "McDonnell Douglas MD-11", C, 0, 0, 51.7, 61.6, 3, 545, "Three engines: one under each wing and one in the tail. Most carry cargo for FedEx and UPS.");
        ty("A306", "Airbus A300-600", C, 0, 0, 44.8, 54.1, 2, 520, "The A300 was the first Airbus (1972); FedEx and UPS fly the -600 with cargo.");
        // business jets and small planes
        ty("C56X", "Cessna Citation Excel", B, 7, 9, 17.2, 15.8, 2, 500, "A business jet: a few seats, a small kitchen, a pilot or two.");
        ty("C68A", "Cessna Citation Latitude", B, 8, 9, 22.0, 18.9, 2, 515, "A business jet you can stand up in.");
        ty("C700", "Cessna Citation Longitude", B, 8, 12, 20.6, 22.3, 2, 550, "A business jet that can cross the US nonstop.");
        ty("CL30", "Bombardier Challenger 300", B, 8, 10, 19.5, 20.9, 2, 540, "A business jet: about nine seats.");
        ty("CL35", "Bombardier Challenger 350", B, 8, 10, 21.0, 20.9, 2, 540, "One of the best-selling business jets.");
        ty("CL60", "Bombardier Challenger 600", B, 9, 12, 19.6, 20.9, 2, 530, "A wide business jet.");
        ty("GLF4", "Gulfstream IV", B, 12, 16, 23.7, 26.9, 2, 560, "A big business jet.");
        ty("GLF5", "Gulfstream V", B, 14, 16, 28.5, 29.4, 2, 560, "A long-range business jet: New York to Tokyo nonstop.");
        ty("GLF6", "Gulfstream G650", B, 14, 19, 30.4, 30.4, 2, 590, "One of the fastest business jets: nearly the speed of sound.");
        ty("GL7T", "Bombardier Global 7500", B, 14, 19, 31.7, 33.8, 2, 590, "The biggest business jet built for it: four rooms inside.");
        ty("E55P", "Embraer Phenom 300", B, 6, 10, 16.2, 15.6, 2, 520, "The best-selling light business jet for years running.");
        ty("PC12", "Pilatus PC-12", L, 6, 9, 16.3, 14.4, 1, 330, "A Swiss single-engine turboprop: one big propeller.");
        ty("PC24", "Pilatus PC-24", B, 6, 10, 17.0, 16.9, 2, 500, "A jet that can land on grass and gravel.");
        ty("BE20", "Beechcraft King Air 200", L, 7, 9, 16.6, 13.4, 2, 330, "A twin turboprop: two propellers.");
        ty("B350", "Beechcraft King Air 350", L, 8, 11, 17.7, 14.2, 2, 360, "A twin turboprop, often flying photographers or ambulances.");
        ty("C208", "Cessna 208 Caravan", L, 9, 13, 15.9, 11.5, 1, 210, "A single-engine workhorse: parcels, skydivers, floats on lakes.");
        ty("C172", "Cessna 172 Skyhawk", L, 3, 3, 11.0, 8.3, 1, 140, "The most-built plane in history: over 45,000 since 1956. Most pilots learn on one.");
        ty("C182", "Cessna 182 Skylane", L, 3, 3, 11.0, 8.8, 1, 165, "A four-seater single-engine plane.");
        ty("PA28", "Piper Cherokee", L, 3, 3, 10.7, 7.3, 1, 140, "A four-seat trainer, its wing under the cabin.");
        ty("SR22", "Cirrus SR22", L, 3, 4, 11.7, 7.9, 1, 210, "It carries a parachute for the whole plane.");
        ty("DA40", "Diamond DA40", L, 3, 3, 11.9, 8.1, 1, 170, "A four-seat trainer made of composite.");
        // helicopters
        ty("EC35", "Airbus H135", H, 6, 7, 10.2, 12.2, 2, 145, "A helicopter often used as an air ambulance or by the police.");
        ty("EC45", "Airbus H145", H, 8, 9, 11.0, 13.6, 2, 150, "A medical and rescue helicopter.");
        ty("AS50", "Airbus H125 (AStar)", H, 5, 6, 10.7, 12.9, 1, 145, "In 2005 one landed on top of Mount Everest.");
        ty("B06", "Bell 206 JetRanger", H, 4, 4, 10.2, 11.8, 1, 130, "A classic news and tour helicopter.");
        ty("B407", "Bell 407", H, 6, 6, 10.7, 12.7, 1, 150, "A four-blade Bell, often a medical helicopter.");
        ty("B429", "Bell 429", H, 6, 7, 11.0, 13.1, 2, 155, "A twin-engine medical and police helicopter.");
        ty("R44", "Robinson R44", H, 3, 3, 10.1, 9.0, 1, 125, "The world's best-selling civil helicopter, with a piston engine.");
        ty("S76", "Sikorsky S-76", H, 12, 12, 13.4, 16.0, 2, 180, "Flies workers out to sea and VIPs over cities.");
        ty("A109", "Leonardo AW109", H, 6, 7, 11.0, 13.0, 2, 175, "A fast twin-engine helicopter.");
        ty("H60", "Sikorsky UH-60 Black Hawk", H, 11, 11, 16.4, 19.8, 2, 175, "The US Army's main helicopter, since 1979.");
        // military
        ty("C17", "Boeing C-17 Globemaster III", M, 0, 0, 51.8, 53.0, 4, 520, "A giant US Air Force cargo plane: it can carry a tank and land on a dirt runway.");
        ty("C130", "Lockheed C-130 Hercules", M, 0, 0, 40.4, 29.8, 4, 335, "Four propellers; built without a break since 1954, longer than any other military plane.");
        ty("C30J", "Lockheed C-130J Super Hercules", M, 0, 0, 40.4, 29.8, 4, 400, "The newest Hercules: six-blade propellers.");
        ty("K35R", "Boeing KC-135 Stratotanker", M, 0, 0, 39.9, 41.5, 4, 530, "A flying fuel tanker: it refuels other planes in the air through a boom.");
        ty("KC46", "Boeing KC-46 Pegasus", M, 0, 0, 47.6, 50.5, 2, 530, "A tanker built from a 767: the boom operator steers by 3D video.");
        ty("E3TF", "Boeing E-3 Sentry (AWACS)", M, 0, 0, 44.4, 46.6, 4, 530, "The big spinning disc on top is a radar that sees planes over 300 km away.");
        ty("P8", "Boeing P-8 Poseidon", M, 0, 0, 37.6, 39.5, 2, 560, "A Navy submarine hunter built from a 737.");
        ty("B52", "Boeing B-52 Stratofortress", M, 0, 0, 56.4, 48.5, 8, 525, "Eight engines; it first flew in 1952 and should fly until the 2050s.");
        ty("F16", "General Dynamics F-16", M, 0, 0, 9.96, 15.1, 1, 1300, "A fighter: twice the speed of sound flat out.");
        ty("F18S", "Boeing F/A-18 Super Hornet", M, 0, 0, 13.6, 18.3, 2, 1190, "The Navy's carrier fighter.");
        ty("F35", "Lockheed F-35 Lightning II", M, 0, 0, 10.7, 15.7, 1, 1200, "A stealth fighter: shaped to slip past radar.");
        ty("V22", "Bell Boeing V-22 Osprey", M, 0, 0, 14.0, 17.5, 2, 315, "Its engines tilt: it takes off like a helicopter and flies like a plane.");
    }

    private static void ty(String code, String name, Kind kind, int lo, int hi, double span, double len, int eng, int mph, String fact) {
        TYPES.put(code, new Type(code, name, kind, lo, hi, span, len, eng, mph, fact));
    }

    /** The type for a code, or null. */
    public static Type type(String code) {
        return code == null ? null : TYPES.get(code.toUpperCase(Locale.US));
    }

    // ------------------------------------------------------------------------------------------------
    // Sky Hunt

    /** The plane cards a plane earns when it's caught: ids in {@code SkyHunt}'s "plane:" set. */
    public static List<String> cards(Plane p, Route route, double homeLat, double homeLon) {
        List<String> out = new ArrayList<String>();
        Type k = p.kind();
        Airline a = p.airline();
        if (p.helicopter()) out.add("plane:heli");
        else if (p.military || (k != null && k.kind == Kind.MILITARY) || (a != null && a.military)) out.add("plane:military");
        else if ((a != null && a.cargo) || (k != null && k.kind == Kind.CARGO)) out.add("plane:cargo");
        else if ((k != null && k.kind == Kind.BUSINESS) || (a != null && a.business)) out.add("plane:bizjet");
        else if ((k != null && k.kind == Kind.LIGHT) || "A1".equals(p.category) || "A2".equals(p.category)) out.add("plane:small");
        if (k != null && k.jumbo()) out.add("plane:jumbo");
        else if (k != null && k.code.startsWith("B78")) out.add("plane:dreamliner");
        if (k != null && k.wide() && !out.contains("plane:jumbo")) out.add("plane:widebody");
        if ((k != null && (k.kind == Kind.AIRLINER || k.kind == Kind.WIDEBODY || k.kind == Kind.REGIONAL || k.kind == Kind.TURBOPROP))
                || (a != null && !a.cargo && !a.business && !a.military && !a.iata.isEmpty())) out.add("plane:airliner");
        double f = p.feet();
        if (!Double.isNaN(f) && f >= 40000) out.add("plane:high");
        if (route != null && route.ok()) {
            double km = route.km();
            String far = farEnd(route, homeLat, homeLon);
            if (!Double.isNaN(km) && km > 4000 && far != null) out.add("plane:far");
        }
        return out;
    }

    /** An end of the route on another continent from here (more than 4,000 km away): its name, or null. */
    static String farEnd(Route r, double lat, double lon) {
        double a = gc(lat, lon, r.fromLat, r.fromLon), b = gc(lat, lon, r.toLat, r.toLon);
        if (!Double.isNaN(a) && a > 4000) return r.from;
        if (!Double.isNaN(b) && b > 4000) return r.to;
        return null;
    }

    static double gc(double la1, double lo1, double la2, double lo2) {
        if (Double.isNaN(la1) || Double.isNaN(la2)) return Double.NaN;
        double a = Math.toRadians(la1), b = Math.toRadians(la2), dl = Math.toRadians(lo2 - lo1);
        double c = Math.sin(a) * Math.sin(b) + Math.cos(a) * Math.cos(b) * Math.cos(dl);
        return 6371 * Math.acos(Math.max(-1, Math.min(1, c)));
    }
}
