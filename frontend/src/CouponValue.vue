<script setup>
import { computed } from 'vue'
import { denomination, yuan } from './consumer-model.mjs'
const props = defineProps({ campaign: { type: Object, required: true } })
const face = computed(() => denomination(props.campaign))
</script>
<template>
  <div class="nc-value" :class="{ 'nc-value-percent': campaign.kind === 'PERCENT' }">
    <div class="nc-face"><small v-if="face.prefix">{{ face.prefix }}</small><b>{{ face.value }}</b><small v-if="face.suffix">{{ face.suffix }}</small></div>
    <span>{{ campaign.thresholdCents ? '满 ' + yuan(campaign.thresholdCents) + ' 元可用' : '无门槛' }}</span>
  </div>
</template>
