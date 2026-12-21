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
 hubWeb=web;
 web.setBackgroundColor(0xff101012);
 web.getSettings().setJavaScriptEnabled(true);
 web.getSettings().setDomStorageEnabled(true);
 web.setWebViewClient(new WebViewClient(){
 @Override public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request){return true;}
 });
 web.addJavascriptInterface(new HubBridge(), "PrivaHub");
 // Keep the existing navigation-bar layout; protect only the top edge.
 final int baseTop = web.getPaddingTop();
 web.setOnApplyWindowInsetsListener((view, insets) -> {
     int top = insets.getInsets(WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top;
     int[] location = new int[2];
     view.getLocationInWindow(location);
     int padding = baseTop + Math.max(0, top - location[1]);
     view.setPadding(view.getPaddingLeft(), padding, view.getPaddingRight(), view.getPaddingBottom());
     return insets;
 });
 setContentView(web);
 web.requestApplyInsets();
 web.loadUrl("file:///android_asset/index.html");
 }
 private WebView hubWeb;
 private final RemoteHub remote=RemoteService.remote;
 private String remoteId="", remoteUser="", remotePassword="", remoteHost="", remoteToken="";
 private long remoteRetry=0;
 private android.content.SharedPreferences remotePrefs(){return getSharedPreferences("remote_secure",MODE_PRIVATE);}
 private javax.crypto.SecretKey remoteKey() throws Exception {
 java.security.KeyStore ks=java.security.KeyStore.getInstance("AndroidKeyStore");ks.load(null);
 if(!ks.containsAlias("priva_mqtt")){javax.crypto.KeyGenerator g=javax.crypto.KeyGenerator.getInstance("AES","AndroidKeyStore");g.init(new android.security.keystore.KeyGenParameterSpec.Builder("priva_mqtt",3).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());g.generateKey();}
 return (javax.crypto.SecretKey)ks.getKey("priva_mqtt",null);
 }
 private void saveRemote() throws Exception {
 org.json.JSONObject j=new org.json.JSONObject().put("host",remoteHost).put("token",remoteToken).put("id",remoteId).put("user",remoteUser).put("pass",remotePassword);
 javax.crypto.Cipher c=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");c.init(javax.crypto.Cipher.ENCRYPT_MODE,remoteKey());
 remotePrefs().edit().putString("iv",android.util.Base64.encodeToString(c.getIV(),2)).putString("data",android.util.Base64.encodeToString(c.doFinal(j.toString().getBytes("UTF-8")),2)).apply();
 }
 private void restoreRemote(String host,String token){
 if(!remoteId.isEmpty())return;
 try{String data=remotePrefs().getString("data","");if(data.isEmpty())return;
 javax.crypto.Cipher c=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");c.init(javax.crypto.Cipher.DECRYPT_MODE,remoteKey(),new javax.crypto.spec.GCMParameterSpec(128,android.util.Base64.decode(remotePrefs().getString("iv",""),2)));
 org.json.JSONObject j=new org.json.JSONObject(new String(c.doFinal(android.util.Base64.decode(data,2)),"UTF-8"));
 if(!token.equals(j.getString("token"))||!host.equals(j.getString("host")))return;
 remoteHost=host;remoteToken=token;remoteId=j.getString("id");remoteUser=j.getString("user");remotePassword=j.getString("pass");
 synchronized(remote){RemoteService.user=remoteUser;RemoteService.pass=remotePassword;RemoteService.id=remoteId;}
 runOnUiThread(()->{try{startForegroundService(new android.content.Intent(this,RemoteService.class));}catch(Exception e){android.util.Log.w("PrivaRemote","Service restore failed",e);}});
 }catch(Exception e){android.util.Log.w("PrivaRemote","Settings restore failed",e);}
 }
 private boolean remoteRoute=false;
 private final java.util.concurrent.ExecutorService hubExecutor=java.util.concurrent.Executors.newSingleThreadExecutor();
 @Override protected void onDestroy(){hubExecutor.shutdown();super.onDestroy();}
 public class HubBridge {
 private void reply(String key,String value){runOnUiThread(()->{if(!isDestroyed())hubWeb.evaluateJavascript("window.hubReply("+org.json.JSONObject.quote(key)+","+org.json.JSONObject.quote(value)+")",null);});}
 @android.webkit.JavascriptInterface public void requestAsync(String key,String host,String token,String id,String state){hubExecutor.execute(()->reply(key,routedRequest(host,token,id,state)));}
 @android.webkit.JavascriptInterface public void wifiAsync(String key,String host,String token,String ssid,String pass){hubExecutor.execute(()->reply(key,wifi(host,token,ssid,pass)));}
 @android.webkit.JavascriptInterface public void relayAsync(String key,String host,String token,String id,String gpio,String enabled){
 hubExecutor.execute(()->reply(key,relay(host,token,id,gpio,enabled)));
 }
 @android.webkit.JavascriptInterface public void cloudAsync(String key,String host,String token,String hubId,String username,String password){
 hubExecutor.execute(()->{try{
 if(token.length()<16||!hubId.matches("[A-Fa-f0-9]{12}")||username.isEmpty()||password.isEmpty())throw new Exception("Invalid cloud settings");
 synchronized(remote){RemoteService.id="";remote.close();}remoteHost=host;remoteToken=token;remoteId=hubId;remoteUser=username;remotePassword=password;remoteRetry=0;remoteRoute=false;
 remoteRetry=android.os.SystemClock.elapsedRealtime();
 remote.connect(remoteId,remoteUser,remotePassword);
 saveRemote();
 synchronized(remote){RemoteService.user=remoteUser;RemoteService.pass=remotePassword;RemoteService.id=remoteId;}
 runOnUiThread(()->{try{startForegroundService(new android.content.Intent(MainActivity.this,RemoteService.class));}catch(Exception e){android.util.Log.w("PrivaRemote","Service start failed",e);}});
 reply(key,"{\"accepted\":true}");
 }catch(Exception e){reply(key,new org.json.JSONObject(java.util.Collections.singletonMap("error",String.valueOf(e.getMessage()))).toString());}});
 }
 @android.webkit.JavascriptInterface public void cloudClearAsync(String key){hubExecutor.execute(()->{remotePrefs().edit().clear().apply();synchronized(remote){RemoteService.id="";RemoteService.user="";RemoteService.pass="";remote.close();}stopService(new android.content.Intent(MainActivity.this,RemoteService.class));remoteId="";remoteUser="";remotePassword="";remoteHost="";remoteToken="";remoteRoute=false;reply(key,"{\"accepted\":true}");});}
 private String routedRequest(String host,String token,String id,String state){
 restoreRemote(host,token);
 boolean configured=!remoteId.isEmpty()&&host.equals(remoteHost)&&token.equals(remoteToken);
 if(!id.isEmpty()){
  if(!remoteRoute||!configured)return request(host,token,id,state);
  try{remote.control(id,state);return "{\"accepted\":true}";}catch(Exception e){return "{\"error\":\"Remote command failed\"}";}
 }
 if(configured&&!remote.connected()){try{long t=android.os.SystemClock.elapsedRealtime();if(remoteRetry==0||t-remoteRetry>=10000){remoteRetry=t;remote.connect(remoteId,remoteUser,remotePassword);}}catch(Exception ignored){}}
 String local=request(host,token,id,state);
 if(local.startsWith("[")){remoteRoute=false;return local;}
 if(!configured){remoteRoute=false;return local;}
 try{
 long now=android.os.SystemClock.elapsedRealtime();
 if(!remote.connected()&&(remoteRetry==0||now-remoteRetry>=15000)){remoteRetry=now;remote.connect(remoteId,remoteUser,remotePassword);}
 if(remote.online()){remoteRoute=true;return remote.snapshot().toString();}
 }catch(Exception e){remoteRoute=false;return new org.json.JSONObject(java.util.Collections.singletonMap("error","MQTT connection failed: "+e.getClass().getSimpleName()+(e instanceof org.eclipse.paho.client.mqttv3.MqttException?" ("+((org.eclipse.paho.client.mqttv3.MqttException)e).getReasonCode()+")":""))).toString();}
 remoteRoute=false;return "{\"error\":\"Waiting for cloud heartbeat\"}";
 }
 private String relay(String host,String token,String id,String gpio,String enabled){
 java.net.HttpURLConnection c=null;
 try{
 if(!host.matches("(?i)(priva-hub\\.local|(?:[0-9]{1,3}\\.){3}[0-9]{1,3})"))throw new Exception("Invalid hub address");
 if(!java.net.InetAddress.getByName(host).isSiteLocalAddress())throw new Exception("Use a private LAN IP");
 boolean write=!id.isEmpty();
 if(write && (!id.matches("relay-[0-9a-f]{12}")||!gpio.matches("[0-9]{1,2}")||!enabled.matches("[01]")))throw new Exception("Invalid relay configuration");
 c=(java.net.HttpURLConnection)new java.net.URL("http://"+host+"/api/v2/relay/"+(write?"config":"status")).openConnection();
 c.setInstanceFollowRedirects(false);c.setConnectTimeout(2500);c.setReadTimeout(2500);c.setRequestProperty("Authorization","Bearer "+token);
 if(write){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");try(java.io.OutputStream o=c.getOutputStream()){o.write(("id="+id+"&gpio="+gpio+"&enabled="+enabled).getBytes("UTF-8"));}}
 int code=c.getResponseCode();if(code!=(write?202:200))throw new Exception("Hub HTTP "+code);
 try(java.io.InputStream in=c.getInputStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){byte[] b=new byte[2048];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>65536)throw new Exception("Response too large");}return out.toString("UTF-8");}
 }catch(Exception e){return new org.json.JSONObject(java.util.Collections.singletonMap("error",String.valueOf(e.getMessage()))).toString();}
 finally{if(c!=null)c.disconnect();}
 }
 @android.webkit.JavascriptInterface public String wifi(String host,String token,String ssid,String pass){
 java.net.HttpURLConnection c=null;
 try{
 if(!host.matches("(?i)(priva-hub\\.local|(?:[0-9]{1,3}\\.){3}[0-9]{1,3})"))throw new Exception("Invalid hub address");
 if(!java.net.InetAddress.getByName(host).isSiteLocalAddress())throw new Exception("Use a private LAN IP");
 c=(java.net.HttpURLConnection)new java.net.URL("http://"+host+"/api/v1/wifi").openConnection();
 c.setInstanceFollowRedirects(false);c.setConnectTimeout(2500);c.setReadTimeout(2500);
 c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Authorization","Bearer "+token);
 c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
 String body="ssid="+java.net.URLEncoder.encode(ssid,"UTF-8")+"&pass="+java.net.URLEncoder.encode(pass,"UTF-8");
 try(java.io.OutputStream o=c.getOutputStream()){o.write(body.getBytes("UTF-8"));}
 if(c.getResponseCode()!=202)throw new Exception("Hub rejected Wi-Fi settings");
 return "{\"accepted\":true}";
 }catch(Exception e){return new org.json.JSONObject(java.util.Collections.singletonMap("error",String.valueOf(e.getMessage()))).toString();}
 finally{if(c!=null)c.disconnect();}
 }

 @android.webkit.JavascriptInterface public String request(String host,String token,String id,String state){
 java.net.HttpURLConnection c=null;
 try {
 if(!host.matches("(?i)(priva-hub\\.local|(?:[0-9]{1,3}\\.){3}[0-9]{1,3})"))throw new Exception("Invalid hub address");
 if(!host.equalsIgnoreCase("priva-hub.local") && !java.net.InetAddress.getByName(host).isSiteLocalAddress())throw new Exception("Use a private LAN IP");
 boolean control=!id.isEmpty();
 c=(java.net.HttpURLConnection)new java.net.URL("http://"+host+(control?"/api/v1/control":"/api/v1/devices")).openConnection();
 c.setInstanceFollowRedirects(false);c.setConnectTimeout(2500);c.setReadTimeout(2500);
 c.setRequestProperty("Authorization","Bearer "+token);
 if(control){if(!id.matches("[A-Za-z0-9-]{1,32}")||!state.matches("[01]"))throw new Exception("Invalid command");
 c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
 try(java.io.OutputStream o=c.getOutputStream()){o.write(("id="+id+"&state="+state).getBytes("UTF-8"));}}
 int code=c.getResponseCode();if(code!=(control?202:200))throw new Exception("Hub HTTP "+code);
 if(control)return "{\"accepted\":true}";
 try(java.io.InputStream in=c.getInputStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){byte[] b=new byte[2048];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>65536)throw new Exception("Response too large");}return out.toString("UTF-8");}
 }catch(Exception e){return new org.json.JSONObject(java.util.Collections.singletonMap("error",String.valueOf(e.getMessage()))).toString();}
 finally{if(c!=null)c.disconnect();}
 }
 }
}
