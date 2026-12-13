#!/usr/bin/env python3
"""Builds app/src/main/assets/deepsky.csv, the Sky Window's deep sky at its real size (3.12), from OpenNGC by Mattia
Verga (github.com/mattiaverga/OpenNGC, database_files/NGC.csv and addendum.csv), which is under the Creative Commons
Attribution-ShareAlike licence 4.0 (CC BY-SA 4.0). The file this makes is derived from OpenNGC, so it is under
CC BY-SA 4.0 too.

    tools/make_deepsky.py NGC.csv addendum.csv > app/src/main/assets/deepsky.csv

Which objects: every Messier object (M102 left as OpenNGC has it, M101 counted twice); the NGC and IC objects brighter
than magnitude 7.0 north of declination -40 (not single or double stars, not duplicates); and the ones the Sky Window
named before 3.12 (KEEP, wherever they are). An object that is neither a Messier object nor one of those is left out
when its middle lies inside a bigger chosen one: it's a part of that one (h and chi Persei in the Double Cluster, the
Lagoon's and the Rosette's own star clusters, the Eagle Nebula's second number).

Columns: id (OpenNGC's name), Messier number (0: none), RA and Dec (J2000, degrees), OpenNGC's type, V magnitude
(empty: unknown), major and minor axes (arcminutes; empty: unknown), position angle of the major axis (degrees from
north through east; empty: none given), distance in light years (from OpenNGC's parallax when it is 0.1 milliarcseconds
or more, so within about 33,000 light years; never for a galaxy; empty: unknown), and the name it is best known by
(empty: none). What the script checks (counts, ranges) goes to stderr.
"""
import csv, math, sys

#: the Sky Window's deep sky before 3.12 (SkyGuide.OBJECTS and the Sky Pointer's list) that OpenNGC has, wherever they are
KEEP = {'NGC0224', 'Mel022', 'NGC1976', 'NGC1952', 'NGC6205', 'NGC5139', 'ESO056-115', 'NGC0292', 'NGC0598', 'C041',
        'C014', 'NGC2632', 'NGC2168', 'NGC2287', 'NGC2422', 'NGC2237', 'NGC1499', 'IC1805', 'NGC3031', 'NGC5194',
        'NGC5457', 'Mel111', 'NGC5272', 'NGC5904', 'NGC6121', 'NGC6341', 'NGC6405', 'NGC6475', 'NGC6523', 'IC4715',
        'NGC6656', 'NGC6705', 'Cl399', 'NGC6853', 'NGC7000', 'NGC7092', 'NGC0104', 'NGC3372'}
#: types that are stars, not deep sky (kept only as Messier objects: M40 is a double star, M73 a little group)
STARS = {'*', '**', 'Other', 'Nova', 'Dup', 'NonEx'}
#: galaxies: no distance from a parallax (what OpenNGC has for one is a foreground star's)
GALAXIES = {'G', 'GPair', 'GTrpl', 'GGroup'}
#: the name each is best known by in English, where OpenNGC's first common name isn't it
NAMES = {'NGC6705': 'Wild Duck Cluster', 'NGC6618': 'Omega Nebula', 'NGC1976': 'Orion Nebula', 'NGC2632': 'Beehive Cluster',
         'NGC0650': 'Little Dumbbell Nebula', 'IC4715': 'Sagittarius Star Cloud', 'NGC4486': '', 'NGC6205': 'Hercules Cluster',
         'NGC6475': 'Ptolemy Cluster', 'NGC0104': '47 Tucanae', 'NGC2237': 'Rosette Nebula', 'NGC4826': 'Black Eye Galaxy',
         'Cl399': 'Coathanger', 'ESO056-115': 'Large Magellanic Cloud', 'C014': 'Double Cluster', 'NGC3372': 'Carina Nebula',
         'NGC4254': 'Coma Pinwheel', 'NGC2264': 'Christmas Tree Cluster', 'NGC3034': 'Cigar Galaxy'}
LIMIT_V = 7.0
SOUTH = -40.0
MIN_PAX = 0.1
LY_PER_PC = 3.261564


def angle(s, hours):
    sign = -1 if s.strip().startswith('-') else 1
    p = s.strip().lstrip('+-').split(':')
    v = float(p[0]) + float(p[1]) / 60 + float(p[2]) / 3600
    return sign * v * (15 if hours else 1)


def num(s):
    try:
        return float(s)
    except (TypeError, ValueError):
        return None


def rows(path):
    with open(path, encoding='utf-8') as f:
        return list(csv.DictReader(f, delimiter=';'))


def vec(ra, dec):
    r, d = math.radians(ra), math.radians(dec)
    return (math.cos(d) * math.cos(r), math.cos(d) * math.sin(r), math.sin(d))


