# PRIVA HOME V1.5 — checkpoint, 19 Dec 2026

Old working branch: v1.4-cloud. Development branch: v1.5-update.

## Saved progress
- Login lamp and settings UI changes, profile actions, dark/light controls, Local Hub ordering and device edit changes committed (1ed3b1f). Visual and runtime testing pending.
- Preview APK build succeeded: https://github.com/Arpan1636/Priva-Smart-Home/actions/runs/50376191739 (before Remember Me changes).
- Remember Me refresh-token restoration committed (fe43f71). Runtime testing and secure Android Keystore-backed storage still needed; current implementation uses localStorage.
- Existing Hub_Multi and Relay_Multi sketches support five fixed outputs; not hardware tested.

## Resume next session
- Implement app-managed relay enable/disable and custom names per board and room, default inactive, persistent configuration, safe GPIO allowlists, detected board model and capacity. Support ESP32-C3 Super Mini and ESP32 DevKit V1 nodes; S3 remains hub. Disable must turn output off and remove dashboard control. No reflashing for configuration changes.
- Update Hub/node protocol and app bridge; preserve compatibility with existing GPIO5 node and hub provisioning.
- Verify login branding alignment (I aligned to lamp cord, HO/ME split), soft warm beam behind login card, preserve lamp and error animation. Verify settings/profile/logout/password and no Set Recovery button, Local Hub near top, sound/haptics retained.
- Test Remember Me and manual logout, offline device edit and cloud sync. Compile firmware and build final APK; test on actual hardware before calling final. No mains during relay tests.

No final APK verified yet. Resume here rather than restarting.
