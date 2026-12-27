# Handover: Deluge direct connections

## Status

The app supports Transmission, Deluge Web, and direct connections to Deluge 2.x
daemons. Select **Deluge daemon (2.x)** when configuring a server; the default
daemon port is `58846`. Deluge 1.x is not supported by the direct transport.

The working tree contains uncommitted changes and pre-existing untracked files,
including the Deluge implementation and tests. Review `git status` before staging.

## Implementation

- `Server.java` persists the direct-connection flag; `ServerDetailsFragment.java`
  configures the daemon host, port, username, password, and TLS trust option.
- `transport\deluge\DelugeConnection.kt` selects the Web or daemon client.
  `DelugeMonitor.kt` shares torrent operations and uses
  `core.get_torrents_status` for direct snapshots.
- `DelugeDaemonClient.kt` implements Deluge 2.x TLS RPC, authentication,
  compressed message framing, and current and earlier 2.x frame detection.
  `Rencode.kt` handles serialization. Each RPC call opens and authenticates a
  connection; mutating requests are not automatically retried.
- TLS certificate and hostname verification are enabled by default. The
  optional trust-any setting disables both and must be treated as insecure.
  See `README.md` for configuration details.

## Verification

The user-supplied daemon responded to an unauthenticated `daemon.info` request
as Deluge 2.2.0. Its certificate was untrusted by the workstation; the probe
accepted it only for connection checking. Authentication and torrent operations
against that daemon have not been verified because credentials were not supplied.

The debug application, unit tests, and Android test APK compiled successfully
with:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest '-Pkotlin.jvm.target.validation.mode=warning' --console=plain
```

The property works around an existing JVM-target mismatch in the `mockserver`
module. No Android device or emulator was attached, so instrumentation tests
were compiled but not run.

## Next steps

1. On a device, configure a direct profile and verify authentication, torrent
   listing, details, and representative actions against a Deluge 2.x daemon.
2. Verify certificate and hostname validation with a trusted daemon certificate;
   use the trust-any option only when its security tradeoff is acceptable.
3. Run the Android instrumentation tests on a device or emulator.
