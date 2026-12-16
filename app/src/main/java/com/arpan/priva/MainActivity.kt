package com.arpan.priva

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.JavascriptInterface
import java.net.HttpURLConnection
import java.net.URL
import android.speech.tts.TextToSpeech
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import java.util.Locale
import android.util.Base64

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private var speech: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private var pageView: WebView? = null
    private val avatarMoods = setOf("home","listening","thinking","speaking","happy","sad","angry")
    private var pickingMood: String? = null
    private val avatarPickRequest = 2714
    private fun avatarData(mood: String): String {
        if (mood !in avatarMoods) return ""
        val file = java.io.File(filesDir, "priva_avatar_" + mood + ".webp")
        if (!file.exists() || file.length() > 3000000L) return ""
        return try {
            "data:image/webp;base64," + Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        } catch (_: Exception) { "" }
    }
    private fun chooseAvatar(mood: String) {
        if (mood !in avatarMoods) return
        pickingMood = mood
        try {
            val picker = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            startActivityForResult(Intent.createChooser(picker, "Select " + mood + " avatar"), avatarPickRequest)
        } catch (_: Exception) {
            pickingMood = null
            sendJs("avatarMessage('No image picker available')")
        }
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != avatarPickRequest) return
        val mood = pickingMood
        pickingMood = null
        if (resultCode != RESULT_OK || data?.data == null || mood == null || mood !in avatarMoods) return
        try {
            val uri = data.data!!
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("Unsupported image")
            var sample = 1
            while (bounds.outWidth / sample > 900 || bounds.outHeight / sample > 900) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: throw IllegalArgumentException("Image could not be opened")
            val out = ByteArrayOutputStream()
            try {
                if (!bitmap.compress(Bitmap.CompressFormat.WEBP, 88, out))
                    throw IllegalArgumentException("Image conversion failed")
            } finally { bitmap.recycle() }
            val bytes = out.toByteArray()
            if (bytes.isEmpty() || bytes.size > 3000000) throw IllegalArgumentException("Image too large")
            java.io.File(filesDir, "priva_avatar_" + mood + ".webp").writeBytes(bytes)
            val encoded = "data:image/webp;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
            sendJs("avatarChanged(" + org.json.JSONObject.quote(mood) + "," +
                org.json.JSONObject.quote(encoded) + ")")
        } catch (_: Exception) {
            sendJs("avatarMessage('Could not save image. Try a different PNG or JPG.')")
        }
    }
    private fun sendJs(js: String) { runOnUiThread { pageView?.evaluateJavascript(js, null) } }
    private fun startListening(lang: String) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { sendJs("voiceEvent('Speech recognition unavailable')"); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 23); sendJs("voiceEvent('Allow microphone, then tap Listen again')"); return }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { sendJs("voiceEvent('Listening')") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(r: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { sendJs("voiceEvent('Thinking')") }
            override fun onError(e: Int) { sendJs("voiceEvent('Speech error ' + " + e + ")") }
            override fun onResults(b: Bundle?) { val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""; sendJs("heardText(" + org.json.JSONObject.quote(t) + ")") }
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, if(lang in listOf("hi-IN","gu-IN","en-IN")) lang else "hi-IN")
        recognizer?.startListening(i)
    }
    override fun onInit(status: Int) { if (status == TextToSpeech.SUCCESS) speech?.language = Locale.forLanguageTag("hi-IN") }
    private val hubPrefs by lazy { getSharedPreferences("priva_hub_access", MODE_PRIVATE) }
    inner class VoiceBridge {
        @JavascriptInterface fun pickAvatar(mood: String) {
            runOnUiThread { chooseAvatar(mood) }
        }
        @JavascriptInterface fun loadAvatar(mood: String): String = avatarData(mood)
        @JavascriptInterface fun clearAvatar(mood: String): Boolean {
            if (mood !in avatarMoods) return false
            return try {
                val f = java.io.File(filesDir, "priva_avatar_" + mood + ".webp")
                !f.exists() || f.delete()
            } catch (_: Exception) { false }
        }
        @JavascriptInterface fun saveHubToken(token: String): String {
            val t=token.trim()
            if(!t.matches(Regex("[0-9a-fA-F]{32}"))) return "Enter the 32-character Hub Token from Serial Monitor"
            hubPrefs.edit().putString("token",t).apply()
            return "Hub Token saved on this phone"
        }
        private fun authorize(c: HttpURLConnection) {
            c.setRequestProperty("X-Priva-Token",hubPrefs.getString("token","") ?: "")
        }
        @JavascriptInterface fun updateHubAP(host: String, ssid: String, password: String): String {
            if(!validIP(host))return "Invalid Hub IP"
            if(ssid.isBlank()||ssid.length>32||password.length !in 12..63)
                return "SSID required and password must have 12-63 characters"
            return try{
                val c=URL("http://" + host + "/api/wifi").openConnection() as HttpURLConnection
                c.requestMethod="POST"
                c.doOutput=true
                c.connectTimeout=2500
                c.readTimeout=4000
                authorize(c)
                c.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
                val payload="ssid="+java.net.URLEncoder.encode(ssid,"UTF-8")+
                    "&password="+java.net.URLEncoder.encode(password,"UTF-8")
                try{
                    c.outputStream.use{it.write(payload.toByteArray(Charsets.UTF_8))}
                    if(c.responseCode==200) "Hub Wi-Fi saved; reconnect phone after Hub restarts"
                    else "Hub rejected change: HTTP " + c.responseCode
                }finally{c.disconnect()}
            }catch(_:Exception){"Wi-Fi update failed: Hub unreachable"}
        }

        @JavascriptInterface fun listen(lang: String) { runOnUiThread { startListening(lang) } }
        private fun validIP(host: String): Boolean {
            val octets = host.split(".")
            return octets.size == 4 && octets.all { part ->
                part.matches(Regex("[0-9]{1,3}")) &&
                    (part.toIntOrNull()?.let { value -> value in 0..255 } == true)
            }
        }
        @JavascriptInterface fun relay(host: String, node: Int, relayId: Int, enabled: Boolean): String {
            if (!validIP(host)) return "Invalid hub IP"
            if (node !in 1..8) return "Invalid node"
            if (relayId !in 1..4) return "Invalid relay"
            return try {
                val url = URL("http://" + host + "/api/relay?node=" + node +
                    "&id=" + relayId + "&state=" + (if (enabled) "1" else "0"))
                val connection = url.openConnection() as HttpURLConnection
                authorize(connection)
                connection.connectTimeout = 2000
                connection.readTimeout = 4000
                try {
                    val code = connection.responseCode
                    val body = (if (code in 200..299) connection.inputStream
                        else connection.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
                    val result = org.json.JSONObject(body)
                    when {
                        code == 200 && result.optBoolean("confirmed", false) ->
                            "Node " + node + " Relay " + relayId + ": " + (if (enabled) "ON" else "OFF") + " ACK confirmed"
                        else -> "Node " + node + " Relay " + relayId + ": " +
                            result.optString("error", "No acknowledgement from relay")
                    }
                } finally { connection.disconnect() }
            } catch (_: Exception) { "Cannot reach PRIVA-HUB" }
        }
        // Relay commands are executed off the UI thread; the unique request ID
        // allows the exact room control to receive its own acknowledgement.
        @JavascriptInterface fun relayAsync(host: String, node: Int, relayId: Int, enabled: Boolean, requestId: Int) {
            if (requestId < 1) return
            Thread {
                val response = relay(host, node, relayId, enabled)
                sendJs("relayResult(" + requestId + "," +
                    org.json.JSONObject.quote(response) + ")")
            }.start()
        }
        @JavascriptInterface fun nodeStatus(host: String): String {
            if (!validIP(host)) return "Invalid hub IP"
            return try {
                val connection = URL("http://" + host + "/api/status").openConnection() as HttpURLConnection
                authorize(connection)
                connection.connectTimeout = 2000
                connection.readTimeout = 2500
                try {
                    if (connection.responseCode != 200) return "Hub HTTP " + connection.responseCode
                    val json = org.json.JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                    val nodes = json.getJSONArray("nodes")
                    val online = mutableListOf<String>()
                    for (i in 0 until nodes.length()) {
                        val entry = nodes.getJSONObject(i)
                        if (entry.optBoolean("online")) {
                            val state = entry.optInt("state", -1)
                            online.add("#" + entry.optInt("id") + " " +
                                (if (state == 1) "ON" else if (state == 0) "OFF" else "UNKNOWN"))
                        }
                    }
                    if (online.isEmpty()) "Hub connected; no recently acknowledged nodes"
                    else "Hub connected: " + online.joinToString(", ")
                } finally { connection.disconnect() }
            } catch (_: Exception) { "Hub unreachable" }
        }
        @JavascriptInterface fun discoverNodes(host: String): String {
            if (!validIP(host)) return "{\"error\":\"Invalid hub IP\"}"
            return try {
                val connection = URL("http://" + host + "/api/status").openConnection() as HttpURLConnection
                authorize(connection)
                connection.connectTimeout = 1600
                connection.readTimeout = 2200
                try {
                    if (connection.responseCode != 200) "{\"error\":\"Hub unavailable\"}"
                    else connection.inputStream.bufferedReader().use { it.readText().take(5000) }
                } finally { connection.disconnect() }
            } catch (_: Exception) { "{\"error\":\"Hub unreachable\"}" }
        }
        // Poll the hub off the WebView/UI thread. A failed request is a status,
        // never a reason to block buttons or freeze the screen.
        @JavascriptInterface fun pollHub(host: String) {
            Thread {
                var result = "{\"error\":\"Hub unreachable\"}"
                if (validIP(host)) {
                    try {
                        val connection = URL("http://" + host + "/api/status")
                            .openConnection() as HttpURLConnection
                        authorize(connection)
                        connection.connectTimeout = 1800
                        connection.readTimeout = 2200
                        try {
                            result = if (connection.responseCode == 200)
                                connection.inputStream.bufferedReader().use {
                                    it.readText().take(7000)
                                }
                            else "{\"error\":\"Hub HTTP " + connection.responseCode + "\"}"
                        } finally { connection.disconnect() }
                    } catch (_: Exception) { /* remain offline */ }
                } else result = "{\"error\":\"Invalid Hub IP\"}"
                sendJs("applyHubSnapshot(" + org.json.JSONObject.quote(result) + ")")
            }.start()
        }
        @JavascriptInterface fun speak(message: String, lang: String) {
            runOnUiThread {
                val t = speech ?: return@runOnUiThread
                val tag = if (lang in listOf("hi-IN", "gu-IN", "en-IN")) lang else "hi-IN"
                t.language = Locale.forLanguageTag(tag)
                t.setSpeechRate(0.9f)
                t.setPitch(0.92f)
                t.speak(message.take(500), TextToSpeech.QUEUE_FLUSH, null, "priva-voice")
            }
        }
    }
    override fun onDestroy() { recognizer?.destroy(); speech?.stop(); speech?.shutdown(); super.onDestroy() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speech = TextToSpeech(this, this)
        val view = WebView(this)
        pageView = view
        view.setBackgroundColor(Color.rgb(7, 7, 7))
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return request?.url?.host != "priva.local"
            }
        }
        view.addJavascriptInterface(VoiceBridge(), "PrivaVoice")
        view.webChromeClient = WebChromeClient()
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.settings.setSupportMultipleWindows(false)
        view.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.cacheMode = WebSettings.LOAD_DEFAULT
        setContentView(view)
        view.loadDataWithBaseURL("https://priva.local/", PAGE, "text/html", "UTF-8", null)
    }

    companion object {
        private val PAGE = """
<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<style>
:root{color-scheme:dark;--bg:#070707;--panel:#171717;--line:#383838;--txt:#f6f7fb;--muted:#a2a9b8}
*{box-sizing:border-box}body{margin:0;background:radial-gradient(circle at 50% -12%,#202020 0,transparent 46%),var(--bg);color:var(--txt);font:15px system-ui,sans-serif}
main{max-width:520px;margin:auto;padding:28px 18px 110px}.top{display:flex;justify-content:space-between;align-items:center}.brand{font-size:24px;font-weight:800;letter-spacing:3px}.pill{border:1px solid var(--line);border-radius:40px;padding:8px 12px;color:var(--muted);font-size:12px}
.hero{text-align:center;padding:28px 8px 20px}.avatar{height:285px;width:285px;margin:0 auto 20px;border-radius:0;background:transparent;border:0;overflow:visible;animation:float 4s ease-in-out infinite}.avatar img{width:100%;height:100%;object-fit:contain;filter:drop-shadow(0 15px 22px #77777744)}body{transition:background .6s ease}.voicewave{letter-spacing:5px;color:#d0d0d0;margin:15px auto;font-size:22px}.speaking .voicewave{animation:float 1.2s ease-in-out infinite}
@keyframes float{50%{transform:translateY(-9px);filter:drop-shadow(0 6px 9px #729ad355)}}
h1{font-size:25px;margin:8px 0}p{color:var(--muted);line-height:1.5}.card{background:linear-gradient(145deg,#202020,#101010);border:1px solid var(--line);border-radius:23px;padding:20px;margin:15px 0;box-shadow:0 14px 35px #0003}
h2{font-size:17px;margin:0 0 12px}.row{display:flex;justify-content:space-between;align-items:center;gap:12px}.muted{color:var(--muted);font-size:13px}
button,input{font:inherit}button{border:1px solid #555;background:#242424;color:white;padding:12px 15px;border-radius:13px;cursor:pointer}button.primary{background:white;color:#111827;font-weight:700;border:0}button:disabled{opacity:.45}input{width:100%;background:#111;border:1px solid #555;color:white;border-radius:12px;padding:13px;margin:10px 0}
.tabs{position:fixed;bottom:0;left:0;right:0;background:#0a0a0aed;border-top:1px solid #333;display:flex;justify-content:center;gap:10px;padding:12px 10px 18px}.tabs button{font-size:13px;flex:1;max-width:160px}
.page{display:none}.page.active{display:block}.foot{text-align:right;font-size:11px;color:#828b9b;margin-top:24px}
</style></head><body><main>
<div class="top"><div class="brand">PRIVA <span style="color:#d0d0d0">SMART HOME</span></div><span class="pill">● Local-first</span></div>
<section id="home" class="page active"><div class="hero"><div class="avatar" role="img" aria-label="Priva customizable mood avatar"><img id="priva-avatar" alt="Custom Priva mood avatar" style="display:none;width:100%;height:100%;object-fit:contain;filter:drop-shadow(0 16px 20px #5555)"><div id="avatar-placeholder" style="display:grid;place-items:center;height:100%;border:1px dashed #555;border-radius:28px;color:#aaa;font-size:14px">Add Avatar in Settings</div></div><h1>Priva Smart Home</h1><p>Local-first home control dashboard</p><div class="voicewave">▂▅▃▆▂▇▃▅▂</div><p id="voice-state">Ready to speak</p></div>
<div class="card"><div class="row"><h2>Smart Home</h2><span id="hub-connection" class="muted">Checking connection</span></div><p>Connect to PRIVA-HUB Wi-Fi and set hub IP to 192.168.4.1 in Settings. Relay 1 commands are local and do not need an AI API. ACK confirms the C3 GPIO command, not actual mains power.</p><label for="relay-node">Node</label><select id="relay-node" style="background:#242424;color:white;padding:10px;border-radius:12px"><option value="1">Node 1</option><option value="2">Node 2</option><option value="3">Node 3</option><option value="4">Node 4</option><option value="5">Node 5</option><option value="6">Node 6</option><option value="7">Node 7</option><option value="8">Node 8</option></select> <label for="relay-id">Relay</label><select id="relay-id" style="background:#242424;color:white;padding:10px;border-radius:12px"><option value="1">Relay 1</option><option value="2">Relay 2</option><option value="3">Relay 3</option><option value="4">Relay 4</option></select> <button onclick="sendRelay(true)">Relay ON</button> <button onclick="sendRelay(false)">Relay OFF</button> <button onclick="refreshNodes()">Check nodes</button><p id="node-status" class="muted"></p><p id="relay-message" class="muted" aria-live="polite"></p></div>
<div class="card"><h2>Local Commands</h2><div id="chatlog" style="max-height:230px;overflow:auto;white-space:pre-wrap;color:#ddd;padding:8px">Say or type: Bedroom Light ON. First name your room and switches in Rooms.</div><input id="chatinput" maxlength="500" placeholder="Bedroom Light ON / Hall Fan OFF"><button onclick="chatSend()">Send</button></div><div class="card"><h2>Voice Relay Control</h2><p>Try Priva's offline-capable Android text-to-speech preview. Available voices depend on your phone; Microphone speech recognition can use your saved Room and Switch names. No AI API is required.</p><label for="voice-lang">Language</label><select id="voice-lang" style="background:#242424;color:white;padding:12px;border-radius:12px"><option value="hi-IN">Hindi</option><option value="gu-IN">Gujarati</option><option value="en-IN">English</option></select> <button class="primary" onclick="speakPriva()">Hear Priva</button> <button onclick="listenPriva()">🎙 Listen</button><p id="heard" class="muted"></p></div></section>
<section id="rooms" class="page"><h1>Rooms & Devices</h1><div class="card"><h2>Room and Node Setup</h2><p>Give each room a name and assign ESP32-C3 Node 1–8. Room names and mappings stay on this phone. Each node can control up to four relays. Configure relay pins in ESP32 firmware.</p><input id="roomname" maxlength="32" placeholder="Room name, e.g. Bedroom"><label for="roomnode">ESP32 Relay Node</label><select id="roomnode" style="background:#242424;color:white;border:1px solid #555;border-radius:12px;padding:12px;margin:10px 0"></select> <button class="primary" onclick="addRoom()">Add Room</button><p id="roommsg" class="muted" aria-live="polite"></p><div id="roomlist"></div></div><div class="card"><h2>ESP32 Hub</h2><p>Use PRIVA-HUB Wi-Fi. Acknowledgements confirm a node processed the GPIO command, not that the electrical appliance changed state. Do not use for safety-critical loads.</p><button onclick="refreshRoomStatus()">Refresh Node Status</button><div id="discovered-nodes"></div><p id="rooms-hub-status" class="muted"></p></div></section>
<section id="settings" class="page"><h1>Settings</h1><div class="card"><h2>Hub connection</h2><p>Set your local ESP32-S3 hub address. Default is 192.168.4.1 on PRIVA-HUB Wi-Fi.</p><label for="hub">Hub IP address</label><input id="hub" inputmode="decimal" placeholder="192.168.4.1"><button class="primary" onclick="saveHub()">Save address</button> <button onclick="checkConnection()">Check Connection</button><p class="muted">Hub Token: read 32 characters from S3 Serial Monitor after flashing. Token is private.</p><input id="hub-token" type="password" maxlength="32" placeholder="Hub Token"><button onclick="saveHubAccess()">Save Token</button><h2>Hub Wi-Fi Configuration</h2><p class="muted">Changes the Hub Wi-Fi name/password only. After saving, the Hub restarts. This does not configure home router Wi-Fi.</p><input id="hub-ap-name" maxlength="32" placeholder="New Hub Wi-Fi Name"><input id="hub-ap-pass" type="password" maxlength="63" placeholder="New Wi-Fi password (12+ characters)"><button onclick="saveHubWifi()">Update Hub Wi-Fi</button><p id="connection-diagnostics" class="muted">Local connection status not checked</p><p id="saved" class="muted" aria-live="polite"></p></div><div class="card"><h2>Avatar Manager · Mood-wise</h2><p>Upload your own image for each mood. Nothing is preloaded. Images are stored privately on this phone and remain after restarting the app.</p><div id="avatar-manager"></div><p id="avatar-manager-message" class="muted" aria-live="polite"></p></div></section>
<div class="foot">Designed by Arpan Bariya</div></main>
<nav class="tabs"><button onclick="tab('home')">Home</button><button onclick="tab('rooms')">Rooms</button><button onclick="tab('settings')">Settings</button></nav>
<script>
function chatSend(){
  const input=document.getElementById('chatinput'),log=document.getElementById('chatlog');
  const text=input.value.trim();if(!text)return;input.value='';
  log.textContent+='\nYou: '+text;
  const result=processHomeCommand(text,false);
  log.textContent+='\nPriva: '+result;log.scrollTop=log.scrollHeight;
}
function normalizeCommand(value){
  return String(value||'').toLocaleLowerCase()
    .replace(/बेडरूम|બેડરૂમ/g,' bedroom ')
    .replace(/हॉल|होल|હોલ/g,' hall ')
    .replace(/किचन|કિચન/g,' kitchen ')
    .replace(/लाइट|लाईट|લાઇટ/g,' light ')
    .replace(/फैन|फेन|पंखा|પંખો|ફેન|પંખા/g,' fan ')
    .replace(/रिले|રિલે/g,' relay ')
    .replace(/[.,!?।،:;]/g,' ').replace(/\s+/g,' ').trim();
}
function hasPhrase(text,name){
  const q=normalizeCommand(name);return q&&(' '+text+' ').includes(' '+q+' ');
}
function commandState(text){
  const x=normalizeCommand(text);
  const off=/(?:^|\s)(?:off|stop|बंद|ऑफ|બંધ|ઓફ|બુઝાવો)(?:\s|$)/.test(x);
  const on=/(?:^|\s)(?:on|start|चालू|ऑन|जलाओ|चला|ચાલુ|ઓન)(?:\s|$)/.test(x);
  if(off===on)return null;
  return on;
}
function sayVoiceAnswer(message){
  const el=document.getElementById('voice-state');if(el)el.textContent=message;
  if(window.PrivaVoice){
    setPose('speaking');
    PrivaVoice.speak(message,document.getElementById('voice-lang').value);
  }
}
function processHomeCommand(text,voice){
  const cmd=normalizeCommand(text),on=commandState(text);
  if(on===null)return 'Say ON or OFF with an exact saved Room and Switch name.';
  const rooms=getRooms();
  if(!rooms.length)return 'First add a room and name its switches in Rooms.';
  const all=/(?:^|\s)(?:all|every|सभी|सारी|सब|બધા|બધી)(?:\s|$)/.test(cmd);
  const matches=[];
  for(const room of rooms){
    if(!all&&!hasPhrase(cmd,room.name))continue;
    for(let relay=1;relay<=4;relay++){
      const name=getSwitchName(room.node,relay);
      if(all&&/^relay [1-4]$/.test(normalizeCommand(name)))continue;
      if(hasPhrase(cmd,name))matches.push({room:room.name,node:room.node,relay,name});
    }
  }
  if(!matches.length)return 'No matching switch. Say the saved Room and Switch names, like Bedroom Light ON.';
  if(!all&&matches.length!==1)return 'More than one switch matched. Please use the exact switch name.';
  if(all&&matches.length>12)return 'Too many matching switches; use a specific room.';
  const label=document.getElementById('relay-message');
  let sent=0;
  matches.forEach(m=>{if(requestRelay(m.node,m.relay,on,label,voice?m.name+' in '+m.room:null))sent++});
  return sent?'Sending '+(on?'ON':'OFF')+' to '+sent+' named switch'+(sent===1?'':'es')+'.':'Command already pending.';
}
const moodNames=['home','listening','thinking','speaking','happy','sad','angry'];
const moodImages={};
let currentMood='home';
function avatarMessage(text){document.getElementById('avatar-manager-message').textContent=text}
function setPose(state){
  const mood=moodNames.includes(state)?state:'home';
  currentMood=mood;
  const selected=moodImages[mood]||moodImages.home||'';
  const img=document.getElementById('priva-avatar');
  const placeholder=document.getElementById('avatar-placeholder');
  if(selected){img.src=selected;img.style.display='block';placeholder.style.display='none'}
  else{img.removeAttribute('src');img.style.display='none';placeholder.style.display='grid'}
}
function avatarChanged(mood,data){
  if(!moodNames.includes(mood)||!data.startsWith('data:image/'))return;
  moodImages[mood]=data;
  avatarMessage(mood+' avatar saved on this phone');
  renderAvatarManager();setPose(currentMood);
}
function removeAvatar(mood){
  if(PrivaVoice.clearAvatar(mood)){
    delete moodImages[mood];avatarMessage(mood+' image removed');
    renderAvatarManager();setPose(currentMood)
  }else avatarMessage('Cannot delete avatar');
}
function renderAvatarManager(){
  const parent=document.getElementById('avatar-manager');parent.textContent='';
  moodNames.forEach(mood=>{
    const card=document.createElement('div');card.className='row';card.style.margin='14px 0';card.style.flexWrap='wrap';
    const name=document.createElement('strong');name.textContent=mood.charAt(0).toUpperCase()+mood.slice(1);
    const preview=document.createElement('img');preview.alt=mood+' avatar preview';
    preview.style.cssText='height:62px;width:62px;object-fit:contain;border-radius:12px;background:#111';
    if(moodImages[mood])preview.src=moodImages[mood];else preview.style.visibility='hidden';
    const choose=document.createElement('button');choose.textContent=moodImages[mood]?'Change':'Add Image';
    choose.onclick=()=>PrivaVoice.pickAvatar(mood);
    const remove=document.createElement('button');remove.textContent='Remove';remove.disabled=!moodImages[mood];
    remove.onclick=()=>removeAvatar(mood);
    const test=document.createElement('button');test.textContent='Preview';test.onclick=()=>setPose(mood);
    card.append(name,preview,choose,remove,test);parent.appendChild(card)
  })
}
function initAvatarManager(){
  moodNames.forEach(mood=>{
    try{const src=PrivaVoice.loadAvatar(mood);if(src)moodImages[mood]=src}catch(e){}
  });
  renderAvatarManager();setPose('home')
}
function voiceEvent(state){setPose(state==='Listening'?'listening':state==='Thinking'?'thinking':'home');document.getElementById('voice-state').textContent=state;document.body.classList.toggle('speaking',state==='Listening')}
function listenPriva(){voiceEvent('Starting microphone...');if(window.PrivaVoice)PrivaVoice.listen(document.getElementById('voice-lang').value)}
function heardText(t){
  document.getElementById('heard').textContent='You said: '+t;
  voiceEvent('Thinking');
  const outcome=processHomeCommand(t,true);
  document.getElementById('heard').textContent='You said: '+t+' · '+outcome;
  if(!outcome.startsWith('Sending'))sayVoiceAnswer(outcome);
}
// Keep one pending command per physical relay to avoid duplicate taps.
let nextRelayRequest=1;
const pendingRelayCommands=new Map();
function requestRelay(node,relay,on,label,voiceName=null){
  if(!window.PrivaVoice){label.textContent='Relay interface unavailable';return false}
  const key=node+':'+relay;
  if([...pendingRelayCommands.values()].some(p=>p.key===key)){
    label.textContent='Node '+node+' Relay '+relay+' command already pending';
    return false;
  }
  const id=nextRelayRequest++;
  pendingRelayCommands.set(id,{key,label,voiceName});
  label.textContent='Sending to Node '+node+', Relay '+relay+'...';
  setPose('thinking');
  const host=localStorage.getItem('priva_hub_ip')||'192.168.4.1';
  PrivaVoice.relayAsync(host,node,relay,on,id);
  return true;
}
function relayResult(id,message){
  const pending=pendingRelayCommands.get(id);
  if(!pending)return;
  pendingRelayCommands.delete(id);
  if(pending.label.isConnected)pending.label.textContent=message;
  if(!pendingRelayCommands.size)setPose(message.includes('ACK confirmed')?'happy':'sad');
  if(pending.voiceName){
    const good=message.includes('ACK confirmed');
    sayVoiceAnswer(good?pending.voiceName+' command confirmed':pending.voiceName+' command failed');
  }
  requestHubPoll();
}
function sendRelay(on){
  const node=Number(document.getElementById('relay-node').value);
  const relay=Number(document.getElementById('relay-id').value);
  requestRelay(node,relay,on,document.getElementById('relay-message'));
}
function refreshNodes(){requestHubPoll()}
function speakPriva(){const lang=document.getElementById('voice-lang').value;const lines={'hi-IN':'नमस्ते, मैं प्रिवा हूँ। मैं आपकी मदद के लिए यहाँ हूँ।','gu-IN':'નમસ્તે, હું પ્રિવા છું. હું તમારી મદદ માટે અહીં છું.','en-IN':'Hello, I am Priva. I am here to help you.'};setPose('speaking');document.getElementById('voice-state').textContent='Speaking preview';document.body.classList.add('speaking');document.body.style.background='radial-gradient(circle at 50% 28%,#292929,#070707 65%)';if(window.PrivaVoice){PrivaVoice.speak(lines[lang],lang)}else{document.getElementById('voice-state').textContent='Voice unavailable'}setTimeout(()=>{document.body.classList.remove('speaking');document.getElementById('voice-state').textContent='Ready to speak';setPose('home')},4500)}
function tab(id){if(id==='home'||id==='settings')checkConnection();if(id==='rooms'){refreshRoomStatus();discoverRoomNodes();refreshLiveRelayStates();}document.querySelectorAll('.page').forEach(p=>p.classList.toggle('active',p.id===id));window.scrollTo(0,0)}
function saveHub(){const x=document.getElementById('hub').value.trim();const parts=x.split('.');if(parts.length!==4||parts.some(p=>!/^[0-9]{1,3}$/.test(p)||Number(p)>255)){document.getElementById('saved').textContent='Enter a valid IPv4 address';return}localStorage.setItem('priva_hub_ip',x);document.getElementById('saved').textContent='Saved on this phone: '+x;checkConnection()}
document.getElementById('hub').value=localStorage.getItem('priva_hub_ip')||'192.168.4.1';
function getRooms(){
  try{
    const stored=JSON.parse(localStorage.getItem('priva_rooms_v2')||'null');
    if(Array.isArray(stored))return stored.filter(x=>x&&typeof x.name==='string'&&Number.isInteger(x.node)&&x.node>=1&&x.node<=8).slice(0,8);
    const legacy=JSON.parse(localStorage.getItem('priva_rooms')||'[]');
    return Array.isArray(legacy)?legacy.filter(x=>typeof x==='string').slice(0,8).map((name,i)=>({name,node:i+1})):[];
  }catch(e){return []}
}
function saveRooms(rooms){localStorage.setItem('priva_rooms_v2',JSON.stringify(rooms))}
function setupRoomNodes(){
  const select=document.getElementById('roomnode');
  for(let n=1;n<=8;n++){const opt=document.createElement('option');opt.value=n;opt.textContent='Node '+n;select.appendChild(opt)}
}
function getSwitchName(node,relay){
  try{return localStorage.getItem('priva_switch_'+node+'_'+relay)||('Relay '+relay)}
  catch(e){return 'Relay '+relay}
}
function saveSwitchName(node,relay,name){localStorage.setItem('priva_switch_'+node+'_'+relay,name)}
function addDiscoveredRoom(node){
  const rooms=getRooms();if(rooms.some(x=>x.node===node)){tab('rooms');return}
  if(rooms.length>=8)return;
  rooms.push({name:'Room '+node,node});saveRooms(rooms);renderRooms()
}
function refreshLiveRelayStates(){requestHubPoll()}
function discoverRoomNodes(){requestHubPoll()}
function requestHubPoll(){
  if(!window.PrivaVoice || hubPollPending)return;
  hubPollPending=true;
  const host=localStorage.getItem('priva_hub_ip')||'192.168.4.1';
  PrivaVoice.pollHub(host);
}
let hubPollPending=false;
function applyHubSnapshot(raw){
  hubPollPending=false;
  let data=null;try{data=JSON.parse(raw)}catch(e){}
  const ok=!!(data&&data.hub===true&&Array.isArray(data.nodes));
  const hub=document.getElementById('hub-connection');
  const diag=document.getElementById('connection-diagnostics');
  if(hub)hub.textContent=ok?'Hub Online':'Hub Offline';
  if(diag)diag.textContent=ok?'Hub connected · automatic updates active':(data&&data.error?data.error:'Hub unreachable — reconnect to its Wi-Fi');
  const nodes=ok?data.nodes:[];
  document.querySelectorAll('[data-online-node]').forEach(label=>{
    const id=Number(label.getAttribute('data-online-node'));
    const n=nodes.find(x=>x.id===id);
    label.textContent='Node '+id+' · '+(n&&n.online?'Online':'Offline');
  });
  document.querySelectorAll('[data-relay-node]').forEach(line=>{
    const id=Number(line.getAttribute('data-relay-node')),r=Number(line.getAttribute('data-relay-id'));
    const node=nodes.find(x=>x.id===id);
    const st=line.querySelector('[data-relay-state]');
    if(!st)return;
    const value=node&&node.online&&Array.isArray(node.relays)?node.relays[r-1]:-1;
    st.textContent=value===1?'ON':value===0?'OFF':'Unknown';
  });
  const parent=document.getElementById('discovered-nodes');
  if(parent && document.getElementById('rooms').classList.contains('active')){
    parent.textContent='';
    const online=nodes.filter(n=>n.online);
    if(!online.length){parent.textContent=ok?'No online nodes detected':'Hub offline';return}
    online.forEach(n=>{
      const card=document.createElement('div');card.className='row';card.style.margin='10px 0';
      const info=document.createElement('span');
      info.textContent='Node '+n.id+' · ONLINE · '+(Array.isArray(n.relays)?n.relays.filter(x=>x!==-1).length:0)+' relay reports';
      const add=document.createElement('button');
      const used=getRooms().some(x=>x.node===n.id);
      add.textContent=used?'Already added':'Add to Rooms';add.disabled=used;
      add.onclick=()=>{addDiscoveredRoom(n.id);requestHubPoll()};
      card.append(info,add);parent.appendChild(card);
    });
  }
}
function renameRoom(index){
  const rooms=getRooms();const room=rooms[index];if(!room)return;
  const newName=window.prompt('New room name',room.name);
  if(newName===null)return;
  const name=newName.trim().slice(0,32);
  if(!name||rooms.some((x,i)=>i!==index&&x.name.toLowerCase()===name.toLowerCase()))return;
  room.name=name;saveRooms(rooms);renderRooms()
}
function saveHubAccess(){
  const entry=document.getElementById('hub-token');
  const result=PrivaVoice.saveHubToken(entry.value);entry.value='';
  document.getElementById('connection-diagnostics').textContent=result;
  checkConnection()
}
function saveHubWifi(){
  const host=localStorage.getItem('priva_hub_ip')||'192.168.4.1';
  const ssid=document.getElementById('hub-ap-name').value.trim();
  const field=document.getElementById('hub-ap-pass'),password=field.value;
  field.value='';
  const info=document.getElementById('connection-diagnostics');
  info.textContent='Saving Hub Wi-Fi...';
  setTimeout(()=>{info.textContent=PrivaVoice.updateHubAP(host,ssid,password)},50)
}
function checkConnection(){requestHubPoll()}
function renderRooms(){
  const el=document.getElementById('roomlist');el.textContent='';
  const rooms=getRooms();if(!rooms.length){el.textContent='No rooms added yet';return}
  rooms.forEach((room,i)=>{
    const card=document.createElement('div');card.className='card';
    const header=document.createElement('div');header.className='row';
    const title=document.createElement('strong');title.textContent=room.name;
    const node=document.createElement('span');node.className='muted';node.setAttribute('data-online-node',room.node);node.textContent='Node '+room.node+' · Checking';
    header.append(title,node);card.appendChild(header);
    const status=document.createElement('p');status.className='muted';status.setAttribute('aria-live','polite');status.textContent='Not checked';
    const switches=document.createElement('div');switches.style.marginTop='12px';
    for(let r=1;r<=4;r++){
      const line=document.createElement('div');line.className='row';line.style.margin='8px 0';line.setAttribute('data-relay-node',room.node);line.setAttribute('data-relay-id',r);
      const name=document.createElement('span');name.textContent=getSwitchName(room.node,r);
      const edit=document.createElement('button');edit.textContent='Rename';edit.style.padding='8px';
      edit.onclick=()=>{
        const field=document.createElement('input');field.maxLength=28;field.value=getSwitchName(room.node,r);
        field.style.width='140px';name.replaceWith(field);field.focus();
        const save=()=>{const value=field.value.trim();if(value)saveSwitchName(room.node,r,value);renderRooms()};
        field.onkeydown=e=>{if(e.key==='Enter')save()};field.onblur=save;
      };
      const on=document.createElement('button');on.textContent='ON';on.onclick=()=>roomRelay(room.node,r,true,status);
      const off=document.createElement('button');off.textContent='OFF';off.onclick=()=>roomRelay(room.node,r,false,status);
      const indicator=document.createElement('small');indicator.className='muted';indicator.textContent='Unknown';indicator.setAttribute('data-relay-state','');
      line.append(name,edit,indicator,on,off);switches.appendChild(line);
    }
    const editRoom=document.createElement('button');editRoom.textContent='Rename Room';
    editRoom.onclick=()=>renameRoom(i);
    const remove=document.createElement('button');remove.textContent='Remove';
    remove.onclick=()=>{const a=getRooms();a.splice(i,1);saveRooms(a);renderRooms()};
    card.append(switches,editRoom,remove,status);el.appendChild(card)
  })
}
function roomRelay(node,relay,enabled,status){
  requestRelay(node,relay,enabled,status);
}
function addRoom(){
  const input=document.getElementById('roomname'),node=Number(document.getElementById('roomnode').value);
  const name=input.value.trim(),msg=document.getElementById('roommsg'),rooms=getRooms();
  if(!name){msg.textContent='Enter a room name';return}
  if(rooms.length>=8){msg.textContent='Maximum 8 nodes in this version';return}
  if(rooms.some(x=>x.name.toLowerCase()===name.toLowerCase())){msg.textContent='Room name already exists';return}
  if(rooms.some(x=>x.node===node)){msg.textContent='Node '+node+' already assigned to another room';return}
  rooms.push({name,node});saveRooms(rooms);input.value='';msg.textContent=name+' mapped to Node '+node;renderRooms()
}
function refreshRoomStatus(){requestHubPoll()}
setupRoomNodes();
renderRooms();
initAvatarManager();
checkConnection();
setInterval(requestHubPoll,6000);
</script></body></html>
        """.trimIndent()
    }
}
