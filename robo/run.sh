#!/usr/bin/env bash
# Runs one of the Robolectric tests on the app as it is in this tree:
#
#   robo/run.sh Night [scenarios]    whole sessions with the simulated camera, comma-separated (default: base)
#   robo/run.sh Monkey [starts]      taps every control on every screen
#   robo/run.sh Shots [screens]      draws the screens to PNG
#   robo/run.sh Launches             opens the app every way Android can
#   robo/run.sh EditFlow             edits a kept session (SESSIONS: the one folder of sessions sim/G3Test writes)
#   robo/run.sh Intro                the opening film: when it plays, how it ends, and that it never stands in the way
#   robo/run.sh Stops                the stop recorder (2.1): crashes written down, Android's records of the app ending, its card
#   robo/run.sh Moon [west]          the Moonshot (3.0) on a simulated telephoto: finding, metering, focusing, a burst stacked and
#                                    saved, the watch's Shoot and Catch, the ISS crossing the Moon caught by itself
#   robo/run.sh Jupiter              Jupiter's four moons (3.2) on a simulated telephoto: finding, metering, focusing, the two
#                                    bursts stacked, the moons named and saved, Galileo's notebook, the stories, the watch's Shoot
#   robo/run.sh Window               the Sky Window (3.3) held up to a simulated sky with the compass off: the star lock from the
#                                    camera's frames, a card, Find and the 5x's hand-off, time travel, X-ray, red, through the Earth
#   robo/run.sh Day                  the Day tab (3.7) on a sunny morning: the hub, a Sunshot through a simulated filter (spots
#                                    counted and numbered as NOAA does), the bare-Sun stop, a halo caught, Venus found on the 5x,
#                                    the Sky tab's Sun lock; since 3.8 a plane found on the 5x as it flies, altocumulus and a
#                                    deep blue sky in the Cloud Collector, the planes in the Sky tab
#   robo/run.sh Field                the Day tab's field trips (3.9) on a snowy morning: snow crystals measured, named and caught
#                                    in the Snowflake Catcher, the Earth measured from the Sun's height both ways up in Measure
#                                    the Earth (a camera tilted in the phone, a low Sun), and their cards on the Day tab
#   robo/run.sh Sunset               the Sunset Lab (3.9) with the phone moved round the world so the Sun is where each part
#                                    needs it: shut while the Sun is high, the bare-Sun stop, the low Sun's shape measured, the
#                                    green-flash watch and its GIF; then the Earth's shadow and the Belt of Venus caught
#   robo/run.sh Shower               the shower picture (3.10) over a Geminid night's sessions: offered on the Photos tab, made,
#                                    traced back, saved, shared, its replay, the Sky Hunt card; a sporadic night and a cloudy one
#   robo/run.sh Meteors              Meteor Watch (3.10) on the Geminids' night: the chip and its panel, Orion's box, a watch
#                                    with swipes through the window along meteors drawn on the sky, the night's card and files
#   robo/run.sh Transit              the Plane Transit Hunter (3.11): two airliners due across the Moon from saved answers, the
#                                    list, the chosen one's card, map and walk, the countdown, a burst with the plane in it
#                                    found, named, its GIF and strobe saved, the cards; the Sun's rules first; the Sunshot's button
#   robo/run.sh Rainbow              the Rainbow Lab (3.10) on sim/RainbowSim's frames: the cross and the rings, the Sun guard,
#                                    a double bow, a fogbow (with Both saw it), a hose's stripes measured, saved and caught; Back
#   robo/run.sh Spin                 the Sun's spin (3.11): an empty diary, one from before 3.11, a fortnight of sim/SpinTest's
#                                    Sunshots against what was drawn, the movie (flip book and MP4), the cards, no camera
#   robo/run.sh Tours [swipe]        star-hop tours (3.11) on the Sky Window: the chip, the list's times, Orion's signposts end
#                                    to end (ring, buzz, words, hops), Skip, End, Find and the card aside, the cards and their
#                                    banners; swipe: a Geminid swiped mid-tour too (slow: each red frame long after the touch)
#   robo/run.sh Family               Family Hunt (3.10): the hunters on the Hunt tab, the Sky tab's whose-turn chip and "Both
#                                    saw it?", This week, the goal met, the week turning, Sky Team, the 3.9 album kept
#   robo/run.sh DemonStar            the Demon Star (3.11) over sim/VariableTest's nights: nothing yet, Algol's eclipse through the
#                                    plan's two sessions (the curve, the night's line against its fit and the truth, the photos,
#                                    Next), Betelgeuse's diary and its table shared, the Blaze Star quiet and erupting, the cards,
#                                    the result's card, the sessions page, "Plan Algol's eclipse" on 19 December's evening
#   robo/run.sh Foil                 Rare Sky foils and rarity gems (3.11): a plain Geminid evening, their peak's rainbow ring
#                                    and foil banner and sound, "Both saw it" on a foil, Algol's foil and the badges, the Hunt
#                                    tab's gems, edges, "✦" counts and a foil card's tilting rainbow
#   robo/run.sh Daylight             planets and stars by day (3.11): the Day tab's targets against the robot's own sky, Jupiter's
#                                    screen on sim/DayStackTest's frames (arrow, circle, no find in an empty sky or held still,
#                                    found in the hand), Snap, the cards and badge, the Sun shut, leaving, Back
#   robo/run.sh Comet                Comet Encke (3.12) at dusk on 27 January 2027: the comet's head and tail in the Sky Window,
#                                    Find with its brightness and "west-south-west", the 5x frame and the Comet preset's button,
#                                    its card, the Tonight card's line and its tap; on 5 February neither shows
#   robo/run.sh MarsLoop             Mars goes backwards (3.12): a session holding Mars (sim/PlanetLoopTest's) on the Photos tab,
#                                    its loop's chart and "point 1 of your loop", kept and copied to Documents/NightSky, the
#                                    card, Share; the Sky tab's Paths drawing Mars's loop through Leo at midnight
#   robo/run.sh Quests               Sky Quests (3.12) on the Hunt tab at 10 AM on 16 January 2027, a made-up forecast: today's
#                                    three and this week's, the cloud quest's Cloud Collector, Right now's Venus, the cloudy
#                                    evening off the family goal, a quest caught (its stamp, streak, ta-da), Sam's own quests
#   robo/run.sh TimeTravel           the Sky Window's 3.12 upgrades: Day ▶ held to 20 February (the Moon's card: the Earth's outer
#                                    shadow, Mars 6° away), Coming up with Remind me and Show me, Line up on the Moon with the
#                                    compass 6° off, Red after dark at 1 PM and 9 PM, White for a minute, White tonight
#   robo/run.sh WatchCount           the meteor count on the Pixel Watch and the first night right (3.12): the camera check run by
#                                    itself on the charger, screen-down at night (a camera that cuts to 4 s), the Tonight card's
#                                    "Ready" line and the meteor plan's; 14 meteors counted on the paired watch (taps, a held
#                                    fireball, the crown, a swipe) during a rehearsal left undisturbed; the shower picture's card
#   robo/run.sh DeepSky              the deep sky at its real size and the winter Milky Way (3.12): Taurus at 9 PM on 15 January
#                                    2027 (the Pleiades' ring f tan(MajAx/2), no band with the Moon up, their card's Where in our
#                                    galaxy? and Back, Andromeda and the Orion Nebula at 3x, red), then 1:30 AM: the band by the
#                                    anticentre, "The Milky Way" in the caption, the edge's card and map, red
#   robo/run.sh Cards                trading cards and the Family Album (3.12): Dad and Sam's week of 11 January 2027, Sam's card
#                                    opened (his name in his colour) and turned over (his measurement, a bronze ribbon), Share
#                                    (asked first, saved with no Exif, the share sheet's JPEG; names hidden), Show my cards (the
#                                    rarest first, Dad's foil), Make the album page, Our winter on 21 March
#   robo/run.sh Sunbeams             the Sunbeam Finder and Good right now (3.12): the Sun 3° down, rays swiped through it (found on
#                                    the height, then with a Sun lock to under 1°), refusals, the point opposite, Snap, the
#                                    Finder's own Sun lock; the Day tab's chips through thirteen skies, dawn to dusk, each opening
#                                    its tool
#
# Output goes to $OUT (default build/robo): the test's log and pictures, and TEST.out (the console, whose end is shown).
# Environment: ROBO_HOME (as for robo/setup.sh); ANDROID_JAR and ANDROID_RES_JAR (as for tools/build_apk.sh); SESSIONS,
# folders of sessions to copy in for Monkey, Shots and Launches (colon-separated: the sessions sim/LibraryTest and
# sim/G3Test write); SPEED, Night's fake clock against the real one (default 2); JTIMEOUT in seconds (default 7200);
# TAIL, lines of the console to show (default 30); EXTRA, more JVM options.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$(pwd)
TEST=${1:?usage: robo/run.sh Night|Monkey|Shots|Launches|EditFlow|Intro|Stops|Moon|Jupiter|Window|Day|Field|Sunset [only]}
ONLY=${2:-}
ROBO_HOME=${ROBO_HOME:-$HOME/.cache/nightsky-robo17}
ANDROID_JAR=${ANDROID_JAR:-/opt/android-jars/android-37.jar}
ANDROID_RES_JAR=${ANDROID_RES_JAR:-/opt/android-jars/android-34.jar}
OUT=${OUT:-$ROOT/build/robo}
B=$ROOT/build/robo-classes
SDK_VERSION=${SDK_VERSION:-17-robolectric-16653203}
export JAVA_TOOL_OPTIONS=
[ -f "$ROBO_HOME/androidx-test-stubs.jar" ] || { echo "run robo/setup.sh first"; exit 1; }
rm -rf "$B"
mkdir -p "$B/gen" "$B/app" "$B/test" "$B/cfg/com/android/tools" "$OUT"

