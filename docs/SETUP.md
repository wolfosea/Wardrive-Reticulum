# Setup guide

## Install
1. On your phone, open the [releases page](../../../releases) in Chrome and download the `.apk`.
2. Open it and allow the install. These test builds may need the old version uninstalled first,
   which clears the app's data.

## Connect your radio
1. Connect the RNode in Columba or Sideband and keep that app running. Run only one radio app at a time.
2. In it, turn off **all** internet connections (TCP, backbone, local Wi-Fi, automatic connecting of
   discovered interfaces), keeping only the radio. Phone mobile data stays **on**.
3. Copy the access settings and paste them in Wardrive under **Settings, Signal readings, Paste key**.
   Keep the key private.
   - **Columba:** Settings, *Hosting Shared Instance* card, *Copy access configuration*.
   - **Sideband:** turn on instance sharing, then Connectivity, *Copy RPC Config To Clipboard*.
   - **MeshChatX (untested):** set `share_instance = True` and `shared_instance_type = tcp` under
     `[reticulum]`, restart it, then Settings, *RPC Access*, *Copy RPC Config*.
4. Pick a name and set your home zone when asked.

## Drive
Tap the internet button to confirm internet is off in your radio app, then **Ping** or
**Ping + Listen**. A new point needs you to have moved 20 m.

## Report back
Which phone, radio app and radio; what message and signal numbers you saw; and whether the point
appeared on the map. Leave your home location and any keys out.

## Run your own map (optional)
The app uses the public map by default. To host your own on Cloudflare, fork this repository and add
three repository secrets: `CLOUDFLARE_API_TOKEN` (Workers Scripts: Edit, D1: Edit, Account
Settings: Read), `CLOUDFLARE_ACCOUNT_ID`, and `ADMIN_CODE` (16 or more random characters, used to
remove points). The next build deploys the map and builds its address into the app.
