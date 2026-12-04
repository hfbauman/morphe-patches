# Colgate Connect & Custom Morphe Patches

Custom Morphe patches by **hfbauman**, including offline survival, local backup/restore, custom branding, and side-by-side package renaming patches for **Colgate Connect** (`com.colgate.hum` `2.27.0`).

## How to use these patches

Tap the button below, or manually add this repository URL to **Morphe Manager** (`Sources -> + -> Remote`):

`https://github.com/hfbauman/morphe-patches`

<a href="https://morphe.software/add-source?github=hfbauman/morphe-patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## Patches list

<!-- PATCHES_START -->
#### A list of patches will automatically be generated here after the first release is published.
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