def sep(a, b):
    """Degrees between two directions (RA, Dec in degrees)."""
    va, vb = vec(*a), vec(*b)
    dot = max(-1.0, min(1.0, sum(x * y for x, y in zip(va, vb))))
    return math.degrees(math.acos(dot))


def name_of(r):
    if r['Name'] in NAMES:
        return NAMES[r['Name']]
    common = [c.strip() for c in r['Common names'].split(',') if c.strip()]
    return common[0] if common else ''


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    all_rows = rows(sys.argv[1]) + rows(sys.argv[2])
    chosen = []
    for r in all_rows:
        if r['Type'] in ('Dup', 'NonEx'):
            continue
        m = int(r['M']) if r['M'].strip() else 0
        ra, dec = angle(r['RA'], True), angle(r['Dec'], False)
        v = num(r['V-Mag'])
        bright = (r['Type'] not in STARS and v is not None and v <= LIMIT_V and dec > SOUTH
                  and (r['Name'].startswith('NGC') or r['Name'].startswith('IC')))
        if m or r['Name'] in KEEP or bright:
            chosen.append((r, m, ra, dec))
    # parts of bigger ones left out
    out, left = [], []
    for r, m, ra, dec in chosen:
        maj = num(r['MajAx']) or 0
        part = None
        if not m and r['Name'] not in KEEP:
            for q, _, qra, qdec in chosen:
                qmaj = num(q['MajAx']) or 0
                if q is not r and qmaj > maj and sep((ra, dec), (qra, qdec)) * 60 < qmaj / 2:
                    part = q['Name']
                    break
        if part:
            left.append('%s (in %s)' % (r['Name'], part))
        else:
            out.append((r, m, ra, dec))
    missing = KEEP - {r['Name'] for r, _, _, _ in out}
    if missing:
        sys.exit('missing from OpenNGC: %s' % sorted(missing))
    out.sort(key=lambda t: (0 if t[1] else 1, t[1], t[0]['Name']))
    print('# The Sky Window\'s deep sky (Night Sky 3.12), derived from OpenNGC by Mattia Verga '
          '(github.com/mattiaverga/OpenNGC), CC BY-SA 4.0; this file is under CC BY-SA 4.0 too. Made by tools/make_deepsky.py.')
    print('# id,messier,ra,dec (J2000 deg),type,V,major,minor (arcmin),position angle (deg, N through E),light years,name')
    counts, sizes, pas, dists, mags = {}, 0, 0, 0, 0
    for r, m, ra, dec in out:
        v, maj, mi, pa, pax = num(r['V-Mag']), num(r['MajAx']), num(r['MinAx']), num(r['PosAng']), num(r['Pax'])
        ly = ''
        if r['Type'] not in GALAXIES and pax is not None and pax >= MIN_PAX:
            d = 1000.0 / pax * LY_PER_PC
            # to three figures: 443, 7,260, 25,700
            ly = '%d' % round(d, -(int(math.floor(math.log10(d))) - 2))
            dists += 1
        if v is not None and not (-2 < v < 13):
            sys.exit('%s: V %s out of range' % (r['Name'], v))
        if maj is not None and not (0 < maj < 1000):
            sys.exit('%s: size %s out of range' % (r['Name'], maj))
        if mi is not None and maj is not None and mi > maj + 1e-9:
            sys.exit('%s: minor axis %s over major %s' % (r['Name'], mi, maj))
        if pa is not None and not (0 <= pa <= 180):
            sys.exit('%s: position angle %s out of range' % (r['Name'], pa))
        if not (0 <= ra < 360 and -90 <= dec <= 90):
            sys.exit('%s: place %s %s out of range' % (r['Name'], ra, dec))
        name = name_of(r).replace(',', ' ')
        counts[r['Type']] = counts.get(r['Type'], 0) + 1
        sizes += maj is not None
        pas += pa is not None
        mags += v is not None
        print('%s,%d,%.4f,%.4f,%s,%s,%s,%s,%s,%s,%s' % (
            r['Name'], m, ra, dec, r['Type'], '' if v is None else '%.2f' % v, '' if maj is None else '%.2f' % maj,
            '' if mi is None else '%.2f' % mi, '' if pa is None else '%d' % round(pa), ly, name))
    messier = sorted({m for _, m, _, _ in out if m})
    sys.stderr.write('%d objects: %d Messier (%s missing), %d with a size, %d with a position angle, %d with V, %d with a distance\n'
                     % (len(out), len(messier), [k for k in range(1, 111) if k not in messier], sizes, pas, mags, dists))
    sys.stderr.write('by type: %s\n' % sorted(counts.items(), key=lambda kv: -kv[1]))
    sys.stderr.write('left out as parts of bigger ones: %s\n' % ', '.join(left))


main()
