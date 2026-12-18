#include <WiFi.h>
#include <Preferences.h>
#include <HTTPClient.h>
#include <ESPmDNS.h>
String token, hub, nodeId;
bool registered=false;
unsigned long lastReport=0;
String readLine(){while(!Serial.available())delay(20);String v=Serial.readStringUntil('\n');v.trim();return v;}

Preferences prefs;
int pin=-1;
bool activeLow=true;
void setup(){
 Serial.begin(115200);
 prefs.begin("priva-node",false);
 String ssid=prefs.getString("ssid"),pass=prefs.getString("pass");
 pin=prefs.getInt("gpio",-1);
 activeLow=prefs.getBool("low",true);
 if(pin<0 || !ssid.length()){
 Serial.println("Enter SSID, password, safe output GPIO, active-low (1 or 0), each on its own line.");
 while(!Serial.available()) delay(20);
 ssid=Serial.readStringUntil('\n'); ssid.trim();
 while(!Serial.available()) delay(20);
 pass=Serial.readStringUntil('\n'); pass.trim();
 while(!Serial.available()) delay(20);
 String p=Serial.readStringUntil('\n'); p.trim();
 while(!Serial.available()) delay(20);
 String a=Serial.readStringUntil('\n'); a.trim();
 if(!p.length() || p.length()>2 || (a!="0" && a!="1")) return;
 for(unsigned i=0;i<p.length();i++) if(!isDigit(p[i])) return;
 pin=p.toInt(); activeLow=a=="1";
 if(!GPIO_IS_VALID_OUTPUT_GPIO(pin)){pin=-1;return;}
 prefs.putString("ssid",ssid);prefs.putString("pass",pass);
 prefs.putInt("gpio",pin);prefs.putBool("low",activeLow);
 }
 if(!GPIO_IS_VALID_OUTPUT_GPIO(pin)){pin=-1;return;}
 digitalWrite(pin,activeLow?HIGH:LOW);
 pinMode(pin,OUTPUT);
 digitalWrite(pin,activeLow?HIGH:LOW);
 token=prefs.getString("token"); hub=prefs.getString("hub");
 if(token.length()<16){Serial.println("Enter hub token (at least 16 characters):");token=readLine();if(token.length()<16){ESP.restart();}prefs.putString("token",token);}
 if(!hub.length()){Serial.println("Enter hub IP or auto:");hub=readLine();if(!hub.length())hub="auto";prefs.putString("hub",hub);}
 nodeId=String("relay-")+String((uint32_t)(ESP.getEfuseMac()>>32),HEX)+String((uint32_t)ESP.getEfuseMac(),HEX);
 WiFi.mode(WIFI_STA);WiFi.setAutoReconnect(true);WiFi.begin(ssid.c_str(),pass.c_str());
}
void loop(){
 if(pin<0 || !GPIO_IS_VALID_OUTPUT_GPIO(pin)){delay(100);return;}
 if(WiFi.status()!=WL_CONNECTED){registered=false;delay(100);return;}
 if(lastReport && millis()-lastReport<1000UL){delay(50);return;}
 lastReport=millis();
 String address=hub;
 if(hub=="auto"){
 static bool mdns=false;
 if(!mdns)mdns=MDNS.begin(nodeId.c_str());
 if(!mdns)return;
 IPAddress ip=MDNS.queryHost("priva-hub");
 if(ip==IPAddress(0,0,0,0)){registered=false;return;}
 address=ip.toString();
 }
 WiFiClient client;HTTPClient http;
 String url="http://"+address+"/api/v1/nodes/"+(registered?"heartbeat":"register");
 if(!http.begin(client,url)){registered=false;return;}
 http.setTimeout(2000);
 http.addHeader("Authorization","Bearer "+token);
 http.addHeader("Content-Type","application/x-www-form-urlencoded");
 bool state=digitalRead(pin)==(activeLow?LOW:HIGH);
 int code=http.POST("id="+nodeId+"&state="+(state?"1":"0"));
 String command=code==200?http.getString():String("");
 http.end();
 registered=code==200;
 if(registered && (command=="ON" || command=="OFF")){
 bool desired=command=="ON";
 digitalWrite(pin,(desired!=activeLow)?HIGH:LOW);
 lastReport=0;
 }
}
