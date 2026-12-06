package fr.famille.accueil;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Mise à jour de l'appli depuis les versions publiées sur GitHub.
 * Elle n'est proposée que par l'appli officielle (même clé de signature que les versions publiées) :
 * une appli compilée avec une autre clé ne pourrait pas s'installer par-dessus.
 * Le fichier téléchargé est vérifié (même paquet, même clé, version plus récente) avant d'être confié à Android,
 * qui demande toujours la confirmation à l'écran.
 */
public class MiseAJour extends BroadcastReceiver {
    /** Empreinte SHA-256 du certificat public des versions publiées (pas un secret). */
    static final String CLE_OFFICIELLE = "9c4ede76a1ac5393da44e07afc8a5826407ba5567fb20f1a7c47bc00bc6c80b7";
    /** Seules les adresses de téléchargement des versions publiées sont acceptées. */
    static final String DEPOT = "https://github.com/maxencev-72/accueil-tv-arabe/releases/download/";

    /** Reçoit l'avancement ; appelé hors du fil principal. */
    interface Suivi { void etat(String etape, int pourcent); }
    static Suivi suivi;

    static String empreinte(Signature s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.toByteArray());
            StringBuilder b = new StringBuilder();
            for (byte x : h) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) { return ""; }
    }

    static boolean signeeOfficiellement(PackageInfo p) {
        if (p == null || p.signingInfo == null || p.signingInfo.hasMultipleSigners()) return false;
        Signature[] s = p.signingInfo.getApkContentsSigners();
        return s != null && s.length == 1 && CLE_OFFICIELLE.equals(empreinte(s[0]));
    }

    /** Vrai si cette appli est l'appli officielle du kit. */
    static boolean officielle(Context c) {
        if (!"fr.famille.accueil".equals(c.getPackageName())) return false;
        try {
            return signeeOfficiellement(c.getPackageManager().getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES));
        } catch (Exception e) { return false; }
    }

    static void dire(String etape, int pourcent) { Suivi s = suivi; if (s != null) s.etat(etape, pourcent); }

    /** Télécharge puis installe. À lancer hors du fil principal. */
    static void lancer(Context c, String adresse) {
        File f = new File(c.getCacheDir(), "mise-a-jour.apk");
        try {
            if (adresse == null || !adresse.startsWith(DEPOT) || !adresse.endsWith(".apk")) { dire("refus", 0); return; }
            // 1. Téléchargement (GitHub redirige vers son stockage, toujours en https)
            URL u = new URL(adresse);
            HttpURLConnection h = null;
            for (int i = 0; i < 5; i++) {
                h = (HttpURLConnection) u.openConnection();
                h.setInstanceFollowRedirects(false);
                h.setConnectTimeout(15000);
                h.setReadTimeout(30000);
                int code = h.getResponseCode();
                if (code / 100 != 3) break;
                u = new URL(u, h.getHeaderField("Location"));
                h.disconnect();
                if (!"https".equals(u.getProtocol())) { dire("erreur", 0); return; }
            }
            if (h.getResponseCode() != 200) { dire("erreur", 0); return; }
            long total = h.getContentLengthLong(), lu = 0;
            int dernier = -1;
            try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    lu += n;
                    int p = total > 0 ? (int) (lu * 100 / total) : 0;
                    if (p != dernier) { dernier = p; dire("telechargement", p); }
                }
            }
            // 2. Vérification : même appli, même clé, version plus récente
            PackageManager pm = c.getPackageManager();
            PackageInfo neuve = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
            PackageInfo actuelle = pm.getPackageInfo(c.getPackageName(), 0);
            if (neuve == null || !c.getPackageName().equals(neuve.packageName) || !signeeOfficiellement(neuve)
                    || neuve.getLongVersionCode() <= actuelle.getLongVersionCode()) {
                f.delete(); dire("invalide", 0); return;
            }
            // 3. Installation par Android (qui affiche sa propre confirmation)
            dire("installation", 100);
            PackageInstaller pi = pm.getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(c.getPackageName());
            sp.setSize(f.length());
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite("citadelle.apk", 0, f.length())) {
                    byte[] buf = new byte[65536];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                    s.fsync(out);
                }
                Intent retour = new Intent(c, MiseAJour.class);
                PendingIntent pi2 = PendingIntent.getBroadcast(c, id, retour,
                        PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                s.commit(pi2.getIntentSender());
            }
        } catch (Exception e) {
            android.util.Log.w("Citadelle", "mise à jour : " + e);
            f.delete();
            dire("erreur", 0);
        }
    }

    /** Réponse de l'installateur d'Android. */
    @Override
    public void onReceive(Context c, Intent i) {
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @SuppressWarnings("deprecation") Intent confirmer = i.getParcelableExtra(Intent.EXTRA_INTENT);   // la forme récente n'existe pas sur Android 10
            if (confirmer != null) {
                confirmer.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { c.startActivity(confirmer); } catch (Exception e) { dire("erreur", 0); }
            }
        } else if (st == PackageInstaller.STATUS_SUCCESS) {
            dire("fini", 100);
        } else {
            android.util.Log.w("Citadelle", "mise à jour refusée : " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            new File(c.getCacheDir(), "mise-a-jour.apk").delete();
            dire(st == PackageInstaller.STATUS_FAILURE_ABORTED ? "annule" : "erreur", 0);
        }
    }
}
