package com.brandon.nightsky.processing;

/**
 * The Sun as a globe (3.7, the Sunshot): how it is turned as seen from the Earth at a moment, and where a place on it
 * falls in a photo. From Meeus, Astronomical Algorithms (2nd ed.), chapter 29, "Ephemeris for physical observations of
 * the Sun": P, the position angle of the Sun's north pole (from celestial north through east: the Earth's tilt and
 * the Sun's own swing the pole up to 26° either way over the year); B0, the heliographic latitude of the middle of the
 * disk (the Sun's equator is tipped 7.25° to the Earth's orbit, so in March we see a little more of its south pole and
 * in September of its north); and L0, the Carrington longitude of the middle (Richard Carrington's rotation of 25.38
 * days, counted from 1853 November 9, which every observatory still numbers the Sun's turns by).
 * <p>
 * On the disk, with the Sun's north up, its west limb (where it turns towards, and where sunspots leave) is on the
 * right and its east limb (where they come round) on the left, as on every solar map: a place's central meridian
 * distance is its longitude west (+) or east (-) of the disk's middle, NOAA's "W38" and "E12".
 * <p>
 * Sunspots ride the Sun's turn, which is fastest at its equator (differential rotation): 14.44 - 3.0 sin^2(latitude)
 * degrees a day against the stars (Allen's Astrophysical Quantities, the sunspots' rate), less the Earth's own
 * 0.9856 a day round the Sun as seen from here: a spot at 15° crosses the disk in about 13.6 days.
 */
public final class SunGeo {
    private SunGeo() {}

    static final double DEG = Math.PI / 180;
    /** The Sun's radius (km, the IAU 2015 nominal value), and its angular radius at 1 au (arcseconds). */
    public static final double RADIUS_KM = 695700, RADIUS_ARCSEC_AU = 959.63;
    /** The Earth's mean radius (km): for sunspots measured against it. */
    public static final double EARTH_KM = 6371;
    /** The Earth's disk in millionths of the Sun's visible hemisphere (sunspot areas are given in these): about 42. */
    public static final double EARTH_MSH = 1e6 * (EARTH_KM / RADIUS_KM) * (EARTH_KM / RADIUS_KM) / 2;
    /** The tilt of the Sun's equator to the ecliptic (degrees). */
    static final double I_DEG = 7.25;
    /** The Earth's mean motion round the Sun (degrees a day). */
    public static final double EARTH_DEG_PER_DAY = 0.9856474;

    /** The Sun at one moment from one place. Angles in degrees. */
    public static final class View {
        public double jdUtc;
        /** The position angle of the north pole, the heliographic latitude and Carrington longitude of the disk's middle. */
        public double p, b0, l0;
        /** The Carrington rotation the Sun is in (with its fraction). */
        public double rotation;
        /** Distance (km) and angular radius. */
        public double distKm, radius;
        /** Altitude and azimuth (no refraction), the parallactic angle (the zenith's position angle), right ascension and declination of date. */
        public double alt, az, q, ra, dec;

        /**
         * Where a place on the Sun is on the disk: {x, y, z} in solar radii, x to the west limb (right with the Sun's north
         * up), y to the north, z towards the Earth (negative: on the far side). {@code cmdDeg}: degrees west of the
         * disk's middle.
         */
        public double[] disk(double latDeg, double cmdDeg) {
            double la = latDeg * DEG, dl = cmdDeg * DEG, bb = b0 * DEG;
            double x = Math.cos(la) * Math.sin(dl);
            double y = Math.cos(bb) * Math.sin(la) - Math.sin(bb) * Math.cos(la) * Math.cos(dl);
            double z = Math.sin(bb) * Math.sin(la) + Math.cos(bb) * Math.cos(la) * Math.cos(dl);
            return new double[]{x, y, z};
        }

