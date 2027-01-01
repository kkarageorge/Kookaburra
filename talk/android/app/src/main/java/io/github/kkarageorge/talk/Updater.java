package io.github.kkarageorge.talk;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;

/** Checks the "talk" release on GitHub, when the app opens and from the menu. If it has a newer version, asks once and
 *  installs it with one tap. say, from the menu only, hears true
 *  (update found), false (up to date) or null (couldn't check). */
class Updater {
  static final String RELEASE = "https://api.github.com/repos/kkarageorge/Kookaburra/releases/tags/talk";
  // 1-Jan-2027: asked first, because GitHub allows only 60 release look-ups an hour per internet address, and mobile networks share addresses
  static final String FILES = "https://github.com/kkarageorge/Kookaburra/releases/download/talk/";
  static final String ACTION = "io.github.kkarageorge.talk.INSTALL_STATUS";

  static void check(Activity a, java.util.function.Consumer<Boolean> say) {
    new Thread(() -> {
      try {
        long latest = 0; String apk = null;
        try { latest = Long.parseLong(new String(get(FILES + "version.txt"), "UTF-8").trim()); apk = FILES + "Talk.apk"; }
        catch (Exception e) { // releases up to 24 have no version.txt
          android.util.Log.i(Store.TAG, "version.txt: " + e.getMessage());
          JSONObject r = new JSONObject(new String(get(RELEASE), "UTF-8"));
          java.util.regex.Matcher m = java.util.regex.Pattern.compile("versionCode:\\s*(\\d+)").matcher(r.optString("body"));
          if (m.find()) latest = Long.parseLong(m.group(1));
          JSONArray as = r.optJSONArray("assets");
          for (int i = 0; as != null && i < as.length(); i++) {
            JSONObject o = as.getJSONObject(i);
            if (o.optString("name").endsWith(".apk")) apk = o.optString("browser_download_url");
          }
        }
        long mine = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).getLongVersionCode();
        if (Store.test(a, a.getIntent(), "newest")) mine = latest; // emulator check only
        if (latest == 0 || (latest > mine && apk == null)) throw new Exception("release not readable");
        if (latest <= mine) { tell(a, say, false); return; }
        tell(a, say, true);
        final String url = apk; final long v = latest;
        a.runOnUiThread(() -> {
          if (a.isFinishing()) return;
          new AlertDialog.Builder(a).setTitle("Update "+a.getString(R.string.app)+"?")
              .setMessage("A newer version is ready (version " + v + "). It takes a few seconds.")
              .setPositiveButton("Update", (d, w) -> install(a, url))
              .setNegativeButton("Later", null).show();
        });
      } catch (Exception e) { android.util.Log.w(Store.TAG, "couldn't check for updates: " + e.getMessage()); tell(a, say, null); }
    }).start();
  }

  private static void tell(Activity a, java.util.function.Consumer<Boolean> say, Boolean t) {
    if (say != null) a.runOnUiThread(() -> { if (!a.isDestroyed()) say.accept(t); });
  }

  static void install(Activity a, String url) {
    if (!a.getPackageManager().canRequestPackageInstalls()) {
      Toast.makeText(a, "Allow this app to install its updates, then tap Update again", Toast.LENGTH_LONG).show();
      a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
      return;
    }
    Toast.makeText(a, "Downloading the update…", Toast.LENGTH_SHORT).show();
    new Thread(() -> {
      try {
        byte[] data = get(url);
        PackageInstaller pi = a.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(a.getPackageName());
        p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
          try (OutputStream o = s.openWrite("app.apk", 0, data.length)) { o.write(data); s.fsync(o); }
          a.getApplicationContext().registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
              int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
              if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
                if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); c.startActivity(confirm); }
              } else if (st != PackageInstaller.STATUS_SUCCESS) {
                Toast.makeText(c, "Update didn't install: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), Toast.LENGTH_LONG).show();
              }
            }
          }, new IntentFilter(ACTION), Context.RECEIVER_NOT_EXPORTED); // only the phone's installer answers, through our own PendingIntent
          Intent back = new Intent(ACTION).setPackage(a.getPackageName());
          s.commit(PendingIntent.getBroadcast(a, id, back, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
        }
      } catch (Exception e) {
        a.runOnUiThread(() -> Toast.makeText(a, "Update failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
      }
    }).start();
  }

  static byte[] get(String u) throws Exception {
    for (int hop = 0; hop < 5; hop++) {
      HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
      c.setInstanceFollowRedirects(false);
      c.setRequestProperty("Accept", u.contains("api.github.com") ? "application/vnd.github+json" : "application/octet-stream");
      c.setConnectTimeout(15000); c.setReadTimeout(60000);
      int code = c.getResponseCode();
      if (code >= 300 && code < 400) { u = c.getHeaderField("Location"); continue; }
      if (code != 200) throw new Exception("HTTP " + code);
      try (InputStream in = c.getInputStream()) {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[65536]; int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toByteArray();
      }
    }
    throw new Exception("Too many redirects");
  }
}
