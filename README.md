# Switchboard

An Android app for self-hosters: start, stop, status-check, and live-tail any service running on a machine you own, all from your phone, over Tailscale.

Three card types per service:
- **Triplet** — Start / Stop / Status buttons (for long-running services like inference servers, media servers, dev tools)
- **One-shot** — single Run button (for ad-hoc commands like reboots, wake-on-LAN, manual jobs)
- **Live log** — optional per-service `tail -f` stream that opens in a tabbed log viewer

Bundled templates for the most common self-hosted things; bring your own commands for the rest.

## What it does

- **Per-service control cards** — name + buttons + host info, list view of everything you run
- **Tailscale SSH** as the default auth path — no SSH keys to manage if your tailnet has SSH ACLs set up. Optional private-key auth for non-tailnet hosts
- **One-tap Tailscale Serve setup** — exposes your service over HTTPS so Chrome's secure-context APIs (clipboard, file pickers) work
- **Status check is a port probe from your phone** — works on any host OS, catches hung-process states that `pgrep` would miss
- **Live log tabs** — opt in per service via a `tail -f` command; multiple streams run concurrently, switch between them with a tab bar
- **Per-service host** — mix-and-match machines (CPU box for one service, GPU box for another)
- **PR-friendly templates** — see [`app/src/main/assets/templates.json`](app/src/main/assets/templates.json)

## Requirements