echo "== app"
aapt2 compile --dir app/src/main/res -o "$B/res.zip"
aapt2 link -o "$B/res.apk" -I "$ANDROID_RES_JAR" --manifest app/src/main/AndroidManifest.xml --java "$B/gen" \
    --auto-add-overlay -A app/src/main/assets "$B/res.zip"
find app/src/main/java "$B/gen" -name '*.java' > "$B/sources.txt"
javac -source 8 -target 8 -Xlint:-options -nowarn -encoding UTF-8 -bootclasspath "$ANDROID_JAR" -d "$B/app" @"$B/sources.txt" \
    2>&1 | grep -v "^Note:" || true
[ -f "$B/app/com/brandon/nightsky/MainActivity.class" ] || { echo "the app didn't compile"; exit 1; }
# where Robolectric finds the app's manifest, resources and assets
cat > "$B/cfg/com/android/tools/test_config.properties" <<EOF
android_merged_manifest=$ROOT/app/src/main/AndroidManifest.xml
android_merged_assets=$ROOT/app/src/main/assets
android_resource_apk=$B/res.apk
android_custom_package=com.brandon.nightsky
EOF

echo "== tests"
CP="$B/test:$B/cfg:$B/app:$(ls "$ROBO_HOME"/deps/*.jar | tr '\n' ':')$ROBO_HOME/androidx-test-stubs.jar:$ROBO_HOME/sdk/android-all-$SDK_VERSION.jar"
# the watch app (2.5) too, with the relay's stand-in: Night's wrist scenario pairs it with the phone
javac -source 8 -target 8 -Xlint:-options -nowarn -encoding UTF-8 -cp "$CP" -sourcepath sim/src -d "$B/test" robo/src/com/brandon/nightsky/*.java \
    sim/src/com/brandon/nightsky/sim/SkySim.java sim/src/com/brandon/nightsky/sim/MockNtfy.java sim/src/com/brandon/nightsky/sim/MoonSim.java \
    sim/src/com/brandon/nightsky/sim/JupiterSim.java \
    $(find watch/src/main/java robo/src/com/brandon/nightsky/watch -name '*.java') 2>&1 | grep -v "^Note:" || true
[ -f "$B/test/com/brandon/nightsky/$TEST.class" ] || { echo "the tests didn't compile"; exit 1; }

echo "== $TEST $ONLY"
OPENS=()
for p in java.io java.lang java.lang.reflect java.util java.nio sun.nio.ch java.net java.text java.util.concurrent jdk.internal.access; do
    OPENS+=(--add-opens "java.base/$p=ALL-UNNAMED")
done
timeout "${JTIMEOUT:-7200}" java -Xmx5g --add-exports java.base/jdk.internal.access=ALL-UNNAMED "${OPENS[@]}" \
    -Drobolectric.offline=true -Drobolectric.dependency.dir="$ROBO_HOME/sdk" -Dshots.out="$OUT" -Dshots.sessions="${SESSIONS:-}" \
    -Dshots.only="$ONLY" -Dnight.only="${ONLY:-base}" -Dnight.speed="${SPEED:-2}" -Dnight.stars="$ROOT/app/src/main/assets/stars.csv" \
    ${EXTRA:-} -cp "$CP" org.junit.runner.JUnitCore "com.brandon.nightsky.$TEST" 2>&1 \
    | grep -v "^\s*at org.junit\|^\s*at java.base\|Picked up" > "$OUT/$TEST.out" || true
tail -"${TAIL:-30}" "$OUT/$TEST.out"
