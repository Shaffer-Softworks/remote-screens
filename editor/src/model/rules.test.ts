import { describe as group, expect, it } from 'vitest'
import { describe, needsValue, newColorRule, problemOf } from './rules'

group('rules', () => {
  it('describes a condition on its own entity or another', () => {
    expect(describe({ op: 'on' })).toBe('this tile is on')
    expect(describe({ entityId: 'sensor.kitchen', op: 'above', value: '30' })).toBe(
      'sensor.kitchen is above 30',
    )
    expect(
      describe({ entityId: 'climate.hall', attribute: 'hvac_action', op: 'is', value: 'heating' }),
    ).toBe('climate.hall hvac_action is heating')
  })

  it('asks for a value only where one is compared', () => {
    expect(needsValue('on')).toBe(false)
    expect(needsValue('below')).toBe(true)
  })

  it('finds what is missing', () => {
    expect(problemOf({ op: 'on' }, true)).toBeUndefined()
    expect(problemOf({ op: 'on' }, false)).toBe('Choose an entity')
    expect(problemOf({ entityId: 'sensor.a', op: 'is', value: ' ' }, false)).toBe(
      'Give a value to compare with',
    )
    expect(problemOf({ entityId: 'sensor.a', op: 'above', value: 'warm' }, false)).toBe(
      'Give a number',
    )
  })

  it('starts a colour rule as red while on', () => {
    expect(newColorRule()).toEqual({ condition: { op: 'on' }, color: 'red' })
  })
})
