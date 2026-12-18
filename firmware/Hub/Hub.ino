#include <WiFi.h>
#include <WebServer.h>
#include <ESPmDNS.h>
#include <Preferences.h>
Preferences prefs;
WebServer server(80);
String token;
struct Node { String id; unsigned long seen; bool state; bool pending; bool desired; unsigned long queued; };
Node nodes[32];
int count=0;
int findNode(const String &id){ for(int i=0;i<count;i++) if(nodes[i].id==id) return i; return -1; }
bool authorized(){ if(server.header("Authorization")==("Bearer "+token)) return true; server.send(401,"application/json","{\"error\":\"unauthorized\"}"); return false; }
void reportNode(bool registration){
 if(!authorized()) return;
 String id=server.arg("id"), state=server.arg("state");
 if(!id.length() || id.length()>32 || (state!="0" && state!="1")){server.send(400);return;}
 for(unsigned i=0;i<id.length();i++) if(!isAlphaNumeric(id[i]) && id[i]!='-'){server.send(400);return;}
 int n=findNode(id);
 if(n<0){if(!registration){server.send(404);return;} if(count>=32){server.send(503);return;} n=count++;nodes[n].id=id;}
 if(registration || millis()-nodes[n].seen>=30000UL) nodes[n].pending=false;
 nodes[n].seen=millis();nodes[n].state=state=="1";
 if(nodes[n].pending && (millis()-nodes[n].queued>=10000UL || nodes[n].state==nodes[n].desired)) nodes[n].pending=false;
 server.send(200,"text/plain",nodes[n].pending?(nodes[n].desired?"ON":"OFF"):"NONE");
}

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
 const char* headers[]={"Authorization"}; server.collectHeaders(headers,1);
 server.on("/api/v1/nodes/register",HTTP_POST,[](){reportNode(true);});
 server.on("/api/v1/nodes/heartbeat",HTTP_POST,[](){reportNode(false);});
 server.on("/api/v1/devices",HTTP_GET,[](){
 if(!authorized()) return;
 String out="[";
 for(int i=0;i<count;i++){if(i)out+=",";out+="{\"id\":\""+nodes[i].id+"\",\"online\":";out+=(millis()-nodes[i].seen<30000UL?"true":"false");out+=",\"state\":";out+=(nodes[i].state?"true":"false");out+=",\"pending\":";out+=(nodes[i].pending && millis()-nodes[i].queued<10000UL?"true":"false");out+="}";}
 out+="]";server.send(200,"application/json",out);
 });
 server.on("/api/v1/control",HTTP_POST,[](){
 if(!authorized())return;
 int i=findNode(server.arg("id"));String state=server.arg("state");
 if(state!="0" && state!="1"){server.send(400);return;}
 if(i<0){server.send(404);return;}
 if(millis()-nodes[i].seen>=30000UL){server.send(409,"text/plain","offline");return;}
 nodes[i].desired=state=="1";nodes[i].queued=millis();nodes[i].pending=nodes[i].state!=nodes[i].desired;
 server.send(202,"text/plain","accepted; check reported state");
 });
 server.begin();
}
void loop(){server.handleClient();delay(2);}
