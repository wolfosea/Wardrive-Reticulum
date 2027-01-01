# Warrigal Wardrive

<p align="center"><img src="docs/logo.jpg" width="480" alt="Warrigal Wardrive: a running dingo drawn as a network of stars"></p>

Map LoRa coverage on [Reticulum](https://reticulum.network) networks while you drive or walk, using an
RNode and your Android phone. Results go on a shared public map.

Part of the Warrigal family, alongside [Warrigal chat](https://github.com/wolfosea/Warrigal). Warrigal is
the Dharawal word for the dingo. This app was formerly called Wardrive Reticulum.

**[Download the app](../../releases)** · **[Public map](https://wardrive-reticulum.wolfoseacnasaig.workers.dev)** · **[Setup guide](docs/SETUP.md)**

> **Early test version.** The ways of finding repeaters are new and still being proven in the field.
> Field reports are very welcome: [open an issue](../../issues).

## What you need
- Android 10 or later
- An RNode radio
- Columba or Sideband on the same phone (it runs the radio). MeshChatX may work but is untested.

## What it does
- **Three buttons:** Ping (once), Ping + Listen (on a timer), and Listen only (sends nothing).
- **Finds repeaters for you**, several ways, each with its own switch in Settings:
  - *Ask who's there:* a Reticulum path request that a nearby repeater can answer.
  - *Ping known radios:* radios that have probe replies switched on.
  - *Announce once an hour:* listens for a repeater passing it on.
  - *Radio link test (experimental, off by default):* calls out to radios in direct range running a
    responder, such as [Rrptr](https://github.com/dkmr27/Rrptr) repeaters. No address needed.
    It can go first on the timer, or test one chosen repeater. Answers heard going to other drivers
    are logged as heard only.
- **Skip covered squares (off by default):** the timer stays quiet where you got an answer in the last 7 days.
- **Signal readings:** RSSI and SNR for each radio that answers.
- **Shared map:** coverage squares, filters, search and a leaderboard. Squares stay; you can delete your own ping dots on the phone.
- **Sessions and log:** look back at each drive.

## Help the network show up
If you run a repeater, turn on probe replies so others can ping it: `respond_to_probes = Yes` under
`[reticulum]` on a Reticulum transport server. microReticulum transport firmware has it on by default.

## Privacy
- Nothing is uploaded until you set a **home zone**. Pings inside it (500 m by default) stay on your phone.
- Once it is set, sharing is **on** unless you switch it off.
- A shared ping holds its position, result, your chosen name, the radios that answered and their signal
  figures. Uplink figures are what a repeater reported, unsigned and unverified. The map shows
  the date, not the time. Points older than 12 months drop off.
- Addresses of radios that answer are shared without positions, so others can try them.
- Use a nickname. A gap around your house can still hint at where it is.
- Exported files are **not** trimmed.

## Credits and licence
Built on [rns-wardrive-app](https://git.rns.moscow/deuxyeux/rns-wardrive-app) by Nickie Deuxyeux.
MIT, see [LICENSE](LICENSE).
