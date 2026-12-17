# XENO Virtual Phone

Light virtual space for Android (Galaxy A07 friendly, no AndroidX, ~1 MB).

## What it does
- In-app virtual launcher: list/search installed apps, pin apps to the Virtual Space list.
- **Root mode (optional, default OFF):** creates/starts a real Android secondary user
  (`pm create-user XENO2`), installs apps into it with `pm install-existing --user`,
  and launches them there (`am start --user`). Same APK, same signature, fresh data/account.
  Can also remove an app from the space or delete the whole space.
- **No root:** guides for Samsung Secure Folder, Dual Messenger and Work Profile,
  with a button to open Settings.
- Home-screen "<App> 2" shortcuts (clearly labelled: same data, not a second account).

## Honest limits
- No in-app container/hooking engine (VirtualApp-style): that is heavy and
  signature-checked apps such as Muse still kick out. A real second space
  (Secure Folder or a secondary user) keeps the original signature, so a
  second Muse account can log in there.
- Samsung One UI may block secondary-user creation; then Secure Folder is the way.
- Temporary (KernelSU jailbreak/LKM) root is lost on restart, but a created
  Virtual Space stays on the phone.
- Debug-signed build; not device-tested yet.

Package: `com.xeno.virtualphone` • version 1.0 (1) • minSdk 26 • targetSdk 34
