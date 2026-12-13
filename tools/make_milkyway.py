#!/usr/bin/env python3
"""Builds app/src/main/assets/milkyway.bin, the Sky Window's Milky Way band (3.12), from d3-celestial's data/mw.json
(github.com/ofrohn/d3-celestial, by Olaf Frohn, under its BSD-3 licence: the notice is in Figures.java and the README).
mw.json holds the outlines of five levels of the band's brightness, from Jose R. Vieira's Milky Way Outline Catalog, as
GeoJSON multipolygons "ol1" (the faintest, widest) to "ol5" (the brightest patches): rings of (longitude, latitude) in
degrees, where the longitude is the right ascension (-180..180). Each ring is thinned by the Douglas-Peucker rule on the
sky: a point is left out where the line without it stays within 0.3 degrees of it. Rings that thin to nothing go.

    tools/make_milkyway.py mw.json > app/src/main/assets/milkyway.bin

The file (big-endian, as Java's DataInputStream reads it): "NSMW", the version (int 1), the number of levels (int),
then for each level its number of rings (int) and for each ring its number of points (int) and the points as J2000
unit vectors (x, y, z: three floats each). Which side of a ring is inside isn't stored: a direction is inside a level
when the great circle from the nearer galactic pole to it crosses that level's rings an odd number of times (both poles
are outside every level; the script checks that, and how much of the galactic equator the faintest level holds).
"""
import json, math, struct, sys

TOLERANCE_DEG = 0.3
#: galactic to J2000 equatorial: rows are the directions of l = 0, l = 90 and the north galactic pole (ESA 1997)
GAL = [[-0.0548755604, -0.8734370902, -0.4838350155],
       [0.4941094279, -0.4448296300, 0.7469822445],
       [-0.8676661490, -0.1980763734, 0.4559837762]]


def vec(lon, lat):
    ra = lon + 360 if lon < 0 else lon
    r, d = math.radians(ra), math.radians(lat)
    return (math.cos(d) * math.cos(r), math.cos(d) * math.sin(r), math.sin(d))


def galactic(l, b):
    cl, sl, sb = math.cos(math.radians(l)) * math.cos(math.radians(b)), math.sin(math.radians(l)) * math.cos(math.radians(b)), \
        math.sin(math.radians(b))
    return tuple(cl * GAL[0][k] + sl * GAL[1][k] + sb * GAL[2][k] for k in range(3))


def dot(a, b):
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def unit(a):
    n = math.sqrt(dot(a, a))
    return (a[0] / n, a[1] / n, a[2] / n)


def ang(a, b):
    return math.atan2(math.sqrt(dot(cross(a, b), cross(a, b))), dot(a, b))


def off_line(p, a, b):
    """How far p is from the great-circle piece from a to b (radians)."""
    n = cross(a, b)
    nn = math.sqrt(dot(n, n))
    if nn < 1e-15:
        return ang(p, a)
    n = (n[0] / nn, n[1] / nn, n[2] / nn)
    s = dot(p, n)
    c = (p[0] - s * n[0], p[1] - s * n[1], p[2] - s * n[2])
    if dot(cross(a, c), n) >= 0 and dot(cross(c, b), n) >= 0:
        return abs(math.asin(max(-1.0, min(1.0, s))))
    return min(ang(p, a), ang(p, b))


def thin(pts, tol):
    """Douglas-Peucker on an open run of points (the first and last kept)."""
    keep = [False] * len(pts)
    keep[0] = keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        i, j = stack.pop()
        if j <= i + 1:
            continue
        far, at = -1.0, -1
        for k in range(i + 1, j):
            d = off_line(pts[k], pts[i], pts[j])
            if d > far:
                far, at = d, k
        if far > tol:
            keep[at] = True
            stack.append((i, at))
            stack.append((at, j))
    return [p for p, k in zip(pts, keep) if k]


def thin_ring(pts, tol):
    if len(pts) > 1 and ang(pts[0], pts[-1]) < 1e-9:
        pts = pts[:-1]
    if len(pts) < 3:
        return []
    # split at the first point and the one farthest from it
    far = max(range(len(pts)), key=lambda k: ang(pts[0], pts[k]))
    a = thin(pts[:far + 1], tol)
    b = thin(pts[far:] + [pts[0]], tol)
    ring = a[:-1] + b[:-1]
    return ring if len(ring) >= 3 else []


def crosses(p, q, a, b):
    """Whether the great-circle pieces p-q and a-b cross."""
    n1, n2 = cross(p, q), cross(a, b)
    x = cross(n1, n2)
    if dot(x, x) < 1e-30:
        return False
    x = unit(x)
    for s in (x, (-x[0], -x[1], -x[2])):
        if dot(cross(p, s), n1) >= 0 and dot(cross(s, q), n1) >= 0 and dot(cross(a, s), n2) >= 0 and dot(cross(s, b), n2) >= 0:
            return True
    return False


def inside(rings, d):
    pole = GAL[2] if dot(d, GAL[2]) >= 0 else (-GAL[2][0], -GAL[2][1], -GAL[2][2])
    n = 0
    for r in rings:
        for k in range(len(r)):
            if crosses(pole, d, r[k], r[(k + 1) % len(r)]):
                n += 1
    return n % 2 == 1


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    data = json.load(open(sys.argv[1], encoding='utf-8'))
    levels = {}
    for f in data['features']:
        rings = []
        before = 0
        for poly in f['geometry']['coordinates']:
            for ring in poly:
                before += len(ring)
                r = thin_ring([vec(p[0], p[1]) for p in ring], math.radians(TOLERANCE_DEG))
                if r:
                    rings.append(r)
        levels[f['id']] = (rings, before)
    names = ['ol1', 'ol2', 'ol3', 'ol4', 'ol5']
    out = bytearray(b'NSMW') + struct.pack('>ii', 1, len(names))
    total = 0
    for name in names:
        rings, before = levels[name]
        out += struct.pack('>i', len(rings))
        for r in rings:
            out += struct.pack('>i', len(r))
            for p in r:
                out += struct.pack('>fff', *p)
        n = sum(len(r) for r in rings)
        total += n
        sys.stderr.write('%s: %d rings, %d points (from %d)\n' % (name, len(rings), n, before))
    sys.stderr.write('%d points, %d bytes\n' % (total, len(out)))
    # checks: the poles outside, the galactic equator inside the faintest level, the middle in the brightest ones
    ol1 = levels['ol1'][0]
    eq = sum(inside(ol1, galactic(l, 0)) for l in range(0, 360, 5))
    sys.stderr.write('galactic equator inside ol1: %d of 72 points every 5 degrees\n' % eq)
    for name in names:
        rings = levels[name][0]
        sys.stderr.write('%s: the middle (l 0, b -2) %s, the anticentre %s, b 60 %s, b -60 %s\n' % (
            name, inside(rings, galactic(0, -2)), inside(rings, galactic(180, 0)), inside(rings, galactic(30, 60)),
            inside(rings, galactic(200, -60))))
    polaris = vec(37.95456, 89.26411)
    sys.stderr.write('Polaris inside ol1: %s\n' % inside(ol1, polaris))
    sys.stdout.buffer.write(bytes(out))


main()
