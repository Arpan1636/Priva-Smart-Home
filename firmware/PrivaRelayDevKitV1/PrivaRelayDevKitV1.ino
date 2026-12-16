#include <WiFi.h>
#include <esp_now.h>
#include <esp_wifi.h>

// PRIVA SMART HOME - ESP32 DevKit V1 (30-pin)
// Uses the SAME packet format and channel as PrivaHubS3.
// Set a DIFFERENT NODE_ID for each board (1..8).
#define NODE_ID 2
// One relay per pin; set RELAY_COUNT 1..4 for installed modules.
#define RELAY_COUNT 4
const uint8_t RELAY_PINS[4]={26,25,27,33};
#define RELAY_ACTIVE_LOW 1

static const uint8_t CHANNEL = 6;
static const uint8_t BROADCAST_MAC[6] =
  {255, 255, 255, 255, 255, 255};

struct __attribute__((packed)) Packet {
  uint8_t kind;   // 1=command, 2=ack, 3=heartbeat
  uint8_t node;
  uint8_t relay;
  uint8_t state;  // 0=off, 1=on
  uint32_t seq;
};

volatile uint8_t relayState[4] = {0,0,0,0};

void onPacket(const esp_now_recv_info_t *info,
              const uint8_t *data, int len) {
  if (!info || len != (int)sizeof(Packet)) return;

  Packet cmd;
  memcpy(&cmd, data, sizeof(cmd));

  if (cmd.kind != 1 || cmd.node != NODE_ID ||
      cmd.relay < 1 || cmd.relay > RELAY_COUNT || cmd.state > 1) return;

  int idx = cmd.relay - 1;
  digitalWrite(RELAY_PINS[idx], RELAY_ACTIVE_LOW ?
    (cmd.state ? LOW : HIGH) : (cmd.state ? HIGH : LOW));
  relayState[idx] = cmd.state;

  // ACK confirms GPIO instruction only, not electrical load feedback.
  Packet ack = {2, NODE_ID, cmd.relay, cmd.state, cmd.seq};
  esp_now_send(BROADCAST_MAC,
               (const uint8_t*)&ack, sizeof(ack));
}

void setup() {
  // Keep relay OFF at boot.
  for (int i=0;i<RELAY_COUNT;i++) {
    digitalWrite(RELAY_PINS[i], RELAY_ACTIVE_LOW ? HIGH : LOW);
    pinMode(RELAY_PINS[i], OUTPUT);
  }

  Serial.begin(115200);
  WiFi.mode(WIFI_STA);
  WiFi.disconnect();

  esp_wifi_set_channel(CHANNEL, WIFI_SECOND_CHAN_NONE);

  if (esp_now_init() != ESP_OK) {
    Serial.println("ESP-NOW init failed");
    return;
  }

  esp_now_peer_info_t peer = {};
  memcpy(peer.peer_addr, BROADCAST_MAC, 6);
  peer.channel = CHANNEL;
  peer.encrypt = false;

  if (esp_now_add_peer(&peer) != ESP_OK) {
    Serial.println("Failed to add broadcast peer");
    return;
  }

  esp_now_register_recv_cb(onPacket);
  Serial.printf("Priva ESP32 DevKit V1 Node %d ready\n", NODE_ID);
}

void loop() {
  static unsigned long lastHeartbeat = 0;
  if (millis() - lastHeartbeat >= 5000UL) {
    lastHeartbeat = millis();
    for(int r=0;r<RELAY_COUNT;r++){
      Packet heartbeat = {3, NODE_ID, (uint8_t)(r+1), relayState[r], 0};
      esp_now_send(BROADCAST_MAC, (const uint8_t*)&heartbeat, sizeof(heartbeat));
      delay(10);
    }
  }
  delay(50);
}
