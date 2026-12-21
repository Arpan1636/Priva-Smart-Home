#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <PubSubClient.h>
#include <time.h>
#include <esp_now.h>
#include <esp_arduino_version.h>
#include <WebServer.h>
#include <ESPmDNS.h>
#include <Preferences.h>
Preferences prefs;
WebServer server(80);
String token;
struct Node { String id; unsigned long seen; bool state; bool pending; bool desired; unsigned long queued; uint8_t mac[6]; bool dynamic; uint8_t board; };
Node nodes[96];
struct DynamicPin {String node; uint8_t gpio; bool enabled; bool state; unsigned long seen;};
DynamicPin reports[96]; int reportCount=0;
int count=0;
int findNode(const String &id){ for(int i=0;i<count;i++) if(nodes[i].id==id) return i; return -1; }
bool authorized(){ if(server.header("Authorization")==("Bearer "+token)) return true; server.send(401,"application/json","{\"error\":\"unauthorized\"}"); return false; }
void reportNode(bool registration){
 if(!authorized()) return;
 String id=server.arg("id"), state=server.arg("state");
 if(!id.length() || id.length()>32 || (state!="0" && state!="1")){server.send(400);return;}
 for(unsigned i=0;i<id.length();i++) if(!isAlphaNumeric(id[i]) && id[i]!='-'){server.send(400);return;}
 int n=findNode(id);
 if(n<0){if(!registration){server.send(404);return;} if(count>=96){server.send(503);return;} n=count++;nodes[n].id=id;}
 if(registration || millis()-nodes[n].seen>=30000UL) nodes[n].pending=false;
 nodes[n].seen=millis();nodes[n].state=state=="1";
 if(nodes[n].pending && (millis()-nodes[n].queued>=10000UL || nodes[n].state==nodes[n].desired)) nodes[n].pending=false;
 server.send(200,"text/plain",nodes[n].pending?(nodes[n].desired?"ON":"OFF"):"NONE");
}

