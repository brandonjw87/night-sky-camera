package com.brandon.nightsky;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.brandon.nightsky.processing.DeepSky;
import com.brandon.nightsky.processing.MilkyWay;
import com.brandon.nightsky.processing.SkyWindow;

import java.io.IOException;
import java.io.InputStream;

/**
 * The deep sky at its real size, and the winter Milky Way (3.12), on the Sky Window. Each galaxy, cluster and nebula is
 * drawn as big as it really looks, turned the way it really is ({@link DeepSky}): a galaxy a soft oval with a bright
 * middle, a young cluster a dashed ring round its stars, an old one a round glow, a nebula a pink cloud, a dying star's
 * gas a small blue-green ring, the Crab Nebula a ragged orange oval; too small to see (under 6 pixels), today's small
 * oval. Under the figures, the Milky Way's band in five faint levels ({@link MilkyWay}), hidden when the Moon is up and
 * over half lit or the Sun less than 12° down. The card says how big a thing looks, and <b>Where in our galaxy?</b> shows
 * our galaxy from above with the Sun and the thing on it. Red mode turns all of it red with the rest of the window.
 */
final class DeepSkyUi {
    private static final String TAG = "DeepSkyUi";
    /** The band's fill: each level this faint (alpha 14), so where they pile up it's brighter. */
    static final int BAND_FILL = 0x0EB0C4FF;
    /** The shapes' colours: galaxies, young clusters and star clouds, old clusters, nebulae, a dying star's gas, an exploded star's. */
    static final int GALAXY = 0xFFC8D4FF, OPEN = 0xFFFFE6A8, GLOBULAR = 0xFFFFD9A0, NEBULA = 0xFFFF8AB4, PLANETARY = 0xFF64FFDA, REMNANT = 0xFFFFAB40;

    final SkyWindowActivity a;
    final float dens;

    // the band, in buffers kept from frame to frame
    final MilkyWay.Outline[] outlines = new MilkyWay.Outline[MilkyWay.LEVELS];
    final Path[] bandPaths = new Path[MilkyWay.LEVELS];
    final Paint bandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Hidden or not (the Moon, the Sun), worked out once a minute of the window's time; how many levels were drawn this frame. */
    boolean bandHidden = true;
    int levelsDrawn;
    private long hiddenFor = Long.MIN_VALUE;
    private double hiddenLat = Double.NaN, hiddenLon = Double.NaN;

    // this frame's view, for the shapes
    SkyWindow.View view;
    final double[] m = new double[9];
    private final float[] e = new float[6], mv = new float[9];
    private final Matrix mat = new Matrix();
    private final Path unitCircle = new Path(), ragged = new Path(), tmp = new Path();
    private final Paint galFill = new Paint(Paint.ANTI_ALIAS_FLAG), galEdge = new Paint(Paint.ANTI_ALIAS_FLAG), core = new Paint(Paint.ANTI_ALIAS_FLAG),
            openRing = new Paint(Paint.ANTI_ALIAS_FLAG), cloudFill = new Paint(Paint.ANTI_ALIAS_FLAG), globFill = new Paint(Paint.ANTI_ALIAS_FLAG),
            pnFill = new Paint(Paint.ANTI_ALIAS_FLAG), pnRing = new Paint(Paint.ANTI_ALIAS_FLAG), snrFill = new Paint(Paint.ANTI_ALIAS_FLAG),
            snrEdge = new Paint(Paint.ANTI_ALIAS_FLAG), frameMark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint[] nebFill = new Paint[3];
    /** A nebula's cloud: three soft blobs in the circle of radius 1 (x, y, radius). */
    private static final float[][] BLOB = {{-0.3f, 0.12f, 0.72f}, {0.32f, -0.14f, 0.7f}, {0.02f, 0.34f, 0.58f}};
    private double[] middlePlane, edgePlane;
    private final double[] centreDir = DeepSky.galactic(0, 0), antiDir = DeepSky.galactic(180, 0);

    /** The shapes drawn this frame, for a look from outside (the robot): which, where, how big (screen pixels). */
    final SkyWindow.Item[] drawn = new SkyWindow.Item[256];
    final float[] drawnX = new float[256], drawnY = new float[256], drawnA = new float[256], drawnB = new float[256];
    int nDrawn;

