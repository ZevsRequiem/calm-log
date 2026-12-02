package com.calmlog.app;

import android.app.Activity;
import android.content.ContentValues;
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
  private static final int PICK = 1;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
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
    if (req == PICK && fileCb != null) {
      Uri u = (res == RESULT_OK && data != null) ? data.getData() : null;
      fileCb.onReceiveValue(u != null ? new Uri[]{u} : null);
      fileCb = null;
    }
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

    @JavascriptInterface public void print() {
      runOnUiThread(() -> {
        PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
        pm.print("Calm Log summary", web.createPrintDocumentAdapter("Calm Log summary"), new PrintAttributes.Builder().build());
      });
    }
  }
}