        /**
         * Where a place on the Sun is in a picture, {x, y, z}: pixels (x right, y down) and z > 0 on the near side, from the
         * disk's centre and radius in pixels and the position angle of the picture's up (degrees from celestial north
         * through east).
         */
        public double[] inPicture(double latDeg, double cmdDeg, double cx, double cy, double rPx, double upPa) {
            double[] d = disk(latDeg, cmdDeg);
            double[] u = MoonGeo.turn(d[0], d[1], p - upPa);
            return new double[]{cx + rPx * u[0], cy - rPx * u[1], d[2]};
        }

        /**
         * The place on the Sun at a point of a picture: {latitude, central meridian distance (west +), mu (the cosine
         * of the angle from the disk's middle: 1 there, 0 at the limb)}; null off the disk.
         */
        public double[] fromPicture(double x, double y, double cx, double cy, double rPx, double upPa) {
            double ux = (x - cx) / rPx, uy = -(y - cy) / rPx;
            double rr = ux * ux + uy * uy;
            if (!(rr < 1)) return null;
            double[] d = MoonGeo.turn(ux, uy, -(p - upPa));
            double z = Math.sqrt(Math.max(0, 1 - d[0] * d[0] - d[1] * d[1]));
            double bb = b0 * DEG;
            double lat = Math.asin(MoonGeo.clamp(d[1] * Math.cos(bb) + z * Math.sin(bb))) / DEG;
            double cmd = Math.atan2(d[0], -d[1] * Math.sin(bb) + z * Math.cos(bb)) / DEG;
            return new double[]{lat, cmd, z};
        }

        /** The Carrington longitude of a central meridian distance now (degrees, 0..360). */
        public double carrington(double cmdDeg) {
            return MoonGeo.norm360(l0 + cmdDeg);
        }

        /** The central meridian distance of a Carrington longitude now (degrees, -180..180). */
        public double cmdOf(double carringtonDeg) {
            return MoonGeo.norm180(carringtonDeg - l0);
        }
    }

    /**
     * Meeus 29: {P, B0, L0} (degrees) at a TT Julian date, from the Sun's apparent longitude (aberration in, nutation
     * not), the nutation in longitude and the true obliquity.
     */
    public static double[] physical(double jdTt) {
        double t = (jdTt - Astro.J2000) / 36525.0;
        double L0 = 280.46646 + 36000.76983 * t + 0.0003032 * t * t;
        double M = (357.52911 + 35999.05029 * t - 0.0001537 * t * t) * DEG;
        double C = (1.914602 - 0.004817 * t - 0.000014 * t * t) * Math.sin(M) + (0.019993 - 0.000101 * t) * Math.sin(2 * M)
                + 0.000289 * Math.sin(3 * M);
        double lam = L0 + C - 0.00569;
        double[] nu = Astro.nutation(jdTt);
        double lamP = lam + nu[0] / DEG, eps = nu[2];
        double theta = MoonGeo.norm360((jdTt - 2398220.0) * 360.0 / 25.38);
        double K = 73.6667 + 1.3958333 * (jdTt - 2396758.0) / 36525.0;
        double I = I_DEG * DEG, lk = (lam - K) * DEG;
        double x = Math.atan(-Math.cos(lamP * DEG) * Math.tan(eps));
        double y = Math.atan(-Math.cos(lk) * Math.tan(I));
        double P = (x + y) / DEG;
        double B0 = Math.asin(Math.sin(lk) * Math.sin(I)) / DEG;
        double eta = Math.atan2(-Math.sin(lk) * Math.cos(I), -Math.cos(lk)) / DEG;
        double L = MoonGeo.norm360(eta - theta);
        return new double[]{P, B0, L};
    }

