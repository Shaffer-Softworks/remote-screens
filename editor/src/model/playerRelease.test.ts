import { describe, expect, it } from 'vitest'
import { playerReleaseUrl } from './playerRelease'

describe('playerReleaseUrl', () => {
  it('links the add-on release tag for a semver add-on version', () => {
    expect(playerReleaseUrl('0.5.76')).toBe(
      'https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.5.76',
    )
    expect(playerReleaseUrl('v0.5.76')).toBe(
      'https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.5.76',
    )
  })

  it('falls back to the release list when the version is unknown or not semver', () => {
    expect(playerReleaseUrl(undefined)).toBe(
      'https://github.com/Shaffer-Softworks/remote-screens/releases',
    )
    expect(playerReleaseUrl('dev')).toBe(
      'https://github.com/Shaffer-Softworks/remote-screens/releases',
    )
  })
})
