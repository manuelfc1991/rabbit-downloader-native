# Aria2 Configuration for Rabbit Downloader

> Last Updated: 2026-02-25


## Overview

Rabbit Downloader now supports custom aria2 configuration through the `aria2.conf` file. This file is bundled with the app and provides additional settings that complement the app's built-in configuration.

## How It Works

1. **On First Launch**: The app copies `aria2.conf` from the app's assets to:
   ```
   /data/data/com.rabbit.downloader/files/aria2.conf
   ```

2. **Configuration Priority**: 
   - Command-line arguments (set by the app) **override** config file settings
   - Config file settings are used for options **not** set by the app
   - This gives you flexibility without breaking app functionality

3. **Editing the Config**:
   - After installation, you can edit the config file using a root file manager or adb
   - Changes take effect after restarting aria2 (restart the app or toggle downloads)

## What the App Controls (Cannot Override via Config)

The following settings are **always** controlled by the app:

### RPC Settings
- `enable-rpc`, `rpc-listen-all`, `rpc-allow-origin-all`
- `rpc-secret`, `rpc-listen-port`, `rpc-max-request-size`

Note: RPC secret management is now privacy-hardened in app UX/storage:
- Secret is stored encrypted in device-backed secure preferences.
- Remote-access notifications mask secret by default.

### Download Settings
- `dir` (download directory)
- `max-concurrent-downloads`
- `max-connection-per-server`, `split`, `min-split-size`
- `file-allocation`, `allow-overwrite`, `auto-file-renaming`

### Network Settings
- `async-dns`, `async-dns-server`
- `timeout`, `connect-timeout`, `retry-wait`, `max-tries`
- `check-certificate`, `http-no-cache`

### BitTorrent Settings
- `listen-port`, `dht-listen-port`, `dht-file-path`
- `enable-dht`, `bt-enable-lpd`, `enable-peer-exchange`
- `bt-save-metadata`, `bt-tracker`, `bt-max-peers`
- `seed-time`, `user-agent`, `peer-agent`, `peer-id-prefix`

### Session Management
- `input-file`, `save-session`, `save-session-interval`

## What You Can Customize

### Performance Tuning
```conf
# Adjust based on your device's RAM (16M-128M)
disk-cache=64M

# Enable memory-mapped I/O for better performance
enable-mmap=true

# Optimize for mobile
optimize-concurrent-downloads=true
```

### Torrent Seeding
```conf
# Seed until 100% uploaded
seed-ratio=1.0

# Seed for 60 minutes after download completes
bt-stop-timeout=60

# Prioritize downloading first and last pieces (for video streaming)
bt-prioritize-piece=head=32M,tail=32M
```

### Debugging
```conf
# Enable detailed logging
log-level=debug
log=/data/data/com.rabbit.downloader/files/aria2.log
```

### Network Optimization
```conf
# Drop slow connections
lowest-speed-limit=1K

# Disable IPv6 if you have connectivity issues
disable-ipv6=true
```

### HTTP/HTTPS Downloads
```conf
# Accept gzip compression
http-accept-gzip=true

# Use filename from Content-Disposition header
content-disposition-default-utf8=true

# Set file modification time from server
remote-time=true
```

### Proxy Settings
```conf
# Use a proxy for all downloads
all-proxy=http://proxy.example.com:8080
all-proxy-user=username
all-proxy-passwd=password
```

## Accessing the Config File

### Method 1: Using ADB (Recommended)
```bash
# Pull the config file to your PC
adb pull /data/data/com.rabbit.downloader/files/aria2.conf

# Edit it with your favorite editor
notepad aria2.conf  # or vim, nano, etc.

# Push it back
adb push aria2.conf /data/data/com.rabbit.downloader/files/
```

### Method 2: Root File Manager
1. Install a root file manager (e.g., Root Explorer, MiXplorer)
2. Navigate to `/data/data/com.rabbit.downloader/files/`
3. Edit `aria2.conf` with the built-in text editor
4. Save and restart the app

### Method 3: Termux (If using Termux aria2c binary)
```bash
# Edit directly
nano /data/data/com.rabbit.downloader/files/aria2.conf
```

## Common Customizations

### For Low-End Devices
```conf
disk-cache=16M
max-download-result=100
bt-max-open-files=50
```

### For High-End Devices
```conf
disk-cache=128M
enable-mmap=true
max-download-result=1000
```

### For Slow Connections
```conf
timeout=30
connect-timeout=30
max-resume-failure-tries=10
```

### For Fast Connections
```conf
# Note: max-connection-per-server is controlled by app
# But you can set these:
lowest-speed-limit=10K
server-stat-timeout=86400
```

### For Privacy-Conscious Users
```conf
# Require encryption for torrents
bt-require-crypto=true
bt-min-crypto-level=arc4

# Use proxy
all-proxy=socks5://127.0.0.1:9050  # Tor example
```

## Troubleshooting

### Config Not Loading
1. Check file exists: `/data/data/com.rabbit.downloader/files/aria2.conf`
2. Check file permissions (should be readable by app)
3. Check logcat for errors: `adb logcat | grep Aria2`

### Settings Not Taking Effect
1. Remember: Command-line args override config file
2. Restart the app completely
3. Check if the setting is in the "overridden" list above

### Syntax Errors
- Each setting must be on its own line
- Format: `option=value` (no spaces around `=`)
- Comments start with `#`
- Boolean values: `true` or `false`
- Numeric values: no quotes needed
- String values: no quotes needed (unless value contains spaces)

## Advanced: Viewing Active Configuration

To see what settings aria2 is actually using:

```bash
# View aria2 process with all arguments
adb shell ps | grep aria2
adb shell cat /proc/$(pidof aria2c)/cmdline | tr '\0' '\n'
```

## References

- [Official aria2 Documentation](https://aria2.github.io/manual/en/html/aria2c.html)
- [aria2 Configuration Examples](https://github.com/aria2/aria2/tree/master/doc)
- Rabbit Downloader GitHub: [Your repo URL here]

## Support

If you have questions or issues with aria2 configuration:
1. Check the logs: `/data/data/com.rabbit.downloader/files/aria2.log`
2. Enable debug logging in the config
3. Report issues on GitHub with your config file and logs
