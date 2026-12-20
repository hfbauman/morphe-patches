# Custom Morphe Patches (Colgate Connect & HotWired)

Custom Morphe patches by **hfbauman**:
- **Colgate Connect** (`com.colgate.hum` `2.27.0`): offline survival, local database backup/restore, custom branding, and side-by-side package renaming.
- **HotWired** (`com.hotwired.mec` `1.1.4`): Android Auto IoT support (`CarAppService`) to control paired heated gear zones (Off, Low, Medium, High, Max, and `-1`/`+1` steps) directly from your Android Auto head unit.

> **HotWired Android Auto note:** Because patched apps are sideloaded, enable **Unknown sources** in Android Auto (**Settings → tap Version 10× → Developer settings → Unknown sources**) so HotWired appears in Android Auto.

## How to use these patches

Tap the button below, or manually add this repository URL to **Morphe Manager** (`Sources -> + -> Remote`):

`https://github.com/hfbauman/morphe-patches`

<a href="https://morphe.software/add-source?github=hfbauman/morphe-patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## Patches list

<!-- PATCHES_START -->
> **[v1.1.0-dev.2](https://github.com/hfbauman/morphe-patches/releases/tag/v1.1.0-dev.2)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`dev`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**7 patches** across **2 apps**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**Colgate Connect**](PATCHES.md#colgate-connect-comcolgatehum) | 5 | `2.27.0` | [`com.colgate.hum`](https://play.google.com/store/apps/details?id=com.colgate.hum) |
| 2 | [**HotWired**](PATCHES.md#hotwired-comhotwiredmec) | 2 | `1.1.4` | [`com.hotwired.mec`](https://play.google.com/store/apps/details?id=com.hotwired.mec) |
<!-- PATCHES_END -->

## Building locally

1. Add a GitHub Personal Access Token (`read:packages`) to `~/.gradle/gradle.properties`:
   ```properties
   gpr.user=YOUR_GITHUB_USERNAME
   gpr.key=ghp_YOUR_TOKEN
   ```
2. Run:
   ```bash
   ./gradlew :patches:buildAndroid
   ```
3. The built `.mpp` bundle is at `patches/build/libs/patches-*.mpp`.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
