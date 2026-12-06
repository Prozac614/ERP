<template>
  <a-modal title="公司库存预警设置" :visible="visible" :confirm-loading="saving"
           :closable="!saving" :mask-closable="false" :cancel-button-props="{ props: { disabled: saving } }"
           ok-text="保存并重算" @ok="save" @cancel="$emit('cancel')">
    <a-alert type="info" show-icon message="本公司所有账号共用一个预警周期。保存后重新统计销售出库量，保留已忽略风险的决定。" />
    <div style="margin: 24px 0">
      预警统计周期：<a-input-number v-model="months" :min="1" :max="24" :precision="0" :disabled="saving" /> 个月
    </div>
    <p>当前库存小于最近 {{ months }} 个月已审核销售出库量时，提示库存告急。</p>
    <p>仅公司主账号可修改。两次周期变更至少间隔60秒；相同值不重复重算。</p>
    <p v-if="saving">正在保存并重新校验，请等待完成。</p>
  </a-modal>
</template>
<script>
import { getAction, postAction } from '@/api/manage'
export default {
  data () { return { visible: false, saving: false, months: 6, version: 0 } },
  methods: {
    async open () {
      const res = await getAction('/stockAlertSettings', {})
      if (res.code !== 200 || !res.data.canEdit) {
        this.$message.error(typeof res.data === 'string' ? res.data : '仅公司主账号可修改')
        return
      }
      this.months = res.data.months
      this.version = res.data.version
      this.visible = true
    },
    async save () {
      if (!Number.isInteger(this.months) || this.months < 1 || this.months > 24) {
        this.$message.warning('请输入1至24之间的整数'); return
      }
      this.saving = true
      try {
        const res = await postAction('/stockAlertSettings', { months: this.months, version: this.version })
        if (res.code !== 200) { this.$message.error(res.data || '保存失败，请刷新后重试'); return }
        this.$message.success(res.data.message)
        this.visible = false
        this.$emit('saved')
      } catch (e) { this.$message.error('保存未完成，请刷新确认当前周期后重试') }
      finally { this.saving = false }
    }
  }
}
</script>
