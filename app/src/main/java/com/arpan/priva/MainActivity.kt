
package com.arpan.priva

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.webkit.WebView
import android.webkit.WebViewClient

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val webView = WebView(this)
        webView.setBackgroundColor(Color.BLACK)
        webView.webViewClient = WebViewClient()
        webView.settings.javaScriptEnabled = true

        setContentView(webView)

        webView.loadDataWithBaseURL(
            null,
            """
            <!DOCTYPE html>
            <html>
            <head>
                <meta name="viewport"
                      content="width=device-width, initial-scale=1">
                <style>
                    body {
                        background: #08090d;
                        color: white;
                        font-family: sans-serif;
                        text-align: center;
                        padding: 25px;
                    }
                    .card {
                        background: #191b23;
                        border: 1px solid #393b45;
                        border-radius: 22px;
                        padding: 25px;
                        margin-top: 25px;
                    }
                    h1 { color: #ffffff; }
                    p { color: #aaaaaa; }
                    button {
                        background: #ffffff;
                        color: #111111;
                        border: none;
                        border-radius: 15px;
                        padding: 15px 25px;
                        font-size: 16px;
                        margin: 8px;
                    }
                </style>
            </head>
            <body>
                <h1>PRIVA AI</h1>
                <p>Your Personal Smart Home Assistant</p>

                <div class="card">
                    <h2>Smart Home</h2>
                    <p>Relay controls coming soon</p>
                    <button disabled>Relay ON</button>
                    <button disabled>Relay OFF</button>
                </div>

                <div class="card">
                    <h2>Voice Assistant</h2>
                    <p>Voice integration coming soon</p>
                </div>

                <p>Designed by Arpan Bariya</p>
            </body>
            </html>
            """.trimIndent(),
            "text/html",
            "UTF-8",
            null
        )
    }
}
