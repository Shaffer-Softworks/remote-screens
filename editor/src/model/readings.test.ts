import { describe, expect, it } from 'vitest'
import { newNode } from './nodes'
import { isEmptyRequest, NO_READINGS, readingsFor, type CanvasStates } from './readings'
import { holds, inRuledColors, isShown, ruledText } from './rules'
import type { Condition, EntityInfo, Node } from './types'

function text(changes: Partial<Node>): Node {
  return { ...newNode('text'), ...changes }
}

function states(entities: Record<string, string>, changes: Partial<CanvasStates['readings']> = {}): CanvasStates {
  const list = Object.entries(entities).map(([entityId, state]): [string, EntityInfo] => [
    entityId,
    { entityId, name: entityId, state, domain: entityId.split('.')[0] },
  ])
  return { entities: new Map(list), readings: { ...NO_READINGS, ...changes } }
}

describe('readingsFor', () => {
  it('asks for nothing when a page needs nothing', () => {
    expect(isEmptyRequest(readingsFor([text({ props: { text: 'Hello' } })], new Set()))).toBe(true)
  })

  it('asks for templates, attributes and entities that are not listed', () => {
    const root = newNode('column')
    root.children = [
      text({ props: { template: '{{ 1 }}' } }),
      text({
        // A bound text ignores its template.
        props: { template: '{{ 2 }}' },
        bind: { entityId: 'climate.hall', format: 'value', prefix: '', suffix: '' },
        showWhen: [{ entityId: 'sensor.hidden', op: 'is', value: 'a' }],
        textWhen: [{ condition: { attribute: 'fan_mode', op: 'is', value: 'auto' }, text: 'Auto' }],
      }),
    ]
    expect(readingsFor([root], new Set(['climate.hall']))).toEqual({
      templates: ['{{ 1 }}'],
      entityIds: ['sensor.hidden'],
      attributes: { 'climate.hall': ['temperature', 'fan_mode'] },
    })
  })
})

describe('holds', () => {
  const now = states(
    { 'sensor.rack': '84.9', 'climate.ac': 'cool', 'lock.door': 'locked', 'light.gone': 'unavailable' },
    { states: { 'sensor.hidden': 'Ready' }, attributes: { 'climate.ac': { temperature: '78' } } },
  )
  const cases: [Condition, boolean][] = [
    [{ entityId: 'sensor.rack', op: 'above', value: '80' }, true],
    [{ entityId: 'sensor.rack', op: 'below', value: '80' }, false],
    [{ entityId: 'sensor.rack', op: 'above', value: '' }, false],
    [{ entityId: 'climate.ac', op: 'on' }, true],
    [{ entityId: 'climate.ac', op: 'is', value: ' COOL ' }, true],
    [{ entityId: 'climate.ac', attribute: 'temperature', op: 'above', value: '77.5' }, true],
    [{ entityId: 'climate.ac', attribute: 'missing', op: 'is_not', value: 'a' }, true],
    [{ entityId: 'sensor.hidden', op: 'is', value: 'ready' }, true],
    [{ entityId: 'light.gone', op: 'off' }, false],
    [{ entityId: 'light.gone', op: 'unavailable' }, true],
    [{ entityId: 'light.missing', op: 'unavailable' }, true],
    [{ entityId: 'light.missing', op: 'is_not', value: 'on' }, true],
    [{ op: 'on' }, false],
  ]
  it.each(cases)('%o is %s', (condition, expected) => {
    expect(holds(condition, now)).toBe(expected)
  })

  it('tests the bound entity when the condition names none', () => {
    expect(holds({ op: 'on' }, now, 'climate.ac')).toBe(true)
  })
})

describe('rules on a component', () => {
  const on: Condition = { entityId: 'switch.valve', op: 'on' }
  const node = text({
    props: { text: '--', color: 'ink', colorOn: 'blue' },
    showWhen: [on, { entityId: 'switch.valve', op: 'is_not', value: 'off' }],
    textWhen: [{ condition: on, text: 'Open' }],
    colorWhen: [
      { condition: on, color: 'green', target: 'color' },
      { condition: on, color: 'red', target: 'color' },
      { condition: on, color: 'orange', target: 'border' },
      { condition: on, color: 'teal' },
    ],
  })

  it('follows the first rule that holds', () => {
    const open = states({ 'switch.valve': 'on' })
    expect(isShown(node, open)).toBe(true)
    expect(ruledText(node, open)).toBe('Open')
    const drawn = inRuledColors(node, open)
    expect(drawn.props).toEqual({ text: '--', color: 'green' })
    expect(drawn.style).toMatchObject({ background: 'teal', borderColor: 'orange', border: 2 })
  })

  it('keeps its own words and colours while none holds', () => {
    const closed = states({ 'switch.valve': 'off' })
    expect(isShown(node, closed)).toBe(false)
    expect(ruledText(node, closed)).toBeUndefined()
    const drawn = inRuledColors(node, closed)
    expect(drawn.props).toEqual(node.props)
    expect(drawn.style).toEqual(node.style)
  })
})
