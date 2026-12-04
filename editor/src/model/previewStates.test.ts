import { describe, expect, it } from 'vitest'
import { previewEntity } from './previewStates'
import type { EntityInfo } from './types'

const entity = (entityId: string, state: string): EntityInfo => ({
  entityId,
  name: entityId,
  state,
  domain: entityId.split('.')[0],
})

describe('previewEntity', () => {
  it('leaves live states alone', () => {
    const lamp = entity('light.lamp', 'off')
    expect(previewEntity(lamp, 'live')).toBe(lamp)
  })

  it('uses each domain’s own words for on and off', () => {
    expect(previewEntity(entity('light.lamp', 'off'), 'on').state).toBe('on')
    expect(previewEntity(entity('cover.blind', 'open'), 'off').state).toBe('closed')
    expect(previewEntity(entity('lock.door', 'locked'), 'on').state).toBe('unlocked')
    expect(previewEntity(entity('person.sam', 'home'), 'off').state).toBe('not_home')
  })

  it('keeps a sensor’s value, except when everything is unavailable', () => {
    const temperature = entity('sensor.kitchen', '21.5')
    expect(previewEntity(temperature, 'on').state).toBe('21.5')
    expect(previewEntity(temperature, 'unavailable').state).toBe('unavailable')
  })
})
