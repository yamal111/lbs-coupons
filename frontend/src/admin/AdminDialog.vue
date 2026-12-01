<script setup>
import {onMounted, ref} from 'vue'
const props = defineProps({title:String, busy:Boolean})
const emit = defineEmits(['close'])
const dialog = ref(null)
onMounted(() => dialog.value.showModal())
</script>

<template>
  <dialog ref="dialog" class="adm-dialog" aria-labelledby="adm-dialog-title" @cancel.prevent="!props.busy && emit('close')">
    <div class="adm-modal-head">
      <h2 id="adm-dialog-title">{{ title }}</h2>
      <button type="button" class="adm-close" aria-label="关闭弹窗" :disabled="busy" @click="emit('close')">×</button>
    </div>
    <slot/>
  </dialog>
</template>
