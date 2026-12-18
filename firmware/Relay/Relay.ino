#include <WiFi.h>
#include <Preferences.h>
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
 WiFi.mode(WIFI_STA);WiFi.setAutoReconnect(true);WiFi.begin(ssid.c_str(),pass.c_str());
}
void loop(){delay(100);}
