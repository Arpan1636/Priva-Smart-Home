# PRIVA HOME local integration

ESP32-S3 hub connects to the home router using 2.4 GHz Wi-Fi. Android app connects to the hub over the LAN. Relay nodes (ESP32, C3, S3) use the same LAN protocol. No internet dependency. Router must remain operational.

## Proposed API v1
- GET /api/v1/info: hub ID, name, protocol version.
- GET /api/v1/devices: stable node IDs, names, channels, confirmed relay states and online status.
- PUT /api/v1/devices/{id}/relays/{channel}: explicit desired boolean state; return confirmed state or error.
- POST /api/v1/nodes/register: authenticated node registration and capabilities.
- POST /api/v1/nodes/heartbeat: authenticated state report every 10 seconds; offline after 30 seconds without heartbeat.

## Implementation requirements
Use mDNS for hub discovery with manual IP fallback. Pair with a per-device secret; authenticate commands and protect against replay. Do not expose ports to the internet. Store Wi-Fi settings and node configuration persistently. GPIO and active-low polarity configurable per board; safe OFF on boot, avoid strapping pins. No optimistic success on failed commands. Preserve existing Android UI and Android 11 minimum. Test with low-voltage loads before mains wiring.

Status: design specification only; firmware and app integration not yet implemented or hardware tested.
