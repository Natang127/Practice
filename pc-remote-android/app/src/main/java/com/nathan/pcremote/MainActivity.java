package com.nathan.pcremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceError;
import android.widget.EditText;

public class MainActivity extends Activity {
    private WebView web;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("pcremote", MODE_PRIVATE);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) {
                    v.loadData("<body style='background:#111;color:#eee;font-family:sans-serif;padding:20px'>"
                        + "<h2>Can't reach your PC</h2><p>Is START_REMOTE.bat running and are you on the same Wi-Fi (or Tailscale)?</p>"
                        + "<p>Press Back to reconnect or change the address.</p></body>",
                        "text/html", "utf-8");
                }
            }
        });
        setContentView(web);
        String url = prefs.getString("url", "");
        if (url.isEmpty()) askAddress(); else web.loadUrl(url);
    }

    private void askAddress() {
        final EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        String cur = prefs.getString("url", "");
        in.setText(cur.isEmpty() ? "http://192.168.1.:8765" : cur);
        in.setSelection(in.getText().length());
        new AlertDialog.Builder(this)
            .setTitle("PC address")
            .setMessage("Type the address START_REMOTE.bat shows on your PC")
            .setView(in)
            .setCancelable(false)
            .setPositiveButton("Connect", (d, w) -> {
                String u = in.getText().toString().trim();
                if (!u.startsWith("http")) u = "http://" + u;
                prefs.edit().putString("url", u).apply();
                web.loadUrl(u);
            })
            .show();
    }

    @Override
    public void onBackPressed() {
        new AlertDialog.Builder(this)
            .setItems(new String[]{"Reconnect", "Change PC address", "Exit"}, (d, i) -> {
                if (i == 0) web.reload();
                else if (i == 1) askAddress();
                else finish();
            })
            .show();
    }
}
