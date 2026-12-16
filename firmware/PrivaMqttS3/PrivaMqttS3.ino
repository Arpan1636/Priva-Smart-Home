#include <WiFi.h>
#include <PicoMQTT.h>

// PRIVA MQTT HOME - ESP32-S3 N16R8
// Install PicoMQTT library (v1.3.0 or newer tested separately).
// For initial LAN testing only. DO NOT forward port 1883 to the Internet.
const char *HOME_SSID = "YOUR_2_4GHZ_WIFI";
const char *HOME_PASSWORD = "YOUR_WIFI_PASSWORD";
PicoMQTT::Server mqtt;
unsigned long lastAttempt = 0;
bool brokerStarted = false;

void connectHomeWiFi() {
  if (WiFi.status() == WL_CONNECTED) return;
  if (millis() - lastAttempt < 10000UL && lastAttempt != 0) return;
  lastAttempt = millis();
  Serial.println("Connecting S3 to home Wi-Fi...");
  WiFi.disconnect();
  WiFi.begin(HOME_SSID, HOME_PASSWORD);
}
void setup() {
  Serial.begin(115200);
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(HOME_SSID, HOME_PASSWORD);
  lastAttempt = millis();
  // Broker starts on TCP port 1883 and accepts local clients.
  mqtt.begin();
  brokerStarted = true;
  Serial.println("PRIVA MQTT HOME starting; LAN only");
}
void loop() {
  if (WiFi.status() == WL_CONNECTED) {
    if (brokerStarted) mqtt.loop();
    static unsigned long lastLog = 0;
    if (millis() - lastLog > 15000UL) {
      lastLog = millis();
      Serial.print("MQTT broker IP: ");
      Serial.println(WiFi.localIP());
    }
  } else {
    connectHomeWiFi();
  }
  delay(2);
}