struct Packet { uint32_t magic; uint8_t type,state,output,reserved; uint32_t seq; };
const uint32_t MAGIC=0x50524956;
uint32_t configSeq=0;
struct Event { Packet p; uint8_t mac[6]; };
QueueHandle_t events;
#if ESP_ARDUINO_VERSION_MAJOR >= 3
void rx(const esp_now_recv_info_t *info,const uint8_t *data,int len){
 const uint8_t *mac=info->src_addr;
#else
void rx(const uint8_t *mac,const uint8_t *data,int len){
#endif
 if(len!=sizeof(Packet))return;
 Event e;memcpy(&e.p,data,len);memcpy(e.mac,mac,6);
 if(e.p.magic==MAGIC && (e.p.type==1 || (e.p.type==4 && e.p.output<5) || (e.p.type==6 && (e.p.reserved==1 || e.p.reserved==2)) || (e.p.type==8 && e.p.reserved<=1 && e.p.output<=33)) && e.p.state<=1)xQueueSend(events,&e,0);
}
void processRadio(){
 Event e;
 while(xQueueReceive(events,&e,0)==pdTRUE){
 char id[32];snprintf(id,sizeof(id),"relay-%02x%02x%02x%02x%02x%02x",e.mac[0],e.mac[1],e.mac[2],e.mac[3],e.mac[4],e.mac[5]);
 if(e.p.type==4 && e.p.output>0){size_t l=strlen(id);snprintf(id+l,sizeof(id)-l,"-%u",e.p.output+1);}
 if(e.p.type==8){
 int base=findNode(id);if(base<0 || !nodes[base].dynamic)continue;
 int k=0;while(k<reportCount && (reports[k].node!=id || reports[k].gpio!=e.p.output))k++;
 if(k==reportCount){if(reportCount>=96)continue;reportCount++;}
 reports[k]={String(id),e.p.output,e.p.reserved==1,e.p.state==1,millis()};
 String channel=String(id)+"-g"+String(e.p.output);
 int c=findNode(channel);
 if(c<0 && e.p.reserved){if(count>=96)continue;c=count++;nodes[c].id=channel;memcpy(nodes[c].mac,e.mac,6);}
 if(c>=0){nodes[c].seen=e.p.reserved?millis():millis()-30000UL;nodes[c].state=e.p.state; if(!e.p.reserved || nodes[c].state==nodes[c].desired || millis()-nodes[c].queued>=10000UL)nodes[c].pending=false;
 if(nodes[c].pending){Packet cmd={MAGIC,5,(uint8_t)nodes[c].desired,e.p.output,0,e.p.seq};esp_now_send(e.mac,(uint8_t*)&cmd,sizeof(cmd));}}
 Packet ack={MAGIC,2,0,0,0,e.p.seq};esp_now_send(e.mac,(uint8_t*)&ack,sizeof(ack));continue;
 }
 int n=findNode(id);
 if(n<0){if(count>=96)continue;n=count++;nodes[n].id=id;memcpy(nodes[n].mac,e.mac,6);}
 if(!esp_now_is_peer_exist(e.mac)){esp_now_peer_info_t peer={};memcpy(peer.peer_addr,e.mac,6);peer.channel=0;peer.encrypt=false;if(esp_now_add_peer(&peer)!=ESP_OK)continue;}
 if(millis()-nodes[n].seen>=30000UL)nodes[n].pending=false;
 if(e.p.type==6){nodes[n].dynamic=true;nodes[n].board=e.p.reserved;nodes[n].seen=millis();Packet ack={MAGIC,2,0,0,0,e.p.seq};esp_now_send(e.mac,(uint8_t*)&ack,sizeof(ack));continue;}
 nodes[n].seen=millis();nodes[n].state=e.p.state;
 if(nodes[n].pending && (millis()-nodes[n].queued>=10000UL || nodes[n].state==nodes[n].desired))nodes[n].pending=false;
 Packet reply={MAGIC,2,0,0,0,e.p.seq};esp_now_send(e.mac,(uint8_t*)&reply,sizeof(reply));
 if(nodes[n].pending){reply.type=e.p.type==4?5:3;reply.output=e.p.type==4?e.p.output:0;reply.state=nodes[n].desired;esp_now_send(e.mac,(uint8_t*)&reply,sizeof(reply));}
 }
}

static const char* cloudHost="bf86cbfc.ala.asia-southeast1.emqxsl.com";
static const char cloudCA[]=R"PEM(-----BEGIN CERTIFICATE-----
MIIDjjCCAnagAwIBAgIQAzrx5qcRqaC7KGSxHQn65TANBgkqhkiG9w0BAQsFADBh
MQswCQYDVQQGEwJVUzEVMBMGA1UEChMMRGlnaUNlcnQgSW5jMRkwFwYDVQQLExB3
d3cuZGlnaWNlcnQuY29tMSAwHgYDVQQDExdEaWdpQ2VydCBHbG9iYWwgUm9vdCBH
MjAeFw0xMzA4MDExMjAwMDBaFw0zODAxMTUxMjAwMDBaMGExCzAJBgNVBAYTAlVT
MRUwEwYDVQQKEwxEaWdpQ2VydCBJbmMxGTAXBgNVBAsTEHd3dy5kaWdpY2VydC5j
b20xIDAeBgNVBAMTF0RpZ2lDZXJ0IEdsb2JhbCBSb290IEcyMIIBIjANBgkqhkiG
9w0BAQEFAAOCAQ8AMIIBCgKCAQEAuzfNNNx7a8myaJCtSnX/RrohCgiN9RlUyfuI
2/Ou8jqJkTx65qsGGmvPrC3oXgkkRLpimn7Wo6h+4FR1IAWsULecYxpsMNzaHxmx
1x7e/dfgy5SDN67sH0NO3Xss0r0upS/kqbitOtSZpLYl6ZtrAGCSYP9PIUkY92eQ
q2EGnI/yuum06ZIya7XzV+hdG82MHauVBJVJ8zUtluNJbd134/tJS7SsVQepj5Wz
tCO7TG1F8PapspUwtP1MVYwnSlcUfIKdzXOS0xZKBgyMUNGPHgm+F6HmIcr9g+UQ
vIOlCsRnKPZzFBQ9RnbDhxSJITRNrw9FDKZJobq7nMWxM4MphQIDAQABo0IwQDAP
BgNVHRMBAf8EBTADAQH/MA4GA1UdDwEB/wQEAwIBhjAdBgNVHQ4EFgQUTiJUIBiV
5uNu5g/6+rkS7QYXjzkwDQYJKoZIhvcNAQELBQADggEBAGBnKJRvDkhj6zHd6mcY
1Yl9PMWLSn/pvtsrF9+wX3N3KjITOYFnQoQj8kVnNeyIv/iPsGEMNKSuIEyExtv4
NeF22d+mQrvHRAiGfzZ0JFrabA0UWTW98kndth/Jsw1HKj2ZL7tcu7XUIOGZX1NG
Fdtom/DzMNU+MeKNhJ7jitralj41E6Vf8PlwUHBHQRFXGU7Aj64GxJUTFy8bJZ91
8rGOmaFvE7FBcf6IKshPECBV1/MUReXgRPTqh5Uykw7+U0b6LJ3/iyK5S9kJRaTe
pLiaWN0bfVKfjllDiIGknibVb63dDcY3fe0Dkhvld1927jyNxF1WW6LZZm6zNTfl
MrY=
-----END CERTIFICATE-----
)PEM";
WiFiClientSecure cloudTLS;
PubSubClient mqtt(cloudTLS);
String cloudBase, cloudPass;
unsigned long cloudRetry=0, cloudReport=0;

