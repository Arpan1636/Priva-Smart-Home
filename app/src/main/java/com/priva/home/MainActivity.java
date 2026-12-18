package com.priva.home;
import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.os.Build;
import android.view.WindowInsets;
public class MainActivity extends Activity {
 @Override public void onCreate(Bundle state) {
 super.onCreate(state);
 WebView web = new WebView(this);
 web.setBackgroundColor(0xff101012);
 web.getSettings().setJavaScriptEnabled(true);
 web.getSettings().setDomStorageEnabled(true);
 web.setWebViewClient(new WebViewClient());
 setContentView(web);
 web.loadUrl("file:///android_asset/index.html");
 }
}