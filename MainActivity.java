package app.learner;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.ViewGroup;
import android.webkit.*;

public class MainActivity extends Activity {
  static WebView web;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    if (web == null) create(new MutableContextWrapper(this));
    else ((MutableContextWrapper) web.getContext()).setBaseContext(this);
    if (web.getParent() != null) ((ViewGroup) web.getParent()).removeView(web);
    setContentView(web);
  }

  @Override protected void onDestroy() {
    if (web.getParent() != null) ((ViewGroup) web.getParent()).removeView(web);
    ((MutableContextWrapper) web.getContext()).setBaseContext(getApplicationContext());
    super.onDestroy();
  }

  @Override protected void onResume() {
    super.onResume();
    web.evaluateJavascript("window.perms&&perms()", null);
  }

  static void create(final Context c) {
    web = new WebView(c);
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setDomStorageEnabled(true);
    web.getSettings().setMediaPlaybackRequiresUserGesture(false);
    web.setWebChromeClient(new WebChromeClient());
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        c.startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return true;
      }
    });
    web.addJavascriptInterface(new Object() {
      @JavascriptInterface public void bg(boolean on) {
        Intent i = new Intent(c, Keep.class);
        if (on) c.startForegroundService(i); else c.stopService(i);
      }
      @JavascriptInterface public String perms() {
        boolean n = c.getSystemService(NotificationManager.class).areNotificationsEnabled();
        boolean b = c.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName());
        return "{\"n\":" + n + ",\"b\":" + b + "}";
      }
      @JavascriptInterface public void ask(String what) {
        Uri me = Uri.parse("package:" + c.getPackageName());
        Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me);
        if (what.equals("n")) i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, c.getPackageName());
        if (what.equals("b") && !c.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName()))
          i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, me);
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      }
      @JavascriptInterface public void post(String id, String url, String headers, String body) {
        new Thread(() -> {
          int code = 0; String out;
          try {
            if (!url.startsWith("https://")) throw new Exception("https only");
            java.net.HttpURLConnection x = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            boolean get = body.isEmpty();
            x.setInstanceFollowRedirects(get); x.setConnectTimeout(get ? 10000 : 30000); x.setReadTimeout(get ? 15000 : 120000); x.setDoOutput(!get);
            org.json.JSONObject h = new org.json.JSONObject(headers);
            for (java.util.Iterator<String> k = h.keys(); k.hasNext();) { String n = k.next(); x.setRequestProperty(n, h.getString(n)); }
            if (!get) x.getOutputStream().write(body.getBytes("UTF-8"));
            code = x.getResponseCode();
            java.util.Scanner s = new java.util.Scanner(code < 400 ? x.getInputStream() : x.getErrorStream(), "UTF-8").useDelimiter("\\A");
            out = s.hasNext() ? s.next() : "";
          } catch (Exception e) { out = e.toString(); }
          String js = "done(" + org.json.JSONObject.quote(id) + "," + code + "," + org.json.JSONObject.quote(out) + ")";
          new Handler(Looper.getMainLooper()).post(() -> web.evaluateJavascript(js, null));
        }).start();
      }
    }, "Android");
    try {
      String html = new java.util.Scanner(c.getAssets().open("index.html"), "UTF-8").useDelimiter("\\A").next();
      web.loadDataWithBaseURL("https://learner.local/", html, "text/html", "UTF-8", null);
    } catch (Exception e) { throw new RuntimeException(e); }
  }

  public static class Keep extends Service {
    final Handler h = new Handler(Looper.getMainLooper());
    PowerManager.WakeLock lock;
    final Runnable tick = new Runnable() {
      public void run() { if (web != null) web.evaluateJavascript("tick()", null); h.postDelayed(this, 30000); }
    };
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent i, int flags, int id) {
      getSystemService(NotificationManager.class).createNotificationChannel(
          new NotificationChannel("l", "التعلّم", NotificationManager.IMPORTANCE_LOW));
      PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
      startForeground(1, new Notification.Builder(this, "l").setSmallIcon(android.R.drawable.ic_popup_sync)
          .setContentTitle("المتعلّم يتعلّم في الخلفية").setContentIntent(open).build());
      if (lock == null) {
        lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "learner:l");
        lock.acquire(3 * 3600 * 1000L);
      }
      h.removeCallbacks(tick);
      h.postDelayed(tick, 30000);
      return START_NOT_STICKY;
    }
    @Override public void onDestroy() {
      h.removeCallbacks(tick);
      if (lock != null && lock.isHeld()) lock.release();
    }
  }
}
