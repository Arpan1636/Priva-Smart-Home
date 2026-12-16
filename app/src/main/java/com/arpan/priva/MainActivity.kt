package com.arpan.priva

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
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
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private var speech: TextToSpeech? = null
    private val aiStore by lazy { getSharedPreferences("priva_ai_local", MODE_PRIVATE) }
    private fun apiKeys(): JSONArray = try { JSONArray(aiStore.getString("gemini_keys", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
    private fun performAI(question: String) {
        Thread {
            val keys = apiKeys()
            if (keys.length() == 0) { sendJs("renderAI('Add a Gemini API key in Settings first.')"); return@Thread }
            val start = aiStore.getInt("next_key", 0) % keys.length()
            var answer = "AI request failed. Check API key, model, internet, or quota."
            for (n in 0 until keys.length()) {
                val index = (start + n) % keys.length()
                val cfg = keys.optJSONObject(index) ?: continue
                val model = cfg.optString("model", "gemini-2.5-flash")
                val apiKey = cfg.optString("key", "")
                var connection: HttpURLConnection? = null
                try {
                    if (!model.matches(Regex("[A-Za-z0-9._-]{3,100}")) || apiKey.isBlank()) continue
                    connection = URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent").openConnection() as HttpURLConnection
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 12000
                    connection.readTimeout = 25000
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setRequestProperty("x-goog-api-key", apiKey)
                    val inputText = JSONObject().put("text", "You are Priva, a mature caring personal AI assistant. Reply concisely in the language of this message. Do not claim you switched any appliance unless explicitly confirmed by the local hub. User: " + question.take(1200))
                    val content = JSONObject().put("parts", JSONArray().put(inputText))
                    val body = JSONObject().put("contents", JSONArray().put(content)).toString()
                    connection.outputStream.bufferedWriter().use { it.write(body) }
                    val code = connection.responseCode
                    if (code in 200..299) {
                        val raw = connection.inputStream.bufferedReader().use { it.readText() }
                        val parts = JSONObject(raw).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                        val response = (0 until parts.length()).joinToString("\n") { parts.optJSONObject(it)?.optString("text", "") ?: "" }.trim()
                        if (response.isNotEmpty()) {
                            answer = response.take(3500)
                            aiStore.edit().putInt("next_key", (index + 1) % keys.length()).apply()
                            break
                        }
                    } else {
                        answer = "Gemini HTTP " + code + ". Check key, quota and model ID."
                    }
                } catch (_: Exception) {
                    answer = "Gemini connection failed. Check internet and API configuration."
                } finally { connection?.disconnect() }
            }
            sendJs("renderAI(" + JSONObject.quote(answer) + ")")
        }.start()
    }
    private var recognizer: SpeechRecognizer? = null
    private var pageView: WebView? = null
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
    inner class VoiceBridge {
        @JavascriptInterface fun geminiAdd(key: String, model: String): String {
            if (key.trim().length < 12) return "Enter a valid API key."
            if (!model.matches(Regex("[A-Za-z0-9._-]{3,100}"))) return "Invalid model ID."
            val a = apiKeys()
            if (a.length() >= 12) return "Maximum 12 keys."
            a.put(JSONObject().put("key", key.trim()).put("model", model))
            aiStore.edit().putString("gemini_keys", a.toString()).apply()
            return "Saved " + a.length() + " Gemini key(s) on this device."
        }
        @JavascriptInterface fun geminiCount(): Int = apiKeys().length()
        @JavascriptInterface fun geminiClear(): String {
            aiStore.edit().remove("gemini_keys").remove("next_key").apply()
            return "All Gemini keys cleared."
        }
        @JavascriptInterface fun askAI(question: String) { if (question.isNotBlank()) performAI(question) }
        @JavascriptInterface fun listen(lang: String) { runOnUiThread { startListening(lang) } }
        @JavascriptInterface fun relay(host: String, enabled: Boolean): String {
            val parts = host.split(".")
            if (parts.size != 4 || parts.any { part -> part.toIntOrNull()?.let { n -> n in 0..255 } != true }) return "Invalid hub IP"
            return try {
                val c = URL("http://" + host + "/api/relay?id=1&state=" + (if (enabled) "1" else "0")).openConnection() as HttpURLConnection
                c.connectTimeout = 2500; c.readTimeout = 2500
                val code = c.responseCode
                val answer = if (code == 200) "Command sent; relay not yet confirmed" else "Hub HTTP " + code
                c.disconnect(); answer
            } catch (e: Exception) { "Hub unreachable" }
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
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = request?.url?.host != "priva.local"
        }
        view.addJavascriptInterface(VoiceBridge(), "PrivaVoice")
        view.webChromeClient = WebChromeClient()
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.cacheMode = WebSettings.LOAD_DEFAULT
        setContentView(view)
        fun imageData(name: String): String = "data:image/webp;base64," + Base64.encodeToString(assets.open(name).use { it.readBytes() }, Base64.NO_WRAP)
        val html = PAGE.replace("__HOME_AVATAR__", imageData("avatar_home.webp"))
            .replace("__THINKING_AVATAR__", imageData("avatar_thinking.webp"))
            .replace("__LISTENING_AVATAR__", imageData("avatar_listening.webp"))
        view.loadDataWithBaseURL("https://priva.local/", html, "text/html", "UTF-8", null)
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
@keyframes float{50%{transform:translateY(-9px);filter:drop-shadow(0 6px 9px #99999944)}}
h1{font-size:25px;margin:8px 0}p{color:var(--muted);line-height:1.5}.card{background:linear-gradient(145deg,#202020,#101010);border:1px solid var(--line);border-radius:23px;padding:20px;margin:15px 0;box-shadow:0 14px 35px #0003}
h2{font-size:17px;margin:0 0 12px}.row{display:flex;justify-content:space-between;align-items:center;gap:12px}.muted{color:var(--muted);font-size:13px}
button,input{font:inherit}button{border:1px solid #555;background:#242424;color:white;padding:12px 15px;border-radius:13px;cursor:pointer}button.primary{background:white;color:#111827;font-weight:700;border:0}button:disabled{opacity:.45}input{width:100%;background:#111;border:1px solid #555;color:white;border-radius:12px;padding:13px;margin:10px 0}
.tabs{position:fixed;bottom:0;left:0;right:0;background:#0a0a0aed;border-top:1px solid #333;display:flex;justify-content:center;gap:10px;padding:12px 10px 18px}.tabs button{font-size:13px;flex:1;max-width:160px}
.page{display:none}.page.active{display:block}.foot{text-align:right;font-size:11px;color:#828b9b;margin-top:24px}
</style></head><body><main>
<div class="top"><div class="brand">PRIVA <span style="color:#d0d0d0">AI</span></div><span class="pill">● Local-first</span></div>
<section id="home" class="page active"><div class="hero"><div class="avatar" role="img" aria-label="Priva original avatar with glasses"><img id="priva-avatar" src="__HOME_AVATAR__" alt="Priva original avatar" style="width:100%;height:100%;object-fit:contain;filter:drop-shadow(0 16px 20px #5555)"></div><h1>Hello, I'm Priva</h1><p>Your personal smart home assistant</p><div class="voicewave">▂▅▃▆▂▇▃▅▂</div><p id="voice-state">Ready to speak</p></div>
<div class="card"><div class="row"><h2>Smart Home</h2><span class="muted">Not connected</span></div><p>Connect to PRIVA-HUB Wi-Fi and set hub IP to 192.168.4.1 in Settings. Relay 1 commands work locally without an AI API.</p><button onclick="sendRelay(true)">Relay ON</button> <button onclick="sendRelay(false)">Relay OFF</button><p id="relay-message" class="muted" aria-live="polite"></p></div>
<div class="card"><h2>Chat</h2><div id="chatlog" style="max-height:230px;overflow:auto;white-space:pre-wrap;color:#ddd;padding:8px">Priva: Hello! Local relay commands are available. AI provider chat is not configured.</div><input id="chatinput" maxlength="500" placeholder="Ask Priva or type relay on/off"><button onclick="chatSend()">Send</button></div><div class="card"><h2>Voice Assistant</h2><p>Try Priva's offline-capable Android text-to-speech preview. Available voices depend on your phone; Microphone speech recognition supports simple relay commands. AI chat requires a configured provider.</p><label for="voice-lang">Language</label><select id="voice-lang" style="background:#242424;color:white;padding:12px;border-radius:12px"><option value="hi-IN">Hindi</option><option value="gu-IN">Gujarati</option><option value="en-IN">English</option></select> <button class="primary" onclick="speakPriva()">Hear Priva</button> <button onclick="listenPriva()">🎙 Listen</button><p id="heard" class="muted"></p></div></section>
<section id="rooms" class="page"><h1>Rooms & Devices</h1><div class="card"><h2>Offline rooms</h2><p>Save room names locally. Relay switching remains disabled until an ESP32 hub is connected.</p><input id="roomname" maxlength="32" placeholder="Room name"><button onclick="addRoom()">Add room</button><p id="roommsg" class="muted"></p><div id="roomlist"></div></div><div class="card"><h2>ESP32 Hub</h2><p>Local hub control uses ESP32-S3 HTTP and ESP-NOW relay nodes. Commands are not delivery-confirmed. Do not use for safety-critical loads.</p></div></section>
<section id="settings" class="page"><h1>Settings</h1><div class="card"><h2>Hub connection</h2><p>Set your local ESP32-S3 hub address. Default is 192.168.4.1 on PRIVA-HUB Wi-Fi.</p><label for="hub">Hub IP address</label><input id="hub" inputmode="decimal" placeholder="192.168.4.1"><button class="primary" onclick="saveHub()">Save address</button><p id="saved" class="muted" aria-live="polite"></p></div><div class="card"><h2>Gemini API Manager</h2><p>Enter multiple Gemini API keys for automatic rotation when a request fails or succeeds. Keys are stored locally on this phone. Use only keys you own; they are not protected by a server.</p><input id="gemini-model" placeholder="Model ID e.g. gemini-2.5-flash" value="gemini-2.5-flash"><input id="gemini-key" type="password" autocomplete="off" placeholder="Gemini API key"><button onclick="addGemini()">Add Key</button> <button onclick="clearGemini()">Clear Keys</button><p id="key-status" class="muted"></p></div><div class="card"><h2>Original Avatars</h2><p>Home: Thumbs-up. Listening: Victory sign. Thinking: Finger to cheek. No circular crop.</p></div></section>
<div class="foot">Designed by Arpan Bariya</div></main>
<nav class="tabs"><button onclick="tab('home')">Home</button><button onclick="tab('rooms')">Rooms</button><button onclick="tab('settings')">Settings</button></nav>
<script>
function chatSend(){const input=document.getElementById('chatinput'),log=document.getElementById('chatlog');const t=input.value.trim();if(!t)return;input.value='';log.textContent+='\nYou: '+t;const x=t.toLowerCase();setPose('thinking');if(/(बंद|ऑफ|off)/.test(x)&&/(relay|रिले|light|लाइट)/.test(x)){sendRelay(false);log.textContent+='\nPriva: Sending OFF to local hub (not yet acknowledged).'}else if(/(चालू|ऑन|on)/.test(x)&&/(relay|रिले|light|लाइट)/.test(x)){sendRelay(true);log.textContent+='\nPriva: Sending ON to local hub (not yet acknowledged).'}else{log.textContent+='\nPriva: Thinking...'; if(window.PrivaVoice)PrivaVoice.askAI(t);else renderAI('AI connection unavailable.')}log.scrollTop=log.scrollHeight}
const poses={home:'__HOME_AVATAR__',thinking:'__THINKING_AVATAR__',listening:'__LISTENING_AVATAR__'};
function setPose(state){const a=document.getElementById('priva-avatar');a.src=poses[state]||poses.home}
function addGemini(){const key=document.getElementById('gemini-key'),model=document.getElementById('gemini-model').value.trim(),status=document.getElementById('key-status');status.textContent=PrivaVoice.geminiAdd(key.value,model);key.value=''}
function clearGemini(){document.getElementById('key-status').textContent=PrivaVoice.geminiClear()}
function renderAI(answer){const log=document.getElementById('chatlog');log.textContent+='\nPriva: '+answer;log.scrollTop=log.scrollHeight;setPose('home');document.getElementById('voice-state').textContent='Speaking';if(window.PrivaVoice)PrivaVoice.speak(answer,document.getElementById('voice-lang').value);}
function voiceEvent(state){setPose(state==='Listening'?'listening':state==='Thinking'?'thinking':'home');document.getElementById('voice-state').textContent=state;document.body.classList.toggle('speaking',state==='Listening')}
function listenPriva(){voiceEvent('Starting microphone...');if(window.PrivaVoice)PrivaVoice.listen(document.getElementById('voice-lang').value)}
function heardText(t){setPose('thinking');document.getElementById('heard').textContent='You said: '+t;voiceEvent('Thinking');const x=t.toLowerCase();if(/(बंद|ऑफ|off)/.test(x))sendRelay(false);else if(/(चालू|ऑन|on)/.test(x))sendRelay(true)}
function sendRelay(on){setPose('thinking');const host=localStorage.getItem('priva_hub_ip');const msg=document.getElementById('relay-message');if(!host){msg.textContent='Set hub IP in Settings first';return}msg.textContent='Sending...';setTimeout(()=>{msg.textContent=PrivaVoice.relay(host,on);setPose('home')},30)}
function speakPriva(){const lang=document.getElementById('voice-lang').value;const lines={'hi-IN':'नमस्ते, मैं प्रिवा हूँ। मैं आपकी मदद के लिए यहाँ हूँ।','gu-IN':'નમસ્તે, હું પ્રિવા છું. હું તમારી મદદ માટે અહીં છું.','en-IN':'Hello, I am Priva. I am here to help you.'};setPose('home');document.getElementById('voice-state').textContent='Speaking preview';document.body.classList.add('speaking');document.body.style.background='radial-gradient(circle at 50% 28%,#292929,#070707 65%)';if(window.PrivaVoice){PrivaVoice.speak(lines[lang],lang)}else{document.getElementById('voice-state').textContent='Voice unavailable'}setTimeout(()=>{document.body.classList.remove('speaking');document.getElementById('voice-state').textContent='Ready to speak';setPose('home')},4500)}
function tab(id){document.querySelectorAll('.page').forEach(p=>p.classList.toggle('active',p.id===id));window.scrollTo(0,0)}
function saveHub(){const x=document.getElementById('hub').value.trim();const parts=x.split('.');if(parts.length!==4||parts.some(p=>!/^[0-9]{1,3}$/.test(p)||Number(p)>255)){document.getElementById('saved').textContent='Enter a valid IPv4 address';return}localStorage.setItem('priva_hub_ip',x);document.getElementById('saved').textContent='Saved on this phone: '+x}
document.getElementById('hub').value=localStorage.getItem('priva_hub_ip')||'192.168.4.1';
function getRooms(){try{const a=JSON.parse(localStorage.getItem('priva_rooms')||'[]');return Array.isArray(a)?a.filter(x=>typeof x==='string').slice(0,20):[]}catch(e){return []}}
function renderRooms(){const el=document.getElementById('roomlist');el.textContent='';const rooms=getRooms();if(!rooms.length){el.textContent='No rooms added yet';return}rooms.forEach((name,i)=>{const row=document.createElement('div');row.className='card';const label=document.createElement('strong');label.textContent=name;const btn=document.createElement('button');btn.textContent='Remove';btn.onclick=()=>{const a=getRooms();a.splice(i,1);localStorage.setItem('priva_rooms',JSON.stringify(a));renderRooms()};row.append(label,document.createTextNode('  '),btn);el.appendChild(row)})}
function addRoom(){const input=document.getElementById('roomname');const name=input.value.trim();const msg=document.getElementById('roommsg');const a=getRooms();if(!name){msg.textContent='Enter a room name';return}if(a.length>=20){msg.textContent='Maximum 20 rooms';return}if(a.some(x=>x.toLowerCase()===name.toLowerCase())){msg.textContent='Room already exists';return}a.push(name);localStorage.setItem('priva_rooms',JSON.stringify(a));input.value='';msg.textContent='Room saved offline';renderRooms()}
renderRooms();
</script></body></html>
        """.trimIndent()
    }
}
