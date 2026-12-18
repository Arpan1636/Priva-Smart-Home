#include <WiFi.h>
#include <WebServer.h>
#include <ESPmDNS.h>
#include <Preferences.h>
Preferences prefs;
WebServer server(80);
String token;
void setup(){
 Serial.begin(115200);
 prefs.begin("priva",false);
 String ssid=prefs.getString("ssid"), pass=prefs.getString("pass");
 token=prefs.getString("token");
 if(!ssid.length() || token.length()<16){
 Serial.println("Provision via serial: SSID, password, then a unique token of at least 16 characters, each on its own line.");
 while(!Serial.available()) delay(20);
 ssid=Serial.readStringUntil('\n'); ssid.trim();
 while(!Serial.available()) delay(20);
 pass=Serial.readStringUntil('\n'); pass.trim();
 while(!Serial.available()) delay(20);
 token=Serial.readStringUntil('\n'); token.trim();
 if(!ssid.length() || token.length()<16){ ESP.restart(); }
 prefs.putString("ssid",ssid); prefs.putString("pass",pass); prefs.putString("token",token);
 }
 WiFi.mode(WIFI_STA); WiFi.setAutoReconnect(true); WiFi.begin(ssid.c_str(),pass.c_str());
 while(WiFi.status()!=WL_CONNECTED){delay(500);}
 Serial.println(WiFi.localIP());
 MDNS.begin("priva-hub"); MDNS.addService("http","tcp",80);
 server.on("/api/v1/info",HTTP_GET,[](){
 server.send(200,"application/json","{\"name\":\"PRIVA HOME\",\"protocol\":1,\"stage\":\"hub-bootstrap\"}");
 });
 server.begin();
}
void loop(){server.handleClient();delay(2);}
