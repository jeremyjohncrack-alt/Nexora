# NEXORA

**Connect beyond limits.** Experimental Android messaging app. Messages are NOT encrypted: use test data only.

## Status

- Profile and settings (DataStore); peers and chats (Room).
- Nearby: foreground-only BLE discovery.
- Chats: Wi-Fi Direct text messaging with queued, delivered and read states; notifications.
- Not implemented: cryptographic identity, encryption, relay, cloud.

## Build

Needs JDK 17, Android SDK 35 and Gradle 8.9 or newer.

```bash
gradle wrapper --gradle-version 8.11.1
./gradlew :app:installDebug
```

## Two-phone test

1. Nearby: tap Start discovery on both phones; each should list the other.
2. Chats: with Wi-Fi on and internet off, tap Find phones, connect from one and accept on the other.
3. Send both ways. Disconnect, send, reconnect: the message should arrive once.
