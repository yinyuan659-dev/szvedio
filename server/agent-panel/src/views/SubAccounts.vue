<template>
  <div class="page-container">
    <h2>子帐户</h2>
    <SubAccountPanel :api="api" />
  </div>
</template>

<script setup>
import SubAccountPanel from '@/components/SubAccountPanel.vue'
import { getSubAccounts, createSubAccount, updateSubAccount, resetSubAccountPassword, deleteSubAccount, previewSubAccountHandover, handoverSubAccount } from '@/api/agent'

const api = {
  list: getSubAccounts,
  create: createSubAccount,
  update: updateSubAccount,
  resetPassword: resetSubAccountPassword,
  remove: deleteSubAccount,
  handoverPreview: previewSubAccountHandover,
  handover: handoverSubAccount
}
</script>

<style scoped lang="scss">
.page-container {
  padding: 20px;
}
</style>
