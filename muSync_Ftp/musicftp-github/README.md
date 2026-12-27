# FTP Music

An Android application for streaming files via FTP from a user-selected folder,
including those on an SD card. The server is read-only and binds to the phone's
local Wi-Fi address.

## Initial Setup

1. Open the app and select your music folder. Grant persistent access via the Android file picker.
2. Connect your phone to your home Wi-Fi and tap "Choose home Wi-Fi."
3. Add "FTP Music" to your Quick Settings panel (one-time setup).
4. Use the displayed IP address xx.xxx.xxx.xxx and port `7896` in other audio player apps to connect to your music library hosted on another phone.
   ｷ From library 𝄞
   ₮ through FTP server 𐙚
   ł into audio player ݁♬

The server starts automatically when the phone connects to the saved Wi-Fi network and stops
upon disconnection. If you stop it manually via Quick Settings, it will remain inactive
until the next time the phone disconnects and reconnects. Android will display a persistent
notification for the service that monitors the network.