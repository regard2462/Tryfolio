## Tryfolio @FASSUNG@

Practice portfolio with real prices for Windows, Linux and macOS.

| File | System | How to use |
|---|---|---|
| `Tryfolio-@VERSION@-windows-x64.msi` | Windows 10 and 11, 64 bit | Installer: double-click, installs for your user account |
| `Tryfolio-@VERSION@-windows-x64-portabel.zip` | Windows 10 and 11, 64 bit | No installation: unzip, then start `Tryfolio\Tryfolio.exe` |
| `tryfolio_@VERSION@_amd64.deb` | Debian, Ubuntu, Linux Mint, 64 bit | Installer: `sudo apt install ./tryfolio_@VERSION@_amd64.deb` |
| `tryfolio-@VERSION@-linux-x64.tar.gz` | Other Linux systems, 64 bit | No installation: unpack, then start `Tryfolio/bin/Tryfolio` |
| `Tryfolio-@VERSION@-mac-arm64.zip` | macOS on Apple Silicon (M1 and newer) | No installation: unzip, then move `Tryfolio.app` to Applications |
| `Tryfolio-@VERSION@-mac-x64.zip` | macOS on Intel processors | No installation: unzip, then move `Tryfolio.app` to Applications |
| `SHA256-windows.txt`, `SHA256-linux.txt`, `SHA256-mac.txt`, `SHA256-mac-intel.txt` | | SHA-256 checksums of the files above |

The packages are not signed. Windows SmartScreen may show a warning: choose "More info", then "Run anyway".

macOS shows a Gatekeeper warning because the app is not notarised by Apple:

- macOS 15 and later: open the app once and dismiss the warning. Then go to System Settings, Privacy & Security, scroll to Security and choose "Open Anyway". Confirm with your password.
- macOS 14 and earlier: control-click the app and choose "Open", then "Open" again.
- If macOS says the app is damaged: run `xattr -dr com.apple.quarantine /Applications/Tryfolio.app` in Terminal, then open it again.

Your data stays on your computer, also across updates: Windows `%APPDATA%\Tryfolio`, macOS `~/Library/Application Support/Tryfolio`, Linux `~/.local/share/tryfolio`.
