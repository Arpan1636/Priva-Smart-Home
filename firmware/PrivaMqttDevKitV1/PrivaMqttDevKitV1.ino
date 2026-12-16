#include <WiFi.h>
#include <PicoMQTT.h>

// PRIVA MQTT HOME - node 2; install PicoMQTT library.
// Configure each node with unique NODE_ID (1..8) and 1..4 relays.
// Do NOT attach mains loads during initial testing.
#define NODE_ID 2
#define RELAY_COUNT 1
#define RELAY_ACTIVE_LOW 1
const uint8_t RELAY_PINS[4] = {26, 25, 27, 33};
const char *HOME_SSID = "YOUR_2_4GHZ_WIFI";
const char *HOME_PASSWORD = "YOUR_WIFI_PASSWORD";
// Reserve the S3 IP in your router and put that IP below.
const char *MQTT_BROKER_IP = "192.168.1.50";

PicoMQTT::Client mqtt(MQTT_BROKER_IP);
uint8_t states[4] = {0,0,0,0};
bool pendingAck = false;
int ackRelay = 0;
bool ackState = false;
unsigned long lastWifiAttempt = 0;
unsigned long lastHeartbeat = 0;

void onRelayCommand(const char *topic, const char *payload) {
  // Exact expected topic: priva/node/N/relay/R/set
  String prefix = String("priva/node/") + NODE_ID + "/relay/";
  String name(topic);
  if (!name.startsWith(prefix) || !name.endsWith("/set")) return;
  String relayPart = name.substring(prefix.length(), name.length() - 4);
  if (relayPart.length() != 1 || relayPart[0] < '1' ||
      relayPart[0] > ('0' + RELAY_COUNT)) return;
  const int r = relayPart.toInt();
  String value(payload);
  if (value != "ON" && value != "OFF") return;
  bool enable = value == "ON";
  digitalWrite(RELAY_PINS[r-1],
    RELAY_ACTIVE_LOW ? (enable ? LOW : HIGH) : (enable ? HIGH : LOW));
  states[r-1] = enable ? 1 : 0;
  ackRelay = r;
  ackState = enable;
  pendingAck = true;
}
void connectWiFi() {
  if (WiFi.status() == WL_CONNECTED) return;
  if (millis()-lastWifiAttempt<10000UL && lastWifiAttempt!=0) return;
  lastWifiAttempt=millis();
  WiFi.disconnect();
  WiFi.begin(HOME_SSID, HOME_PASSWORD);
}
void setup() {
  Serial.begin(115200);
  for (int r=0;r<RELAY_COUNT;r++) {
    digitalWrite(RELAY_PINS[r], RELAY_ACTIVE_LOW ? HIGH : LOW);
    pinMode(RELAY_PINS[r], OUTPUT);
  }
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(HOME_SSID, HOME_PASSWORD);
  lastWifiAttempt=millis();
  mqtt.subscribe((String("priva/node/")+NODE_ID+"/relay/+/set").c_str(), onRelayCommand);
  mqtt.begin();
  Serial.println("PRIVA MQTT Node 2 started");
}
void loop() {
  connectWiFi();
  mqtt.loop(); // Handles broker reconnect on Wi-Fi recovery
  if (pendingAck) {
    pendingAck=false;
    mqtt.publish((String("priva/node/")+NODE_ID+"/relay/"+
                 ackRelay+"/state").c_str(),ackState?"ON":"OFF");
  }
  if (millis()-lastHeartbeat>=5000UL) {
    lastHeartbeat=millis();
    for(int r=0;r<RELAY_COUNT;r++)
      mqtt.publish((String("priva/node/")+NODE_ID+"/relay/"+
                    (r+1)+"/state").c_str(),states[r]?"ON":"OFF");
    mqtt.publish((String("priva/node/")+NODE_ID+"/heartbeat").c_str(),"online");
  }
  delay(5);
}
