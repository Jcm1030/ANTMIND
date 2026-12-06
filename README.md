# ANTMIND

ANTMIND is an Android companion application for **The Ants: Underground Kingdom**. It combines screen capture, on-device OCR, colony observations, a local SQLite database, Gemini-assisted recommendations, a floating assistant, and carefully gated Android accessibility gestures.

## Current development status

The current priority is improving visual building recognition and target-position accuracy. OCR can identify some building names and levels, but OCR label coordinates are not reliable building-body tap coordinates. Building selection taps must remain paused until visual targets are accurately detected and verified.

Implemented areas include:
- Floating assistant and compact action center
- User-authorized MediaProjection screen capture
- Google ML Kit text recognition
- Colony observations, tasks, reminders, and SQLite storage
- Screen layout and control heuristics
- Gemini briefing and advisory proposals
- Accessibility gesture service with foreground and cooldown checks
- Building name/level observations and upgrade-option analysis
- Worker-gated, one-action upgrade workflow and outcome verification

Planned work includes accurate building-body detection, robust individual building inventory, Evolution automation, creature hunting, and March Troop management.

## Project configuration

This repository preserves the existing CodeAssist Android project structure:
- Kotlin
- Android Views (not Jetpack Compose)
- Package: `com.antmind.tauk`
- Minimum API: 26
- Target / compile SDK: 36
- ML Kit Text Recognition: `16.0.1`

The project is developed on an Android phone using CodeAssist. Its app module configuration is in `app/module.toml`.

## Build and setup

Open this repository/project in the Android CodeAssist environment and use its Android app debug build task. Grant screen-capture permission when starting recognition and enable the ANTMIND accessibility service only when you intend to use its controlled interactions.

Gemini API keys must be supplied by the user at runtime and stored through the Android Keystore-backed key store. Never commit API keys, signing keys, local databases, or generated APK/build output.

## Safety and operating scope

- Game-specific recognition and interactions are restricted to The Ants package `com.star.union.planetant`.
- Screen capture requires Android user authorization.
- Gestures must use fresh, verified targets and must not be repeated blindly.
- Never select premium-currency upgrade options.
- Stop building upgrades when no workers are available.
- Do not implement anti-cheat evasion, identity spoofing, or concealment.
- Treat OCR detections as observations, not guaranteed colony totals.

## Source layout

Kotlin source is under `app/src/main/kotlin/com/antmind/tauk/`. Android resources and the manifest are under `app/src/main/res/` and `app/src/main/AndroidManifest.xml`.
