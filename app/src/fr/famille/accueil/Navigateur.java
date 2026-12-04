package fr.famille.accueil;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Petit navigateur pour la télécommande : un pointeur se déplace avec les flèches,
 * OK clique, Retour revient à la page précédente (ou ferme). Sert aux sites sans
 * appli TV (MTV Lebanon, Aflamuna…).
 */
public class Navigateur extends Activity {
    private WebView web;
    private Pointeur ptr;
    private FrameLayout root;
    private View plein;                      // vidéo en plein écran
    private WebChromeClient.CustomViewCallback pleinCb;
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView aide;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setTextZoom(125);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onShowCustomView(View v, CustomViewCallback cb) {
                if (plein != null) { cb.onCustomViewHidden(); return; }
                plein = v; pleinCb = cb;
                root.addView(v, new FrameLayout.LayoutParams(-1, -1));
                ptr.setVisibility(View.GONE);
            }
            @Override public void onHideCustomView() { sortirPlein(); }
        });
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        ptr = new Pointeur(this);
        root.addView(ptr, new FrameLayout.LayoutParams(-1, -1));
        aide = new TextView(this);
        aide.setText("Flèches : déplacer le pointeur · OK : cliquer · Retour : page précédente\n"
                + "الأسهم: تحريك المؤشر · OK: نقر · رجوع: الصفحة السابقة");
        aide.setTextColor(Color.WHITE);
        aide.setTextSize(15);
        aide.setGravity(Gravity.CENTER);
        aide.setPadding(40, 22, 40, 22);
        aide.setBackgroundColor(0xCC120c08);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = 50;
        root.addView(aide, lp);
        h.postDelayed(() -> aide.animate().alpha(0).setDuration(800), 7000);
        setContentView(root);
        String url = getIntent().getStringExtra("url");
        web.loadUrl(url != null ? url : "about:blank");
    }

    private void sortirPlein() {
        if (plein == null) return;
        root.removeView(plein);
        plein = null;
        if (pleinCb != null) pleinCb.onCustomViewHidden();
        pleinCb = null;
        ptr.setVisibility(View.VISIBLE);
    }

    private void cliquer() {
        float x = ptr.x, y = ptr.y;
        long t = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent u = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0);
        d.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        u.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(d);
        web.dispatchTouchEvent(u);
        d.recycle(); u.recycle();
        ptr.flash();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == KeyEvent.KEYCODE_BACK) {
            if (!down) return true;
            if (plein != null) { web.evaluateJavascript("document.exitFullscreen&&document.exitFullscreen()", null); sortirPlein(); }
            else if (web.canGoBack()) web.goBack();
            else finish();
            return true;
        }
        if (plein != null) return super.dispatchKeyEvent(e);          // le lecteur vidéo garde ses touches
        // Clavier à l'écran ouvert : on lui laisse les touches.
        if (getCurrentFocus() != null && getCurrentFocus() != web && getCurrentFocus() != root) return super.dispatchKeyEvent(e);
        int dx = 0, dy = 0;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT: dx = -1; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: dx = 1; break;
            case KeyEvent.KEYCODE_DPAD_UP: dy = -1; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: dy = 1; break;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                if (!down && e.getRepeatCount() == 0) cliquer();
                return true;
            case KeyEvent.KEYCODE_CHANNEL_UP: case KeyEvent.KEYCODE_PAGE_UP:
                if (down) web.pageUp(false); return true;
            case KeyEvent.KEYCODE_CHANNEL_DOWN: case KeyEvent.KEYCODE_PAGE_DOWN:
                if (down) web.pageDown(false); return true;
            default: return super.dispatchKeyEvent(e);
        }
        if (!down) return true;
        float pas = Math.min(70f, 14f + e.getRepeatCount() * 6f);  // accélère quand on reste appuyé
        float W = root.getWidth(), H = root.getHeight(), m = 30f;
        float nx = ptr.x + dx * pas, ny = ptr.y + dy * pas;
        boolean bord = nx < m || nx > W - m || ny < m || ny > H - m;
        nx = Math.max(m, Math.min(W - m, nx));
        ny = Math.max(m, Math.min(H - m, ny));
        ptr.moveTo(nx, ny);
        // Au bord de l'écran : on fait défiler ce qui est sous le pointeur (liste d'épisodes, carrousel), sinon la page.
        if (bord) defiler(nx, ny, dx * pas * 3.5f, dy * pas * 2.5f);
        // Survol : certains menus s'ouvrent au passage de la souris.
        long t = SystemClock.uptimeMillis();
        MotionEvent hv = MotionEvent.obtain(t, t, MotionEvent.ACTION_HOVER_MOVE, nx, ny, 0);
        hv.setSource(android.view.InputDevice.SOURCE_MOUSE);
        web.dispatchGenericMotionEvent(hv);
        hv.recycle();
        return true;
    }

    /**
     * Fait défiler l'élément sous le pointeur. 1) Une liste qui défile toute seule (les épisodes de MTV, en
     * « overflow: auto ») : on la fait défiler en JavaScript. 2) Sinon, à l'horizontale, un carrousel qui ne réagit
     * qu'au doigt : on simule un glissement. 3) Sinon, la page entière.
     */
    private boolean glisse = false;
    private void defiler(float x, float y, float sx, float sy) {
        float vw = root.getWidth();
        String js = "(function(x,y,dx,dy,vw){var k=innerWidth/vw,e=document.elementFromPoint(x*k,y*k);"
            + "for(;e&&e!==document.documentElement;e=e.parentElement){var s=getComputedStyle(e);"
            + "if(dx&&/(auto|scroll)/.test(s.overflowX)&&e.scrollWidth>e.clientWidth+2){var b=e.scrollLeft;e.scrollBy({left:dx*k,behavior:'instant'});if(e.scrollLeft!==b)return 1}"
            + "if(dy&&/(auto|scroll)/.test(s.overflowY)&&e.scrollHeight>e.clientHeight+2&&e!==document.body){var c=e.scrollTop;e.scrollBy({top:dy*k,behavior:'instant'});if(e.scrollTop!==c)return 1}}"
            + "return 0})(" + x + "," + y + "," + sx + "," + sy + "," + vw + ")";
        web.evaluateJavascript(js, r -> {
            if ("1".equals(r)) return;
            if (sx != 0) glisser(x, y, sx);
            else web.scrollBy(0, (int) sy);
        });
    }

    /** Glissement de doigt simulé (carrousels de type « swiper »). Vers la droite = le doigt part vers la gauche. */
    private void glisser(float x, float y, float sx) {
        if (glisse) return;
        glisse = true;
        float W = root.getWidth();
        float dist = Math.signum(sx) * Math.min(W * 0.35f, Math.max(260f, Math.abs(sx) * 2));
        float x0 = Math.max(60f, Math.min(W - 60f, W / 2f + dist / 2f)), x1 = x0 - dist;
        long t0 = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, x0, y, 0);
        d.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(d); d.recycle();
        final int n = 10;
        for (int i = 1; i <= n; i++) {
            final int k = i;
            h.postDelayed(() -> {
                float xx = x0 + (x1 - x0) * k / n;
                long t = SystemClock.uptimeMillis();
                MotionEvent mv = MotionEvent.obtain(t0, t, k == n ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE, xx, y, 0);
                mv.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                web.dispatchTouchEvent(mv); mv.recycle();
                if (k == n) glisse = false;
            }, 16L * i);
        }
    }

    @Override protected void onPause() { super.onPause(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override protected void onDestroy() {
        if (web != null) { ((ViewGroup) web.getParent()).removeView(web); web.destroy(); }
        super.onDestroy();
    }

    /** Le pointeur dessiné par-dessus la page. */
    private static class Pointeur extends View {
        float x = 960, y = 540;
        private long flashAt = 0;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path p = new Path();
        Pointeur(Context c) {
            super(c);
            fill.setColor(0xFFF3E6C8);
            line.setColor(0xFF1A120C); line.setStyle(Paint.Style.STROKE); line.setStrokeWidth(3);
            ring.setColor(0xFFE6C07A); ring.setStyle(Paint.Style.STROKE); ring.setStrokeWidth(5);
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { x = w / 2f; y = h / 2f; }
        void moveTo(float nx, float ny) { x = nx; y = ny; invalidate(); }
        void flash() { flashAt = SystemClock.uptimeMillis(); invalidate(); }
        @Override protected void onDraw(Canvas c) {
            long dt = SystemClock.uptimeMillis() - flashAt;
            if (dt < 300) { ring.setAlpha((int) (255 * (1 - dt / 300f))); c.drawCircle(x, y, 18 + dt / 8f, ring); postInvalidateOnAnimation(); }
            p.reset();
            p.moveTo(x, y); p.lineTo(x, y + 38); p.lineTo(x + 10, y + 29); p.lineTo(x + 17, y + 44);
            p.lineTo(x + 24, y + 41); p.lineTo(x + 17, y + 26); p.lineTo(x + 30, y + 26); p.close();
            c.drawPath(p, fill); c.drawPath(p, line);
        }
    }
}
