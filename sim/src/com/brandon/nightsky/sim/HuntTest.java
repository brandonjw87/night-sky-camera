package com.brandon.nightsky.sim;

import com.brandon.nightsky.processing.Astro;
import com.brandon.nightsky.processing.BrightStars;
import com.brandon.nightsky.processing.Constellations;
import com.brandon.nightsky.processing.MeteorShowers;
import com.brandon.nightsky.processing.MoonGeo;
import com.brandon.nightsky.processing.Quests;
import com.brandon.nightsky.processing.Rot;
import com.brandon.nightsky.processing.SkyHunt;
import com.brandon.nightsky.processing.SkyWindow;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Sky Hunt's rules (3.4), off the phone: the deck (every set, every card something the window's sky has, the 88
 * constellations each where its stars are), what the window's middle catches (only what's up, within reach, new or a
 * mission, or with the lock one caught without it; the constellation it's in when nothing else; never near the Sun; by
 * day only the Moon), the hold before a catch, the points (double when the stars checked it, the difference when they
 * check it later, the Moon's phase card with the Moon, and the Moon again in a new phase), ranks and
 * badges, tonight's three missions (each up tonight, the same all night, new the next) and the streak, the night from
 * noon to noon, and the collection kept as JSON.
 * <p>
 * Usage: HuntTest [work dir]
 */
public final class HuntTest {
    static int failed;
    static final double LAT = 39.0, LON = -77.0;
    static final TimeZone ET = TimeZone.getTimeZone("America/New_York");

    static void check(String what, boolean ok, String detail) {
        System.out.println("  " + (ok ? "PASS" : "FAIL") + ": " + what + (detail.isEmpty() ? "" : " (" + detail + ")"));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        BrightStars stars = SimRunner.loadCatalog();
        SkyWindow.Catalogue cat = new SkyWindow.Catalogue(stars);
        // early December 2026 in the eastern US, the first dark hour with Jupiter well up
        long t = MoonshotTest.utc(2026, 12, 3, 3, 0);
        SkyWindow.Sky s = SkyWindow.sky(cat, t, LAT, LON, true);
        for (int k = 0; k < 48 && !(s.dark() && s.find("Jupiter").altDeg > 25); k++) {
            t += 3600_000L;
            s = SkyWindow.sky(cat, t, LAT, LON, true);
        }
        System.out.println("  " + SkyWindow.clock(t, ET) + " on " + SkyHunt.nightOf(t, ET) + "'s night");
        long d0 = System.nanoTime();
        SkyHunt.Deck d = SkyHunt.deck(s, stars);
        double deckMs = (System.nanoTime() - d0) / 1e6;

        System.out.println("== the deck");
        StringBuilder sets = new StringBuilder();
        for (SkyHunt.Set set : SkyHunt.Set.values()) sets.append(set.name().toLowerCase(Locale.US)).append(' ').append(d.of(set).size()).append(", ");
        System.out.println(String.format(Locale.US, "  %d cards: %s(made in %.0f ms)", d.cards.size(), sets, deckMs));
        int major = 0;
        for (MeteorShowers.Shower sh : MeteorShowers.ALL) if (sh.major()) major++;
        check("every set there: 9 in the Solar System, 7 phases, the bright stars, 88 constellations, the deep sky, black holes, the hidden, spacecraft, satellites, showers",
                d.of(SkyHunt.Set.SOLAR).size() == 9 && d.of(SkyHunt.Set.PHASES).size() == 7 && d.of(SkyHunt.Set.STARS).size() >= 25
                        && d.of(SkyHunt.Set.STARS).size() <= 40 && d.of(SkyHunt.Set.CONSTELLATIONS).size() == 88 && d.of(SkyHunt.Set.DEEP).size() >= 30
                        && d.of(SkyHunt.Set.HOLES).size() >= 8 && d.of(SkyHunt.Set.HIDDEN).size() >= 20 && d.of(SkyHunt.Set.CRAFT).size() == 6
                        && d.of(SkyHunt.Set.SATS).size() == 4 && d.of(SkyHunt.Set.SHOWERS).size() == major, sets.toString());
        HashSet<String> ids = new HashSet<String>();
        for (SkyHunt.Card c : d.cards) ids.add(c.id);
        check("every card its own", ids.size() == d.cards.size(), ids.size() + " ids");
        int unmatched = 0;
        StringBuilder um = new StringBuilder();
        for (SkyHunt.Card c : d.cards) {
            if (c.set == SkyHunt.Set.CONSTELLATIONS || c.set == SkyHunt.Set.SATS || c.set == SkyHunt.Set.SHOWERS || c.set == SkyHunt.Set.PHASES) continue;
            // the daytime sky's (3.7), the planes' and the clouds' (3.8), the sunsets' and the snowflakes' (3.9): caught by
            // the Day tab's screens, not the window
            if (c.set == SkyHunt.Set.DAY || c.set == SkyHunt.Set.PLANES || c.set == SkyHunt.Set.CLOUDS || c.set == SkyHunt.Set.SUNSET
                    || c.set == SkyHunt.Set.SNOW || c.set == SkyHunt.Set.RAINBOW) continue; // the Rainbow Lab's (3.10) too
            if (c.set == SkyHunt.Set.DAYSTARS) continue; // planets and stars by day (3.11): found by the 5x
            if (c.set == SkyHunt.Set.METEORS) continue; // 3.10 Meteor Watch: swiped, not on the window's list
            // the Sun's spin's (3.11): caught by its own screen
            if (c.set == SkyHunt.Set.SPIN) continue;
            if (c.set == SkyHunt.Set.TOURS) continue; // 3.11 star-hop tours: earned by finishing a tour, not on the window's list
            // (3.11) the plane transits': caught by the Plane Transit Hunter and the Moonshot
            if (c.set == SkyHunt.Set.TRANSITS) continue;
            if (c.set == SkyHunt.Set.VARIABLES) continue; // the Demon Star (3.11): measured in a session's frames
            if (c.set == SkyHunt.Set.COMETS) continue; // 3.12 Comet: drawn only for the weeks one's here
            if (c.set == SkyHunt.Set.LOOPS) continue; // 3.12 Mars goes backwards: points measured in photos and the window
            boolean found = false;
            for (SkyWindow.Item it : s.items) found |= c.id.equals(SkyHunt.idOf(it));
            if (!found) {
                unmatched++;
                um.append(c.id).append(' ');
            }
        }
        check("every card of a thing the window draws is one of its things", unmatched == 0, um.toString());
        int inside = 0, findable = 0;
        for (SkyHunt.Card c : d.of(SkyHunt.Set.CONSTELLATIONS)) {
            if (c.dir != null && ("con:" + Constellations.at(c.dir)).equals(c.id)) inside++;
            if (!c.find.isEmpty() && SkyWindowFind.find(s, c.find) != null) findable++;
        }
        check("each constellation where its stars are (the middle of them inside it, but for the odd shapes)", inside >= 80, inside + " of 88");
        check("most can be found by their brightest star", findable >= 75, findable + " of 88");
        SkyHunt.Card ori = d.get("con:Ori"), jup = d.get("planet:Jupiter");
        check("Orion is the Hunter; Jupiter the biggest planet", ori != null && "Orion, the Hunter".equals(ori.title()) && jup != null
                && "Jupiter, the biggest planet".equals(jup.title()), ori == null ? "" : ori.title());

        System.out.println("== what the middle catches");
        SkyHunt h = new SkyHunt();
        SkyWindow.Item j = s.find("Jupiter");
        check("Jupiter up tonight (for the test)", j != null && j.altDeg > 10, j == null ? "" : String.format(Locale.US, "%.0f° up", j.altDeg));
        double[] toJ = Rot.transpose(s.toEnu);
        SkyHunt.Aim a = h.aim(d, s, null, j.enu, j2000(toJ, j.enu));
        check("pointed at Jupiter: Jupiter, new", a != null && a.card == jup && a.fresh && a.offDeg < 1e-6, a == null ? "nothing" : a.card.id);
        double[] off2 = turned(j.enu, 2.0), off4 = turned(j.enu, 4.0);
        SkyHunt.Aim a2 = h.aim(d, s, null, off2, j2000(toJ, off2));
        check("2° off it: still Jupiter", a2 != null && a2.card == jup, a2 == null ? "nothing" : a2.card.id);
        SkyHunt.Aim a4 = h.aim(d, s, null, off4, j2000(toJ, off4));
        check("4° off: not Jupiter (the constellation there instead)", a4 != null && a4.card.set == SkyHunt.Set.CONSTELLATIONS,
                a4 == null ? "nothing" : a4.card.id);
        // Orion: a blank bit between its stars
        double[] belt = Astro.vec(84 * Astro.DEG, 2 * Astro.DEG), beltEnu = s.enu(belt);
        SkyHunt.Aim ao = h.aim(d, s, null, beltEnu, belt);
        boolean orionUp = Astro.altitude(beltEnu) > 0;
        check("between Orion's stars: Orion", !orionUp || ao != null && (ao.card == ori || ao.card.set == SkyHunt.Set.STARS || ao.card.set == SkyHunt.Set.DEEP),
                ao == null ? "nothing" : ao.card.id + (orionUp ? "" : " (Orion down)"));
        // a constellation that's tonight's mission before a new thing in it (Betelgeuse in Orion)
        SkyWindow.Item bet = s.find("Betelgeuse");
        SkyHunt oh = new SkyHunt();
        SkyHunt.Aim ab0 = bet == null ? null : oh.aim(d, s, null, bet.enu, j2000(toJ, bet.enu));
        SkyHunt.Mission orm = new SkyHunt.Mission();
        orm.id = "con:Ori";
        orm.words = "Find Orion, the Hunter";
        List<SkyHunt.Mission> orl = new ArrayList<SkyHunt.Mission>();
        orl.add(orm);
        oh.setNight(SkyHunt.nightOf(t, ET), orl);
        SkyHunt.Aim ab1 = bet == null ? null : oh.aim(d, s, null, bet.enu, j2000(toJ, bet.enu));
        check("on Betelgeuse: Betelgeuse; with Orion tonight's mission, Orion first", bet != null && bet.altDeg > 0 && ab0 != null
                && "star:Betelgeuse".equals(ab0.card.id) && ab1 != null && ab1.card == ori && ab1.mission,
                (ab0 == null ? "nothing" : ab0.card.id) + ", " + (ab1 == null ? "nothing" : ab1.card.id));
        // below the horizon: nothing (Rigil Kentaurus never rises at 39° north)
        SkyWindow.Item rk = s.find("Rigil Kentaurus");
        SkyHunt.Aim ab = rk == null ? null : h.aim(d, s, null, rk.enu, j2000(toJ, rk.enu));
        check("through the Earth: nothing caught", rk != null && rk.altDeg < 0 && ab == null, ab == null ? "" : ab.card.id);
        // the Sun by day: never
        SkyWindow.Sky day = SkyWindow.sky(cat, MoonshotTest.utc(2026, 12, 3, 17, 0), LAT, LON, true);
        SkyWindow.Item sun = day.find("the Sun");
        SkyHunt.Aim as = h.aim(d, day, null, sun.enu, j2000(Rot.transpose(day.toEnu), sun.enu));
        check("near the Sun: nothing, and a warning", sun.altDeg > 0 && as == null && SkyHunt.sunNear(day, turned(sun.enu, 12)), "");

        System.out.println("== holding, catching, points");
        SkyHunt.Hold hold = new SkyHunt.Hold();
        double p0 = hold.update("planet:Jupiter", 1000), p1 = hold.update("planet:Jupiter", 1600), p2 = hold.update("planet:Jupiter", 2200);
        double p3 = hold.update("con:Ori", 2300), p4 = hold.update(null, 2400), p5 = hold.update("con:Ori", 2500);
        check("held 1.2 s to catch; starts again on something else, or off", p0 == 0 && Math.abs(p1 - 0.5) < 1e-9 && p2 == 1 && p3 == 0 && p4 == 0 && p5 == 0,
                String.format(Locale.US, "%.2f %.2f %.2f %.2f %.2f %.2f", p0, p1, p2, p3, p4, p5));
        long now = t;
        SkyHunt.Outcome o = h.caught(d, jup, now, false, ET, null);
        boolean firstBadge = false;
        for (SkyHunt.Badge b : o.badges) firstBadge |= "first".equals(b.id);
        check("Jupiter caught: new, its points, the First Catch badge", o.fresh && o.points == jup.points && h.points == jup.points && h.has(jup.id)
                && firstBadge, o.lines().toString());
        SkyHunt.Aim again = h.aim(d, s, null, j.enu, j2000(toJ, j.enu));
        check("caught already: not caught again", again == null || again.card != jup, again == null ? "" : again.card.id);
        SkyHunt.Outcome o2 = h.caught(d, jup, now + 60_000, false, ET, null);
        check("caught again: no more points", !o2.fresh && o2.points == 0 && h.points == jup.points && h.caught.get(jup.id).times == 2, "");
        SkyHunt.Outcome o3 = h.caught(d, jup, now + 120_000, true, ET, null);
        check("then the stars check it: the rest of its double points", o3.lockUpgrade && o3.points == jup.points && h.caught.get(jup.id).locked
                && h.points == 2 * jup.points, o3.lines().toString());
        SkyHunt.Card vega = d.get("star:Vega");
        SkyHunt.Outcome o4 = h.caught(d, vega, now + 180_000, true, ET, null);
        check("Vega, checked by the stars: double", o4.fresh && o4.points == 2 * vega.points && o4.lines().contains("Checked by the stars: points doubled"),
                o4.lines().toString());
        MoonGeo.View mv = MoonGeo.view(now, LAT, LON);
        String phase = SkyHunt.phaseId(mv.illum, mv.waxing);
        SkyHunt.Card moon = d.get("moon");
        SkyHunt.Outcome om = h.caught(d, moon, now + 240_000, false, ET, phase);
        check("the Moon: its phase card with it", phase != null && om.phase != null && om.phase.id.equals(phase) && h.has(phase)
                && om.points == moon.points + d.get(phase).points, String.format(Locale.US, "%.0f%% lit, %s: %s", mv.illum * 100, mv.waxing ? "waxing" : "waning", phase));
        check("phases by how lit and which way", "phase:full".equals(SkyHunt.phaseId(0.99, true)) && "phase:first-quarter".equals(SkyHunt.phaseId(0.5, true))
                && "phase:waning-crescent".equals(SkyHunt.phaseId(0.2, false)) && SkyHunt.phaseId(0.01, true) == null
                && "phase:waxing-gibbous".equals(SkyHunt.phaseId(0.8, true)), "");
        System.out.println("== the lock, the Moon's phases, by day");
        // with the lock: a card caught without it is worth catching again, for the rest of its double points
        SkyHunt u = new SkyHunt();
        u.caught(d, jup, now, false, ET, null);
        SkyHunt.Aim au0 = u.aim(d, s, null, j.enu, j2000(toJ, j.enu), false), au1 = u.aim(d, s, null, j.enu, j2000(toJ, j.enu), true);
        check("caught without the lock: again with it, for the rest of its double points", (au0 == null || au0.card != jup) && au1 != null
                && au1.card == jup && au1.upgrade && !au1.fresh && u.worth(d, au1, true) == jup.points, au1 == null ? "nothing" : au1.card.id);
        SkyHunt nu = new SkyHunt();
        SkyHunt.Aim af = nu.aim(d, s, null, j.enu, j2000(toJ, j.enu), true);
        check("a new one's worth: double with the lock", af != null && af.fresh && !af.upgrade && nu.worth(d, af, true) == 2 * jup.points
                && nu.worth(d, af, false) == jup.points, "");
        // the Moon: caught with its phase; the same phase isn't new, a week on another is
        long tm1 = moonUp(now), tm2 = moonUp(tm1 + 6 * 86400_000L);
        SkyWindow.Sky sm1 = SkyWindow.sky(cat, tm1, LAT, LON, true), sm2 = SkyWindow.sky(cat, tm2, LAT, LON, true);
        String ph1 = SkyHunt.moonPhase(sm1), ph2 = SkyHunt.moonPhase(sm2);
        SkyHunt mp = new SkyHunt();
        SkyHunt.Aim ma = aimAtItem(mp, d, sm1, "the Moon");
        check("the Moon up at night: caught with its phase", ma != null && "moon".equals(ma.card.id) && ph1 != null && ph1.equals(ma.phase),
                SkyWindow.clock(tm1, ET) + " " + SkyHunt.nightOf(tm1, ET) + ": " + ph1);
        if (ma != null) mp.caught(d, ma.card, tm1, false, ET, ma.phase);
        SkyHunt.Aim mb = aimAtItem(mp, d, sm1, "the Moon");
        check("the same phase again: not the Moon", mb == null || !"moon".equals(mb.card.id), mb == null ? "nothing" : mb.card.id);
        SkyHunt.Aim mc = aimAtItem(mp, d, sm2, "the Moon");
        SkyHunt.Outcome mo2 = mc == null ? null : mp.caught(d, mc.card, tm2, false, ET, mc.phase);
        check("a week on, in another phase: the Moon again, for its new phase card", ph2 != null && !ph2.equals(ph1) && mc != null && mc.fresh
                && "moon".equals(mc.card.id) && mo2.phaseFresh && mo2.points == d.get(ph2).points && mo2.lines().get(0).startsWith("New card: "),
                ph2 + (mo2 == null ? "" : ": " + mo2.lines()));
        // by day only the Moon: not a bright star, nor the constellation it's in
        long td = -1;
        for (long tt = now; tt < now + 30 * 86400_000L && td < 0; tt += 3600_000L) {
            double[] se = Astro.sunEnu(tt, LAT * Astro.DEG, LON * Astro.DEG), me = Astro.moonEnu(tt, LAT * Astro.DEG, LON * Astro.DEG);
            if (Astro.altitude(se) / Astro.DEG > 10 && Astro.altitude(me) / Astro.DEG > 20 && Astro.sep(se, me) / Astro.DEG > 40) td = tt;
        }
        SkyWindow.Sky sd = SkyWindow.sky(cat, td, LAT, LON, true);
        SkyWindow.Item starUp = null;
        for (SkyWindow.Item it : sd.items) {
            if (it.kind == SkyWindow.Kind.STAR && it.altDeg > 20 && it.mag < 1.5 && !SkyHunt.sunNear(sd, it.enu)) {
                starUp = it;
                break;
            }
        }
        SkyHunt dh = new SkyHunt();
        SkyHunt.Aim ad1 = starUp == null ? null : dh.aim(d, sd, null, starUp.enu, j2000(Rot.transpose(sd.toEnu), starUp.enu), true);
        SkyHunt.Aim ad2 = aimAtItem(dh, d, sd, "the Moon");
        check("by day only the Moon: not a bright star, nor its constellation", td > 0 && SkyHunt.daylight(sd) && starUp != null && ad1 == null
                && ad2 != null && "moon".equals(ad2.card.id), (starUp == null ? "no star up" : starUp.name) + (ad1 == null ? "" : ": " + ad1.card.id));

        int before = h.points;
        check("ranks: Stargazer, then Sky Scout at 100", "Stargazer".equals(SkyHunt.RANKS[SkyHunt.rank(99)]) && "Sky Scout".equals(SkyHunt.RANKS[SkyHunt.rank(100)])
                && "Galactic Legend".equals(SkyHunt.RANKS[SkyHunt.rank(99999)]) && Math.abs(SkyHunt.rankProgress(200) - 0.5) < 1e-9, before + " points now");
        // a catch after midnight, one in the evening: 3.12 Sky Quests made Night Owl one only those who earned it keep (QuestTest)
        SkyHunt early = new SkyHunt(), late = new SkyHunt();
        early.caught(d, d.get("con:Cas"), MoonshotTest.utc(2026, 12, 3, 2, 30), false, ET, null);
        SkyHunt.Outcome owl = late.caught(d, d.get("con:Cas"), MoonshotTest.utc(2026, 12, 3, 6, 30), false, ET, null);
        boolean gotOwl = false;
        for (SkyHunt.Badge b : owl.badges) gotOwl |= "owl".equals(b.id);
        check("a catch at 1:30 AM: no Night Owl now (3.12: kept by those who earned it, not earned any more); at 9:30 PM, none either",
                !gotOwl && !late.badges.containsKey("owl") && !early.badges.containsKey("owl"), owl.lines().toString());
        SkyHunt p = new SkyHunt();
        for (String id : new String[]{"planet:Mercury", "planet:Venus", "planet:Mars", "planet:Jupiter"}) p.caught(d, d.get(id), now, false, ET, null);
        SkyHunt.Outcome five = p.caught(d, d.get("planet:Saturn"), now, false, ET, null);
        boolean parade = false;
        for (SkyHunt.Badge b : five.badges) parade |= "planets".equals(b.id);
        check("the fifth planet: Planet Parade", parade && !p.badges.containsKey("ice"), five.lines().toString());

        System.out.println("== tonight's missions");
        String night = SkyHunt.nightOf(now, ET);
        check("the night from noon to noon", "2026-12-02".equals(SkyHunt.nightOf(MoonshotTest.utc(2026, 12, 3, 6, 0), ET))
                && "2026-12-02".equals(SkyHunt.nightOf(MoonshotTest.utc(2026, 12, 3, 16, 0), ET))
                && "2026-12-03".equals(SkyHunt.nightOf(MoonshotTest.utc(2026, 12, 3, 18, 0), ET)), night);
        String night2 = SkyHuntNights.after(night, 1), night4 = SkyHuntNights.after(night, 3);
        List<SkyHunt.Mission> m1 = missions(cat, d, night), m1b = missions(cat, d, night), m2 = missions(cat, d, night2);
        StringBuilder mw = new StringBuilder();
        for (SkyHunt.Mission m : m1) mw.append(m.level).append(": ").append(m.words).append(" (").append(m.points).append("); ");
        System.out.println("  " + mw);
        StringBuilder mw2 = new StringBuilder();
        for (SkyHunt.Mission m : m2) mw2.append(m.words).append("; ");
        System.out.println("  the next night: " + mw2);
        check("three: easy, middling, hard", m1.size() == 3 && m1.get(0).level == 0 && m1.get(1).level == 1 && m1.get(2).level == 2
                && m1.get(0).points == 50 && m1.get(2).points == 100, mw.toString());
        check("the same all night", same(m1, m1b), "");
        check("new the next night", !same(m1, m2), "");
        // each up at least 20° at one of the night's dark hours
        boolean allUp = true;
        long[] hrs = SkyHunt.hoursOf(night, ET);
        for (SkyHunt.Mission m : m1) {
            SkyHunt.Card c = d.get(m.id);
            boolean up = false;
            for (long hr : hrs) {
                SkyWindow.Sky hs = SkyWindow.sky(cat, hr, LAT, LON, true);
                if (!hs.dark()) continue;
                double alt = c.dir != null ? Astro.altitude(hs.enu(c.dir)) / Astro.DEG : hs.find(c.find).altDeg;
                up |= alt >= 20;
            }
            allUp &= up;
        }
        check("each up tonight, at least 20° at a dark hour", allUp, "");
        // the missions done (whether caught before or not): their points, then all three's bonus and a streak
        SkyHunt g = new SkyHunt();
        g.setNight(night, m1);
        // a mission's thing caught before is caught again for the mission (and only the mission's points)
        SkyHunt mh = new SkyHunt();
        mh.caught(d, jup, now, false, ET, null);
        SkyHunt.Mission jm = new SkyHunt.Mission();
        jm.id = jup.id;
        jm.words = "Catch Jupiter";
        jm.level = 1;
        jm.points = 75;
        List<SkyHunt.Mission> one = new ArrayList<SkyHunt.Mission>();
        one.add(jm);
        mh.setNight(night, one);
        SkyHunt.Aim am = mh.aim(d, s, null, j.enu, j2000(toJ, j.enu));
        SkyHunt.Outcome mo = mh.caught(d, jup, now + 5000, false, ET, null);
        check("a mission's thing caught before: caught again for the mission, its points only", am != null && am.card == jup && am.mission && !am.fresh
                && !mo.fresh && mo.missions.size() == 1 && mo.points == 75 + 100, am == null ? "nothing" : mo.lines().toString());
        g.caught(d, d.get(m1.get(0).id), now, false, ET, null);
        int pts = g.points;
        SkyHunt.Outcome done1 = g.caught(d, d.get(m1.get(1).id), now + 1000, false, ET, null);
        SkyHunt.Outcome done2 = g.caught(d, d.get(m1.get(2).id), now + 2000, false, ET, null);
        check("missions done: their points, and all three's bonus", g.missionsDone() == 3 && done2.allMissions
                && done2.points == d.get(m1.get(2).id).points + m1.get(2).points + 100 && done1.missions.size() == 1,
                (g.points - pts) + " points; " + done2.lines());
        // the next night: all three again, a streak of two (and the bonus grows)
        g.setNight(night2, m2);
        long next = now + 24 * 3600_000L;
        SkyHunt.Outcome last = null;
        for (SkyHunt.Mission m : m2) last = g.caught(d, d.get(m.id), next, false, ET, null);
        check("the next night too: all three again, the bonus again (3.12: the streak is the clear-sky one)", last != null && last.allMissions
                && last.points >= 100 && last.lines().toString().contains("All three of tonight's missions!"), last == null ? "" : last.lines().toString());
        // a night missed: the streak starts again
        List<SkyHunt.Mission> m4 = missions(cat, d, night4);
        g.setNight(night4, m4);
        for (SkyHunt.Mission m : m4) last = g.caught(d, d.get(m.id), now + 3 * 24 * 3600_000L, false, ET, null);
        // 3.12 Sky Quests: the clear-sky streak: clear (a catch), cloudy (none), clear (a catch) keeps it going
        SkyHunt cs = new SkyHunt();
        String c1 = night, c2 = SkyHuntNights.after(night, 1), c3 = SkyHuntNights.after(night, 2);
        cs.quests.sky.put(c1, 0);
        cs.quests.sky.put(c2, Quests.FROZEN | Quests.CLOUDY);
        cs.quests.sky.put(c3, 0);
        for (String qd : new String[]{c1, c3}) {
            SkyHunt.Mission q = new SkyHunt.Mission();
            q.id = "q:new2";
            q.slot = Quests.ANY;
            q.kind = Quests.NEW;
            q.need = 2;
            q.points = 100;
            q.from = Quests.startOf(qd, ET);
            q.until = Quests.endOf(qd, ET);
            List<SkyHunt.Mission> ql = new ArrayList<SkyHunt.Mission>();
            ql.add(q);
            cs.setNight(qd, ql);
            cs.caught(d, jup, Quests.at(qd, 21, 0, ET), false, ET, null);
        }
        check("clear, cloudy, clear: a clear-sky streak of 2 (the cloudy day neither breaks it nor adds)", cs.quests.clear == 2 && cs.quests.best == 2
                && Quests.streakNow(cs, c3) == 2 && cs.quests.stampN == 2, cs.quests.clear + " (best " + cs.quests.best + ")");
        g.setNight(night4, missions(cat, d, night4));
        check("the same night again: what's done stays done", g.missionsDone() == 3, "");

        System.out.println("== kept");
        String json = g.toJson();
        SkyHunt back = SkyHunt.fromJson(json);
        check("the collection kept and read back the same", back.toJson().equals(json) && back.caught.size() == g.caught.size() && back.points == g.points
                && back.streak == g.streak && back.missions.size() == 3 && back.badges.size() == g.badges.size(), json.length() + " characters");
        SkyHunt bad = SkyHunt.fromJson("{\"points\": [nonsense");
        check("a damaged one starts again, without an error", bad.points == 0 && bad.caught.isEmpty(), "");
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    static double[] j2000(double[] toJ, double[] enu) {
        double[] o = new double[3];
        Rot.apply(toJ, enu[0], enu[1], enu[2], o);
        return o;
    }

    /** A direction {@code deg} away from {@code v}, higher in the sky. */
    static double[] turned(double[] v, double deg) {
        double[] up = {0, 0, 1};
        double[] ax = {v[1] * up[2] - v[2] * up[1], v[2] * up[0] - v[0] * up[2], v[0] * up[1] - v[1] * up[0]};
        double n = Math.sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2]);
        double[] perp = {ax[1] * v[2] - ax[2] * v[1], ax[2] * v[0] - ax[0] * v[2], ax[0] * v[1] - ax[1] * v[0]};
        double pn = Math.sqrt(perp[0] * perp[0] + perp[1] * perp[1] + perp[2] * perp[2]);
        double a = Math.toRadians(deg);
        if (n < 1e-9 || pn < 1e-9) return v;
        double[] o = new double[3];
        for (int k = 0; k < 3; k++) o[k] = v[k] * Math.cos(a) + perp[k] / pn * Math.sin(a);
        return o;
    }

    static List<SkyHunt.Mission> missions(SkyWindow.Catalogue cat, SkyHunt.Deck d, String night) {
        List<SkyWindow.Sky> hours = new ArrayList<SkyWindow.Sky>();
        for (long hr : SkyHunt.hoursOf(night, ET)) hours.add(SkyWindow.sky(cat, hr, LAT, LON, true));
        return SkyHunt.missions(d, hours, null, night, LAT, LON);
    }

    static boolean same(List<SkyHunt.Mission> a, List<SkyHunt.Mission> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!a.get(i).id.equals(b.get(i).id)) return false;
        return true;
    }

    /** The first hour from {@code from} with the Moon 20° up in a dark sky. */
    static long moonUp(long from) {
        for (long t = from; t < from + 30 * 86400_000L; t += 3600_000L) {
            double sun = Astro.altitude(Astro.sunEnu(t, LAT * Astro.DEG, LON * Astro.DEG)) / Astro.DEG;
            double moon = Astro.altitude(Astro.moonEnu(t, LAT * Astro.DEG, LON * Astro.DEG)) / Astro.DEG;
            if (sun < -12 && moon > 20) return t;
        }
        return from;
    }

    /** The middle on a thing in the sky, by name, without the lock. */
    static SkyHunt.Aim aimAtItem(SkyHunt h, SkyHunt.Deck d, SkyWindow.Sky s, String name) {
        SkyWindow.Item it = s.find(name);
        if (it == null || it.enu == null) return null;
        return h.aim(d, s, null, it.enu, j2000(Rot.transpose(s.toEnu), it.enu), false);
    }

    static SkyHunt.Aim aimAt(SkyHunt h, SkyHunt.Deck d, SkyWindow.Sky s, SkyHunt.Card c) {
        double[] enu = c.dir != null ? s.enu(c.dir) : s.find(c.find).enu;
        if (Astro.altitude(enu) <= 0) return null;
        return h.aim(d, s, null, enu, j2000(Rot.transpose(s.toEnu), enu));
    }

    /** Nights after a night. */
    static final class SkyHuntNights {
        static String after(String night, int days) {
            java.util.Calendar c = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
            c.clear();
            c.set(Integer.parseInt(night.substring(0, 4)), Integer.parseInt(night.substring(5, 7)) - 1, Integer.parseInt(night.substring(8, 10)), 12, 0);
            c.add(java.util.Calendar.DAY_OF_MONTH, days);
            return String.format(Locale.US, "%04d-%02d-%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH));
        }
    }

    /** The Sky Window's Find by name. */
    static final class SkyWindowFind {
        static SkyWindow.Item find(SkyWindow.Sky s, String name) {
            for (SkyWindow.Item t : s.items) if (t.name.equalsIgnoreCase(name)) return t;
            return null;
        }
    }
}
