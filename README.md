# Wi-Fi Data Guard 1.4 (native Android, Kotlin + Jetpack Compose)

## Build the APK with GitHub
1. Copy ALL files of this project into your repo (replace the old ones) and push to `main`.
2. GitHub > Actions > "Build APK" > latest run > Artifacts > `WifiDataGuard-APK`.
3. FIRST install of this version: uninstall the current app once (the signing key changed).
   From now on every new build installs over the old one and keeps your settings.

## Tabs
- Dashboard: usage ring, 7-day chart, monitoring switch, unblock button when VPN block is active.
- Limits: type warning / maximum, press **Save limits**.
- Action: alerts, pop-up, sounds (your limit.mp3 / max_limit.mp3 built in, or any sound/file from the phone),
  stop method (VPN block / open Wi-Fi settings), wait time, repeat, preview buttons.
- Settings: light / dark / system, start on boot, permissions, Xiaomi tips, reset.

## 1.2 changes
- Exact counting with Android's own data-usage stats (allow Usage access once). Fixes huge fake usage on Samsung and other brands.
- Safer fallback counter when Usage access is not allowed.
- Chart shows GB / MB per day. Xiaomi tips removed.
- Lighter monitoring: 30 s screen on, 10 min screen off, 15 s near a limit.

## 1.3
- One AdMob banner at the bottom of the Dashboard (Google TEST ids). Put your own ids in `app/src/main/res/values/strings.xml`.

## 1.4
- Re-stop timer counts from the moment Wi-Fi is switched on again; small usage dips no longer restart an alert cycle.
- Checks run from system alarms plus Android's data-usage threshold callback, so alerts also arrive while the phone sleeps.
- Extra built-in sounds for warning and limit; English / Arabic; APK file is named with its version; Send feedback in Settings.
- Usage chart for 7 days / day (hourly) / month / custom range, with the top 5 apps for the same period.
- Notification shows usage in its title. Reset counter, preview card and help texts removed. Monitoring switch moved to Action.

## Signing (public repo)
The signing key is NOT in the repo. Add these GitHub Secrets (Settings > Secrets and variables > Actions):
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Without them the build still works (debug key).

## 1.4.1
- "Change Wi-Fi connectivity" permission row (Dashboard setup list, Settings, Action tab) opens the page where it is allowed.
- Notification shows only "used / limit" and the progress bar.
- The usage chart and the top 5 apps each have their own 7 days / Day / Month / Custom selector.

## 1.4.2
- Build stops with a clear message if any signing secret is missing or wrong, and checks that the APK carries your key (fingerprint printed in the log).
- Past days/hours/top-apps results are cached, so Day / Month / Custom views open faster.
- Accessibility: section headings, whole-row switches, 48dp chips, spoken names for chart bars and arrows.
- Gradle build cache + parallel builds.

## 1.4.3
- Fixed: the "Change Wi-Fi connectivity" check no longer calls Wi-Fi itself, so the phone's permission pop-up can't loop. The check only reads what is known; Fix opens the permission page like the other permissions.

## 1.5.0
- Targets Android 16 (API 36); builds with AGP 8.13.2 + Gradle 8.13.
- Removed the Accessibility method. Wi-Fi control stays, with a Test button that shows whether the phone allows it.
- Two builds per release: `modern` (Android 16 target) and `classic` (Android 9 target, where Android lets apps switch Wi-Fi off). Same app, same key, they replace each other.
- Stop methods: alert only, Wi-Fi control, VPN block, open Wi-Fi settings (the pop-up has an Open Wi-Fi settings button).
- New "Alarms & reminders" permission row (needed on newer Android for on-time checks while the phone sleeps).
