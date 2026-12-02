package com.calmlog.app;

import android.app.Activity;
import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.provider.OpenableColumns;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.webkit.*;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {
  private WebView web;
  private ValueCallback<Uri[]> fileCb;
  private static final int PICK = 1, SAVE_AS = 2, AUTO = 3;
  private SharedPreferences prefs;
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private volatile String pendingText;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    prefs = getSharedPreferences("calmlog", MODE_PRIVATE);
    getWindow().setStatusBarColor(0xFF2B2553);
    getWindow().setNavigationBarColor(0xFF2B2553);
    web = new WebView(this);
    setContentView(web);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setAllowFileAccess(true);
    web.addJavascriptInterface(new Bridge(), "Android");
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        Uri u = r.getUrl();
        if (!"file".equals(u.getScheme())) {
          try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
          return true;
        }
        return false;
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (fileCb != null) fileCb.onReceiveValue(null);
        fileCb = cb;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, PICK); } catch (Exception e) { fileCb = null; return false; }
        return true;
      }
    });
    if (state != null) web.restoreState(state);
    else web.loadUrl("file:///android_asset/index.html");
  }

  @Override protected void onActivityResult(int req, int res, Intent data) {
    Uri u = (res == RESULT_OK && data != null) ? data.getData() : null;
    if (req == PICK && fileCb != null) {
      fileCb.onReceiveValue(u != null ? new Uri[]{u} : null);
      fileCb = null;
    } else if (req == SAVE_AS && u != null) {
      final String text = pendingText; final Uri uri = u;
      io.execute(() -> {
        try { write(uri, text); notifyJs("Saved " + displayName(uri) + " to " + where(uri)); }
        catch (Exception e) { notifyJs("Could not save: " + e.getMessage()); }
      });
    } else if (req == AUTO && u != null) {
      try {
        getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
      } catch (Exception e) {
        notifyJs("That location can't be used for automatic backup. Try another folder.");
        return;
      }
      releaseOld();
      prefs.edit().putString("abUri", u.toString()).putString("abName", displayName(u)).putString("abWhere", where(u))
        .remove("abLast").remove("abErr").apply();
      final String text = pendingText;
      io.execute(() -> runBackup(text, "Automatic backup is on: " + where(u)));
    }
    pendingText = null;
  }

  private void write(Uri uri, String text) throws Exception {
    byte[] bytes = text.getBytes("UTF-8");
    OutputStream os;
    try { os = getContentResolver().openOutputStream(uri, "wt"); }
    catch (Exception e) { os = getContentResolver().openOutputStream(uri, "w"); }
    if (os == null) throw new Exception("location unavailable");
    try (OutputStream o = os) { o.write(bytes); }
  }

  private void runBackup(String text, String okMsg) {
    String s = prefs.getString("abUri", null);
    if (s == null || text == null) return;
    try {
      write(Uri.parse(s), text);
      prefs.edit().putLong("abLast", System.currentTimeMillis()).remove("abErr").apply();
      if (okMsg != null) notifyJs(okMsg);
    } catch (Exception e) {
      String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
      prefs.edit().putString("abErr", m).apply();
      notifyJs("Cloud backup failed: " + m);
    }
  }

  private void releaseOld() {
    String old = prefs.getString("abUri", null);
    if (old != null) try {
      getContentResolver().releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    } catch (Exception ignored) {}
  }

  private String displayName(Uri u) {
    try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) return c.getString(0);
    } catch (Exception ignored) {}
    return "backup file";
  }

  private String where(Uri u) {
    String a = u.getAuthority() == null ? "" : u.getAuthority().toLowerCase();
    if (a.contains("google.android.apps.docs")) return "Google Drive";
    if (a.contains("dropbox")) return "Dropbox";
    if (a.contains("skydrive") || a.contains("onedrive")) return "OneDrive";
    if (a.contains("nextcloud")) return "Nextcloud";
    if (a.contains("box.android")) return "Box";
    if (a.contains("externalstorage") || a.contains("downloads") || a.contains("media")) return "this phone";
    return a.isEmpty() ? "the chosen location" : a;
  }

  private void notifyJs(String msg) {
    runOnUiThread(() -> web.evaluateJavascript("window.onNative&&onNative(" + JSONObject.quote(msg) + ")", null));
  }

  private void createDoc(String name, String mime, int req) {
    runOnUiThread(() -> {
      Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
      i.addCategory(Intent.CATEGORY_OPENABLE);
      i.setType(mime);
      i.putExtra(Intent.EXTRA_TITLE, name);
      try { startActivityForResult(i, req); } catch (Exception e) { notifyJs("Could not open the file picker"); }
    });
  }

  @Override protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    web.saveState(out);
  }

  @Override public void onBackPressed() {
    web.evaluateJavascript("window.goBack&&window.goBack()", v -> { if (!"true".equals(v)) finish(); });
  }

  class Bridge {
    @JavascriptInterface public String saveFile(String name, String text, String mime) {
      try {
        byte[] bytes = text.getBytes("UTF-8");
        if (Build.VERSION.SDK_INT >= 29) {
          ContentValues cv = new ContentValues();
          cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
          cv.put(MediaStore.Downloads.MIME_TYPE, mime);
          Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
          try (OutputStream os = getContentResolver().openOutputStream(u)) { os.write(bytes); }
          return "Saved to Downloads: " + name;
        }
        File f = new File(getExternalFilesDir(null), name);
        try (FileOutputStream os = new FileOutputStream(f)) { os.write(bytes); }
        return "Saved to " + f.getAbsolutePath();
      } catch (Exception e) {
        return "Could not save: " + e.getMessage();
      }
    }

    @JavascriptInterface public void saveAs(String name, String text, String mime) {
      pendingText = text; createDoc(name, mime, SAVE_AS);
    }

    @JavascriptInterface public void pickAutoBackup(String text) {
      pendingText = text; createDoc("calm-log-autobackup.json", "application/json", AUTO);
    }

    @JavascriptInterface public boolean autoBackupOn() { return prefs.getString("abUri", null) != null; }

    @JavascriptInterface public void autoBackup(String text, boolean manual) {
      io.execute(() -> runBackup(text, manual ? "Backed up to " + prefs.getString("abWhere", "cloud") : null));
    }

    @JavascriptInterface public void clearAutoBackup() {
      releaseOld();
      prefs.edit().remove("abUri").remove("abName").remove("abWhere").remove("abLast").remove("abErr").apply();
    }

    @JavascriptInterface public String autoBackupInfo() {
      try {
        JSONObject o = new JSONObject();
        o.put("on", prefs.getString("abUri", null) != null);
        o.put("where", prefs.getString("abWhere", ""));
        o.put("name", prefs.getString("abName", ""));
        o.put("last", prefs.getLong("abLast", 0));
        o.put("error", prefs.getString("abErr", ""));
        return o.toString();
      } catch (Exception e) { return "{}"; }
    }

    @JavascriptInterface public void print() {
      runOnUiThread(() -> {
        PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
        pm.print("Calm Log summary", web.createPrintDocumentAdapter("Calm Log summary"), new PrintAttributes.Builder().build());
      });
    }
  }
}
