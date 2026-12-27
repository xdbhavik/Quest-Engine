/** Sizes of a drawn graph. Apart from the layout, so that drawing does not pull Dagre into the page's bundle. */

export interface Size {
  width: number
  height: number
}

export const NODE_WIDTH = 180
export const NODE_HEIGHT = 56
export const NODE_SIZE: Size = { width: NODE_WIDTH, height: NODE_HEIGHT }
export const COLUMN_GAP = 60
export const ROW_GAP = 20

export const linkKey = (from: string, to: string) => `${from} ${to}`
