# StickLab

Stick, trigger and button settings for the AYN Odin 3, Odin 3 Portal and AYN Thor: profiles, response curves, stick light effects and Ambilight. No root needed.

![Profiles](docs/screenshots/profiles.png)

**[Download the latest version](https://github.com/EmuMcLovin/StickLab/releases/latest)** · [Changelog](CHANGELOG.md)

## What's new in 2.1

**New**

- **Light effects for your sticks:** Rainbow, Wave, Breathing, Fire & Ice and more, or your own color for each stick.
- **Lights that react to you:** they follow the direction you push the stick, L2 and R2 glow the harder you press, and up to 12 buttons can flash in a color you choose.
- **Smoother Ambilight,** and each profile now keeps its own light.
- **Support for the Odin 3 Portal,** with everything except Curve mode.
- **Updates from inside the app.** Coming from 1.0 or 2.0, please install 2.1 by hand this one time.

**Fixed**

- Saving a profile works if M1 or M2 was never changed. 2.0 said "M1/M2 could not be read".
- "Default" for M2 is now the real default.
- "Restore everything" also works if some values were never changed in the Odin menu.
- The deadzone sliders start at the active value, not at 2 %.

All changes, also from older versions, are in the [changelog](CHANGELOG.md).

## Features

### Sticks and triggers

- **Deadzone:** left and right stick from 0 to 20 % in steps of 0.1 %. It takes effect right away, no restart needed, and stays after a restart. The screen shows the value that is really active.
- **Auto-Set:** move each stick in 8 directions. StickLab measures how far it stays off center after you let go, suggests a deadzone just above that and checks the result before you apply it.
- **Sensitivity and trigger deadzone:** the same ranges as the Odin menu, for each stick and for L2/R2.
- **Live view:** see where the sticks and triggers are, exactly as games get them.

### Curves (with Curve mode, only on the Odin 3)

- **Response curves:** Linear, Precision, Fast, S-Curve and Shooter, or draw your own with 3 to 5 points.
- **Outer deadzone:** full output before the stick reaches the end.
- **Anti-deadzone:** skips the deadzone built into a game, so the stick reacts from the first movement.
- **Full L2/R2 from part of the way:** for example full output at 50 % of the trigger travel.
- **Curve mode (experimental, off by default):** a virtual controller named "StickLab Controller" passes your controller on to games with these settings. Turn it on before the game, because switching during a game can make the game lose the controller. It never starts by itself. To stop it, use the switch, Stop in the notification, or restart your Odin: your normal controller comes back right away. If a game has its own curve, choose linear there, otherwise both apply.

### Profiles and buttons

- **Profiles:** up to 4 named profiles with a color. Each keeps deadzone, sensitivity, trigger deadzone, M1/M2, curves and light. Switching sets everything at once and switches to the profile's light. Profiles without their own light flash the stick LEDs in the profile color.
- **Quick Settings tile:** tap to switch to the next profile without opening StickLab. Long press opens the app.
- **M1 and M2:** any of the 22 entries of the Odin menu, shown on a picture of your Odin with the names printed on your buttons.
- **Restore everything:** one button brings back every value from before StickLab and stops Curve mode and the light effects, also when the controller does not respond, because it works by touch.

### Light and look

![Lights](docs/screenshots/lights.png)

- **Color:** pick a color for each stick on a color wheel, or use the same color on both.
- **Effect:** Rainbow (runs around each stick), My colors (2 to 6 of your colors, changing smoothly), Wave, Breathing, Chroma, Fire & Ice and Battery. With speed, brightness and, where it fits, direction.
- **Ambilight:** the stick LEDs follow the colors on screen. The left stick uses the top-left area of the picture, the right stick the bottom-right area. With sliders for brightness, color intensity, white level, speed, green and blue level.
- **Reactions:** the LEDs on the side you push the stick light up, L2 and R2 make their stick glow the harder you press, and up to 12 buttons can flash the sticks in a color you choose. They have their own brightness and work on top of a color or an effect, or on their own.
- **Live preview:** the Lights tab shows what your sticks are doing.
- **Backgrounds:** choose between Neon, Ocean, Ember and Graphite in the Settings tab.
- **Languages:** English and German.

| | |
| --- | --- |
| ![Sticks](docs/screenshots/sticks.png) | ![Buttons](docs/screenshots/buttons.png) |
| ![Curve](docs/screenshots/curve.png) | ![Curve editor](docs/screenshots/curve-editor.png) |

## Install

1. Download `StickLab-2.1.apk` from the [Releases page](https://github.com/EmuMcLovin/StickLab/releases/latest).
2. Open the file on your Odin and allow the installation.
3. Start StickLab.

**Updating from 1.0 or 2.0:** these versions cannot look for updates, so do it by hand this one time. Install it over your current version, you do not need to uninstall anything. Going back to an older version needs an uninstall. Press "Restore everything" before that.

**Updates:** from 2.1 on, StickLab tells you when there is a new version and installs it after you tap Update. The first time, Android asks you to allow StickLab to install apps. Test versions are only offered if you already use a test version.

## How it works

- Settings are applied through `PServerBinder` and `com.odin.mapping`, system services that are built into the AYN firmware. That is why no root is needed.
- StickLab only uses fixed commands and checks every value against a fixed range before setting it. It never touches the stick calibration or the firmware of the controller chip.
- Curve mode starts a small helper program through the same built-in service, which runs it as root. Your Odin itself does not need to be rooted. The helper comes with the app and is checked against a fixed checksum before every start. It ends when you stop it or when the app is no longer running, and StickLab adds its virtual controller to a list in the AYN system so that AYN's service leaves it alone. "Restore everything" removes that entry.
- To light each of the 4 LEDs in a stick on its own, StickLab starts a second small helper program (the "light motor") through the same built-in service, which runs it as root. It only writes to the two LED chips: the brightness of each LED and two fixed values that keep the chips awake and at full power. It checks the names of the chips first and writes nothing if they are not the expected ones. It reads buttons, sticks and triggers only for the reactions and never takes them away from your games. It only talks to StickLab and ends when the light effect stops or StickLab is no longer running. Like the Curve mode helper, it is checked against a fixed checksum before every start.
- For Ambilight, Android gives the app a tiny live copy of the screen (96×54 pixels). The app reads it up to 60 times per second and updates the LEDs up to 60 times per second. The copy is not saved.
- Your profiles stay on your Odin. Nothing about you or your device is sent anywhere.
- StickLab only goes online to check its own releases on GitHub, at most once a day, and to download an update after you tap Update. Like any website, GitHub sees your internet address. You can turn the daily check off in the Settings tab.
- Before an update is installed, StickLab checks that the file matches the checksum on GitHub and is signed with the same key as your installed StickLab. Updates are installed through Android, never as root.

## Good to know

- Works only on the AYN Odin 3, Odin 3 Portal and AYN Thor. On any other device StickLab sends nothing to the device.
- On the AYN Thor (tested on firmware 1.0.0.377, QCS8550/kalama), Curve mode stays off, the Buttons tab is hidden because there are no M1/M2 back buttons, and stick deadzone starts at 5 % because the Thor firmware enforces a 5 % minimum (Auto-Set stays off). The AYN Thor Lite (Snapdragon 865) is not tested yet and remains unsupported.
- Curve mode only runs on the Odin 3 with firmware versions it has been tested on, so far 1.0.0.187. It stays off on the Portal, the Thor and other firmware. Everything else does not depend on it.
- The "Joystick light" tile in Quick Settings is the main switch for the stick LEDs. StickLab turns it on when you choose a light. Turn it off and the sticks go dark, turn it on and your light comes back. "Restore everything" leaves the tile as it is.
- After a restart of your Odin, open StickLab once to start light effects and reactions again.
- The LEDs one by one and the reactions work on the Odin 3 (firmware 1.0.0.187), the Odin 3 Portal and the AYN Thor. On other firmware, colors and effects use one color per stick. Reactions pause while Ambilight is running.
- Curve mode has been tested in games through GameNative, the virtual controller also with GeForce NOW. Other games and emulators may treat it differently, so please report what you find.
- Apps that protect their screen content (for example the YouTube app or Netflix) are seen as black, so the LEDs stay dark or only glow faintly. YouTube in the browser works.
- The switch "Don't ask again" skips the Android screen capture prompt. It is off by default.
- Before you uninstall StickLab, press "Restore everything". It sets your values back and takes the virtual controller's entry out of the AYN system. An app cannot do that while it is being removed.
- Use at your own risk. This project is not affiliated with AYN.

## Credits

The call format for `PServerBinder` is documented by ClusterTune (AurelioB), which credits O2P Tweaks (FeralAI).

## License

[MIT](LICENSE)