    /** The Sun at a Unix time (ms), seen from a place on the ground (degrees, east-positive). */
    public static View view(long unixMs, double latDeg, double lonDeg) {
        double jd = Astro.jdUtc(unixMs), jdTt = Astro.jdTt(jd);
        View v = new View();
        v.jdUtc = jd;
        double[] ph = physical(jdTt);
        v.p = ph[0];
        v.b0 = ph[1];
        v.l0 = ph[2];
        v.rotation = 1690 + (jdTt - 2444235.34) / 27.2753;
        double[] s = Astro.sunOfDate(jdTt);
        v.distKm = s[3];
        v.radius = Math.toDegrees(Math.asin(RADIUS_KM / s[3]));
        double ra = Math.atan2(s[1], s[0]);
        if (ra < 0) ra += 2 * Math.PI;
        double dec = Math.asin(MoonGeo.clamp(s[2]));
        v.ra = ra / DEG;
        v.dec = dec / DEG;
        double lat = latDeg * DEG, lon = lonDeg * DEG;
        double[] enu = Astro.topocentric(s, s[3], jd, lat, lon);
        v.alt = Math.toDegrees(Astro.altitude(enu));
        v.az = Math.toDegrees(Astro.azimuth(enu));
        double h = Astro.gast(jd) + lon - ra;
        v.q = Math.toDegrees(Math.atan2(Math.sin(h), Math.tan(lat) * Math.cos(dec) - Math.sin(dec) * Math.cos(h)));
        return v;
    }

    /** Carrington's frame (3.10): its turn against the stars, 360° in 25.38 days (degrees a day). */
    public static final double CARRINGTON_RATE = 360 / 25.38;

    /**
     * The Earth's own motion as the Sun's turn sees it (3.10, the Sun's spin; degrees a day, at a TT Julian date). The
     * Earth goes round the Sun the same way the Sun turns, so a spot has to turn a little more than once to face us again:
     * the Earth's 0.986° a day round its orbit, laid onto the Sun's tipped equator ({@code cos 7.25° / cos² B0}) and
     * quicker in January, when the Earth is nearest the Sun and fastest: 0.948 in early July to 1.018 in February. Worked
     * out from Meeus 29 itself, as Carrington's turn less how fast the disk's middle moves through his frame over a day.
     */
    public static double earthRate(double jdTt) {
        return CARRINGTON_RATE + MoonGeo.norm180(physical(jdTt + 0.5)[2] - physical(jdTt - 0.5)[2]);
    }

    /** How fast the Sun's surface turns at a latitude, against the stars (degrees a day; the sunspots' rate). */
    public static double siderealRate(double latDeg) {
        double s = Math.sin(latDeg * DEG);
        return 14.44 - 3.0 * s * s;
    }

    /** ... and as seen from the Earth, which goes round the Sun the same way (degrees a day). */
    public static double synodicRate(double latDeg) {
        return siderealRate(latDeg) - EARTH_DEG_PER_DAY;
    }

    /** Days for a spot at a latitude to come round to the same place on the disk again. */
    public static double synodicDays(double latDeg) {
        return 360 / synodicRate(latDeg);
    }

    /**
     * When a spot now at central meridian distance {@code cmdDeg} and latitude {@code latDeg} goes round the west limb
     * (Unix ms), seen from the Earth (the limb taken where the disk's x reaches 1: 90° from the middle as B0 is small).
     */
    public static long setsAt(long nowMs, double latDeg, double cmdDeg) {
        double toGo = 90 - cmdDeg;
        if (toGo <= 0) return nowMs;
        return nowMs + Math.round(toGo / synodicRate(latDeg) * 86_400_000L);
    }

    /** ... and comes round the east limb (Unix ms, from now on: the next time). */
    public static long risesAt(long nowMs, double latDeg, double cmdDeg) {
        double toGo = MoonGeo.norm360(-90 - cmdDeg);
        return nowMs + Math.round(toGo / synodicRate(latDeg) * 86_400_000L);
    }

    /** A sunspot's area (millionths of the hemisphere) as a size: how many Earths' disks it would hold. */
    public static double earths(double msh) {
        return msh / EARTH_MSH;
    }

    /** An area (millionths of the hemisphere) as the width of a round spot of that area (km). */
    public static double widthKm(double msh) {
        double km2 = msh * 1e-6 * 2 * Math.PI * RADIUS_KM * RADIUS_KM;
        return 2 * Math.sqrt(km2 / Math.PI);
    }
}
