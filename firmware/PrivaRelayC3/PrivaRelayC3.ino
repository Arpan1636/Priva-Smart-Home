#include <WiFi.h>
#include <esp_now.h>
#include <esp_wifi.h>

// Change NODE_ID to 2,3,...8 on additional C3 boards.
#define NODE_ID 1
// One relay per pin; set RELAY_COUNT 1..4 for installed modules.
#define RELAY_COUNT 4
const uint8_t RELAY_PINS[4]={5,4,6,7};
#define RELAY_ACTIVE_LOW 1
volatile uint8_t relayState[4] = {0,0,0,0};
static const int CHANNEL=6;
const uint8_t broadcastMac[6]={255,255,255,255,255,255};
struct __attribute__((packed)) Packet {
  uint8_t kind, node, relay, state;
  uint32_t seq;
};
void onPacket(const esp_now_recv_info_t *info, const uint8_t *data, int len) {
  if (!info || len!=(int)sizeof(Packet)) return;
  Packet cmd;
  memcpy(&cmd,data,sizeof(cmd));
  if (cmd.kind!=1 || cmd.node!=NODE_ID || cmd.relay < 1 || cmd.relay > RELAY_COUNT || cmd.state>1) return;
  int idx=cmd.relay-1;
  digitalWrite(RELAY_PINS[idx], RELAY_ACTIVE_LOW ? (cmd.state ? LOW : HIGH) : (cmd.state ? HIGH : LOW));
  relayState[idx] = cmd.state;
  // ACK confirms the GPIO command, not electrical load feedback.
  Packet ack={2,(uint8_t)NODE_ID,cmd.relay,cmd.state,cmd.seq};
  esp_now_send(broadcastMac,(const uint8_t*)&ack,sizeof(ack));
}
void setup() {
  for(int i=0;i<RELAY_COUNT;i++){
    digitalWrite(RELAY_PINS[i],RELAY_ACTIVE_LOW?HIGH:LOW);
    pinMode(RELAY_PINS[i],OUTPUT);
  }
  WiFi.mode(WIFI_STA);
  esp_wifi_set_channel(CHANNEL,WIFI_SECOND_CHAN_NONE);
  if (esp_now_init()!=ESP_OK) { Serial.println("ESP-NOW failed"); return; }
  esp_now_peer_info_t peer={};
  memcpy(peer.peer_addr,broadcastMac,6);
  peer.channel=CHANNEL;
  peer.encrypt=false;
  esp_now_add_peer(&peer);
  esp_now_register_recv_cb(onPacket);
  Serial.begin(115200);
  Serial.printf("Priva C3 node %d ready\n",NODE_ID);
}
void loop(){
  // Periodic heartbeat enables automatic node discovery and reconnection reporting.
  static unsigned long lastHeartbeat = 0;
  if (millis() - lastHeartbeat >= 5000UL) {
    lastHeartbeat = millis();
    for(int r=0;r<RELAY_COUNT;r++){
      Packet heartbeat={3,(uint8_t)NODE_ID,(uint8_t)(r+1),relayState[r],0};
      esp_now_send(broadcastMac,(const uint8_t*)&heartbeat,sizeof(heartbeat));
      delay(10);
    }
  }
  delay(50);
}
