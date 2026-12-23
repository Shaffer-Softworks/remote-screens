import { describe, expect, it } from 'vitest'
import { newNode, nodeForEntity } from './nodes'
import { showAs, waysToShow } from './showAs'
import type { EntityInfo } from './types'

const entity = (entityId: string, state: string): EntityInfo => ({
  entityId,
  name: 'Ceiling',
  state,
  domain: entityId.split('.')[0],
})

describe('what an entity can be shown as', () => {
  it('follows what the entity can do', () => {
    expect(waysToShow(nodeForEntity('light.ceiling'), entity('light.ceiling', 'on'))).toEqual([
      'tile',
      'button',
      'switch',
      'slider',
      'gauge',
    ])
    expect(waysToShow(nodeForEntity('scene.movie'), entity('scene.movie', ''))).toEqual([
      'tile',
      'button',
    ])
    const sensor = nodeForEntity('sensor.battery')
    expect(waysToShow(sensor, entity('sensor.battery', '84'))).toEqual(['tile', 'button', 'gauge'])
    expect(waysToShow(sensor, entity('sensor.battery', 'full'))).toEqual(['tile', 'button'])
  })

  it('offers nothing without an entity, or for a component that is no control', () => {
    expect(waysToShow(newNode('tile'))).toEqual([])
    expect(waysToShow(newNode('slider'))).toEqual([])
    const text = newNode('text')
    text.bind = { entityId: 'light.ceiling', format: 'state', prefix: '', suffix: '' }
    expect(waysToShow(text)).toEqual([])
  })
})

describe('showing an entity as something else', () => {
  const light = entity('light.ceiling', 'on')

  it('keeps the id, the entity and the rules', () => {
    const node = nodeForEntity('light.ceiling')
    const { id } = node
    node.props.label = 'Main light'
    node.showWhen = [{ entityId: 'sun.sun', op: 'is', value: 'below_horizon' }] as never
    const rules = node.showWhen
    showAs(node, 'switch', light)
    expect(node).toMatchObject({ id, type: 'switch', props: { label: 'Main light' } })
    expect(node.bind?.entityId).toBe('light.ceiling')
    expect(node.tile).toBeUndefined()
    expect(node.showWhen).toBe(rules)
  })

  it('takes the name, icon, colour and taps there and back', () => {
    const node = nodeForEntity('light.ceiling')
    Object.assign(node.tile!, {
      name: 'Lamp',
      icon: 'lamp',
      color: 'yellow',
      tap: { type: 'page', page: 'home' },
    })
    showAs(node, 'button', light)
    expect(node.props).toMatchObject({ text: 'Lamp', icon: 'lamp', ink: 'yellow' })
    expect(node.tap).toEqual({ type: 'page', page: 'home' })
    expect(node.hold).toBeUndefined()
    showAs(node, 'tile', light)
    expect(node.tile).toMatchObject({
      entityId: 'light.ceiling',
      name: 'Lamp',
      icon: 'lamp',
      color: 'yellow',
      tap: { type: 'page', page: 'home' },
      hold: { type: 'card' },
    })
    expect(node.bind).toBeUndefined()
    expect(node.tap).toBeUndefined()
  })

  it('does not freeze the name Home Assistant gave', () => {
    const node = nodeForEntity('light.ceiling')
    showAs(node, 'button', light)
    expect(node.props.text).toBe('Ceiling')
    showAs(node, 'gauge', light)
    expect(node.props.caption).toBe('@name')
    showAs(node, 'tile', light)
    expect(node.tile?.name).toBeUndefined()
  })

  it('keeps a size that was chosen, and otherwise starts at the usual one', () => {
    const node = nodeForEntity('light.ceiling')
    showAs(node, 'slider', light)
    expect(node.size).toEqual({ width: 'fill', height: 'wrap' })
    node.size.width = 'dp:320'
    showAs(node, 'tile', light)
    expect(node.size).toEqual({ width: 'dp:320', height: 'dp:160' })
  })
})
