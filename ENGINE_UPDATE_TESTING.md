# Engine Update System - Testing Guide

> Last Updated: 2026-02-25


## How Version Checking Works

The `EngineUpdateManager` now intelligently checks for updates before downloading:

### 1. Version Comparison Logic

```kotlin
isNewerVersion("1.37.0", "1.36.0") // Returns: true (update available)
isNewerVersion("1.37.0", "1.37.0") // Returns: false (already latest)
isNewerVersion("1.36.0", "1.37.0") // Returns: false (current is newer)
isNewerVersion("2.0.0", "1.37.0")  // Returns: true (major version bump)
```

### 2. Update Flow

```
User clicks "Update Engine"
         ↓
Fetch manifest.json from GitHub
         ↓
Parse version: "1.37.0"
         ↓
Compare with current: "Bundled" or "1.36.0"
         ↓
┌─────────────────────┬──────────────────────┐
│   Newer Available   │   Already Latest     │
├─────────────────────┼──────────────────────┤
│ Download ZIP        │ Show "Up to date"    │
│ Extract to private  │ Return false         │
│ Save version.txt    │                      │
│ Return true         │                      │
└─────────────────────┴──────────────────────┘
```

### 3. Testing the System

#### Check Current Version
In the Settings screen, the current version is displayed:
- **"Bundled"** = Using the engine packaged with the APK
- **"1.37.0"** = Using an externally updated engine

#### Trigger an Update
1. Open Settings
2. Scroll to "Engine Management"
3. Click "Update" button
4. Watch the progress bar
5. Check the version label after completion

#### Verify Update Success
After update, check logcat:
```
EngineUpdate: Remote version: 1.37.0, Current: Bundled
EngineUpdate: Downloading engine 1.37.0 from https://github.com/...
EngineUpdate: Extraction complete to /data/data/.../files/engines
```

Next app restart:
```
Aria2: Using EXTERNAL engine: /data/data/.../files/engines/aria2c
```

### 4. Version File Location

The version is stored in:
```
/data/data/com.rabbit.downloader/files/engines/version.txt
```

Content example:
```
1.37.0
```

### 5. Manifest.json Requirements

Your manifest must be hosted at:
```
https://raw.githubusercontent.com/manuelfc1991/rabbit-downloader/main/engines/manifest.json
```

And contain:
```json
{
  "version": "1.37.0",
  "download_url": "https://github.com/.../rabbit-engine-aarch64.zip",
  ...
}
```

### 6. Common Scenarios

| Scenario | Current | Remote | Result |
|----------|---------|--------|--------|
| First install | Bundled | 1.37.0 | ✅ Downloads |
| Up to date | 1.37.0 | 1.37.0 | ⏭️ Skips |
| New version | 1.36.0 | 1.37.0 | ✅ Downloads |
| Downgrade | 1.38.0 | 1.37.0 | ⏭️ Skips |

### 7. Error Handling

If the update fails:
- ❌ Network error → Falls back to bundled engine
- ❌ Invalid manifest → Shows error toast
- ❌ Download interrupted → Keeps current version
- ❌ Extraction fails → Keeps current version

The app will **always** have a working engine (the bundled one) as a fallback.

---

## Next Steps

1. **Upload manifest.json** to your GitHub repo at `main/engines/manifest.json`
2. **Create a GitHub Release** with tag `v1.37.0`
3. **Upload the ZIP** as `rabbit-engine-aarch64.zip` to that release
4. **Test the update** in the app

The system is now production-ready! 🐰✨

---

## Settings UX Notes (2026-02)

- Engine controls are still in the Settings maintenance area.
- In Basic mode, advanced settings are hidden by default; switch to Advanced mode to expose deeper diagnostics/ops controls.
