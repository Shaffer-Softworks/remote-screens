/**
 * The outlines a picture can be clipped to: the free-form `shape` prop of an image or avatar, and the `shape` option
 * of a person tile. The add-on draws squircle and hexagon as path clips, which need a tablet app with text input
 * and path clips; older tablets show rounded corners instead.
 */
export interface PhotoShapeChoice {
  /** The wire value; undefined is the component's own default. */
  value: string | undefined
  label: string
}

/** Image shapes. Undefined keeps the image's square corners or its own corner radius. */
export const IMAGE_SHAPES: PhotoShapeChoice[] = [
  { value: undefined, label: 'As drawn' },
  { value: 'circle', label: 'Circle' },
  { value: 'rounded', label: 'Rounded' },
  { value: 'squircle', label: 'Squircle' },
  { value: 'hexagon', label: 'Hexagon' },
]

/** Person photo shapes. Undefined is the usual circle. */
export const PERSON_SHAPES: PhotoShapeChoice[] = [
  { value: undefined, label: 'Circle' },
  { value: 'rounded', label: 'Rounded' },
  { value: 'squircle', label: 'Squircle' },
  { value: 'hexagon', label: 'Hexagon' },
]

/** Shapes that only a tablet with the newer app draws as chosen. */
export const PATH_SHAPES = new Set(['squircle', 'hexagon'])

/** A note for a chosen shape that older tablets draw differently, or undefined. */
export function shapeNote(shape: string | undefined): string | undefined {
  return shape && PATH_SHAPES.has(shape)
    ? 'Tablets on an older app show rounded corners until they update.'
    : undefined
}

/** The CSS clip-path the editor previews [shape] with, or undefined for none. */
export function shapeClipPath(shape: string | undefined): string | undefined {
  switch (shape) {
    case 'circle':
      return 'circle(50% at 50% 50%)'
    case 'rounded':
      return 'inset(0 round 16%)'
    case 'squircle':
      return 'inset(0 round 32%)'
    case 'hexagon':
      return 'polygon(50% 0, 100% 25%, 100% 75%, 50% 100%, 0 75%, 0 25%)'
    default:
      return undefined
  }
}