void cloudCommand(char* topic, byte* payload, unsigned int len){
 String prefix=cloudBase+"/control/";
 String t(topic); if(!t.startsWith(prefix)||len!=1||(payload[0]!='0'&&payload[0]!='1'))return;
 String id=t.substring(prefix.length());int i=findNode(id);
 if(i<0||nodes[i].dynamic||millis()-nodes[i].seen>=30000UL)return;
 for(int k=0;k<reportCount;k++)if(id==reports[k].node+"-g"+String(reports[k].gpio)&&!reports[k].enabled)return;
 nodes[i].desired=payload[0]=='1';nodes[i].queued=millis();nodes[i].pending=nodes[i].state!=nodes[i].desired;
}
void cloudStates(){
 for(int i=0;i<count;i++){
 if(nodes[i].dynamic)continue;
 bool online=millis()-nodes[i].seen<30000UL;
 for(int k=0;k<reportCount;k++)if(nodes[i].id==reports[k].node+"-g"+String(reports[k].gpio)&&!reports[k].enabled)online=false;
 String topic=cloudBase+"/state/"+nodes[i].id;
 mqtt.publish(topic.c_str(),online?(nodes[i].state?"1":"0"):"offline",true);
 }
}

void cloudSetup(){
 cloudPass=prefs.getString("mqttpass");
 cloudBase="priva/"+WiFi.macAddress();cloudBase.replace(":","");
 cloudTLS.setCACert(cloudCA);cloudTLS.setHandshakeTimeout(3);
 mqtt.setCallback(cloudCommand);mqtt.setServer(cloudHost,8883);mqtt.setSocketTimeout(3);mqtt.setBufferSize(512);
 configTime(0,0,"pool.ntp.org","time.google.com");
}
void printHubDiagnostics(){
 Serial.println("\n--- PRIVA HUB ---");
 String mac=WiFi.macAddress();mac.replace(":","");
 Serial.print("Hub MAC: ");Serial.println(mac);
 Serial.print("WiFi IP: ");Serial.println(WiFi.localIP());
 Serial.print("WiFi connected: ");Serial.println(WiFi.status()==WL_CONNECTED?"YES":"NO");
 Serial.print("MQTT broker: ");Serial.println(cloudHost);
 Serial.println("MQTT port: 8883");
 Serial.println("MQTT username: priva_hub");
 Serial.print("MQTT Client ID: ");Serial.println(cloudBase);
 Serial.print("MQTT password configured: ");Serial.println(cloudPass.length()?"YES":"NO");
 Serial.print("Clock synchronized: ");Serial.println(time(nullptr)>=1700000000?"YES":"NO");
 Serial.print("MQTT status: ");Serial.println(mqtt.connected()?"CONNECTED":"DISCONNECTED");
 Serial.print("MQTT state code: ");Serial.println(mqtt.state());
}
void diagnosticsTick(){
 static unsigned long last=0;
 static bool previous=false;
 bool connected=mqtt.connected();
 if(connected!=previous || millis()-last>=15000UL){
  previous=connected;last=millis();printHubDiagnostics();
 }
}
void cloudTick(){
 if(!cloudPass.length() || WiFi.status()!=WL_CONNECTED || time(nullptr)<1700000000) return;
 if(!mqtt.connected()){
  if(millis()-cloudRetry<15000UL)return;
  cloudRetry=millis();
  if(!mqtt.connect(cloudBase.c_str(),"priva_hub",cloudPass.c_str(),(cloudBase+"/availability").c_str(),1,true,"offline"))return;
  mqtt.subscribe((cloudBase+"/control/+").c_str(),0);
  mqtt.publish((cloudBase+"/availability").c_str(),"online",true);
 }
 mqtt.loop();
 if(millis()-cloudReport>=15000UL){
  cloudReport=millis();cloudStates();
  mqtt.publish((cloudBase+"/availability").c_str(),"online",true);
 }
}