- **Android 8.0+ (API 26)**
- **A [Tailscale](https://tailscale.com) account**, signed in on the phone *and* the host
- **A host running** the service(s) you want to control, with SSH reachable
  - Recommended: `tailscale up --ssh` on the host (Tailscale SSH; no key management)
  - Alternative: regular SSH server with a private key you control

That's it. **Tailscale is the only hard dependency** when you use Tailscale auth mode. The app shows a banner and blocks all actions if Tailscale is signed out.

## Bundled templates

Out of the box, with sensible defaults for Linux + Windows (macOS partial):

| Service | Type | Notes |
|---|---|---|
| SillyTavern | Triplet | LLM frontend |
| Stable Diffusion WebUI Forge | Triplet | Image generation |
| Wan2GP | Triplet | Video generation |
| Ollama | Triplet | Local LLM server |
| vLLM | Triplet (Linux) | High-throughput LLM serving |
| Jellyfin | Triplet | Media server (systemd) |
| Syncthing | Triplet | File sync (systemd --user) |
| code-server | Triplet | VSCode in browser |
| Reboot host | One-shot | `sudo reboot` etc. |
| Wake-on-LAN | One-shot | Run from a third box |

Adding more is a PR away.

## Install

Pre-built APKs are published to [Releases](../../releases) (TBD). Sideload:

```bash
adb install switchboard-debug.apk
# or open the APK on your phone in a file manager
```

The current build is signed with a debug keystore. See [docs/RELEASE.md](docs/RELEASE.md) for the deferred plan to switch to a real release keystore.

## First-run walkthrough

1. **Open the app.** If a red banner says "Tailscale not connected," tap **Open Tailscale**, sign in, then **Recheck**.
2. **Tap Settings.** Set:
   - *Default user* — your username on the host (e.g. `alice`)
   - *Default host* — your host's Tailscale name (e.g. `gpu-box`) or LAN IP
   - *Auth mode* — "Tailscale SSH" if your host runs `tailscale up --ssh`, otherwise "Private key" and paste a PEM
3. **Tap + Add.** Pick a template from the dropdown, or pick "(Custom)" and fill in your own commands. Adjust paths to match your install. Save.
4. **Tap Start** (or **Run** for one-shots). The bottom log pane streams the SSH session output.
5. **Live logs:** if your card has a log command (templates pre-fill this), use **⋮ → Start live log stream**. Opens a tabbed viewer that streams the log in real time. Multiple services can stream simultaneously.
6. **HTTPS exposure:** **⋮ → Set up Tailscale Serve** SSHes in and runs the right `tailscale serve --bg --https=…` for you.

## Why HTTPS matters (for service UIs)

Modern web UIs (SillyTavern character imports, Forge image uploads, Jellyfin clients, code-server) rely on **secure-context APIs** — clipboard, file/folder pickers, drag-drop, secure cookies — which silently refuse HTTP. Chrome on Android also auto-upgrades `*.ts.net` hostnames to HTTPS via HSTS, so plain `http://hostname:port` is fragile.

The app's **Tailscale Serve setup** automates the host-side HTTPS layer. If you don't use Tailscale, see the [HTTPS without Tailscale](#https-without-tailscale) options below.

### HTTPS without Tailscale

In key-auth mode, the app still works against any reachable SSH host, but **HTTPS is your responsibility**. Realistic options:

| Option | Setup | Pros | Cons |
|---|---|---|---|
| [Cloudflare Tunnel](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/) | Install `cloudflared`, log in, run `cloudflared tunnel --url http://localhost:PORT` | Zero ports open; free; auto HTTPS | Traffic transits Cloudflare |
| Caddy + Let's Encrypt | One-line `Caddyfile` | Real cert; full control | Needs a public domain + ports 80/443 |
| nginx + Let's Encrypt | More config | Same as Caddy | More config |
| Self-signed cert | Local CA via `mkcert` | Works on devices that import the CA | Browser warnings everywhere else |

Set one up, point the card's *Status URL* at the resulting HTTPS endpoint, and you're done.

## Host-side setup

Recommended once per host using Tailscale SSH:

```bash
# Enable Tailscale SSH so the app can auth without keys
tailscale up --ssh

# Allow your user to run `tailscale` without sudo (so Tailscale Serve setup works)
sudo tailscale set --operator=$USER
```

For Windows: `tailscale.exe up --ssh` works the same. PowerShell users may need to adapt template *Start commands* (Linux/macOS templates assume `bash`; Windows templates assume `cmd.exe`).

## Adding a template

Open a PR to [`app/src/main/assets/templates.json`](app/src/main/assets/templates.json). Schema:

```json
{
  "key": "myservice",
  "displayName": "My Service",
  "kind": "TRIPLET",
  "internalPort": 8080,
  "defaultExposurePort": 8451,
  "statusUrlTemplate": "https://{host}:8451/",
  "logTailCommand": "tail -f /var/log/myservice.log",
  "perOs": {
    "linux":   { "start": "...", "stop": "..." },
    "windows": { "start": "...", "stop": "..." },
    "macos":   { "start": "...", "stop": "..." }
  }
}
```

For one-shot cards (no stop/status/ports), set `kind: "ONE_SHOT"` and leave the unused fields zero/empty.

Keep commands conservative — assume the canonical install method (git-clone, official installer, distro package), not Docker/Pinokio/Conda. Users will edit paths to match their setup.

## Building from source

This project builds **directly inside Termux on Android** — no Android Studio, no Gradle. The chain uses `aapt2`, `kotlinc`, `d8`, `apksigner` from Termux packages.

```bash
pkg install -y aapt2 kotlin openjdk-17 zipalign apksigner
# Place the Android 34 platform JAR at platform/android-34-ext12/android.jar
# Place jsch.jar at libs/jsch.jar (https://mvnrepository.com/artifact/com.github.mwiede/jsch)
bash build.sh
# → build/switchboard-debug.apk
```

A standard Gradle / Android Studio build is a TODO — PRs welcome.

## How it works (for the curious)

- `MainActivity.kt` — UI, dynamic service rows, dialogs, Tailscale gate
- `Service.kt` / `Prefs.kt` — data model + JSON-in-SharedPreferences persistence
- `Templates.kt` + `assets/templates.json` — bundled starter configs
- `SshRunner.kt` — JSch-based SSH; OS-aware command wrapping (`bash -lc` for Linux/macOS, raw passthrough for Windows)
- `TailscaleCheck.kt` — 1.5s TCP probe to `100.100.100.100:53` (Tailscale's MagicDNS resolver, only routable when the tailnet is up & authed)
- `LogStreamManager.kt` — singleton owning persistent `tail -f` SSH sessions, with bounded in-memory buffers
- `LogsActivity.kt` — tabbed live-log viewer; one tab per active stream

Status checks bypass SSH entirely — they're a `GET` against the configured status URL from the phone over Tailscale. OS-agnostic, fast, catches hung processes.

## License

[MIT](LICENSE)

## Acknowledgements

JSch by Atsuhiko Yamanaka. Built and tested on Termux for Android.
