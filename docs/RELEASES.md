# Getting the APK

## Quick test build (every push)

1. Open the repo on GitHub and tap **Actions**.
2. Open the latest **Build** run.
3. Under **Artifacts**, download **tally-debug-apk** and unzip it.
4. Open the `.apk` on your phone and allow installing from this source.

## Release on the Releases page

1. Tap **Actions → Release APK → Run workflow**.
2. When it finishes, open **Releases** on the repo page. The APK is attached there.

Until the signing key below is added, the release contains a debug APK. It installs and works the same, but it can't be updated by a later signed build without uninstalling first.

## Add the signing key (one time, on your computer)

You need Java installed (it includes `keytool`).

1. Create the key. Pick your own passwords and keep them safe; if you lose this file you can't update the app later.

   ```
   keytool -genkeypair -v -keystore tally.jks -alias tally -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Turn the file into text:
   - Windows PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("tally.jks")) | Set-Clipboard`
   - Mac or Linux: `base64 -w0 tally.jks` (on Mac: `base64 -i tally.jks`)

3. On GitHub, open the repo: **Settings → Secrets and variables → Actions → New repository secret**, and add four secrets:

   | Name | Value |
   |---|---|
   | `TALLY_KEYSTORE_BASE64` | the text from step 2 |
   | `TALLY_KEYSTORE_PASSWORD` | the keystore password |
   | `TALLY_KEY_ALIAS` | `tally` |
   | `TALLY_KEY_PASSWORD` | the key password |

4. Run **Release APK** again. The release now has a signed APK.

Never commit `tally.jks` or the passwords to the repo.
