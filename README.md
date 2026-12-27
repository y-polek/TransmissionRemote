# Transmission Remote
[![Get it on Google Play](http://emanual.github.io/Android-docs/images/brand/en_generic_rgb_wo_45.png)](https://play.google.com/store/apps/details?id=net.yupol.transmissionremote.app)

Transmission Remote is an Android application for remotely controlling
[Transmission](https://www.transmissionbt.com) and [Deluge](https://deluge-torrent.org/).
Each server profile connects to one instance; switch profiles to manage different servers.

## Connecting

For Transmission, enable remote access in its preferences and create a Transmission
server profile using its RPC address and credentials.

For Deluge Web, enable Deluge Web and connect it to the desired daemon before using the
app. Create a Deluge Web profile with the Web server host, port (normally `8112`), JSON-RPC
path (normally `json`), and Deluge Web password. A reverse proxy can use a custom path,
HTTPS, and optional HTTP Basic credentials separate from the Deluge Web password.

Alternatively, choose **Deluge daemon (2.x)** to connect directly to a Deluge 2.x
daemon using its host, daemon port (normally `58846`), and daemon username and
password. Enable remote connections in Deluge and configure a daemon account.
The daemon connection always uses TLS and verifies its certificate and host by
default. The optional trust-any-certificate setting disables both checks and can
expose credentials to an impersonator; use it only on a trusted network.
Avoid exposing either service directly to the internet without appropriate protection.

Deluge profiles support torrent lists, filters, adding and removing torrents, pause,
resume, recheck, reannounce, torrent details, file priorities, trackers, per-torrent
speed and ratio limits, and moving data. Deluge's data moves are asynchronous. Controls
without an equivalent in Deluge, including Transmission's alternate-speed mode, are
not available for Deluge profiles.


## License
```
Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

   http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
