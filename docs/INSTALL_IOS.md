# Installing on iPhone and iPad

Collector isn't in the App Store. You can install it yourself ("sideload" it) with your own Apple Account and one of the tools
below. They sign the app for your device.

You need iOS or iPadOS 17 or later, and a computer for the first setup.

## With AltStore or SideStore

Best if you want updates: both show new versions and renew the app on the device.

1. Set up [AltStore Classic](https://faq.altstore.io/altstore-classic/how-to-install-altstore-macos)
   ([on Windows](https://faq.altstore.io/altstore-classic/how-to-install-altstore-windows)) or
   [SideStore](https://docs.sidestore.io/docs/installation/prerequisites).
2. In its **Sources** tab, add this address:
   ```
   https://github.com/Tamrakar182/Collector/releases/latest/download/altstore.json
   ```
3. Open Collector in that source and install it.

## With Sideloadly

1. Install [Sideloadly](https://sideloadly.io/) on your Mac or Windows PC.
2. Download `collector-v<version>.ipa` from the [latest release](https://github.com/Tamrakar182/Collector/releases/latest).
3. Connect your iPhone or iPad with a cable, and trust the computer if asked.
4. Drag the `.ipa` into Sideloadly, enter your Apple Account and press **Start**.

## Opening it the first time

- If iOS says the developer isn't trusted, go to Settings > General > VPN & Device Management, choose your Apple Account and
  trust it.
- If iOS asks for Developer Mode, turn it on in Settings > Privacy & Security > Developer Mode, and restart.

## Good to know

- **The app stops opening after 7 days** with a free Apple Account, until you renew it in the tool you used. Your collections stay. A
  paid developer account makes that a year.
- A free account can have 3 sideloaded apps on a device at a time. AltStore and SideStore count as one.
- **Update by installing the new version over the old one**, with the same tool and Apple Account. Deleting the app deletes your
  collections, so share the ones you want to keep as files first.
- Collector links open in the browser, not in the app.
