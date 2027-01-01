<p align="center"><img src="docs/logo.jpg" width="520" alt="Warrigal Wardrive: a running dingo drawn as a network of stars"></p>

<p align="center"><b>Map where your pack can be heard.</b><br>
LoRa coverage mapping for Reticulum networks, from your Android phone and an RNode radio.</p>

<p align="center"><a href="../../releases/latest"><b>Download for Android</b></a> &nbsp;·&nbsp;
<a href="https://wardrive-reticulum.wolfoseacnasaig.workers.dev"><b>Open the live map</b></a> &nbsp;·&nbsp;
<a href="docs/SETUP.md"><b>Setup guide</b></a></p>

> **Beta release.** Warrigal Wardrive is in beta for testing and feedback.
> Collaborators are welcome: [send a field report or idea](../../issues), or open a pull request.

## The Warrigal family

| App | What it does |
| --- | --- |
| **[Warrigal](https://github.com/wolfosea/Warrigal)** | Private, off-grid group chat and team map for Android |
| **[Warrigal Desktop](https://github.com/wolfosea/Warrigal-Desktop)** | Warrigal for Windows and Linux |
| **Warrigal Wardrive** (this page) | Coverage mapping, to see where your radios reach |

**Warrigal** is the Dharawal word for the dingo. Dingoes howl to find one another across long distances,
and this app does the same: it calls out, listens for who answers and puts the result on a map.

## The app

![Warrigal Wardrive: the map screen, repeater settings and the leaderboard](docs/screens/app.png)

<p align="center"><sub>Screen illustrations with sample data.</sub></p>

### Ping your way
- **Ping:** one test, right where you are.
- **Ping + Listen:** pings on a timer while you drive or walk.
- **Listen:** records the radios you hear and sends nothing.

### Finds repeaters for you
Each method has its own switch in Settings.

| Method | How it works |
| --- | --- |
| **Ask who's there** | Sends a Reticulum path request that a nearby repeater can answer |
| **Ping known radios** | Pings radios that have probe replies switched on |
| **Announce once an hour** | Listens for a repeater passing your announce on |
| **Radio link test** (experimental, off by default) | Calls radios in direct range running a responder, such as [Rrptr](https://github.com/dkmr27/Rrptr) |

### See your results
- **Colour-coded squares** for radio links, internet reach, heard-only and no signal.
- **Signal readings:** RSSI and SNR for each radio that answers.
- **Sessions and log** to look back over every drive.
- **Skip covered squares** to save airtime where you already have an answer.

## The live map

![The public map, showing Reticulum nodes and their activity around Sydney](docs/screens/web-map.jpg)

Every shared ping builds one public picture of coverage. Search for a town, filter by result or repeater,
switch map styles and climb the leaderboard. The map also shows Reticulum nodes listed on
[rmap.world](https://rmap.world/).

## What you need
- Android 10 or later
- An RNode radio
- [Columba](https://github.com/torlando-tech/columba) or Sideband on the same phone, to run the radio

## Get started
1. Download the newest APK from [Releases](../../releases/latest) and install it.
2. Connect your radio in Columba or Sideband, with that app's internet connections turned off.
3. Paste its access key into Warrigal Wardrive under **Settings, Signal readings**.
4. Pick a name, set your home zone, then **Ping**.

The [setup guide](docs/SETUP.md) covers each step.

## Your privacy
- Nothing is uploaded until you set a **home zone**. Pings inside it (500 m by default) stay on your phone.
- After that, sharing is on, and you can switch it off at any time.
- A shared ping holds its position, result, your chosen name, the radios that answered and their signal
  figures. Uplink figures are as reported by the repeater. The map shows the date, not the time.
- Points older than 12 months are removed from the map.
- Addresses of radios that answer are shared without positions, so others can try them.
- Use a nickname: a gap around your house can still hint at where it is.
- Exported files include every point, including those near home.

## Help grow the network
Run a repeater? Turn on probe replies so others can ping it: set `respond_to_probes = Yes` under
`[reticulum]` on a Reticulum transport server. microReticulum transport firmware has it on by default.

## Licence and credits
Built on [rns-wardrive-app](https://git.rns.moscow/deuxyeux/rns-wardrive-app) by Nickie Deuxyeux.
Released under the MIT licence, see [LICENSE](LICENSE).
