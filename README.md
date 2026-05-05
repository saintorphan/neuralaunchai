# NeuraLaunchAI

An Android app to start, stop, and check the status of self-hosted AI inference servers (SillyTavern, Forge, Wan2GP, Ollama, vLLM, etc.) running on your own machine — over Tailscale.

You bring a Tailscale account and a host running the inference server. The app does the rest.

## What it does

- **Per-service start / stop / status buttons** on a single phone screen
- **Tailscale SSH** as the default auth path — no SSH keys to manage if your tailnet has SSH ACLs set up. Optional private-key auth for non-tailnet hosts
- **One-tap Tailscale Serve setup** — exposes your service over HTTPS so Chrome's secure-context APIs (clipboard, file pickers) work
- **Status check is a port probe from your phone** — works on any host OS, catches hung-process states that `pgrep` would miss
- **Per-service host** — mix-and-match machines (CPU box for SillyTavern, GPU box for Forge)
- **Bundled templates** for popular inference servers, on Linux and Windows. Mac partial. Templates are PR-friendly JSON — see [`app/src/main/assets/templates.json`](app/src/main/assets/templates.json)

## Requirements

- **Android 8.0+ (API 26)**
- **A [Tailscale](https://tailscale.com) account**, signed in on the phone *and* the host
- **A host running** at least one inference server, with SSH reachable
  - Recommended: `tailscale up --ssh` on the host (Tailscale SSH; no key management)
  - Alternative: regular SSH server with a private key you control

That's it. **Tailscale is the only hard dependency.** Without it, the app shows a banner and blocks all actions in Tailscale auth mode.

## Install

Pre-built APKs are published to [Releases](../../releases) (TBD). Sideload:

```bash
adb install neuralaunchai-debug.apk
# or open the APK on your phone in a file manager
```

The current build is signed with a debug keystore. **For a public release, sign with a real release key.**

## First-run walkthrough

1. **Open the app.** If a red banner says "Tailscale not connected," tap **Open Tailscale**, sign in, then **Recheck**.
2. **Tap Settings.** Set:
   - *Default user* — your username on the host (e.g. `alice`)
   - *Default host* — your host's Tailscale name (e.g. `gpu-box`) or LAN IP
   - *Auth mode* — "Tailscale SSH" if your host runs `tailscale up --ssh`, otherwise "Private key" and paste a PEM
3. **Tap + Add.** Pick a template from the dropdown (e.g. *SillyTavern*). Adjust the install path in the *Start command* if it's not `~/SillyTavern`. Save.
4. **Tap Start.** The log pane streams stdout/stderr from the SSH session. The service starts in the background on the host.
5. **Optional — set up Tailscale Serve** so you get a real HTTPS URL: tap **⋮ → Set up Tailscale Serve**. The app SSHes in and runs the right `tailscale serve --bg --https=…` for you.
6. **Tap Status** to confirm the service is responding (port probe from the phone, no SSH).

## Why HTTPS matters

Modern inference UIs (SillyTavern character imports, Forge image uploads, Wan2GP file pickers) lean on **secure-context APIs** — clipboard, file/folder pickers, drag-drop, secure cookies. These silently fail or refuse to work over plain HTTP. On top of that, Chrome on Android increasingly auto-upgrades `*.ts.net` hostnames to HTTPS via HSTS, so plain `http://hostname:port` is fragile even for simple UIs.

The app pushes the **HTTPS-via-Tailscale-Serve** path as the default for this reason.

### What if I'm using key auth, not Tailscale SSH?

Tailscale Serve still works regardless of how the app authenticates the SSH session — as long as **Tailscale is running on the host**, the **Set up Tailscale Serve** action works. Auth mode and exposure are independent.

If your host has **no Tailscale at all**, HTTPS is on you. Realistic options ranked by friction:

| Option | Setup | Pros | Cons |
|---|---|---|---|
| [Cloudflare Tunnel](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/) | Install `cloudflared`, log in, run `cloudflared tunnel --url http://localhost:PORT` | Zero ports open; free; auto HTTPS | Traffic transits Cloudflare |
| Caddy + Let's Encrypt | One-line `Caddyfile` | Real cert; full control | Needs a public domain + ports 80/443 |
| nginx + Let's Encrypt | More config | Same as Caddy | More config |
| Self-signed cert | Local CA via `mkcert` | Works on devices that import the CA | Browser warnings everywhere else |

The app doesn't try to automate any of these — they're stateful per-host config. Set one up, point the service's *Status URL* at the resulting HTTPS endpoint, and you're done.

## Host-side setup

Recommended once per host:

```bash
# Enable Tailscale SSH so the app can auth without keys
tailscale up --ssh

# Allow your user to run `tailscale` without sudo (so Tailscale Serve setup works)
sudo tailscale set --operator=$USER
```

For Windows: `tailscale.exe up --ssh` works the same. PowerShell users may need to adapt template *Start commands* (templates assume `cmd.exe`).

## Templates

Bundled out of the box (Linux + Windows):

| Service | Template name |
|---|---|
| SillyTavern | `sillytavern` |
| Stable Diffusion WebUI Forge | `forge` |
| Wan2GP | `wan2gp` |
| Ollama | `ollama` |
| vLLM (Linux only for now) | `vllm` |

**Adding a template:** open a PR to [`app/src/main/assets/templates.json`](app/src/main/assets/templates.json). Keep commands conservative — assume the canonical install method (git-clone or official installer), not Docker/Pinokio/Conda.

## Building from source

This project builds **directly inside Termux on Android** — no Android Studio, no Gradle. The chain uses `aapt2`, `kotlinc`, `d8`, `apksigner` from Termux packages.

To build:

```bash
pkg install -y aapt2 kotlin openjdk-17 zipalign apksigner
# Place the Android 34 platform JAR at platform/android-34-ext12/android.jar
# Place jsch.jar at libs/jsch.jar (https://mvnrepository.com/artifact/com.github.mwiede/jsch)
bash build.sh
# → build/neuralaunchai-debug.apk
```

A standard Gradle / Android Studio build is a TODO — PRs welcome.

## How it works (for the curious)

- `MainActivity.kt` — UI, dynamic service rows, dialogs, Tailscale gate
- `Service.kt` / `Prefs.kt` — data model + JSON-in-SharedPreferences persistence
- `Templates.kt` + `assets/templates.json` — bundled starter configs
- `SshRunner.kt` — JSch-based SSH; OS-aware command wrapping (`bash -lc` for Linux/macOS, raw passthrough for Windows)
- `TailscaleCheck.kt` — 1.5s TCP probe to `100.100.100.100:53` (Tailscale's MagicDNS resolver, only routable when the tailnet is up & authed)

Status checks bypass SSH entirely — they're a `GET` against the configured status URL from the phone over Tailscale. OS-agnostic, fast, catches hung processes.

## License

[MIT](LICENSE)

## Acknowledgements

JSch by Atsuhiko Yamanaka. Built and tested on Termux for Android.
