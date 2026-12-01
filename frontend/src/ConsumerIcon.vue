<script setup>
defineProps({ name: String, size: { type: Number, default: 19 } })
const shapes = {
  pin: 'M20 10c0 6-8 12-8 12S4 16 4 10a8 8 0 1 1 16 0Z M15 10a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z',
  ticket: 'M3 5h18v5a2 2 0 0 0 0 4v5H3v-5a2 2 0 0 0 0-4Z M15 6v2m0 3v2m0 3v2',
  wallet: 'M20 8V5H5a2 2 0 0 0 0 4h16v11H5a2 2 0 0 1-2-2V7 M21 12h-5v5h5 M18 14.5h.01',
  search: 'M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0Z M15 15l6 6',
  locate: 'M20 12a8 8 0 1 1-16 0 8 8 0 0 1 16 0Z M12 1v5m0 12v5M1 12h5m12 0h5 M14 12a2 2 0 1 1-4 0 2 2 0 0 1 4 0Z',
  chevron: 'm9 5 7 7-7 7', down: 'm6 9 6 6 6-6', close: 'M6 6l12 12M18 6 6 18',
  shop: 'M3 9 5 3h14l2 6M3 9a3 3 0 0 0 6 0 3 3 0 0 0 6 0 3 3 0 0 0 6 0 M5 12v9h14v-9M10 21v-6h4v6',
  layers: 'm12 3 9 5-9 5-9-5 9-5Zm-9 9 9 5 9-5M3 16l9 5 9-5', check: 'm4 12 5 5L20 6',
  clock: 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z M12 7v5l3 2', plus: 'M5 12h14M12 5v14', minus: 'M5 12h14'
}
</script>
<template><svg class="nc-icon" :width="size" :height="size" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="shapes[name]" /></svg></template>
