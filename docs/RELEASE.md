# Release signing

> **Status: deferred.** v0.x APKs are debug-signed because the app hasn't been
> through end-to-end smoke testing yet. Switch to a real release keystore
> once the app is stable enough that real users will install it and care
> about upgrading without uninstall+reinstall.

## Why bother (when the time comes)

A real release keystore gives you:

- **Seamless upgrades.** Same signature = Android allows in-place update. With debug-signed APKs (or worse, a regenerated debug keystore), every version bump means uninstall + reinstall, losing user data.
- **Stable app identity.** Your key's fingerprint *is* the app's identity to Android. Anyone can verify provenance with `apksigner verify --print-certs`.
- **Future store eligibility.** F-Droid and Play Store both require a stable signing key. The first version you upload locks you in.

For sideload-on-GitHub-Releases distribution, the upgrade path (#1) is the practical motivator. Everything else is a freebie.

## The non-obvious risk

The release keystore is the **permanent identity** of the app on Android. Lose it (or generate a new one), and every existing user has to uninstall (losing data) to install the new version. There is no recovery. Treat it like a master password you can never reset — back it up in at least two places (encrypted USB, password manager attachment, encrypted cloud).

## One-time setup (when ready)

### 1. Generate the keystore

```bash
mkdir -p ~/.android-keystores
keytool -genkeypair -v \
  -keystore ~/.android-keystores/neuralaunchai-release.jks \
  -alias neuralaunchai \
  -keyalg RSA -keysize 4096 -validity 36500 \
  -storetype PKCS12 \
  -dname "CN=saintorphan, O=NeuraLaunchAI, C=US"
```

`-validity 36500` = 100 years. Don't go shorter; if the cert expires, your app is also stranded.

You'll be prompted for a store password and key password. Use a strong password and **save it in your password manager immediately**. Same outcome as losing the keystore if you lose the password.

### 2. Back it up

- Local copy: `~/.android-keystores/neuralaunchai-release.jks`
- Encrypted USB: copy the file
- Password manager: attach the keystore file to a vault entry that also stores both passwords
- (Optional) encrypted cloud: pCloud Crypto, Cryptomator on Dropbox, etc.

The threshold for paranoia is "if a single physical device disappears, do I still have it?" If yes, you're good.

### 3. Patch `build.sh` to opt into release signing

The current `build.sh` auto-generates a debug keystore. Make release signing opt-in via env vars so debug remains the default for local dev:

```bash
# Replace the existing signing block (step 8) with:

if [ -n "${RELEASE_KEYSTORE:-}" ]; then
    KEYSTORE="$RELEASE_KEYSTORE"
    STOREPASS="$RELEASE_STOREPASS"
    KEYALIAS="${RELEASE_KEYALIAS:-neuralaunchai}"
    KEYPASS="${RELEASE_KEYPASS:-$RELEASE_STOREPASS}"
    APK_OUT="$OUT/neuralaunchai-release.apk"
    echo "  Using release keystore: $KEYSTORE"
else
    KEYSTORE="$ROOT/debug.keystore"
    STOREPASS="android"
    KEYALIAS="androiddebugkey"
    KEYPASS="android"
    if [ ! -f "$KEYSTORE" ]; then
        echo "  Generating debug keystore..."
        keytool -genkeypair -v \
            -keystore "$KEYSTORE" \
            -alias "$KEYALIAS" \
            -keyalg RSA -keysize 2048 -validity 10000 \
            -storepass "$STOREPASS" -keypass "$KEYPASS" \
            -dname "CN=Android Debug,O=Android,C=US" 2>&1 | tail -3
    fi
fi

apksigner sign \
    --ks "$KEYSTORE" \
    --ks-pass "pass:$STOREPASS" \
    --ks-key-alias "$KEYALIAS" \
    --key-pass "pass:$KEYPASS" \
    --out "$APK_OUT" \
    "$OUT/app-aligned.apk"
```

### 4. Build a signed release locally

```bash
RELEASE_KEYSTORE=~/.android-keystores/neuralaunchai-release.jks \
RELEASE_STOREPASS='your-store-pass' \
RELEASE_KEYPASS='your-key-pass' \
bash build.sh
# → build/neuralaunchai-release.apk
```

### 5. Verify the signature

```bash
apksigner verify --print-certs build/neuralaunchai-release.apk
# Should show your CN=saintorphan cert, NOT "Android Debug"
```

### 6. Publish via GitHub Releases

```bash
SHA=$(sha256sum build/neuralaunchai-release.apk | awk '{print $1}')
gh release create v0.1.0 build/neuralaunchai-release.apk \
  --title "v0.1.0" \
  --notes "First release.

SHA256: \`$SHA\`

Verify with:
\`\`\`
apksigner verify --print-certs neuralaunchai-release.apk
\`\`\`"
```

## CI signing (later, when this matters)

For automated builds in GitHub Actions:

1. Base64-encode the keystore once: `base64 < ~/.android-keystores/neuralaunchai-release.jks | tr -d '\n' | pbcopy`
2. Paste into a repo secret named `RELEASE_KEYSTORE_B64`
3. Add secrets `RELEASE_STOREPASS` and `RELEASE_KEYPASS` (the passwords)
4. In the workflow, decode and use:

```yaml
- name: Decode keystore
  run: echo "${{ secrets.RELEASE_KEYSTORE_B64 }}" | base64 -d > /tmp/release.jks
- name: Build release APK
  env:
    RELEASE_KEYSTORE: /tmp/release.jks
    RELEASE_STOREPASS: ${{ secrets.RELEASE_STOREPASS }}
    RELEASE_KEYPASS: ${{ secrets.RELEASE_KEYPASS }}
  run: bash build.sh
```

The keystore file is decoded into the runner's tmpfs and discarded when the runner shuts down. Never gets persisted, never shows up in logs (mask the password secrets).

## Migrating existing users

Once you switch from debug-signed to release-signed APKs, **existing installs will not auto-upgrade** — Android will reject the install because the signatures don't match. There is no migration path; users must uninstall the debug-signed version (losing app data) and install the release-signed version.

This is a one-time cost. Make it loud in the v0.x → v1.0 release notes:

> **⚠️ Upgrading from any v0.x build:** Uninstall the previous version first. v1.0 is signed with a release key; Android will reject the install otherwise. Your settings/services will be lost.

If you have many users by this point, consider exporting/importing settings JSON as a feature first to soften the blow.
