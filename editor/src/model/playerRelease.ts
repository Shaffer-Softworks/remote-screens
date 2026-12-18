const REPOSITORY_RELEASES = 'https://github.com/Shaffer-Softworks/remote-screens/releases'
const SEMVER = /^\d+\.\d+\.\d+([.+-][0-9A-Za-z.-]+)*$/

/**
 * Where to download the player app when the add-on hosts no APK.
 *
 * Add-on releases (tag `v<version>`) carry the APK and are GitHub prereleases, so HACS does not
 * mistake them for integration releases. GitHub's `releases/latest` is then the integration, which
 * has no APK, so link the add-on's own tag, or the release list when the version is unknown.
 */
export function playerReleaseUrl(addonVersion: string | undefined): string {
  const version = addonVersion?.replace(/^v/, '')
  return version && SEMVER.test(version)
    ? `${REPOSITORY_RELEASES}/tag/v${version}`
    : REPOSITORY_RELEASES
}