    // the card's button and the panel it opens
    Button whereButton;
    LinearLayout panel;
    GalaxyMap map;
    TextView panelWords;
    SkyWindow.Item shown;
    OnBackInvokedCallback backCb;

    private DeepSkyUi(SkyWindowActivity a) {
        this.a = a;
        dens = a.getResources().getDisplayMetrics().density;
    }

    /** Reads the list and the band (on a worker, before the window's sky is placed): the window goes on without them if they can't be read. */
    static void load(Context c) {
        if (!DeepSky.loaded()) {
            try (InputStream in = c.getAssets().open("deepsky.csv")) {
                DeepSky.load(in);
            } catch (IOException | RuntimeException ex) {
                Log.w(TAG, "the deep sky's list: " + ex);
            }
        }
        if (MilkyWay.get() == null) {
            try (InputStream in = c.getAssets().open("milkyway.bin")) {
                MilkyWay.load(in);
            } catch (IOException | RuntimeException ex) {
                Log.w(TAG, "the Milky Way's band: " + ex);
            }
        }
    }

    /** Puts the deep sky on the Sky Window (from its build, once its views are made). */
    static DeepSkyUi attach(SkyWindowActivity a) {
        DeepSkyUi u = new DeepSkyUi(a);
        u.paints();
        u.buildCard();
        u.buildPanel();
        return u;
    }

    private float dp(float v) {
        return v * dens;
    }

    private void paints() {
        for (int l = 0; l < MilkyWay.LEVELS; l++) {
            outlines[l] = new MilkyWay.Outline();
            bandPaths[l] = new Path();
        }
        bandPaint.setStyle(Paint.Style.FILL);
        bandPaint.setColor(BAND_FILL);
        unitCircle.addCircle(0, 0, 1, Path.Direction.CW);
        // the Crab's ragged edge: in and out round the circle of radius 1
        for (int k = 0; k < 18; k++) {
            double ang = 2 * Math.PI * k / 18, r = k % 2 == 0 ? 1.0 : 0.82 + 0.06 * (k % 3);
            float x = (float) (r * Math.cos(ang)), y = (float) (r * Math.sin(ang));
            if (k == 0) ragged.moveTo(x, y);
            else ragged.lineTo(x, y);
        }
        ragged.close();
        galFill.setShader(new RadialGradient(0, 0, 1, new int[]{0x99C8D4FF, 0x40C8D4FF, 0x00C8D4FF}, new float[]{0, 0.45f, 1}, Shader.TileMode.CLAMP));
        stroke(galEdge, 1, 0x50C8D4FF);
        core.setStyle(Paint.Style.FILL);
        stroke(openRing, 1.3f, 0xD0FFE6A8);
        openRing.setPathEffect(new DashPathEffect(new float[]{dp(4), dp(3)}, 0));
        cloudFill.setShader(new RadialGradient(0, 0, 1, new int[]{0x40FFF3D6, 0x18FFF3D6, 0x00FFF3D6}, new float[]{0, 0.6f, 1}, Shader.TileMode.CLAMP));
        globFill.setShader(new RadialGradient(0, 0, 1, new int[]{0xE6FFD9A0, 0x80FFD9A0, 0x26FFD9A0, 0x00FFD9A0}, new float[]{0, 0.18f, 0.55f, 1},
                Shader.TileMode.CLAMP));
        for (int k = 0; k < 3; k++) {
            nebFill[k] = new Paint(Paint.ANTI_ALIAS_FLAG);
            nebFill[k].setShader(new RadialGradient(BLOB[k][0], BLOB[k][1], BLOB[k][2], new int[]{0x66FF8AB4, 0x2EFF8AB4, 0x00FF8AB4},
                    new float[]{0, 0.55f, 1}, Shader.TileMode.CLAMP));
        }
        pnFill.setStyle(Paint.Style.FILL);
        pnFill.setColor(0x3364FFDA);
        stroke(pnRing, 1.6f, PLANETARY);
        snrFill.setStyle(Paint.Style.FILL);
        snrFill.setColor(0x33FFAB40);
        stroke(snrEdge, 1.5f, REMNANT);
        stroke(frameMark, 1.6f, DeepSky.BAND_COLOUR);
    }

