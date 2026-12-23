import { expect, it } from 'vitest'
import { newNode } from './nodes'
import { resizeNode, startResize } from './resizeNode'

const limit = { w: 1280, h: 800 }

it('sets only the edge that is dragged, in steps', () => {
  const box = newNode('box')
  resizeNode(box, startResize(box, { w: 400, h: 100 }), { h: 33 }, limit)
  expect(box.size).toEqual({ width: 'fill', height: 'dp:132' })
  resizeNode(box, startResize(box, { w: 400, h: 132 }), { w: -101, h: 0 }, limit)
  expect(box.size).toEqual({ width: 'dp:300', height: 'dp:132' })
})

it('stays between a sliver and the whole tablet', () => {
  const box = newNode('box')
  const start = startResize(box, { w: 400, h: 100 })
  resizeNode(box, start, { w: 5000, h: -500 }, limit)
  expect(box.size).toEqual({ width: 'dp:1280', height: 'dp:8' })
})

it('grows a gauge or a switch as a whole', () => {
  const gauge = newNode('gauge')
  resizeNode(gauge, startResize(gauge, { w: 140, h: 140 }), { w: 60 }, limit)
  expect(gauge.props.size).toBe('200')
  expect(gauge.size).toEqual({ width: 'wrap', height: 'wrap' })
  const pill = newNode('switch')
  resizeNode(pill, startResize(pill, { w: 52, h: 30 }), { w: 52, h: 0 }, limit)
  expect(pill.props.size).toBe('60')
})

it('sizes the space around a gauge that was given one', () => {
  const gauge = newNode('gauge')
  gauge.size.width = 'fill'
  resizeNode(gauge, startResize(gauge, { w: 600, h: 140 }), { h: 60 }, limit)
  expect(gauge.size).toEqual({ width: 'fill', height: 'dp:200' })
  expect(gauge.props.size).toBe('140')
})
