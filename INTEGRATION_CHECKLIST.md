# PRIVA Smart Home - Combined integration and safety notes

**First use after S3 Hub firmware update**
1. Flash the updated S3 Hub. Open Serial Monitor at 115200 baud and copy the randomly generated 32-character PRIVA HUB TOKEN. It is stored in S3 flash; keep it private.
2. Connect Android to the Hub's access point (initial SSID PRIVA-HUB, initial password priva1234).
3. In APK Settings, set Hub IP 192.168.4.1, save the Hub Token, and check connection.
4. In APK Settings, change the Hub AP name/password (password 12-63 characters). The hub reboots; reconnect your phone to the new AP.
5. Flash the latest C3 and DevKit V1 relay-node firmwares, each with a distinct NODE_ID. All boards must be on ESP-NOW channel 6.
6. With a low-voltage test load, test 4 relays per node, room naming, discovery, disconnection and recovery.

**Security scope:** Hub HTTP endpoints /api/status, /api/relay and /api/wifi require a local secret token; ESP-NOW broadcasts remain *unencrypted and unauthenticated*. The default AP password is temporary and must be changed. The Hub AP configuration is not home-router STA configuration. The token is sent over local HTTP, not TLS; keep the AP isolated and never expose it to the public internet.

**Checks that require real hardware:** S3/C3/DevKit compile/upload, relay GPIO behavior, ESP-NOW ACK and heartbeat, mobile Wi-Fi reconnect, real load-state feedback. GitHub Actions currently builds **only Android**, so a successful APK build is not proof of hardware functionality.