    private void stroke(Paint p, float widthDp, int colour) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(widthDp));
        p.setColor(colour);
    }

    // ------------------------------------------------------------------------------------------------
    // The band

    /**
     * The Milky Way, under everything else the window draws (before the ground, which dims it below the horizon like
     * the rest of the sky), and this frame's view kept for the shapes. Nothing is made here: the outlines and paths are
     * kept from frame to frame.
     */
    void band(Canvas c, SkyWindow.View v, double[] M, Locator.Place p, long utc) {
        view = v;
        System.arraycopy(M, 0, m, 0, 9);
        nDrawn = 0;
        levelsDrawn = 0;
        MilkyWay mw = MilkyWay.get();
        if (mw == null || p == null) return;
        if (Math.abs(utc - hiddenFor) > 60_000L || p.latDeg != hiddenLat || p.lonDeg != hiddenLon) {
            bandHidden = MilkyWay.hiddenAt(utc, p.latDeg, p.lonDeg);
            hiddenFor = utc;
            hiddenLat = p.latDeg;
            hiddenLon = p.lonDeg;
        }
        if (bandHidden) return;
        for (int l = 0; l < MilkyWay.LEVELS; l++) {
            MilkyWay.Outline o = outlines[l];
            if (!mw.outline(l, m, v.f, v.cx, v.cy, v.width, v.height, o)) continue;
            Path path = bandPaths[l];
            path.rewind();
            path.setFillType(Path.FillType.EVEN_ODD);
            int s = 0;
            for (int r = 0; r < o.rings; r++) {
                int end = o.ends[r];
                path.moveTo(o.xy[2 * s], o.xy[2 * s + 1]);
                for (int k = s + 1; k < end; k++) path.lineTo(o.xy[2 * k], o.xy[2 * k + 1]);
                path.close();
                s = end;
            }
            c.drawPath(path, bandPaint);
            levelsDrawn++;
        }
    }

    /** The caption's words when the middle of the screen is on the Milky Way and nothing named is near it; null otherwise. */
    String middleWords(SkyWindow.View v) {
        MilkyWay mw = MilkyWay.get();
        if (mw == null || bandHidden || v != view) return null;
        // the middle of the screen, in J2000: the screen camera's axis
        double x = m[6], y = m[7], z = m[8];
        if (mw.depth(x, y, z) == 0) return null;
        double cos45 = Math.sqrt(0.5);
        if (x * antiDir[0] + y * antiDir[1] + z * antiDir[2] > cos45)
            return "Our galaxy, seen from inside. This way we look out through its thin outer edge, so it's faint";
        if (x * centreDir[0] + y * centreDir[1] + z * centreDir[2] > cos45)
            return "Our galaxy, seen from inside. Its middle is this way, 26,700 light years off, behind thick dust";
        return "Our galaxy, seen from inside: the light of billions of far-off stars";
    }

    // ------------------------------------------------------------------------------------------------
    // The shapes

    /** Its colour on the map and in the shapes. */
    static int colourOf(DeepSky.Obj o) {
        if (o == null) return 0xFFB39DDB;
        switch (o.look) {
            case GALAXY:
                return GALAXY;
            case OPEN_CLUSTER:
            case STAR_CLOUD:
                return OPEN;
            case GLOBULAR:
                return GLOBULAR;
            case NEBULA:
                return NEBULA;
            case PLANETARY:
                return PLANETARY;
            case REMNANT:
                return REMNANT;
            case FRAME:
                return DeepSky.BAND_COLOUR;
            default:
                return 0xFFB39DDB;
        }
    }

    /**
     * Draws a galaxy's, cluster's or nebula's shape at its real size around ({@code x}, {@code y}), where the window put
     * it, or our galaxy's middle or edge; its radius for the label, or 0 to leave it to today's small oval (too small to
     * see, or no size known). {@code alpha} dims it below the horizon.
     */
    float glyph(Canvas c, SkyWindow.Item it, float x, float y, int alpha) {
        DeepSky.Obj o = it.deep;
        SkyWindow.View v = view;
        if (o == null || v == null) return 0;
        if (o.look == DeepSky.Look.FRAME) return frame(c, o, x, y, alpha);
        if (!DeepSky.ellipse(v, m, o, e)) return 0;
        float A = (float) Math.hypot(e[2], e[3]), B = (float) Math.hypot(e[4], e[5]);
        if (A < DeepSky.TINY_PX) return 0;
        // the circle of radius 1 turned into its shape
        mv[0] = e[2];
        mv[1] = e[4];
        mv[2] = x;
        mv[3] = e[3];
        mv[4] = e[5];
        mv[5] = y;
        mv[6] = 0;
        mv[7] = 0;
        mv[8] = 1;
        mat.setValues(mv);
        if (nDrawn < drawn.length) {
            drawn[nDrawn] = it;
            drawnX[nDrawn] = x;
            drawnY[nDrawn] = y;
            drawnA[nDrawn] = A;
            drawnB[nDrawn] = B;
            nDrawn++;
        }
        switch (o.look) {
            case GALAXY:
                fill(c, galFill, alpha);
                outline(c, unitCircle, galEdge, alpha);
                dot(c, x, y, Math.min(dp(1.8f), 0.3f * A), 0xFFE8EEFF, alpha);
                break;
            case OPEN_CLUSTER:
                outline(c, unitCircle, openRing, alpha);
                break;
            case STAR_CLOUD:
                fill(c, cloudFill, alpha);
                outline(c, unitCircle, openRing, alpha);
                break;
            case GLOBULAR:
                fill(c, globFill, alpha);
                dot(c, x, y, Math.min(dp(1.6f), 0.25f * A), 0xFFFFF3E0, alpha);
                break;
            case NEBULA:
                c.save();
                c.concat(mat);
                for (int k = 0; k < 3; k++) {
                    nebFill[k].setAlpha(alpha);
                    c.drawCircle(BLOB[k][0], BLOB[k][1], BLOB[k][2], nebFill[k]);
                }
                c.restore();
                break;
            case PLANETARY:
                pnFill.setAlpha(0x33 * alpha / 255);
                tmp.rewind();
                unitCircle.transform(mat, tmp);
                c.drawPath(tmp, pnFill);
                outline(c, unitCircle, pnRing, alpha);
                break;
            case REMNANT:
                snrFill.setAlpha(0x33 * alpha / 255);
                tmp.rewind();
                ragged.transform(mat, tmp);
                c.drawPath(tmp, snrFill);
                outline(c, ragged, snrEdge, alpha);
                break;
            default:
                return 0;
        }
        return Math.min(Math.max(A, B), dp(24));
    }

    private void fill(Canvas c, Paint p, int alpha) {
        p.setAlpha(alpha);
        c.save();
        c.concat(mat);
        c.drawCircle(0, 0, 1, p);
        c.restore();
    }

    private void outline(Canvas c, Path unit, Paint p, int alpha) {
        int base = p.getColor() >>> 24;
        int was = p.getAlpha();
        p.setAlpha(base * alpha / 255);
        tmp.rewind();
        unit.transform(mat, tmp);
        c.drawPath(tmp, p);
        p.setAlpha(was);
    }

    private void dot(Canvas c, float x, float y, float r, int colour, int alpha) {
        core.setColor((colour & 0x00FFFFFF) | (alpha << 24));
        c.drawCircle(x, y, r, core);
    }

    /** Our galaxy's middle or edge: a ring with the galaxy's flat disc through it. */
    private float frame(Canvas c, DeepSky.Obj o, float x, float y, int alpha) {
        SkyWindow.View v = view;
        boolean middle = o.label().equals(DeepSky.MIDDLE);
        if (middlePlane == null) {
            middlePlane = DeepSky.galactic(3, 0);
            edgePlane = DeepSky.galactic(183, 0);
        }
        double[] q = middle ? middlePlane : edgePlane;
        double z = m[6] * q[0] + m[7] * q[1] + m[8] * q[2];
        float r = dp(9);
        frameMark.setAlpha(alpha);
        c.drawCircle(x, y, r, frameMark);
        if (z > 0.05) {
            double qx = v.cx + v.f * (m[0] * q[0] + m[1] * q[1] + m[2] * q[2]) / z - x, qy = v.cy + v.f * (m[3] * q[0] + m[4] * q[1] + m[5] * q[2]) / z - y;
            double l = Math.hypot(qx, qy);
            if (l > 0.5) {
                float ux = (float) (qx / l), uy = (float) (qy / l);
                c.drawLine(x - ux * dp(20), y - uy * dp(20), x + ux * dp(20), y + uy * dp(20), frameMark);
            }
        }
        dot(c, x, y, dp(2), DeepSky.BAND_COLOUR, alpha);
        return r;
    }

    /** The long and short half-axes it was drawn with this frame (screen pixels), or null if it wasn't drawn as a shape. */
    float[] drawnSize(SkyWindow.Item it) {
        for (int k = 0; k < nDrawn; k++) if (drawn[k] == it) return new float[]{drawnA[k], drawnB[k], drawnX[k], drawnY[k]};
        return null;
    }

    // ------------------------------------------------------------------------------------------------
    // The card, and Where in our galaxy?

    private void buildCard() {
        whereButton = new Button(a);
        whereButton.setText("Where in our galaxy?");
        whereButton.setAllCaps(false);
        whereButton.setTextSize(15);
        whereButton.setTextColor(SkyWindowActivity.GOLD);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(0xFF101418);
        g.setStroke(Math.round(dp(1)), SkyWindowActivity.LINE);
        whereButton.setBackground(g);
        whereButton.setStateListAnimator(null);
        whereButton.setPadding(Math.round(dp(8)), Math.round(dp(10)), Math.round(dp(8)), Math.round(dp(10)));
        whereButton.setContentDescription("Where in our galaxy? A map of our galaxy from above, with the Sun and this on it");
        whereButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (a.selected != null) open(a.selected);
            }
        });
        whereButton.setVisibility(View.GONE);
        // just above the card's buttons
        int at = a.cardBox.indexOfChild((View) a.cardFind.getParent());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(dp(8));
        lp.leftMargin = lp.rightMargin = Math.round(dp(3));
        a.cardBox.addView(whereButton, at >= 0 ? at : a.cardBox.getChildCount(), lp);
    }

    /** A card just shown: how big it looks, and the button for a galaxy, cluster, nebula, black hole, or our galaxy's middle or edge. */
    void onCard(SkyWindow.Item it) {
        whereButton.setVisibility(DeepSky.placed(it) ? View.VISIBLE : View.GONE);
        String f = DeepSky.facts(it);
        if (!f.isEmpty() && a.cardFacts.getText().length() == 0) {
            a.cardFacts.setText(f);
            a.cardFacts.setVisibility(View.VISIBLE);
        }
    }

    private void buildPanel() {
        panel = TimeTravelUi.card(a);
        panel.setClickable(true);
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(TimeTravelUi.text(a, "Where in our galaxy?", 18, SkyWindowActivity.GOLD, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button x = TimeTravelUi.chip(a, "✕");
        x.setContentDescription("Close the map of our galaxy");
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });
        head.addView(x);
        panel.addView(head);
        panel.addView(TimeTravelUi.text(a, "Our galaxy seen from above: a flat, spinning disc of hundreds of billions of stars, about 100,000 light "
                + "years across. We live inside it, so we see it edge-on, as the Milky Way.", 13, SkyWindowActivity.GREY, false), TimeTravelUi.gap(a, 4));
        map = new GalaxyMap(a);
        panel.addView(map, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        panelWords = TimeTravelUi.text(a, "", 15, SkyWindowActivity.WHITE, false);
        panel.addView(panelWords, TimeTravelUi.gap(a, 6));
        panel.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.setMargins(a.dp(12), a.dp(64), a.dp(12), a.dp(80 + Tabs.HEIGHT_DP));
        a.overlay.addView(panel, lp);
        View.OnLayoutChangeListener refit = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (panel.getVisibility() == View.VISIBLE && (t != ot || b != ob)) panel.post(placeTask);
            }
        };
        a.dock.addOnLayoutChangeListener(refit);
        a.topBar.addOnLayoutChangeListener(refit);
    }

    private final Runnable placeTask = new Runnable() {
        @Override
        public void run() {
            place();
        }
    };

    /** Between the top bar and the chips. */
    private void place() {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) panel.getLayoutParams();
        int top = a.topMargin(6, 64);
        int bottom = a.dock.getHeight() > 0 ? a.overlay.getHeight() - a.overlay.getPaddingBottom() - a.dock.getTop() + a.dp(8) : a.dp(80 + Tabs.HEIGHT_DP);
        if (lp.topMargin != top || lp.bottomMargin != bottom) {
            lp.topMargin = top;
            lp.bottomMargin = bottom;
            panel.setLayoutParams(lp);
        }
    }

    /** Opens the map for a thing (its card waits under it). */
    void open(SkyWindow.Item it) {
        DeepSky.Where w = DeepSky.where(it);
        if (w == null) return;
        shown = it;
        map.set(w, colourOf(it.deep), it.kind == SkyWindow.Kind.BLACK_HOLE ? 0xFFE040FB : 0);
        panelWords.setText(w.words);
        a.cardBox.setVisibility(View.GONE);
        panel.setVisibility(View.VISIBLE);
        panel.post(placeTask);
        backOn(true);
        if (a.lineUp != null) a.lineUp.refresh();
    }

    void close() {
        if (panel.getVisibility() != View.VISIBLE) return;
        panel.setVisibility(View.GONE);
        backOn(false);
        if (shown != null && a.selected == shown) a.cardBox.setVisibility(View.VISIBLE);
        shown = null;
        if (a.lineUp != null) a.lineUp.refresh();
    }

    /** While the map is open, Back closes it (back to the card, still in the window). */
    void backOn(boolean on) {
        if (on && backCb == null) {
            OnBackInvokedCallback cb = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    close();
                }
            };
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            backCb = cb;
        } else if (!on && backCb != null) {
            a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCb);
            backCb = null;
        }
    }

    // ------------------------------------------------------------------------------------------------

    /**
     * Our galaxy seen from above its north side (own drawing, not a photo): its middle at the middle, the bar and four
     * spiral arms winding out, the Sun 26,700 light years below the middle, and the thing: a dot where it is, a line from
     * the Sun the way it is when how far isn't known, an arrow off the map for another galaxy. The way the Sun is heading
     * (galactic longitude 90°) is to the left, as seen from that side.
     */
    static final class GalaxyMap extends View {
        static final double RADIUS_LY = 50000, PITCH = Math.tan(Math.toRadians(12)), ARM_FROM_LY = 12000;
        static final int ARM_STEPS = 120;
        DeepSky.Where w;
        int colour, ring;
        /** Its name and the words by its arrow, made once in {@link #set} so drawing makes nothing new. */
        String name = "", arrowWords = "";
        boolean edge;
        final float dens;
        final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG), arm = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
                line = new Paint(Paint.ANTI_ALIAS_FLAG), dash = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
        /** The four arms as filled shapes, made when the map's size changes. */
        final Path[] arms = {new Path(), new Path(), new Path(), new Path()};
        final float[] midX = new float[ARM_STEPS + 1], midY = new float[ARM_STEPS + 1], backX = new float[ARM_STEPS + 1], backY = new float[ARM_STEPS + 1];

        GalaxyMap(Context c) {
            super(c);
            dens = c.getResources().getDisplayMetrics().density;
            arm.setStyle(Paint.Style.FILL);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(1.6f * dens);
            dash.setStyle(Paint.Style.STROKE);
            dash.setStrokeWidth(1.4f * dens);
            dash.setPathEffect(new DashPathEffect(new float[]{5 * dens, 4 * dens}, 0));
            text.setTextSize(12 * dens);
            text.setColor(Color.WHITE);
            text.setShadowLayer(3 * dens, 0, dens, 0xFF000000);
            setContentDescription("A map of our galaxy from above");
        }

        void set(DeepSky.Where w, int colour, int ring) {
            this.w = w;
            this.colour = colour;
            this.ring = ring;
            name = w.name.startsWith("the ") ? Character.toUpperCase(w.name.charAt(4)) + w.name.substring(5) : w.name;
            edge = DeepSky.EDGE.equals(w.name);
            arrowWords = edge ? "Out through the edge" : w.outside ? name + ": off the map" : name + " is this way";
            setContentDescription("A map of our galaxy from above. " + w.words);
            invalidate();
        }

        @Override
        protected void onSizeChanged(int wd, int ht, int ow, int oh) {
            float r = radius(wd, ht);
            glow.setShader(new RadialGradient(wd / 2f, ht / 2f, Math.max(1, r), new int[]{0x80FFF1D0, 0x38B0C4FF, 0x14B0C4FF, 0x00B0C4FF},
                    new float[]{0, 0.18f, 0.7f, 1}, Shader.TileMode.CLAMP));
            // the arms: nothing by the bar, brightest from 17,000 light years out, gone by 47,000
            arm.setShader(new RadialGradient(wd / 2f, ht / 2f, Math.max(1, r), new int[]{0x00B0C4FF, 0x00B0C4FF, 0x66B0C4FF, 0x4CB0C4FF, 0x00B0C4FF},
                    new float[]{0, 0.2f, 0.34f, 0.62f, 0.94f}, Shader.TileMode.CLAMP));
            if (r > 10) arms(wd / 2f, ht / 2f, (float) (r / RADIUS_LY));
        }

        /**
         * Four spiral arms, trailing as the galaxy turns (clockwise, seen from this side): each one turn long, from the bar's
         * ends out to 45,600 light years, and thinner going out. Each is a filled shape: out along one side, back along the
         * other. The Sun sits between two of them.
         */
        void arms(float cx, float cy, float s) {
            for (int j = 0; j < 4; j++) {
                for (int k = 0; k <= ARM_STEPS; k++) {
                    double r = ARM_FROM_LY * Math.exp(PITCH * 2 * Math.PI * k / ARM_STEPS);
                    double phi = Math.PI - j * Math.PI / 2 + Math.log(r / 22500) / PITCH;
                    midX[k] = sx(cx, s, r * Math.cos(phi), r * Math.sin(phi));
                    midY[k] = sy(cy, s, r * Math.cos(phi));
                }
                Path p = arms[j];
                p.rewind();
                for (int k = 0; k <= ARM_STEPS; k++) {
                    int a = Math.max(0, k - 1), b = Math.min(ARM_STEPS, k + 1);
                    float tx = midX[b] - midX[a], ty = midY[b] - midY[a], tl = (float) Math.max(1e-3, Math.hypot(tx, ty));
                    float half = Math.max(0.75f * dens, (float) ((1700 - 1050 * k / (double) ARM_STEPS) * s));
                    float nx = -ty / tl * half, ny = tx / tl * half;
                    if (k == 0) p.moveTo(midX[k] + nx, midY[k] + ny);
                    else p.lineTo(midX[k] + nx, midY[k] + ny);
                    backX[k] = midX[k] - nx;
                    backY[k] = midY[k] - ny;
                }
                for (int k = ARM_STEPS; k >= 0; k--) p.lineTo(backX[k], backY[k]);
                p.close();
            }
        }

        float radius(int wd, int ht) {
            return Math.min(wd, ht) / 2f - 16 * dens;
        }

        @Override
        protected void onDraw(Canvas c) {
            int W = getWidth(), H = getHeight();
            float R = radius(W, H);
            if (R <= 10 || w == null) return;
            float cx = W / 2f, cy = H / 2f;
            float s = (float) (R / RADIUS_LY);
            c.drawCircle(cx, cy, R, glow);
            // the bar across the middle, its near end toward the first quarter of the sky (galactic longitude about 27°)
            c.save();
            c.rotate(27, cx, cy);
            fill.setColor(0x55FFE9C4);
            c.drawOval(cx - 4000 * s, cy - 13000 * s, cx + 4000 * s, cy + 13000 * s, fill);
            c.restore();
            for (int j = 0; j < arms.length; j++) c.drawPath(arms[j], arm);
            // the middle and the Sun
            fill.setColor(Color.WHITE);
            c.drawCircle(cx, cy, 3 * dens, fill);
            boolean atMiddle = Math.abs(w.x) < 500 && Math.abs(w.y) < 500;
            if (!atMiddle) label(c, "The middle", cx + 6 * dens, cy - 6 * dens, W);
            float sunX = cx, sunY = sy(cy, s, -DeepSky.R0_LY);
            // the thing
            int col = colour != 0 ? colour : 0xFFB39DDB;
            line.setColor(col);
            dash.setColor(col);
            fill.setColor(col);
            boolean below = false;
            if (w.outside || Double.isNaN(w.x) || edge) {
                // which way it is from the Sun, to the edge of the map (an arrow off it for another galaxy)
                double l = Math.toRadians(w.lDeg);
                float ux = (float) -Math.sin(l), uy = (float) -Math.cos(l);
                float ox = sunX - cx, oy = sunY - cy;
                float b = ox * ux + oy * uy, q = ox * ox + oy * oy - R * R;
                float t = (float) (-b + Math.sqrt(Math.max(0, b * b - q)));
                float ex = sunX + ux * t, ey = sunY + uy * t;
                c.drawLine(sunX, sunY, ex, ey, w.outside || edge ? line : dash);
                if (w.outside || edge) arrowHead(c, ex, ey, ux, uy, line);
                label(c, arrowWords, ex + (ux >= 0 ? 6 * dens : -6 * dens - text.measureText(arrowWords)), ey + (uy >= 0 ? 14 * dens : -6 * dens), W);
                below = uy > 0.3f;
            } else {
                float x = sx(cx, s, w.x, w.y), y = sy(cy, s, w.x);
                float dx = x - sunX, dy = y - sunY, d = (float) Math.hypot(dx, dy), least = 12 * dens;
                if (d < least) {
                    // too close to the Sun to see apart at this size: nudged out its way
                    double l = Math.toRadians(w.lDeg);
                    x = sunX + (float) -Math.sin(l) * least;
                    y = sunY + (float) -Math.cos(l) * least;
                }
                if (d > 4 * dens) c.drawLine(sunX, sunY, x, y, dash);
                c.drawCircle(x, y, 4.5f * dens, fill);
                if (ring != 0) {
                    line.setColor(ring);
                    c.drawCircle(x, y, 7 * dens, line);
                }
                // its name beside its own dot, on the side away from the Sun
                boolean left = x < sunX - 2 * dens;
                label(c, name, left ? x - 10 * dens - text.measureText(name) : x + 10 * dens, y + 4 * dens, W);
                below = y > sunY + 2 * dens;
            }
            fill.setColor(0xFFFFD54F);
            c.drawCircle(sunX, sunY, 4 * dens, fill);
            // the Sun's words under it, or over it when the thing's line or dot is under it
            label(c, "You are here (the Sun)", sunX + 8 * dens, below ? sunY - 9 * dens : sunY + 16 * dens, W);
            // how big: 10,000 light years
            float bar = (float) (10000 * s), bx = 8 * dens, by = H - 8 * dens;
            line.setColor(0xFFB0BEC5);
            c.drawLine(bx, by, bx + bar, by, line);
            c.drawLine(bx, by - 4 * dens, bx, by + 1, line);
            c.drawLine(bx + bar, by - 4 * dens, bx + bar, by + 1, line);
            label(c, "10,000 light years", bx, by - 7 * dens, W);
        }

        /** Seen from the north side with the middle up: x (toward the middle) up the screen, y (where the Sun heads) to the left. */
        static float sx(float cx, float s, double x, double y) {
            return (float) (cx - y * s);
        }

        static float sy(float cy, float s, double x) {
            return (float) (cy - x * s);
        }

        void arrowHead(Canvas c, float x, float y, float ux, float uy, Paint p) {
            float h = 9 * dens;
            c.drawLine(x, y, x - ux * h - uy * h * 0.5f, y - uy * h + ux * h * 0.5f, p);
            c.drawLine(x, y, x - ux * h + uy * h * 0.5f, y - uy * h - ux * h * 0.5f, p);
        }

        void label(Canvas c, String s, float x, float y, int W) {
            float tw = text.measureText(s);
            x = Math.max(2 * dens, Math.min(W - tw - 2 * dens, x));
            y = Math.max(12 * dens, Math.min(getHeight() - 4 * dens, y));
            c.drawText(s, x, y, text);
        }
    }
}
