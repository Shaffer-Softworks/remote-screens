const REPOSITORY_RELEASES = 'https://github.com/Shaffer-Softworks/remote-screens/releases'
const SEMVER = /^\d+\.\d+\.\d+([.+-][0-9A-Za-z.-]+)*$/

/**
 * Where to download the player app when the add-on hosts no APK.
 *
 * Links the release of the running add-on (tag `v<version>`), so the app matches the add-on, or the
 * release list when the version is unknown.
 */
export function playerReleaseUrl(addonVersion: string | undefined): string {
  const version = addonVersion?.replace(/^v/, '')
  return version && SEMVER.test(version)
    ? `${REPOSITORY_RELEASES}/tag/v${version}`
    : REPOSITORY_RELEASES
}
