# WatchIT — Project Guardrails & Release Workflow

## Branding & Platforms
- App name: **WatchIT** (Universal single APK supporting **Google TV / Android TV** and **Android Phones & Tablets**).
- Keep `android.software.leanback` and `android.hardware.touchscreen` set to `android:required="false"` in `app/src/main/AndroidManifest.xml`, with both `LEANBACK_LAUNCHER` and `LAUNCHER` intent categories and adaptive UI (`LocalAdaptiveLayout`).
- Never use `androidx.tv.material3` clickable components (`Button`, `OutlinedButton`, clickable `Surface`) because `tvClickable` ignores touch input on phones; always use `UniversalClickableSurface`, `UniversalPrimaryButton`, and `UniversalOutlinedButton` from `ui/components/UniversalControls.kt` for full touch + D-pad support.
- Logo assets: TV character reading a TV Guide (`res/mipmap-*/ic_launcher.png`, `res/drawable-nodpi/watchit_logo.png`, `res/drawable-xhdpi/tv_banner.png`, and `docs/assets/`).

## Buy Me a Tea Policy
- Optional voluntary tips use direct external PayPal.Me links (`https://paypal.me/IdanDrinksTea`) labeled **"Buy Me a Tea"** (never "Donate" or "Donation"), with zero locked features, zero ads, and no Play Billing SDK.
- Always provide a TV-safe clipboard fallback when no browser is installed on Google TV.

## Security & Secret Hygiene
- Never commit `local.properties`, keystores (`*.jks`, `keystore.properties`), personal EPG credentials, or personal email addresses.
- Use GitHub noreply commit metadata (`idan-fun@users.noreply.github.com`) and review `git diff --cached` before pushing.

## Automatic GitHub & GitHub Pages Updates
- Update the GitHub repository (`idan-fun/WatchIT`) and GitHub Pages site (`docs/index.html`, `docs/downloads/watchit-universal.apk`, SHA-256 checksum, and `README.md`) with every change.
