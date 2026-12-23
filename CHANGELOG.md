# Changelog

## 2.1 (2026-12-23)

Stick light effects, support for the Odin 3 Portal and updates from inside the app.

### Added

- **Stick light effects.** The Lights tab is new and has two parts, Background and Reactions, with a live preview.
  - **Color:** your own color for each stick, picked on a color wheel, or the same color on both.
  - **Effect:** Rainbow (runs around each stick), My colors (2 to 6 of your colors, changing smoothly), Wave (across both sticks), Breathing, Chroma, Fire & Ice and Battery (shows how full your battery is). With speed, brightness and, where it fits, direction.
  - **Ambilight:** the sticks follow the colors on your screen, as before, but smoother. In dark scenes they keep a faint glow instead of going off suddenly.
  - **Reactions:** direction light (the LEDs on the side you push the stick light up), trigger glow (the harder you press L2 or R2, the brighter that stick gets) and button flash (up to 12 buttons, each in a color you choose). L2 and R2 with a color tint their stick more and more the harder you press. Reactions have their own brightness and work on top of a color or an effect, or on their own. Games see no difference.
- **Each LED on its own.** Each stick has 4 LEDs. To light them one by one, StickLab starts a small helper program, the same way Curve mode does. It works on the Odin 3 with firmware 1.0.0.187 and on the Odin 3 Portal. On other firmware, colors and effects use one color per stick.
- **Profiles keep their light.** Saving a profile now also saves its light, and switching profiles, also from the tile, switches the light too. Older profiles leave the light as it is. "Restore everything" also gives back the light color you had before StickLab.
- **Support for the Odin 3 Portal:** deadzone, Auto-Set, sensitivity, trigger deadzone, M1/M2, profiles, the Quick Settings tile, the live view, light effects and Ambilight. Curve mode is Odin 3 only for now, on the Portal there is no switch for it.
- **Updates from inside the app:** once a day StickLab checks GitHub for a new version and shows what changed. One tap on Update downloads it, checks it and installs it. The first time, Android asks you to allow StickLab to install apps. You can turn the daily check off in the Settings tab.
- **A clear message** if a profile cannot be saved because a deadzone above 20 % is set in the Odin menu.

### Changed

- **StickLab turns on the "Joystick light" tile** when you choose a light. If you turn the tile off, the sticks stay dark until you turn it on again.
- **StickLab now uses the internet,** but only to check and download its own releases from GitHub. Nothing about you or your device is sent.
- **Transparent status bar and navigation bar** on every device.
- **The steps to add the tile by hand** are now behind the "By hand" button in the Settings tab.

### Fixed

- **Saving a profile works if M1 or M2 was never changed.** StickLab 2.0 said "M1/M2 could not be read" if a button was never set in the Odin menu or if M2 was set to "Default".
- **"Default" for M2 is now the real default.** 2.0 gave M2 the default of M1.
- **"Restore everything" also works on an Odin where some values were never changed.** StickLab now remembers the value that is really active before it changes anything.
- **The deadzone sliders start at the active value** if the deadzone was never changed in the Odin menu. Before, they showed 2 %.

### Known limitations

- After a restart of your Odin, light effects and reactions start again when you open StickLab.
- At very low brightness, effects look less smooth.
- Reactions pause while Ambilight is running.
- "Restore everything" does not turn the "Joystick light" tile off again if StickLab turned it on.

### Updating from 1.0 or 2.0

These versions cannot look for updates yet. Install 2.1 by hand once, over your current version. After that, StickLab tells you about new versions.

## 2.0 (2026-11-06)

A complete rework: StickLab now covers sticks, triggers, buttons and lights, and all of it fits into profiles.

### Fixed

- **Deadzone changes work right away.** In 1.0 a new deadzone only took effect after restarting the Odin. Now it applies as soon as you press Apply, and it stays after a restart.
- **The screen shows what is really active.** The value comes from the Odin itself, not from the last slider position.
- **Reset goes back to your own values.** "Restore original" brings back what was set when you first opened StickLab, not a factory default.
- **Pressing the button that Android treats as Back no longer closes the app by accident.**

### Added

- **Profiles:** up to 4 named profiles with a color. Switching sets all values at once and flashes the stick LEDs in the profile color.
- **Quick Settings tile:** switch profiles without opening StickLab.
- **Auto-Set:** measures how far your sticks stay off center after you let go in 8 directions, suggests a deadzone and checks it before you apply it.
- **Finer deadzone:** steps of 0.1 % instead of 0.5 %.
- **Sensitivity and trigger deadzone** for each stick and for L2/R2, in the same ranges as the Odin menu.
- **M1 and M2:** all 22 entries of the Odin menu, shown on a picture of your Odin with the names printed on your buttons.
- **Live view:** where the sticks and triggers are, exactly as games get them.
- **Curve mode (experimental, off by default):** a virtual controller that applies your settings in every game:
  - response curves: Linear, Precision, Fast, S-Curve, Shooter, or your own with 3 to 5 points
  - outer deadzone: full output before the stick reaches the end
  - anti-deadzone: skips the deadzone built into a game
  - full L2/R2 output from part of the way
- **Restore everything:** brings back every value from before StickLab and stops Curve mode. Works by touch, also when the controller does not respond.
- **Device check:** on other devices StickLab sends nothing. Curve mode only runs on tested firmware.
- **Backgrounds:** Neon, Ocean, Ember and Graphite.

### Changed

- **New interface:** dark design with side navigation, made for landscape, no scrolling, usable by touch and D-pad.
- **In the Sticks tab the left stick only shows its position,** so you can check for drift without moving anything. D-pad and touch keep working there.
- **Ambilight reminds you** when the "Joystick light" tile in Quick Settings is off, because the LEDs stay dark without it.

### Known limitations

- Curve mode is experimental and runs on firmware 1.0.0.187. It has been tested in games through GameNative, the virtual controller also with GeForce NOW. Other games and emulators may treat it differently. On other firmware it stays off.
- Turn Curve mode on before starting a game. Switching during a game can make the game lose the controller.
- Only the AYN Odin 3 is supported. Support for the Odin 2 Portal may come later.

### Updating from 1.0

Install 2.0 over your current version. Downgrading to 1.0 needs an uninstall.

## 1.0 (2026-10-06)

First release: deadzone for both sticks from 0 to 20 %, Ambilight for the stick LEDs with fine tuning, English and German.
