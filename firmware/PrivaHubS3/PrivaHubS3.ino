#include <WiFi.h>
#include <WebServer.h>
#include <esp_now.h>
#include <esp_wifi.h>
#include <Preferences.h>
#include <esp_system.h>

static const int CHANNEL = 6;
static const int MAX_NODES = 8;
static const int MAX_RELAYS = 4;
static const uint8_t broadcastMac[6] = {255,255,255,255,255,255};
WebServer server(80);
Preferences config;
String hubToken, apName, apPassword;
unsigned long rebootAt = 0;
String generateToken(){
  char value[33];
  snprintf(value,sizeof(value),"%08lx%08lx%08lx%08lx",
    (unsigned long)esp_random(),(unsigned long)esp_random(),
    (unsigned long)esp_random(),(unsigned long)esp_random());
  return String(value);
}
bool requireAuth(){
  String token=server.header("X-Priva-Token");
  uint8_t diff=token.length()==hubToken.length()?0:1;
  if(token.length()==hubToken.length())
    for(size_t i=0;i<hubToken.length();i++) diff|=token[i]^hubToken[i];
  if(diff==0)return true;
  server.send(401,"application/json","{\"error\":\"Invalid Hub Token\"}");
  return false;
}
void setAccessPoint(){
  if(!requireAuth())return;
  String name=server.arg("ssid"),password=server.arg("password");
  if(name.length()<1||name.length()>32||password.length()<12||password.length()>63){
    server.send(400,"application/json","{\"error\":\"SSID 1-32 chars, password 12-63 chars\"}");
    return;
  }
  config.putString("ssid",name);config.putString("pass",password);
  server.send(200,"application/json","{\"saved\":true,\"restart\":true}");
  rebootAt=millis()+1500;
}

// Same packet format on ESP32-S3 hub and ESP32-C3 nodes.
struct __attribute__((packed)) Packet {
  uint8_t kind;   // 1=command, 2=ack, 3=heartbeat
  uint8_t node;   // 1..8
  uint8_t relay;  // 1..4
  uint8_t state;  // 0=off, 1=on
  uint32_t seq;
};
volatile uint32_t lastAckSeq = 0;
volatile uint8_t lastAckNode = 0, lastAckRelay = 0, lastAckState = 0;
uint32_t nextSequence = 1;
volatile unsigned long seenAt[MAX_NODES + 1] = {};
volatile int knownState[MAX_NODES + 1][MAX_RELAYS + 1];

void onPacket(const esp_now_recv_info_t *info, const uint8_t *data, int len) {
  if (len != (int)sizeof(Packet) || !info) return;
  Packet msg;
  memcpy(&msg, data, sizeof(msg));
  if ((msg.kind != 2 && msg.kind != 3) || msg.node < 1 || msg.node > MAX_NODES || msg.relay < 1 || msg.relay > MAX_RELAYS || msg.state > 1) return;
  // Track heartbeat or acknowledgement even if no button has been pressed.
  seenAt[msg.node] = millis();
  knownState[msg.node][msg.relay] = msg.state;
  if (msg.kind != 2) return;
  // Callback runs on the Wi-Fi task: keep it short.
  lastAckNode = msg.node;
  lastAckRelay = msg.relay;
  lastAckState = msg.state;
  lastAckSeq = msg.seq; // write this last
}

void status() {
  if(!requireAuth())return;
  String out = "{\"hub\":true,\"nodes\":[";
  for (int n=1; n<=MAX_NODES; n++) {
    if (n>1) out += ",";
    bool online = seenAt[n] != 0 && millis() - seenAt[n] < 20000UL;
    out += "{\"id\":" + String(n) + ",\"online\":" + String(online ? "true" : "false");
    out += ",\"state\":" + String(knownState[n][1]);
    out += ",\"relays\":[";
    for (int r=1; r<=MAX_RELAYS; r++) { if(r>1) out+=","; out+=String(knownState[n][r]); }
    out += "]}";
  }
  out += "]}";
  server.send(200, "application/json", out);
}
void control() {
  if(!requireAuth())return;
  int node = server.arg("node").toInt();
  int relay = server.arg("id").toInt();
  if (node < 1 || node > MAX_NODES || relay < 1 || relay > MAX_RELAYS ||
      (server.arg("state") != "0" && server.arg("state") != "1")) {
    server.send(400, "application/json", "{\"error\":\"Invalid node, relay or state\"}");
    return;
  }
  Packet cmd = {1, (uint8_t)node, (uint8_t)relay, (uint8_t)(server.arg("state") == "1"), nextSequence++};
  lastAckSeq = 0;
  esp_err_t err = esp_now_send(broadcastMac, (const uint8_t*)&cmd, sizeof(cmd));
  if (err != ESP_OK) {
    server.send(503, "application/json", "{\"confirmed\":false,\"error\":\"ESP-NOW send failed\"}");
    return;
  }
  const unsigned long beginWait = millis();
  while (millis() - beginWait < 850UL) {
    if (lastAckSeq == cmd.seq && lastAckNode == cmd.node && lastAckRelay == cmd.relay && lastAckState == cmd.state) {
      knownState[node][relay] = cmd.state;
      seenAt[node] = millis();
      server.send(200, "application/json", "{\"confirmed\":true,\"node\":" +
          String(node) + ",\"relay\":" + String(relay) + ",\"state\":" + String(cmd.state) + "}");
      return;
    }
    delay(5);
  }
  server.send(504, "application/json", "{\"confirmed\":false,\"error\":\"No relay ACK received\"}");
}
void setup() {
  Serial.begin(115200);
  for (int n=0;n<=MAX_NODES;n++) for(int r=0;r<=MAX_RELAYS;r++) knownState[n][r]=-1;
  config.begin("priva",false);
  hubToken=config.getString("token","");
  if(hubToken.length()!=32){hubToken=generateToken();config.putString("token",hubToken);}
  apName=config.getString("ssid","PRIVA-HUB");
  apPassword=config.getString("pass","priva1234");
  Serial.println("PRIVA HUB TOKEN (private): "+hubToken);
  WiFi.mode(WIFI_AP_STA);
  if(!WiFi.softAP(apName.c_str(),apPassword.c_str(),CHANNEL)) Serial.println("AP failed");
  esp_wifi_set_channel(CHANNEL, WIFI_SECOND_CHAN_NONE);
  if (esp_now_init() != ESP_OK) { Serial.println("ESP-NOW failed"); return; }
  esp_now_register_recv_cb(onPacket);
  esp_now_peer_info_t peer = {};
  memcpy(peer.peer_addr, broadcastMac, 6);
  peer.channel = CHANNEL;
  peer.encrypt = false;
  esp_now_add_peer(&peer);
  const char* headers[]={"X-Priva-Token"};
  server.collectHeaders(headers,1);
  server.on("/api/status", HTTP_GET, status);
  server.on("/api/wifi", HTTP_POST, setAccessPoint);
  server.on("/api/relay", HTTP_GET, control);
  server.begin();
  Serial.println("PRIVA-HUB 192.168.4.1 started");
}
void loop() { server.handleClient(); if(rebootAt && (long)(millis()-rebootAt)>=0) ESP.restart(); }
