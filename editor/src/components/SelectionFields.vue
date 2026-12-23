<script setup lang="ts">
// The settings of what is selected: a component, several grid tiles, or one.
import { parentOf } from '../model/nodes'
import type { Node, Page, Screen, Tile } from '../model/types'
import AttributesPanel from './AttributesPanel.vue'
import GroupDrawer from './GroupDrawer.vue'
import TileDrawer from './TileDrawer.vue'

defineProps<{
  node?: Node
  tile?: Tile
  /** The grid tiles selected together, or none when there are fewer than two. */
  tiles: Tile[]
  page: Page
  screen: Screen
}>()
const emit = defineEmits<{ close: []; remove: [tileId: string] }>()
</script>

<template>
  <AttributesPanel
    v-if="node"
    :node="node"
    :screen="screen"
    :is-root="node.id === page.root?.id"
    :parent-type="page.root ? parentOf(page.root, node.id)?.parent.type : undefined"
  />
  <GroupDrawer
    v-else-if="tiles.length"
    :tiles="tiles"
    :page="page"
    :screen="screen"
    @close="emit('close')"
  />
  <TileDrawer
    v-else-if="tile"
    :tile="tile"
    :page="page"
    :screen="screen"
    @close="emit('close')"
    @remove="emit('remove', tile.id)"
  />
</template>