unsigned long restartAt=0;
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
 unsigned long start=millis();while(WiFi.status()!=WL_CONNECTED && millis()-start<20000){delay(500);}
 if(WiFi.status()!=WL_CONNECTED){WiFi.mode(WIFI_AP_STA);WiFi.softAP("PRIVA-Recovery",token.substring(0,16).c_str());Serial.println(WiFi.softAPIP());}
 Serial.println(WiFi.localIP());
 MDNS.begin("priva-hub"); MDNS.addService("http","tcp",80);
 server.on("/api/v1/info",HTTP_GET,[](){
 server.send(200,"application/json","{\"name\":\"PRIVA HOME\",\"protocol\":1,\"stage\":\"hub-bootstrap\"}");
 });
 const char* headers[]={"Authorization"}; server.collectHeaders(headers,1);
 
 
 // Dynamic relay configuration transport, protocol 2.
 // A configuration is queued only for a discovered protocol-2 node.
 server.on("/api/v2/relay/config",HTTP_POST,[](){
 if(!authorized())return;
 String id=server.arg("id"),pinText=server.arg("gpio"),enable=server.arg("enabled");
 int i=findNode(id);
 if(i<0){server.send(404,"application/json","{\"error\":\"unknown node\"}");return;}
 if(!nodes[i].dynamic || millis()-nodes[i].seen>=30000UL){server.send(409,"application/json","{\"error\":\"dynamic node unavailable\"}");return;}
 if(!pinText.length() || pinText.length()>2 || (enable!="0" && enable!="1")){server.send(400);return;}
 for(unsigned j=0;j<pinText.length();j++)if(!isDigit(pinText[j])){server.send(400);return;}
 int pin=pinText.toInt();
 const uint8_t c3[]={3,4,5,6,7,10},dev[]={13,14,18,19,21,22,23,25,26,27,32,33};
 const uint8_t *allowed=nodes[i].board==1?c3:dev;
 size_t len=nodes[i].board==1?sizeof(c3):sizeof(dev);
 bool valid=false;for(size_t j=0;j<len;j++)if(allowed[j]==pin)valid=true;
 if(!valid){server.send(400,"application/json","{\"error\":\"GPIO not allowed\"}");return;}
 Packet p={MAGIC,7,(uint8_t)(enable=="1"),(uint8_t)pin,0,++configSeq};
 if(esp_now_send(nodes[i].mac,(uint8_t*)&p,sizeof(p))!=ESP_OK){server.send(503);return;}
 server.send(202,"application/json","{\"accepted\":true,\"confirmed\":false}");
 });
 server.on("/api/v2/relay/status",HTTP_GET,[](){
 if(!authorized())return;
 String out="[";for(int i=0;i<reportCount;i++){if(i)out+=",";out+="{\"id\":\""+reports[i].node+"\",\"gpio\":"+String(reports[i].gpio)+",\"enabled\":"+(reports[i].enabled?"true":"false")+",\"state\":"+(reports[i].state?"true":"false")+",\"online\":"+(millis()-reports[i].seen<10000UL?"true":"false")+"}";}out+="]";server.send(200,"application/json",out);
 });
 server.on("/api/v1/devices",HTTP_GET,[](){
 if(!authorized()) return;
 String out="[";
 bool first=true;for(int i=0;i<count;i++){if(nodes[i].dynamic)continue;bool disabled=false;for(int k=0;k<reportCount;k++)if(nodes[i].id==reports[k].node+"-g"+String(reports[k].gpio)&&!reports[k].enabled)disabled=true;if(disabled)continue;if(!first)out+=",";first=false;out+="{\"id\":\""+nodes[i].id+"\",\"online\":";out+=(millis()-nodes[i].seen<30000UL?"true":"false");out+=",\"state\":";out+=(nodes[i].state?"true":"false");out+=",\"pending\":";out+=(nodes[i].pending && millis()-nodes[i].queued<10000UL?"true":"false");out+="}";}
 out+="]";server.send(200,"application/json",out);
 });
 server.on("/api/v1/control",HTTP_POST,[](){
 if(!authorized())return;
 int i=findNode(server.arg("id"));String state=server.arg("state");
 if(state!="0" && state!="1"){server.send(400);return;}
 if(i<0 || nodes[i].dynamic){server.send(404);return;}
 if(millis()-nodes[i].seen>=30000UL){server.send(409,"text/plain","offline");return;}
 nodes[i].desired=state=="1";nodes[i].queued=millis();nodes[i].pending=nodes[i].state!=nodes[i].desired;
 server.send(202,"text/plain","accepted; check reported state");
 });
 server.on("/api/v1/wifi",HTTP_POST,[](){
 if(!authorized())return;
 String ssid=server.arg("ssid"),pass=server.arg("pass");
 if(!ssid.length()||ssid.length()>32||pass.length()>63||(pass.length()>0&&pass.length()<8)){server.send(400);return;}
 prefs.putString("ssid",ssid);prefs.putString("pass",pass);
 server.send(202,"application/json","{\"accepted\":true}");restartAt=millis()+1500;
 });
 events=xQueueCreate(32,sizeof(Event));
 if(events && esp_now_init()==ESP_OK)esp_now_register_recv_cb(rx);
 cloudSetup();
 printHubDiagnostics();
 Serial.println("USB setup: SETMQTT <password> (newline)");
 server.on("/api/v2/cloud",HTTP_GET,[](){if(!authorized())return;server.send(200,"text/plain",cloudBase);});
 server.on("/api/v2/cloud",HTTP_POST,[](){
 if(!authorized())return;
 String p=server.arg("password");
 if(p.length()<12||p.length()>128){server.send(400);return;}
 prefs.putString("mqttpass",p);
 server.send(202,"text/plain","saved; restarting");restartAt=millis()+1500;
 });
 server.begin();
}
void mqttSerialProvision(){
 static String line;
 static bool overflow=false;
 while(Serial.available()){
  char ch=(char)Serial.read();
  if(ch=='\r')continue;
  if(ch=='\n'){
   if(!overflow && line.startsWith("SETMQTT ")){
    String p=line.substring(8);
    if(p.length()<12 || p.length()>128)Serial.println("MQTT password must be 12-128 characters.");
    else if(prefs.putString("mqttpass",p)==p.length()){
     Serial.println("MQTT password saved. Restarting.");
     restartAt=millis()+1500;
    }else Serial.println("MQTT password save failed.");
   }else if(line.length() || overflow)Serial.println("Use SETMQTT followed by a space and your MQTT password.");
   line="";overflow=false;
  }else if(!overflow){
   if(line.length()<136)line+=ch;
   else{line="";overflow=true;}
  }
 }
}
void loop(){mqttSerialProvision();server.handleClient();if(events)processRadio();cloudTick();diagnosticsTick();if(restartAt && (int32_t)(millis()-restartAt)>=0)ESP.restart();delay(2);}
