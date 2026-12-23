import { describe, expect, it } from 'vitest'
import { pagesThatFit, pageWindow, tabletState } from './stage'
import type { PlayerStatus } from './types'

describe('pages side by side', () => {
  it('fits as many portrait pages as the room is wide', () => {
    const portrait = { w: 800, h: 1280 }
    // Each page is 375 wide at this height.
    expect(pagesThatFit({ w: 1145, h: 600 }, portrait, 10)).toBe(3)
    expect(pagesThatFit({ w: 1144, h: 600 }, portrait, 10)).toBe(2)
  })

  it('shows the open page even with no room', () => {
    expect(pagesThatFit({ w: 0, h: 0 }, { w: 800, h: 1280 }, 10)).toBe(1)
    expect(pagesThatFit({ w: 100, h: 600 }, { w: 800, h: 1280 }, 10)).toBe(1)
  })

  it('keeps the open page in the run it shows', () => {
    expect(pageWindow(5, 0, 3)).toEqual([0, 1, 2])
    expect(pageWindow(5, 2, 3)).toEqual([1, 2, 3])
    expect(pageWindow(5, 4, 3)).toEqual([2, 3, 4])
    expect(pageWindow(5, 1, 2)).toEqual([1, 2])
    expect(pageWindow(2, 1, 4)).toEqual([0, 1])
    expect(pageWindow(1, 0, 0)).toEqual([0])
  })
})

it('tells a sleeping tablet from an offline one', () => {
  const player = { online: true, awake: true } as PlayerStatus
  expect(tabletState(player)).toBe('online')
  expect(tabletState({ ...player, awake: false })).toBe('standby')
  expect(tabletState({ ...player, online: false })).toBe('offline')
})
