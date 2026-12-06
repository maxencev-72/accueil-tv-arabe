package fr.famille.accueil;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.util.Base64;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Écran d'accueil « Citadelle d'Alep » : une page web embarquée (assets/www)
 * affichée dans une WebView, avec un pont JavaScript pour ouvrir les applis
 * et lire les chaînes. Les touches de la télécommande sont transmises à la page.
 */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private WebView web;
    /** Fenêtre YouTube (page yt.html), ouverte par-dessus l'accueil. Elle n'a PAS le pont « Android ». */
    private WebView yt;
    private FrameLayout root;
    private boolean longSent = false;
    private boolean rebuilding = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        web.setFocusable(true);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setAllowFileAccess(false);
        s.setTextZoom(100);
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
                android.util.Log.i("Citadelle", m.message() + " (" + m.lineNumber() + ")");
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        web.loadUrl("https://" + HOST + "/index.html");
        web.requestFocus();
        hideBars();
    }

    /** Les pages de l'appli (assets/www) servies sous https://appassets.androidplatform.net/ ;
     *  et aucune navigation vers une autre adresse : une page extérieure n'aurait rien à faire ici. */
    private class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            return !HOST.equals(req.getUrl().getHost());
        }

        /** L'affichage a été tué (souvent faute de mémoire quand une grosse appli tourne à côté) :
         *  on reconstruit l'accueil au lieu de laisser toute l'appli planter. */
        @Override
        public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail d) {
            android.util.Log.w("Citadelle", "affichage perdu, on reconstruit l'accueil");
            if (view == yt) yt = null;
            if (view == web) web = null;
            root.removeView(view);
            view.destroy();
            if (!rebuilding) { rebuilding = true; root.post(() -> { rebuilding = false; recreate(); }); }
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String path = u.getPath() == null ? "" : u.getPath().replaceFirst("^/+", "");
                if (path.isEmpty()) path = "index.html";
                try {
                    if (path.endsWith(".mp4")) return video("www/" + path, req.getRequestHeaders().get("Range"));
                    InputStream in = getAssets().open("www/" + path);
                    return new WebResourceResponse(mime(path), mime(path).startsWith("text") || path.endsWith(".js") ? "utf-8" : null, in);
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null);
                }
        }
    }

    /** Ouvre la page YouTube (yt.html) dans sa propre fenêtre, sans le pont : le lecteur YouTube, venu de
     *  l'extérieur, ne peut ni lancer d'appli ni rien toucher. L'accueil est caché et mis en pause dessous. */
    private void openYt(String page) {
        if (page == null || !page.startsWith("yt.html#")) return;   // seule page autorisée
        closeYt(false);
        yt = new WebView(this);
        yt.setBackgroundColor(Color.BLACK);
        yt.setVerticalScrollBarEnabled(false);
        yt.setHorizontalScrollBarEnabled(false);
        WebSettings s = yt.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        yt.setWebViewClient(new Client());
        // Le lecteur YouTube (autre site, dans un cadre) garde ses cookies, comme dans Chrome : sinon il n'a pas ses sous-titres
        android.webkit.CookieManager.getInstance().setAcceptCookie(true);
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(yt, true);
        yt.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
                android.util.Log.i("Citadelle", "yt: " + m.message() + " (" + m.lineNumber() + ")");
                return true;
            }
        });
        root.addView(yt, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        web.setVisibility(View.INVISIBLE);
        web.onPause();
        yt.loadUrl("https://" + HOST + "/" + page);
        yt.requestFocus();
    }

    /** Ferme la fenêtre YouTube (et libère sa mémoire) ; l'accueil reprend. */
    private void closeYt(boolean notify) {
        if (yt == null) return;
        WebView w = yt;
        yt = null;
        root.removeView(w);
        w.stopLoading();
        w.loadUrl("about:blank");
        w.destroy();
        if (web == null) return;
        web.setVisibility(View.VISIBLE);
        web.onResume();
        web.requestFocus();
        if (notify) js("window.ytClosed&&ytClosed()");
    }

    /** Vidéo de fond : gère les requêtes partielles (Range) du lecteur pour boucler sans à-coup. */
    private WebResourceResponse video(String asset, String range) throws IOException {
        long len;
        try (android.content.res.AssetFileDescriptor fd = getAssets().openFd(asset)) { len = fd.getLength(); }
        long start = 0, end = len - 1;
        if (range != null && range.startsWith("bytes=")) {
            String[] r = range.substring(6).split("-", 2);
            if (!r[0].isEmpty()) start = Long.parseLong(r[0].trim());
            if (r.length > 1 && !r[1].trim().isEmpty()) end = Math.min(len - 1, Long.parseLong(r[1].trim()));
        }
        InputStream in = getAssets().open(asset);
        long skip = start;
        while (skip > 0) { long k = in.skip(skip); if (k <= 0) break; skip -= k; }
        java.util.Map<String, String> h = new java.util.HashMap<>();
        h.put("Accept-Ranges", "bytes");
        h.put("Content-Length", String.valueOf(end - start + 1));
        h.put("Cache-Control", "max-age=86400");
        if (range == null) return new WebResourceResponse("video/mp4", null, 200, "OK", h, in);
        h.put("Content-Range", "bytes " + start + "-" + end + "/" + len);
        return new WebResourceResponse("video/mp4", null, 206, "Partial Content", h, new Bounded(in, end - start + 1));
    }

    /** Flux limité à n octets (pour les réponses partielles). */
    private static class Bounded extends java.io.FilterInputStream {
        private long left;
        Bounded(InputStream in, long n) { super(in); left = n; }
        @Override public int read() throws IOException { if (left <= 0) return -1; int b = super.read(); if (b >= 0) left--; return b; }
        @Override public int read(byte[] b, int off, int n) throws IOException {
            if (left <= 0) return -1; int k = super.read(b, off, (int) Math.min(n, left)); if (k > 0) left -= k; return k; }
    }

    private static String mime(String p) {
        if (p.endsWith(".mp4")) return "video/mp4";
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "application/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".woff2")) return "font/woff2";
        if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".json")) return "application/json";
        return "application/octet-stream";
    }

    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void js(String code) {
        if (web != null) web.evaluateJavascript(code, null);
    }

    /** Toutes les touches directionnelles, OK et Retour passent par la page. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        String k = null;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT: k = "left"; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: k = "right"; break;
            case KeyEvent.KEYCODE_DPAD_UP: k = "up"; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: k = "down"; break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: k = "ok"; break;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE: k = "back"; break;
        }
        if (k == null) return super.dispatchKeyEvent(e);
        if (yt != null) {
            boolean send = (k.equals("ok") || k.equals("back")) ? e.getAction() == KeyEvent.ACTION_UP : e.getAction() == KeyEvent.ACTION_DOWN;
            if (send) {
                final WebView w = yt;
                w.evaluateJavascript("window.ytApp?ytApp.key('" + k + "'):'close'", v -> { if ("\"close\"".equals(v) && yt == w) closeYt(true); });
            }
            return true;
        }
        boolean repeatable = !k.equals("ok") && !k.equals("back");
        if (repeatable) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) js("window.onKey&&onKey('" + k + "')");
        } else if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) longSent = false;
            // Appui long sur OK (≈ 0,6 s) : action secondaire (favori)
            else if (k.equals("ok") && !longSent && (e.isLongPress() || e.getEventTime() - e.getDownTime() > 600)) {
                longSent = true;
                js("window.onKey&&onKey('okLong')");
            }
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            if (!longSent) js("window.onKey&&onKey('" + k + "')");
            longSent = false;
        }
        return true; // Retour ne quitte jamais l'écran d'accueil
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        closeYt(true);
        js("window.onHome&&onHome()");
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideBars();
        if (web != null) {
            web.onResume();
            web.requestFocus();
        }
        js("window.onResumeApp&&onResumeApp()");
    }

    @Override
    protected void onPause() {
        closeYt(true);
        js("window.onPauseApp&&onPauseApp()");   // rend le décodeur vidéo du fond aux autres applis
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        js("window.onBack&&onBack()");
    }

    private void toast(final String t) {
        runOnUiThread(() -> Toast.makeText(this, t, Toast.LENGTH_SHORT).show());
    }

    private class Bridge {
        @JavascriptInterface
        public void launch(final String pkg) {
            runOnUiThread(() -> {
                PackageManager pm = getPackageManager();
                Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (i == null) i = pm.getLaunchIntentForPackage(pkg);
                if (i == null) { toast("Appli introuvable : " + pkg); return; }
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { startActivity(i); } catch (ActivityNotFoundException e) { toast("Impossible d'ouvrir l'appli"); }
            });
        }

        @JavascriptInterface
        public void settings() {
            runOnUiThread(() -> {
                try { startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                catch (ActivityNotFoundException e) { toast("Réglages indisponibles"); }
            });
        }

        /** Lit une chaîne : VLC en priorité, sinon tout lecteur vidéo installé. */
        @JavascriptInterface
        public void play(final String url, final String title) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(Uri.parse(url), "video/*");
                i.putExtra("title", title);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                i.setPackage("org.videolan.vlc");
                try { startActivity(i); return; } catch (ActivityNotFoundException ignored) { }
                i.setPackage(null);
                try { startActivity(i); } catch (ActivityNotFoundException e) { toast("Aucun lecteur vidéo installé"); }
            });
        }

        /** Logo officiel de l'appli (bannière Android TV, sinon icône) en PNG base64 + couleur de fond. */
        @JavascriptInterface
        public String banner(String pkg) {
            try {
                PackageManager pm = getPackageManager();
                Drawable d = null;
                Intent li = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (li != null) try { d = pm.getActivityBanner(li); } catch (Exception ignored) { }
                if (d == null) d = pm.getApplicationBanner(pkg);
                boolean icon = false;
                if (d == null) { d = pm.getApplicationIcon(pkg); icon = true; }
                int w = Math.max(1, d.getIntrinsicWidth()), h = Math.max(1, d.getIntrinsicHeight());
                float sc = Math.min(1f, 480f / w);
                w = Math.round(w * sc); h = Math.round(h * sc);
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                d.setBounds(0, 0, w, h);
                d.draw(c);
                int px = b.getPixel(Math.min(3, w - 1), Math.min(3, h - 1));
                String bg = (!icon && Color.alpha(px) > 220) ? String.format("#%06X", 0xFFFFFF & px) : "";
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.PNG, 100, out);
                String img = "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                return "{\"img\":\"" + img + "\",\"bg\":\"" + bg + "\",\"icon\":" + icon + "}";
            } catch (Exception e) {
                return "{}";
            }
        }

        /** Allume ou éteint les sous-titres français (appli « SousTitres FR » : chaque lancement bascule). */
        @JavascriptInterface
        public void soustitres() {
            runOnUiThread(() -> {
                Intent i = new Intent();
                i.setClassName("fr.local.soustitres", "fr.local.soustitres.Lanceur");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { startActivity(i); } catch (ActivityNotFoundException e) { toast("Appli SousTitres FR introuvable"); }
            });
        }

        /** Ouvre un site dans le navigateur à pointeur (sites sans appli TV). */
        @JavascriptInterface
        public void web(final String url) {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, Navigateur.class).putExtra("url", url)));
        }

        /** Ouvre un lien dans une appli précise (ex. une chaîne YouTube dans YouTube TV). */
        @JavascriptInterface
        public void open(final String url, final String pkg) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (pkg != null && !pkg.isEmpty()) i.setPackage(pkg);
                try { startActivity(i); return; } catch (ActivityNotFoundException ignored) { }
                i.setPackage(null);
                try { startActivity(i); } catch (ActivityNotFoundException e) { toast("Impossible d'ouvrir ce lien"); }
            });
        }

        /** Ouvre la page YouTube sans compte (yt.html#…) dans sa fenêtre à part. */
        @JavascriptInterface
        public void yt(final String page) { runOnUiThread(() -> openYt(page)); }

        /** Fiche Play Store d'une appli (pour l'installer). */
        @JavascriptInterface
        public void store(final String pkg) { open("market://details?id=" + pkg, "com.android.vending"); }

        /** Applis installées qu'on peut ouvrir (télé d'abord), triées par nom : [{"p":paquet,"n":nom,"tv":bool}]. */
        @JavascriptInterface
        public String apps() {
            PackageManager pm = getPackageManager();
            java.util.Map<String, org.json.JSONObject> m = new java.util.TreeMap<>();
            String[] cats = { Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER };
            for (String cat : cats) {
                Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
                for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(q, 0)) {
                    String pkg = r.activityInfo.packageName;
                    if (pkg.equals(getPackageName())) continue;
                    try {
                        String n = String.valueOf(r.loadLabel(pm));
                        String k = n.toLowerCase() + "|" + pkg;
                        boolean seen = false;
                        for (org.json.JSONObject o : m.values()) if (o.getString("p").equals(pkg)) { seen = true; break; }
                        if (seen) continue;
                        m.put(k, new org.json.JSONObject().put("p", pkg).put("n", n)
                                .put("tv", cat.equals(Intent.CATEGORY_LEANBACK_LAUNCHER)));
                    } catch (Exception ignored) { }
                }
            }
            return new org.json.JSONArray(m.values()).toString();
        }

        @JavascriptInterface
        public boolean installed(String pkg) {
            try { getPackageManager().getPackageInfo(pkg, 0); return true; }
            catch (PackageManager.NameNotFoundException e) { return false; }
        }

        /* Mise à jour depuis GitHub (voir MiseAJour.java) */
        @JavascriptInterface
        public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
            catch (PackageManager.NameNotFoundException e) { return ""; }
        }

        @JavascriptInterface
        public boolean officielle() { return MiseAJour.officielle(MainActivity.this); }

        @JavascriptInterface
        public void miseAJour(final String url) {
            if (!MiseAJour.officielle(MainActivity.this)) return;
            if (!getPackageManager().canRequestPackageInstalls()) {
                // Android demande d'autoriser l'appli à installer des mises à jour, une seule fois
                runOnUiThread(() -> {
                    try { startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); }
                    catch (ActivityNotFoundException e) { js("window.majEtat&&majEtat('reglage',0)"); }
                });
                js("window.majEtat&&majEtat('autoriser',0)");
                return;
            }
            MiseAJour.suivi = (etape, p) -> runOnUiThread(() -> js("window.majEtat&&majEtat('" + etape + "'," + p + ")"));
            new Thread(() -> MiseAJour.lancer(getApplicationContext(), url)).start();
        }
    }
}
