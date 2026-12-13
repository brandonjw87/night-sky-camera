package com.brandon.nightsky.processing;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Today's sunspot groups as the world's observatories count them (3.7, the Sunshot): NOAA's Solar Region Summary,
 * the report the Space Weather Prediction Center in Boulder, Colorado (with the US Air Force's solar observatories
 * round the world) issues every day at 00:30 UTC, at {@link #URL}. It has been the same plain text since 1996:
 * <pre>
 * :Issued: 2026 Dec 04 0030 UTC
 * ...
 * I.  Regions with Sunspots.  Locations Valid at 03/2400Z
 * Nmbr Location  Lo  Area  Z   LL   NN Mag Type
 * 4302 S14W38   212  0240 Dkc  09   16 Beta-Gamma
 * IA. H-alpha Plages without Spots.  Locations Valid at 03/2400Z
 * </pre>
 * Each region: NOAA's number for it (the last four digits: 4302 is active region 14302), where it was at 24:00 UTC
 * (latitude N/S, then degrees east or west of the disk's middle), its Carrington longitude, its area in millionths of
 * the Sun's visible hemisphere (the Earth's disk is 42 of them), its McIntosh class (how big, how ringed, how spread:
 * "Dkc"), its length in degrees, how many spots it has, and its magnetic class (Alpha, Beta, Beta-Gamma, Delta: the
 * tangled ones flare).
 * <p>
 * NOAA's sunspot number is counted from it the way Rudolf Wolf counted in Zurich from 1848: ten for each group, plus
 * one for each spot, {@code R = 10 g + s}. The Sunshot counts the same way on its own photo, for comparison.
 */
public final class SolarRegions {
    private SolarRegions() {}

    /** The latest Solar Region Summary. */
    public static final String URL = "https://services.swpc.noaa.gov/text/srs.txt";
    /** How old a report may be before it's no use for labels (days): the regions move 13° a day and change. */
    public static final double MAX_AGE_DAYS = 3;

    /** One active region. */
    public static final class Region {
        /** NOAA's number as the summary gives it (its last four digits), and its full number. */
        public int number, full;
        /** Its latitude (north +) and central meridian distance (west +) at the report's time (degrees). */
        public double lat, cmd;
        /** Its Carrington longitude (degrees), area (millionths of the hemisphere), length (degrees), spots. */
        public double carrington;
        public int area, extent, spots;
        /** "S14W38", the McIntosh class ("Dkc"), the magnetic class ("Beta-Gamma"). */
        public String location = "", mcIntosh = "", mag = "";

        /** Its central meridian distance at {@code ms}, carried by the Sun's turn from the report's time. */
        public double cmdAt(long ms, long validMs) {
            return cmd + SunGeo.synodicRate(lat) * (ms - validMs) / 86_400_000.0;
        }

        /** "AR 4302". */
        public String label() {
            return String.format(Locale.US, "AR %04d", number);
        }

        /** Its magnetic class in a few words. */
        public String magWords() {
            String m = mag.toLowerCase(Locale.US);
            if (m.contains("delta")) return "tangled magnetism (a delta spot): the kind that sets off big flares";
            if (m.contains("gamma")) return "mixed-up magnetism (beta-gamma): it could flare";
            if (m.contains("beta")) return "a north and a south magnetic end (beta), like a bar magnet";
            if (m.contains("alpha")) return "one magnetic pole (alpha): a quiet one";
            return "";
        }

        @Override
        public String toString() {
            return String.format(Locale.US, "%s %s area %d spots %d %s %s", label(), location, area, spots, mcIntosh, mag);
        }
    }

    /** One day's summary. */
    public static final class Report {
        /** When it was issued, and when its locations are for (Unix ms). */
        public long issuedMs, validMs;
        public final List<Region> regions = new ArrayList<Region>();
        /** It parsed: the regions' table was found (an empty one too, "None"). */
        public boolean ok;

        /** NOAA's sunspot number: ten for each region with spots, plus every spot. */
        public int count() {
            return 10 * regions.size() + spots();
        }

        public int spots() {
            int s = 0;
            for (Region r : regions) s += r.spots;
            return s;
        }

        /** How old its locations are at {@code ms} (days). */
        public double ageDays(long ms) {
            return (ms - validMs) / 86_400_000.0;
        }

        /** The regions on the Earth's side of the Sun at {@code ms}, as a little ahead of the limb as can be seen. */
        public List<Region> facing(long ms) {
            List<Region> out = new ArrayList<Region>();
            for (Region r : regions) if (Math.abs(r.cmdAt(ms, validMs)) < 88) out.add(r);
            return out;
        }
    }

    static final Pattern ISSUED = Pattern.compile(":Issued:\\s*(\\d{4})\\s+([A-Za-z]{3})\\s+(\\d{1,2})\\s+(\\d{4})\\s*UTC");
    static final Pattern VALID = Pattern.compile("Valid at\\s+(\\d{1,2})/(\\d{2})(\\d{2})Z");
    static final Pattern ROW = Pattern.compile("^\\s*(\\d{4,5})\\s+([NS])(\\d{2})([EW])(\\d{2})\\s+(\\d{1,3})\\s+(\\d{1,4})\\s+([A-Za-z]{3})\\s+(\\d{1,3})\\s+(\\d{1,3})\\s+(\\S+)");
    static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"};

    /** Reads a Solar Region Summary; {@code ok} false if it isn't one. */
    public static Report parse(String text) {
        Report rep = new Report();
        if (text == null) return rep;
        int year = -1, month = -1, day = -1, hhmm = 0;
        Matcher mi = ISSUED.matcher(text);
        if (mi.find()) {
            year = Integer.parseInt(mi.group(1));
            String mo = mi.group(2).toLowerCase(Locale.US);
            for (int k = 0; k < 12; k++) if (MONTHS[k].equals(mo)) month = k;
            day = Integer.parseInt(mi.group(3));
            hhmm = Integer.parseInt(mi.group(4));
        }
        if (year < 0 || month < 0) return rep;
        rep.issuedMs = utc(year, month, day, hhmm / 100, hhmm % 100);
        boolean inPart = false, seenPart = false;
        for (String raw : text.split("\r?\n")) {
            String line = raw.trim();
            if (line.startsWith("IA.") || line.startsWith("II.") || line.startsWith("III.")) {
                inPart = false;
                continue;
            }
            if (line.startsWith("I.")) {
                inPart = true;
                seenPart = true;
                Matcher mv = VALID.matcher(line);
                if (mv.find()) {
                    int vd = Integer.parseInt(mv.group(1)), vh = Integer.parseInt(mv.group(2)), vm = Integer.parseInt(mv.group(3));
                    // the day before the issue (24:00 is the next midnight); a day after the issue's day is last month's
                    int vMonth = month, vYear = year;
                    if (vd > day + 1) {
                        vMonth--;
                        if (vMonth < 0) {
                            vMonth = 11;
                            vYear--;
                        }
                    }
                    rep.validMs = utc(vYear, vMonth, vd, 0, 0) + vh * 3_600_000L + vm * 60_000L;
                }
                continue;
            }
            if (!inPart) continue;
            if (line.toLowerCase(Locale.US).startsWith("none")) {
                rep.ok = true;
                continue;
            }
            Matcher m = ROW.matcher(raw);
            if (!m.find()) {
                if (line.startsWith("Nmbr")) rep.ok = true;
                continue;
            }
            Region r = new Region();
            r.number = Integer.parseInt(m.group(1)) % 10000;
            r.full = r.number + 10000;
            r.lat = Integer.parseInt(m.group(3)) * ("S".equals(m.group(2)) ? -1 : 1);
            r.cmd = Integer.parseInt(m.group(5)) * ("E".equals(m.group(4)) ? -1 : 1);
            r.location = m.group(2) + m.group(3) + m.group(4) + m.group(5);
            r.carrington = Integer.parseInt(m.group(6));
            r.area = Integer.parseInt(m.group(7));
            r.mcIntosh = m.group(8);
            r.extent = Integer.parseInt(m.group(9));
            r.spots = Integer.parseInt(m.group(10));
            r.mag = m.group(11);
            rep.regions.add(r);
            rep.ok = true;
        }
        if (!seenPart) rep.ok = false;
        if (rep.validMs == 0) rep.validMs = rep.issuedMs - 30 * 60_000L;
        return rep;
    }

    static long utc(int year, int month, int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear();
        c.set(year, month, day, hour, minute, 0);
        return c.getTimeInMillis();
    }
}
