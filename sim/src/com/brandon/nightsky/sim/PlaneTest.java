package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.Contrails;
import com.brandon.nightsky.processing.PlaneFinder;
import com.brandon.nightsky.processing.Planes;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

/**
 * The Plane Spotter's sums (3.8) checked: the open ADS-B networks' answers read (readsb's, as adsb.fi, airplanes.live
 * and adsb.lol give it, and OpenSky's), each position's age from when the answer came; a flight's name, ticket number,
 * airline and plane; where a plane is in the sky from here against the textbook (overhead, 45° up, and low and far,
 * where the Earth's curve shows); a minute of dead reckoning; the planes placed for the Sky tab and their Sky Hunt cards
 * (every card a plane can earn is in the deck); the route service's answer read; the contrail threshold against
 * Schumann's fit to the Schmidt-Appleman criterion, and the forecast's levels judged; and the 5x picture's plane finder
 * on simulated skies (a white plane and a dark one on blue, one with its contrail behind it, one beside a cumulus, the
 * lights of one at night, and an empty sky).
 * <p>
 * Usage: PlaneTest [out dir]
 */
public final class PlaneTest {
    static int failed;

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    /** A generic place (the eastern US), not anyone's home. */
    static final double LAT = 39.0, LON = -77.0;

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "/tmp/planetest");
        out.mkdirs();
        reading();
        names();
        geometry();
        deadReckoning();
        placing();
        routes();
        contrails();
        finder(out);
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------------------------------------

    static final String READSB = "{\"ac\":[" +
            "{\"hex\":\"a1b2c3\",\"type\":\"adsb_icao\",\"flight\":\"DAL1234 \",\"r\":\"N123DN\",\"t\":\"A321\",\"desc\":\"AIRBUS A-321\","
            + "\"alt_baro\":36000,\"alt_geom\":36475,\"gs\":452.3,\"track\":45.0,\"baro_rate\":0,\"category\":\"A3\",\"lat\":39.1,\"lon\":-76.9,"
            + "\"seen_pos\":1.5,\"seen\":0.2,\"dbFlags\":0,\"year\":\"2019\"}," +
            "{\"hex\":\"~0abcde\",\"flight\":\"N451RX  \",\"t\":\"C172\",\"alt_baro\":\"ground\",\"gs\":0,\"lat\":39.0,\"lon\":-77.0,\"seen_pos\":3}," +
            "{\"hex\":\"ae1234\",\"flight\":\"RCH421\",\"t\":\"C17\",\"alt_baro\":28000,\"gs\":420,\"track\":270,\"lat\":38.8,\"lon\":-77.3,"
            + "\"seen_pos\":0.5,\"dbFlags\":1}," +
            "{\"hex\":\"abcdef\",\"flight\":\"UAL9\",\"alt_baro\":12000}" +
            "],\"msg\":\"No error\",\"now\":1764950400000,\"total\":4,\"ctime\":1764950400000,\"ptime\":5}";

    static final String OPENSKY = "{\"time\":1764950400,\"states\":[" +
            "[\"a1b2c3\",\"DAL1234 \",\"United States\",1764950399,1764950399,-76.9,39.1,10972.8,false,232.7,45.0,0.0,null,11117.6,\"1234\",false,0,4]," +
            "[\"c0ffee\",\"\",\"Canada\",null,1764950390,null,null,null,true,0,0,0,null,null,null,false,0,0]" +
            "]}";

    static void reading() {
        System.out.println("== the open ADS-B networks' answers read");
        long fetched = MoonshotTest.utc(2026, 12, 5, 16, 0);
        List<Planes.Plane> ps = Planes.parse(READSB, fetched);
        check("four planes heard, three with a position", ps.size() == 3, ps.size() + "");
        Planes.Plane d = byHex(ps, "a1b2c3");
        check("Delta's A321: callsign trimmed, registration, type, heights, speed, track",
                d != null && d.callsign.equals("DAL1234") && d.reg.equals("N123DN") && d.type.equals("A321") && d.altBaroFt == 36000
                        && d.altGeomFt == 36475 && Math.abs(d.gsKt - 452.3) < 1e-9 && d.trackDeg == 45, d == null ? "missing" : d.callsign);
        check("its position's age from when the answer came (1.5 s before), not the server's clock", d != null && d.atMs == fetched - 1500,
                d == null ? "" : (fetched - d.atMs) + " ms");
        Planes.Plane g = byHex(ps, "0abcde");
        check("the Cessna on the ground: 'ground' read as on the ground, the ~ taken off its address", g != null && g.onGround && Double.isNaN(g.altBaroFt), "");
        Planes.Plane m = byHex(ps, "ae1234");
        check("the C-17: the military flag", m != null && m.military, "");
        List<Planes.Plane> os = Planes.parse(OPENSKY, fetched);
        Planes.Plane o = os.isEmpty() ? null : os.get(0);
        check("OpenSky's answer: one plane with a position, metres made feet and m/s knots", os.size() == 1 && o != null
                && Math.abs(o.altBaroFt - 36000) < 1 && Math.abs(o.gsKt - 452.3) < 0.3 && o.category.equals("A3"), os.size() + "");
        check("a broken answer reads as no planes", Planes.parse("{\"ac\":5}", fetched).isEmpty() && Planes.parse("{}", fetched).isEmpty(), "");
    }

    static Planes.Plane byHex(List<Planes.Plane> ps, String hex) {
        for (Planes.Plane p : ps) if (p.hex.equals(hex)) return p;
        return null;
    }

    static void names() {
        System.out.println("== names, tickets, airlines and planes");
        Planes.Plane d = new Planes.Plane();
        d.callsign = "DAL1234";
        d.type = "A321";
        check("DAL1234 is Delta 1234, ticket DL 1234", d.name().equals("Delta 1234") && d.ticket().equals("DL 1234"), d.name() + ", " + d.ticket());
        check("leading zeros dropped as on a ticket", "42".equals(Planes.flightNumber("UAL0042")) && Planes.flightNumber("N123AB") == null
                && Planes.flightNumber("RCH421") != null, "");
        Planes.Plane n = new Planes.Plane();
        n.callsign = "N123AB";
        n.category = "A1";
        check("a private plane by its registration, what it is from its category", n.name().equals("N123AB") && n.what().equals("a light plane"), n.what());
        check("the A321 named", d.what().equals("Airbus A321"), d.what());
        Planes.Plane h = new Planes.Plane();
        h.category = "A7";
        check("a helicopter by its category", h.helicopter(), "");
        d.altBaroFt = 36000;
        d.gsKt = 452;
        d.trackDeg = 45;
        String hs = Planes.heightStory(d);
        check("36,000 ft: almost 7 miles, higher than Mount Everest", hs.startsWith("36,000 ft up: 6.8 miles, higher than Mount Everest"), hs);
        check("452 knots is 520 mph, flying north-east", Planes.speedWords(d).equals("520 mph") && Planes.headingWords(d).equals("north-east"),
                Planes.speedWords(d) + ", " + Planes.headingWords(d));
    }

    // ------------------------------------------------------------------------------------------------

    static Planes.Plane at(double lat, double lon, double feet, long ms) {
        Planes.Plane p = new Planes.Plane();
        p.hex = String.format(Locale.US, "%06x", (int) (Math.abs(lat * 1000 + lon * 7) % 0xFFFFFF));
        p.lat = lat;
        p.lon = lon;
        p.altGeomFt = feet;
        p.atMs = ms;
        return p;
    }

    static void geometry() {
        System.out.println("== where a plane is in the sky from here");
        long t = MoonshotTest.utc(2026, 12, 5, 16, 0);
        // straight overhead, 10 km over the ground (the observer at sea level)
        double[] a = Planes.look(at(LAT, LON, 10000 / Planes.FT, t), LAT, LON, 0, t);
        check("overhead: straight up, 10 km away", a != null && a[2] > 0.99999 && Math.abs(a[3] - 10000) < 1, a == null ? "" : String.format(Locale.US, "%.6f, %.1f m", a[2], a[3]));
        // 10 km north on the ground and 10 km up: 45 degrees up, due north (to the Earth's curve: under a hundredth of a degree)
        double dLat = Math.toDegrees(10000 / 6371000.0);
        double[] b = Planes.look(at(LAT + dLat, LON, 10000 / Planes.FT, t), LAT, LON, 0, t);
        double altB = b == null ? Double.NaN : Math.toDegrees(Math.asin(b[2])), azB = b == null ? Double.NaN : Math.toDegrees(Math.atan2(b[0], b[1]));
        check("10 km north and 10 km up: 45° up in the north", Math.abs(altB - 45) < 0.15 && Math.abs(azB) < 0.05, String.format(Locale.US, "%.3f° up, azimuth %.3f°", altB, azB));
        // 100 km east and 10 km up: atan(10/100) less the Earth's curve (100/(2 x 6371) rad) and a little
        double dLon = Math.toDegrees(100000 / (6371000.0 * Math.cos(Math.toRadians(LAT))));
        double[] c = Planes.look(at(LAT, LON + dLon, 10000 / Planes.FT, t), LAT, LON, 0, t);
        double altC = c == null ? Double.NaN : Math.toDegrees(Math.asin(c[2]));
        double expect = Math.toDegrees(Math.atan(10.0 / 100) - 100.0 / (2 * 6371));
        check("100 km east and 10 km up: the Earth's curve takes off half a degree", Math.abs(altC - expect) < 0.12, String.format(Locale.US, "%.2f° up, sums say %.2f°", altC, expect));
        Planes.Plane old = at(LAT, LON, 30000, t - 70_000);
        check("a position a minute and more old isn't shown", Planes.look(old, LAT, LON, 0, t) == null, "");
    }

    static void deadReckoning() {
        System.out.println("== a minute of dead reckoning");
        long t = MoonshotTest.utc(2026, 12, 5, 16, 0);
        Planes.Plane p = at(LAT, LON, 35000, t);
        p.gsKt = 450;
        p.trackDeg = 90;
        double[] w = p.at(t + 10_000);
        double east = Math.toRadians(w[1] - LON) * 6371000 * Math.cos(Math.toRadians(LAT));
        check("450 knots east for 10 s: 2,315 m east, no north", Math.abs(east - 2315) < 3 && Math.abs(w[0] - LAT) < 1e-6, String.format(Locale.US, "%.1f m", east));
        double[] w2 = p.at(t + 120_000);
        double east2 = Math.toRadians(w2[1] - LON) * 6371000 * Math.cos(Math.toRadians(LAT));
        check("carried on a minute at most", Math.abs(east2 - 60 * 450 * Planes.KT) < 20, String.format(Locale.US, "%.0f m", east2));
        p.rateFpm = 1200;
        double[] w3 = p.at(t + 30_000);
        check("climbing 1,200 ft a minute: 600 ft higher in 30 s", Math.abs(w3[2] - (35600 * Planes.FT)) < 0.5, String.format(Locale.US, "%.1f m", w3[2]));
    }

    // ------------------------------------------------------------------------------------------------

    static void placing() throws Exception {
        System.out.println("== the planes placed for the Sky tab, and their cards");
        long t = MoonshotTest.utc(2026, 12, 5, 16, 0);
        List<Planes.Plane> ps = new ArrayList<Planes.Plane>();
        Planes.Plane near = at(LAT + 0.05, LON + 0.05, 34000, t);
        near.hex = "aaaaaa";
        near.callsign = "DAL1234";
        near.type = "B789";
        near.gsKt = 480;
        near.trackDeg = 60;
        ps.add(near);
        Planes.Plane far = at(LAT + 0.4, LON - 0.3, 41000, t);
        far.hex = "bbbbbb";
        far.callsign = "BAW217";
        far.type = "B744";
        far.gsKt = 500;
        far.trackDeg = 250;
        ps.add(far);
        Planes.Plane ground = at(LAT, LON + 0.01, 0, t);
        ground.hex = "cccccc";
        ground.onGround = true;
        ps.add(ground);
        Planes.Plane gone = at(LAT + 2.0, LON, 35000, t);
        gone.hex = "dddddd";
        ps.add(gone);
        Planes.Plane heli = at(LAT - 0.02, LON, 1200, t);
        heli.hex = "eeeeee";
        heli.category = "A7";
        heli.gsKt = 110;
        heli.trackDeg = 0;
        ps.add(heli);
        Planes.Route r = new Planes.Route();
        r.callsign = "BAW217";
        r.from = "London (LHR)";
        r.to = "Washington (IAD)";
        r.fromCode = "LHR";
        r.toCode = "IAD";
        r.fromLat = 51.47;
        r.fromLon = -0.45;
        r.toLat = 38.95;
        r.toLon = -77.46;
        Map<String, Planes.Route> routes = new java.util.HashMap<String, Planes.Route>();
        routes.put("BAW217", r);
        List<SkyWindow.Item> items = SkyWindow.planes(ps, routes, LAT, LON, 0, t);
        check("three planes up: the one on the ground and the one 220 km away left out", items.size() == 3, items.size() + "");
        check("the nearest first", items.size() == 3 && items.get(0).hex.equals("eeeeee") && items.get(1).hex.equals("aaaaaa"),
                items.isEmpty() ? "" : items.get(0).hex);
        SkyWindow.Item dl = find(items, "aaaaaa"), ba = find(items, "bbbbbb"), he = find(items, "eeeeee");
        check("each a moving plane placed with its time", dl != null && dl.kind == SkyWindow.Kind.PLANE && dl.moving() && dl.placedMs == t && dl.enuNext != null, "");
        // a second on: 480 knots at about 7 km goes about 2 degrees
        double step = dl == null ? 0 : Astro.sep(dl.enu, dl.enuNext) / Astro.DEG;
        double rate = dl == null ? 0 : Math.toDegrees(480 * Planes.KT / (dl.km * 1000));
        check("a second later it's where 480 knots takes it", dl != null && Math.abs(step - rate) < 0.6 * rate && step > 0.2, String.format(Locale.US, "%.2f° in a second", step));
        check("its words: what, how high, how far", dl != null && dl.about.startsWith("a Boeing 787-9 Dreamliner, 34,000 ft up") && dl.about.contains("miles away"), dl == null ? "" : dl.about);
        check("the jumbo's words have its route", ba != null && ba.about.contains("LHR to IAD"), ba == null ? "" : ba.about);
        check("the Dreamliner's cards: Dreamliner, wide-body, airliner", dl != null && set(dl.cards).equals(set("plane:dreamliner", "plane:widebody", "plane:airliner")),
                dl == null ? "" : set(dl.cards).toString());
        check("the 747 at 41,000 ft from London: jumbo, airliner, above 40,000 ft, another continent",
                ba != null && set(ba.cards).equals(set("plane:jumbo", "plane:airliner", "plane:high", "plane:far")), ba == null ? "" : set(ba.cards).toString());
        check("the helicopter's card", he != null && set(he.cards).contains("plane:heli"), he == null ? "" : set(he.cards).toString());
        // every card a plane can earn is in the deck
        com.brandon.nightsky.processing.BrightStars stars = SimRunner.loadCatalog();
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        SkyWindow.Sky sky = SkyWindow.sky(cat, t, LAT, LON, true);
        SkyHunt.Deck deck = SkyHunt.deck(sky, stars);
        Set<String> earned = new HashSet<String>();
        String[] types = {"B744", "A388", "B789", "B77W", "A321", "E75L", "CRJ9", "DH8D", "C172", "PC12", "C17", "F16", "GLF6", "B763"};
        String[] calls = {"FDX12", "UPS3", "DAL1", "N1AB", "RCH1", "EJA22", "GTI1"};
        for (String ty : types) {
            for (String cs : calls) {
                Planes.Plane q = at(LAT, LON + 0.1, 42000, t);
                q.type = ty;
                q.callsign = cs;
                earned.addAll(Planes.cards(q, r, LAT, LON));
            }
        }
        Planes.Plane hq = at(LAT, LON, 900, t);
        hq.category = "A7";
        earned.addAll(Planes.cards(hq, null, LAT, LON));
        Planes.Plane mq = at(LAT, LON, 20000, t);
        mq.military = true;
        earned.addAll(Planes.cards(mq, null, LAT, LON));
        Set<String> missing = new HashSet<String>();
        for (String id : earned) if (deck.get(id) == null) missing.add(id);
        Set<String> never = new HashSet<String>();
        for (String[] c : SkyHunt.PLANE_CARDS) if (!earned.contains(c[0])) never.add(c[0]);
        check("every card a plane earns is in the deck, and every plane card can be earned", missing.isEmpty() && never.isEmpty(),
                "missing " + missing + ", never " + never);
        // caught by day: the middle on the plane
        SkyHunt h = new SkyHunt();
        SkyWindow.Sky noon = SkyWindow.sky(cat, MoonshotTest.utc(2026, 12, 5, 17, 0), LAT, LON, true);
        List<SkyWindow.Item> live = SkyWindow.planes(ps, routes, LAT, LON, 0, MoonshotTest.utc(2026, 12, 5, 17, 0) - 0);
        // (placed again at noon: the same planes, an hour on, would be gone; place them as heard just now)
        List<Planes.Plane> fresh = new ArrayList<Planes.Plane>();
        for (Planes.Plane p : ps) {
            Planes.Plane q = at(p.lat, p.lon, p.altGeomFt, MoonshotTest.utc(2026, 12, 5, 17, 0));
            q.hex = p.hex;
            q.callsign = p.callsign;
            q.type = p.type;
            q.category = p.category;
            q.onGround = p.onGround;
            fresh.add(q);
        }
        live = SkyWindow.planes(fresh, routes, LAT, LON, 0, MoonshotTest.utc(2026, 12, 5, 17, 0));
        SkyWindow.Item tgt = find(live, "aaaaaa");
        SkyHunt.Aim aim = tgt == null ? null : h.aim(deck, noon, live, tgt.enu, null);
        check("by day, the middle on the Dreamliner: its rarest card first", aim != null && aim.card.id.equals("plane:dreamliner"), aim == null ? "nothing" : aim.card.id);
        if (aim != null) h.caught(deck, aim.card, MoonshotTest.utc(2026, 12, 5, 17, 0), false, TimeZone.getTimeZone("America/New_York"), null);
        SkyHunt.Aim aim2 = tgt == null ? null : h.aim(deck, noon, live, tgt.enu, null);
        check("then its next card", aim2 != null && aim2.card.id.equals("plane:widebody"), aim2 == null ? "nothing" : aim2.card.id);
        double[] off = tgt == null ? null : SkyWindow.satAt(tgt, tgt.placedMs, tgt.placedMs);
        // 6° higher in the sky (6° along the horizon, up there, would be only about 4° away)
        double[] miss = off == null ? null : enu(Astro.azimuth(off), Astro.altitude(off) + 6 * Astro.DEG);
        check("not 6° off it", miss != null && h.aim(deck, noon, live, miss, null) == null, "");
        int planesSet = deck.of(SkyHunt.Set.PLANES).size(), cloudSet = deck.of(SkyHunt.Set.CLOUDS).size();
        check("11 plane cards and 11 cloud cards in the deck", planesSet == 11 && cloudSet == 11, planesSet + ", " + cloudSet);
    }

    /** East-north-up from an azimuth and a height (radians). */
    static double[] enu(double az, double alt) {
        return new double[]{Math.sin(az) * Math.cos(alt), Math.cos(az) * Math.cos(alt), Math.sin(alt)};
    }

    static SkyWindow.Item find(List<SkyWindow.Item> l, String hex) {
        for (SkyWindow.Item it : l) if (it.hex.equals(hex)) return it;
        return null;
    }

    static Set<String> set(String... s) {
        Set<String> o = new HashSet<String>();
        if (s != null) for (String x : s) o.add(x);
        return o;
    }

    static void routes() {
        System.out.println("== the route service's answer");
        String json = "[{\"callsign\":\"DAL1234\",\"number\":\"1234\",\"airline_code\":\"DAL\",\"airport_codes\":\"KATL-KBOS\",\"_airport_codes_iata\":\"ATL-BOS\","
                + "\"_airports\":[{\"name\":\"Hartsfield-Jackson Atlanta International Airport\",\"iata\":\"ATL\",\"icao\":\"KATL\",\"location\":\"Atlanta\","
                + "\"lat\":33.6367,\"lon\":-84.4281},{\"name\":\"General Edward Lawrence Logan International Airport\",\"iata\":\"BOS\",\"icao\":\"KBOS\","
                + "\"location\":\"Boston\",\"lat\":42.3643,\"lon\":-71.0052}],\"plausible\":1},"
                + "{\"callsign\":\"UAL9\",\"airport_codes\":\"unknown\",\"plausible\":0},"
                + "{\"callsign\":\"JBU12\",\"_airport_codes_iata\":\"JFK-SJU\",\"plausible\":true}]";
        Map<String, Planes.Route> m = Planes.parseRoutes(json);
        Planes.Route d = m.get("DAL1234");
        check("Atlanta to Boston, by town and code", d != null && d.ok() && d.from.equals("Atlanta (ATL)") && d.to.equals("Boston (BOS)"),
                d == null ? "missing" : d.from + " to " + d.to);
        check("its length: about 1,520 km", d != null && Math.abs(d.km() - 1520) < 25, d == null ? "" : String.format(Locale.US, "%.0f km", d.km()));
        Planes.Route u = m.get("UAL9");
        check("an unknown route isn't shown", u == null || !u.ok(), "");
        Planes.Route j = m.get("JBU12");
        check("codes alone: JFK to SJU", j != null && j.ok() && j.from.equals("JFK") && j.to.equals("SJU"), j == null ? "missing" : j.from);
        check("a broken answer: no routes", Planes.parseRoutes("{oops").isEmpty(), "");
        List<Planes.Plane> ps = new ArrayList<Planes.Plane>();
        Planes.Plane a = new Planes.Plane();
        a.callsign = "DAL1234";
        a.lat = 39.12345;
        a.lon = -76.5;
        ps.add(a);
        Planes.Plane b = new Planes.Plane();
        b.callsign = "N123AB";
        b.lat = 39;
        b.lon = -77;
        ps.add(b);
        String req = Planes.routeRequest(ps);
        check("the request asks only for airline flights, by the plane's own position", req.equals("{\"planes\":[{\"callsign\":\"DAL1234\",\"lat\":39.1235,\"lng\":-76.5000}]}"), req);
    }

    // ------------------------------------------------------------------------------------------------

    static void contrails() {
        System.out.println("== contrails: the Schmidt-Appleman criterion");
        // Schumann (2012): the threshold for air saturated with respect to water, fitted to the full sums:
        // T = -46.46 + 9.43 ln(G - 0.053) + 0.72 ln(G - 0.053)^2 (°C, G in Pa/K)
        double[] ps = {30000, 25000, 20000};
        boolean ok = true;
        StringBuilder sb = new StringBuilder();
        for (double p : ps) {
            double g = Contrails.slope(p, Contrails.ETA), l = Math.log(g - 0.053);
            double fit = -46.46 + 9.43 * l + 0.72 * l * l;
            double ours = Contrails.thresholdK(p, 1.0, Contrails.ETA) - 273.15;
            ok &= Math.abs(ours - fit) < 0.4;
            sb.append(String.format(Locale.US, "%.0f hPa: %.2f vs %.2f; ", p / 100, ours, fit));
        }
        check("the threshold in saturated air at 300, 250 and 200 hPa, within 0.4 K of Schumann's fit", ok, sb.toString());
        double t0 = Contrails.thresholdK(25000, 0, Contrails.ETA), t5 = Contrails.thresholdK(25000, 0.5, Contrails.ETA), t1 = Contrails.thresholdK(25000, 1, Contrails.ETA);
        check("drier air needs colder: 0% < 50% < 100%, about ten degrees apart (Schumann 1996)", t0 < t5 && t5 < t1 && t1 - t0 > 6 && t1 - t0 < 12,
                String.format(Locale.US, "%.1f, %.1f, %.1f °C", t0 - 273.15, t5 - 273.15, t1 - 273.15));
        double eff = Contrails.thresholdK(25000, 0, 0.40) - Contrails.thresholdK(25000, 0, 0.30);
        check("more efficient engines make contrails in warmer air (Schumann 2000)", eff > 0.5, String.format(Locale.US, "%.2f K warmer", eff));
        check("over ice saturation at -55 °C: ice holds less than water (about 0.6 of it)", Math.abs(Contrails.eIce(218.15) / Contrails.eWater(218.15) - 0.58) < 0.04,
                String.format(Locale.US, "%.3f", Contrails.eIce(218.15) / Contrails.eWater(218.15)));
        Contrails.Level dry = level(250, -55, 30), damp = level(250, -55, 70), wet = level(250, -55, 100), warm = level(250, -30, 80);
        check("-55 °C and dry: short trails; damp: may stay; saturated: they stay; -30 °C: none",
                Contrails.judge(dry) == Contrails.Kind.SHORT && Contrails.judge(damp) == Contrails.Kind.MAY_STAY && Contrails.judge(wet) == Contrails.Kind.STAY
                        && Contrails.judge(warm) == Contrails.Kind.NONE,
                Contrails.judge(dry) + ", " + Contrails.judge(damp) + ", " + Contrails.judge(wet) + ", " + Contrails.judge(warm));
        long t = MoonshotTest.utc(2026, 12, 5, 16, 0);
        String json = "{\"latitude\":39.0,\"longitude\":-77.0,\"hourly\":{\"time\":[" + (t / 1000 - 3600) + "," + (t / 1000) + "," + (t / 1000 + 3600) + "],"
                + "\"temperature_300hPa\":[-40,-41,-42],\"relative_humidity_300hPa\":[40,45,50],\"geopotential_height_300hPa\":[9150,9160,9170],"
                + "\"temperature_250hPa\":[-50,-51,-52],\"relative_humidity_250hPa\":[90,95,99],\"geopotential_height_250hPa\":[10370,10380,10390],"
                + "\"temperature_200hPa\":[-55,-56,-57],\"relative_humidity_200hPa\":[20,20,20],\"geopotential_height_200hPa\":[11800,11810,11820]}}";
        Contrails.Outlook o = Contrails.fromOpenMeteo(json, t + 20 * 60_000L);
        check("the forecast's levels at the hour: trails from about 34,000 ft that stay", o != null && o.kind == Contrails.Kind.STAY
                && Math.abs(o.fromFeet - 10380 / Planes.FT) < 1, o == null ? "none" : o.kind + String.format(Locale.US, " from %.0f ft", o.fromFeet));
        String w = Contrails.words(o);
        check("in words", w.startsWith("Contrails today: planes above about 34,000 ft leave white trails that stay"), w);
        check("a 36,000 ft plane leaves one that stays; a 12,000 ft one is too low",
                Contrails.forPlane(o, 34000).contains("stays") && Contrails.forPlane(o, 12000).startsWith("Too low"),
                Contrails.forPlane(o, 34000) + " | " + Contrails.forPlane(o, 12000));
        String older = "{\"hourly\":{\"time\":[" + (t / 1000) + "],\"cloud_cover\":[50]}}";
        check("a forecast without the levels says nothing (not 'no contrails')", Contrails.fromOpenMeteo(older, t) == null, "");
        String url = Contrails.url(39.04, -77.06);
        check("the place in the address is rounded to 0.1°", url.contains("latitude=39.0&longitude=-77.1"), url);
    }

    static Contrails.Level level(int hPa, double tempC, double rh) {
        Contrails.Level l = new Contrails.Level();
        l.hPa = hPa;
        l.tempC = tempC;
        l.rh = rh;
        return l;
    }

    // ------------------------------------------------------------------------------------------------

    public static final int W = 600, H = 800;

    /** A blue sky through the 5x: brighter toward one corner (the Sun's side), darker at the edges (vignetting), and noise. */
    public static int[] sky(Random rnd, boolean night) {
        int[] a = new int[W * H];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                double vig = 1 - 0.25 * (Math.pow((x - W / 2.0) / (W / 2.0), 2) + Math.pow((y - H / 2.0) / (H / 2.0), 2)) / 2;
                double grad = 1 + 0.15 * (x + y) / (double) (W + H);
                double r, g, b;
                if (night) {
                    r = g = b = 6;
                } else {
                    r = 70 * vig * grad;
                    g = 120 * vig * grad;
                    b = 205 * vig * grad;
                }
                double n = rnd.nextGaussian() * 2.0;
                a[y * W + x] = rgb(r + n, g + n, b + n * 1.2);
            }
        }
        return a;
    }

    static int rgb(double r, double g, double b) {
        return 0xFF000000 | (c(r) << 16) | (c(g) << 8) | c(b);
    }

    static int c(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }

    /** A plane seen from below: a fuselage {@code len} px along the way it flies, wings across, in a colour, blended in softly. */
    public static void plane(int[] a, double cx, double cy, double len, double angDeg, int col) {
        double ca = Math.cos(Math.toRadians(angDeg)), sa = Math.sin(Math.toRadians(angDeg));
        for (int y = (int) (cy - len); y <= cy + len; y++) {
            for (int x = (int) (cx - len); x <= cx + len; x++) {
                if (x < 0 || y < 0 || x >= W || y >= H) continue;
                double u = (x - cx) * ca + (y - cy) * sa, v = -(x - cx) * sa + (y - cy) * ca;
                boolean body = Math.abs(u) <= len / 2 && Math.abs(v) <= Math.max(0.8, len * 0.08);
                boolean wing = Math.abs(u - len * 0.05) <= Math.max(0.8, len * 0.08) && Math.abs(v) <= len * 0.45;
                boolean tail = Math.abs(u + len * 0.42) <= Math.max(0.6, len * 0.05) && Math.abs(v) <= len * 0.16;
                if (body || wing || tail) a[y * W + x] = blend(a[y * W + x], col, 0.85);
            }
        }
    }

    /** A contrail behind it: a straight band {@code width} px wide from {@code gap} to {@code gap + len} px back, fading. */
    static void trail(int[] a, double cx, double cy, double angDeg, double gap, double len, double width) {
        double ca = Math.cos(Math.toRadians(angDeg)), sa = Math.sin(Math.toRadians(angDeg));
        for (double s = gap; s < gap + len; s += 0.5) {
            double px = cx - ca * s, py = cy - sa * s, wv = width * (1 + 0.6 * (s - gap) / len);
            for (double v = -wv; v <= wv; v += 0.5) {
                int x = (int) Math.round(px - sa * v), y = (int) Math.round(py + ca * v);
                if (x < 0 || y < 0 || x >= W || y >= H) continue;
                a[y * W + x] = blend(a[y * W + x], 0xFFF4F7FA, 0.55 * (1 - 0.5 * (s - gap) / len));
            }
        }
    }

    /** A cumulus: a big soft-edged white heap with a grey base. */
    static void cumulus(int[] a, double cx, double cy, double r) {
        for (int y = (int) (cy - r * 1.3); y < cy + r * 1.3; y++) {
            for (int x = (int) (cx - r * 1.6); x < cx + r * 1.6; x++) {
                if (x < 0 || y < 0 || x >= W || y >= H) continue;
                double d = Math.hypot((x - cx) / 1.4, y - cy) / r;
                double lump = 0.12 * Math.sin(x * 0.11) * Math.cos(y * 0.09);
                double t = Math.max(0, Math.min(1, (1.0 + lump - d) / 0.06));
                if (t <= 0) continue;
                int col = y > cy + r * 0.3 ? 0xFFB4B8BE : 0xFFF2F4F6;
                a[y * W + x] = blend(a[y * W + x], col, t);
            }
        }
    }

    static int blend(int base, int col, double t) {
        int r = (int) Math.round(((base >> 16) & 255) * (1 - t) + ((col >> 16) & 255) * t);
        int g = (int) Math.round(((base >> 8) & 255) * (1 - t) + ((col >> 8) & 255) * t);
        int b = (int) Math.round((base & 255) * (1 - t) + (col & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static void finder(File out) throws Exception {
        System.out.println("== the 5x picture's plane finder");
        Random rnd = new Random(38);
        // a white airliner 15 km away through the 5x: about 0.15 degrees, 6 px on this picture; where the compass says
        // it should be is 60 px off
        int[] a = sky(rnd, false);
        plane(a, 330, 420, 7, 30, 0xFFF0F0F0);
        PlaneFinder.Result r = PlaneFinder.find(a, W, H, 300, 380, 200, Math.cos(Math.toRadians(30)), Math.sin(Math.toRadians(30)));
        check("a white plane on blue sky, 50 px from where it should be", r.ok && Math.hypot(r.x - 330, r.y - 420) < 2 && !r.dark,
                String.format(Locale.US, "at %.1f, %.1f, %d px, noise %.1f", r.x, r.y, r.area, r.noise));
        DayTest.writePng(new File(out, "white-plane.png"), a, W, H);
        int[] b = sky(rnd, false);
        plane(b, 200, 600, 8, -50, 0xFF3A4048);
        r = PlaneFinder.find(b, W, H, 230, 560, 200, 0, 0);
        check("a dark plane (its belly in shadow)", r.ok && Math.hypot(r.x - 200, r.y - 600) < 2 && r.dark, String.format(Locale.US, "at %.1f, %.1f", r.x, r.y));
        // its contrail behind it, starting a little way back
        int[] c = sky(rnd, false);
        plane(c, 360, 300, 7, 200, 0xFFEFEFEF);
        trail(c, 360, 300, 200, 9, 260, 1.6);
        r = PlaneFinder.find(c, W, H, 330, 330, 220, Math.cos(Math.toRadians(200)), Math.sin(Math.toRadians(200)));
        check("with its contrail behind: the plane, and the trail seen", r.ok && Math.hypot(r.x - 360, r.y - 300) < 3 && r.trail,
                String.format(Locale.US, "at %.1f, %.1f, trail %s %.0f px", r.x, r.y, r.trail, r.trailLengthPx));
        DayTest.writePng(new File(out, "plane-contrail.png"), c, W, H);
        // the contrail joined right to the plane: its head is the end it flies toward
        int[] d = sky(rnd, false);
        trail(d, 250, 250, 20, 0, 240, 1.8);
        plane(d, 250, 250, 5, 20, 0xFFE8E8E8);
        r = PlaneFinder.find(d, W, H, 230, 250, 220, Math.cos(Math.toRadians(20)), Math.sin(Math.toRadians(20)));
        check("a contrail joined to the plane: found at its head", r.ok && Math.hypot(r.x - 250, r.y - 250) < 8, String.format(Locale.US, "at %.1f, %.1f%s", r.x, r.y, r.atTrailHead ? " (the trail's head)" : ""));
        // beside a cumulus
        int[] e = sky(rnd, false);
        cumulus(e, 200, 300, 90);
        plane(e, 420, 520, 6, 80, 0xFFF0F0F0);
        r = PlaneFinder.find(e, W, H, 380, 470, 250, 0, 0);
        check("beside a big cumulus: the plane, not the cloud", r.ok && Math.hypot(r.x - 420, r.y - 520) < 2, String.format(Locale.US, "at %.1f, %.1f", r.x, r.y));
        DayTest.writePng(new File(out, "plane-cumulus.png"), e, W, H);
        // at night: its lights
        int[] f = sky(rnd, true);
        for (int[] l : new int[][]{{300, 400}, {309, 404}}) {
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) f[(l[1] + dy) * W + l[0] + dx] = rgb(250, dx == 0 && dy == 0 ? 250 : 150, 150);
        }
        r = PlaneFinder.find(f, W, H, 280, 380, 200, 0, 0);
        check("at night: its lights", r.ok && Math.hypot(r.x - 304.5, r.y - 402) < 6, String.format(Locale.US, "at %.1f, %.1f", r.x, r.y));
        int[] g = sky(rnd, false);
        r = PlaneFinder.find(g, W, H, 300, 400, 250, 0, 0);
        check("an empty blue sky: nothing", !r.ok, r.ok ? String.format(Locale.US, "found %.1f, %.1f (%d px)", r.x, r.y, r.area) : "");
        // two specks: the one where the flight should be wins over a bird far off it
        int[] k = sky(rnd, false);
        plane(k, 120, 120, 6, 0, 0xFF303030);
        plane(k, 330, 410, 6, 0, 0xFFF0F0F0);
        r = PlaneFinder.find(k, W, H, 320, 400, 150, 0, 0);
        check("two specks: the one near where the flight should be", r.ok && Math.hypot(r.x - 330, r.y - 410) < 2, String.format(Locale.US, "at %.1f, %.1f", r.x, r.y));
        double px = PlaneFinder.expectedPx(44.5, 15000, 600 / 13.3);
        check("an A321 (44.5 m) at 15 km on the 5x: about 7.6 px on a 600 px picture 13.3° wide", Math.abs(px - 7.6) < 0.3, String.format(Locale.US, "%.1f px", px));
    }
}
