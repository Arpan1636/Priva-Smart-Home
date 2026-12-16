# PRIVA MQTT HOME — LAN migration prototype

## Architecture
- ESP32-S3 N16R8: PicoMQTT Broker on existing home 2.4 GHz Wi-Fi, TCP port 1883.
- ESP32-C3 Node 1: PicoMQTT client, 1 relay on GPIO5 by default.
- ESP32 DevKit V1 Node 2: PicoMQTT client, 1 relay on GPIO26 by default.
- Android app **still uses the previous local HTTP/ESP-NOW protocol** until the APK MQTT client migration is completed. Do not expect these MQTT nodes to appear in the current APK yet.
- Existing S3/C3/DevKit ESP-NOW sketches remain unchanged for rollback.

## Flash order
1. Install ESP32 Arduino core 3.x and PicoMQTT library.
2. Edit HOME_SSID and HOME_PASSWORD in each new MQTT sketch.
3. Flash PrivaMqttS3, open Serial at 115200 to find its home router LAN IP.
4. Reserve that IP in the router's DHCP settings.
5. Edit MQTT_BROKER_IP in each node sketch to the S3's actual IP. Flash nodes.
6. Test from an MQTT client on the **same private LAN**, subscribing to `priva/node/+/relay/+/state` and `priva/node/+/heartbeat`.
7. Publish text `ON` or `OFF` on `priva/node/1/relay/1/set` to control C3; use node/2 for DevKit. Watch `.../state` for reported GPIO state.

## Constraints
- PicoMQTT's lightweight broker defaults to accepting clients and provides QoS 0 broker delivery; do not infer guaranteed delivery or actual mains load feedback.
- **LOCAL PRIVATE LAN ONLY**. Never forward TCP 1883 directly to the internet. A VPN or authenticated TLS gateway is needed for worldwide remote access.
- Router must support 2.4 GHz Wi-Fi; there is no longer a separate PRIVA-HUB AP in the prototype.
- Keep all relay AC mains wiring disconnected for initial bench tests. Use a relay module with 3.3V compatible inputs and the specified coil power supply; common signal ground is required where supported.
- Node firmware is currently prototype and has not been compiled on hardware; preserve legacy firmware until end-to-end tests pass.

## Next integration milestone
- Replace APK's HTTP bridge with MQTT client and a Home Wi-Fi Broker Settings screen.
- Define authenticated device enrollment and secure remote access, then expose online/offline and per-relay state using MQTT messages.
- Validate S3 broker and both node firmware on actual devices.
