<p align="center">
  <img src="docs/assets/watchit-banner.png" alt="WatchIT — TV character reading a TV Guide" width="760">
</p>

# WatchIT — Smart EPG Guide for Google TV & Android Phones

**WatchIT** is a universal single-APK Android application built with **Kotlin** and **Jetpack Compose for TV (`androidx.tv:tv-material`)** that runs seamlessly on **Google TV / Android TV** and **Android Phones & Tablets**.

🌐 **Live Site & Interactive Demo:** https://idan-fun.github.io/WatchIT/  
📦 **Universal APK Download:** [watchit-universal.apk](https://idan-fun.github.io/WatchIT/downloads/watchit-universal.apk) (`v1.1.1`, SHA-256: `652ba7a98e166e3976af4f0647c2324e0959f200eecd8f6c6d35ac84cf459ca8`)

## Key Features

- **Universal Google TV + Android Phone Support**:
  - Single APK (`leanback` and `touchscreen` both optional, supports both `LEANBACK_LAUNCHER` and `LAUNCHER`).
  - Left D-pad navigation rail + 3-column 10-foot shelves on Google TV; adaptive bottom navigation bar + responsive portrait/landscape grids on phones.
- **Multi-Source Streaming XMLTV EPG Parser**:
  - Add, edit inline, retry, enable/disable, remove, and refresh one or more XMLTV URLs (`.xml`, `.xml.gz`, and `.zip` auto-detected by magic bytes) concurrently.
  - Streams massive 250 MB+ / 500,000+ programme EPG feeds continuously with live download/channel/program progress, heap-aware memory-bounded retention (preserving A–Z channel diversity without `OutOfMemoryError`), instant Stop/cancellation, and non-blocking navigation.
  - Converts all XMLTV timezone offsets into your device's **local timezone**, normalizes star ratings (`x/10`, `x/5`, `x/100`), infers country/language from tags & channel IDs, isolates per-feed errors, and deduplicates repeated broadcasts across channels and times into a single entry listing all airings.
  - Ships with a built-in today-anchored demo feed so you can explore right away.
- **Today's Recommendations Engine + Automatic IMDb & Rotten Tomatoes Scores**:
  - When an EPG feed omits `<star-rating>` tags, WatchIT automatically extracts inline IMDb/RT ratings and enriches unrated shows with **IMDb** and **Rotten Tomatoes** scores (cached locally with zero API key required, plus optional OMDb API key support).
  - Ranks today's deduplicated programs by program/IMDb/RT rating, local-time relevance (On Now, Starting Soon, Prime Time), premieres/new episodes, and Watchlist genre affinity.
- **Rich Filtering & Sorting**:
  - Filter by **Language**, **Country**, **Genre**, and **Local Time** (`All Today`, `On Now`, `Next 2 Hours`, `Morning`, `Afternoon`, `Prime Time`, `Late Night`, and adjustable `Custom Window` local hours), plus minimum rating and search.
  - Sort by **Recommended**, **Program Rating (High to Low / Low to High)**, or **Broadcast Time (Earliest / Latest)**.
- **Optional "Buy Me a Tea" Tip Jar**:
  - 100% free, zero ads, zero locked features. Optional peer-to-peer tips via [PayPal.Me/IdanDrinksTea](https://paypal.me/IdanDrinksTea) with TV-safe clipboard fallback.

## Build & Install

```bash
# Run unit tests
gradle testDebugUnitTest

# Build universal APK (Google TV + Android Phone)
gradle assembleDebug

# Install on Google TV or Android Phone via ADB
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 🍵 Buy Me a Tea

WatchIT is 100% free with zero ads. If it helped you find something great to watch today, you can optionally support development via [paypal.me/IdanDrinksTea](https://paypal.me/IdanDrinksTea).
